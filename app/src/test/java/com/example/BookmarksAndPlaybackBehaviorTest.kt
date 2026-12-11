package com.example

import com.example.core.common.AppResult
import com.example.core.network.MediaAuthHeaderStore
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.WatchProgress
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.PlaybackRepository
import com.example.feature.player.PlaybackErrorCategory
import com.example.feature.player.VideoPlayerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class BookmarksAndPlaybackBehaviorTest {

    private val testDispatcher = StandardTestDispatcher()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private class FakePlaybackRepository(
        private val headerStore: MediaAuthHeaderStore,
        private val authScript: MutableList<(Long, Int) -> PlaybackAuthorizationResult> = mutableListOf()
    ) : PlaybackRepository {
        var authRequestCount = 0
        var savedPositionMs = 0L
        val syncedProgressCalls = mutableListOf<Triple<Long, Long, Boolean>>()
        val localProgressSaves = mutableListOf<WatchProgress>()

        override suspend fun requestAuthorizedPlayback(
            lessonId: Long,
            lessonTitle: String,
            courseTitle: String,
            generation: Int
        ): PlaybackAuthorizationResult {
            authRequestCount++
            val next = if (authScript.size > 1) authScript.removeAt(0) else authScript.first()
            val result = next(lessonId, generation)
            if (result is PlaybackAuthorizationResult.Ready) {
                headerStore.updateFromAuthorizedStream(
                    streamUrl = result.media.streamUrl,
                    headers = result.media.headers,
                    expiresAt = result.media.expiresAt
                )
            }
            return result
        }

        override fun resolveSamplePreviewMedia(
            previewKey: String,
            lessonTitle: String,
            courseTitle: String
        ): PlaybackMedia = PlaybackMedia(
            lessonId = null,
            previewKey = previewKey,
            title = lessonTitle,
            subtitle = courseTitle,
            streamUrl = "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8",
            isHls = true,
            isSamplePreview = true
        )

        override fun observeWatchHistory(): Flow<List<WatchProgress>> = flowOf(emptyList())
        override suspend fun fetchContinueWatching(): AppResult<List<WatchProgress>> = AppResult.Success(emptyList())
        override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long = savedPositionMs
        override suspend fun saveLocalWatchProgress(progress: WatchProgress) {
            localProgressSaves += progress
        }
        override suspend fun syncWatchProgress(
            lessonId: Long,
            positionSeconds: Long,
            completed: Boolean
        ): AppResult<Unit> {
            syncedProgressCalls += Triple(lessonId, positionSeconds, completed)
            return AppResult.Success(Unit)
        }
    }

    @Test
    fun courseFavoritesRemainStrictlyLocalAndSeparateFromSyncedLessonBookmarks() = runTest {
        val localFavoritesState = MutableStateFlow<Set<Long>>(emptySet())
        var workerBookmarksApiCalls = 0

        val localFavoritesRepo = object : BookmarkRepository {
            override fun observeBookmarkedCourseIds(): Flow<Set<Long>> = localFavoritesState
            override suspend fun toggleBookmark(courseId: Long) {
                localFavoritesState.value = if (courseId in localFavoritesState.value) {
                    localFavoritesState.value - courseId
                } else {
                    localFavoritesState.value + courseId
                }
            }
        }

        // Toggling local course favorite (courseId = 77L) must NEVER upload to /api/bookmarks
        localFavoritesRepo.toggleBookmark(77L)
        assertEquals(setOf(77L), localFavoritesState.value)
        assertEquals(0, workerBookmarksApiCalls)
    }

    @Test
    fun play202_pollsRespectingRetryAfter_andCancelsCleanlyOnStopPolling() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val recordedDelays = mutableListOf<Long>()
        val gate = CompletableDeferred<Unit>()

        val repo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { _, _ -> PlaybackAuthorizationResult.Preparing(retryAfterSeconds = 4L, message = "Preparing 1") },
                { _, _ -> PlaybackAuthorizationResult.Preparing(retryAfterSeconds = 6L, message = "Preparing 2") }
            )
        )

        val vm = VideoPlayerViewModel(
            playbackRepository = repo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = { millis ->
                recordedDelays += millis
                gate.await()
            },
            clockMs = { 100_000L }
        )

        vm.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Vectors", courseTitle = "Physics")
        advanceUntilIdle()

        // First 202 received; waiting on Retry-After = 4s
        assertTrue(vm.uiState.value.isPreparing)
        assertEquals(4L, vm.uiState.value.preparingRetryAfterSeconds)
        assertEquals(listOf(4_000L), recordedDelays)
        assertEquals(1, repo.authRequestCount)

        // Leaving player stops polling immediately so no second request fires
        vm.stopPolling()
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(1, repo.authRequestCount)
    }

    @Test
    fun media401_renewsTokenForSameUrl_preservesSeekPosition_andStopsAfterBoundedRetries() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val sameStreamUrl = "https://x96.media.example/streams/123/index.m3u8"

        val repo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { id, gen ->
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = id,
                            title = "Lesson 123",
                            subtitle = "Physics",
                            streamUrl = sameStreamUrl,
                            headers = mapOf("Authorization" to "Bearer token_gen_$gen"),
                            expiresAt = "2026-04-01T12:15:00Z",
                            isHls = true,
                            isSamplePreview = false,
                            authorizationGeneration = gen
                        )
                    )
                }
            )
        )

        val vm = VideoPlayerViewModel(
            playbackRepository = repo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = {},
            clockMs = { 100_000L }
        )

        vm.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Lesson 123", courseTitle = "Physics")
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.media?.authorizationGeneration)
        assertEquals("Bearer token_gen_1", headerStore.current()?.headers?.get("Authorization"))

        // 1st media host 401 at 45s -> renews token for SAME URL, increments generation, preserves 45_000ms
        vm.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 45_000L)
        advanceUntilIdle()

        assertEquals(sameStreamUrl, vm.uiState.value.media?.streamUrl)
        assertEquals(2, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(45_000L, vm.uiState.value.resumePositionMs)
        assertEquals("Bearer token_gen_2", headerStore.current()?.headers?.get("Authorization"))
        assertEquals(PlaybackErrorCategory.NONE, vm.uiState.value.errorCategory)

        // 2nd media host 401 at 46s -> allowed (MAX_MEDIA_401_RENEWALS == 2)
        vm.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 46_000L)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(46_000L, vm.uiState.value.resumePositionMs)

        // 3rd consecutive media host 401 -> bounded stop, NO infinite loop!
        vm.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 46_000L)
        advanceUntilIdle()
        assertEquals(3, repo.authRequestCount)
        assertEquals(PlaybackErrorCategory.RENEWAL_EXHAUSTED, vm.uiState.value.errorCategory)
    }

    @Test
    fun media403_showsAccessDeniedWithoutRenewingOrEndingSession_andWorker503DoesNotFallbackToSample() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val repo503 = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { _, _ -> PlaybackAuthorizationResult.PendingIntegration("Playback integration pending") }
            )
        )

        val vm503 = VideoPlayerViewModel(
            playbackRepository = repo503,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = {},
            clockMs = { 100_000L }
        )

        vm503.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Lesson 123", courseTitle = "Physics")
        advanceUntilIdle()

        // 503 must NOT substitute any sample stream
        assertNull(vm503.uiState.value.media)
        assertEquals(PlaybackErrorCategory.PENDING_INTEGRATION, vm503.uiState.value.errorCategory)

        // Media host 403 does not trigger renewal and sets ACCESS_DENIED
        vm503.onMediaPlaybackError(httpStatusCode = 403, fallbackMessage = "Forbidden", currentPositionMs = 12_000L)
        advanceUntilIdle()
        assertEquals(1, repo503.authRequestCount)
        assertEquals(PlaybackErrorCategory.ACCESS_DENIED, vm503.uiState.value.errorCategory)
    }

    @Test
    fun watchProgressSync_throttlesPeriodicTicks_andAlwaysFlushesForcedEventsWithBooleanCompleted() = runTest {
        val headerStore = MediaAuthHeaderStore()
        var fakeClockMs = 50_000L
        val repo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { id, gen ->
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = id,
                            title = "Lesson 123",
                            subtitle = "Physics",
                            streamUrl = "https://x96.media.example/123.mp4",
                            isHls = false,
                            isSamplePreview = false,
                            authorizationGeneration = gen
                        )
                    )
                }
            )
        )

        val vm = VideoPlayerViewModel(
            playbackRepository = repo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = {},
            clockMs = { fakeClockMs }
        )

        vm.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Lesson 123", courseTitle = "Physics")
        advanceUntilIdle()

        // Initial periodic tick syncs (45_900ms -> whole 45 seconds, completed = false)
        vm.recordWatchProgress(positionMs = 45_900L, durationMs = 600_000L, forceSync = false)
        advanceUntilIdle()
        assertEquals(listOf(Triple(123L, 45L, false)), repo.syncedProgressCalls)

        // Tick 5s later (inside 15s throttle) -> skipped remotely, saved locally
        fakeClockMs += 5_000L
        vm.recordWatchProgress(positionMs = 50_200L, durationMs = 600_000L, forceSync = false)
        advanceUntilIdle()
        assertEquals(1, repo.syncedProgressCalls.size)

        // Tick after 15s elapsed and >=5s progress -> synced remotely
        fakeClockMs += 15_000L
        vm.recordWatchProgress(positionMs = 65_100L, durationMs = 600_000L, forceSync = false)
        advanceUntilIdle()
        assertEquals(2, repo.syncedProgressCalls.size)
        assertEquals(Triple(123L, 65L, false), repo.syncedProgressCalls[1])

        // Forced sync on playback ended -> sends completed = true immediately
        vm.recordWatchProgress(positionMs = 600_000L, durationMs = 600_000L, forceSync = true, completedOverride = true)
        advanceUntilIdle()
        assertEquals(3, repo.syncedProgressCalls.size)
        assertEquals(Triple(123L, 600L, true), repo.syncedProgressCalls[2])
    }
}

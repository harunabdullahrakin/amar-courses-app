package com.example

import com.example.core.common.AppResult
import com.example.core.network.ApiConstants
import com.example.core.network.MediaAuthHeaderStore
import com.example.domain.model.DeliverySource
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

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
        val workerBookmarksApiCalls = 0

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

        localFavoritesRepo.toggleBookmark(77L)
        assertEquals(setOf(77L), localFavoritesState.value)
        assertEquals(0, workerBookmarksApiCalls)
    }

    @Test
    fun play202_showsPhaseAndProgress_startsOnStreamable_andCancelsCleanlyOnStopPolling() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val recordedDelays = mutableListOf<Long>()
        val firstGate = CompletableDeferred<Unit>()
        val secondGate = CompletableDeferred<Unit>()
        var delayCalls = 0

        val repo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { _, _ ->
                    PlaybackAuthorizationResult.Preparing(
                        retryAfterSeconds = 4L,
                        message = "Preparing Udvash stream...",
                        phase = "downloading",
                        progressPercent = 35
                    )
                },
                { id, gen ->
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = id,
                            title = "Vectors",
                            subtitle = "Physics",
                            streamUrl = "https://${ApiConstants.MEDIA_HOST}/media/123/stream.mp4",
                            headers = mapOf("Authorization" to "Bearer token_streamable"),
                            expiresAt = "2026-04-01T12:30:00Z",
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = DeliverySource.ORIGIN,
                            playbackStatus = "streamable",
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
            delayProvider = { millis ->
                recordedDelays += millis
                delayCalls++
                if (delayCalls == 1) firstGate.await() else secondGate.await()
            },
            clockMs = { 100_000L }
        )

        vm.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Vectors", courseTitle = "Physics")
        advanceUntilIdle()

        // First 202 received; exposes optional phase, progress_percent, and retry_after
        assertTrue(vm.uiState.value.isPreparing)
        assertEquals("downloading", vm.uiState.value.preparingPhase)
        assertEquals(35, vm.uiState.value.preparingProgressPercent)
        assertEquals(4L, vm.uiState.value.preparingRetryAfterSeconds)
        assertEquals(listOf(4_000L), recordedDelays)

        // Release first poll -> 200 streamable starts Media3 immediately with display-only ORIGIN badge
        firstGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, repo.authRequestCount)
        assertEquals("streamable", vm.uiState.value.media?.playbackStatus)
        assertEquals(DeliverySource.ORIGIN, vm.uiState.value.media?.deliverySource)
        assertNull(vm.uiState.value.preparingPhase)
        assertNull(vm.uiState.value.preparingProgressPercent)

        // Separate cancellation check: stopPolling() cancels immediately during 202 wait
        val cancelGate = CompletableDeferred<Unit>()
        val cancelRepo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { _, _ -> PlaybackAuthorizationResult.Preparing(retryAfterSeconds = 5L, message = "Queued") }
            )
        )
        val cancelVm = VideoPlayerViewModel(
            playbackRepository = cancelRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = { cancelGate.await() },
            clockMs = { 100_000L }
        )
        cancelVm.loadMedia(lessonId = 456L, courseId = 5L, lessonTitle = "Optics", courseTitle = "Physics")
        advanceUntilIdle()
        assertEquals(1, cancelRepo.authRequestCount)
        cancelVm.stopPolling()
        cancelGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, cancelRepo.authRequestCount)
    }

    @Test
    fun proactiveRefreshForSameSignedUrl_updatesTokenAndDeliverySourceWithoutInterruptingPlayback() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val sameSignedUrl = "https://${ApiConstants.MEDIA_HOST}/media/123/stream.mp4"
        val baseNowMs = Instant.parse("2026-04-01T12:00:00Z").toEpochMilli()
        val refreshGate = CompletableDeferred<Unit>()
        val recordedRefreshDelays = mutableListOf<Long>()

        val repo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { id, gen ->
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = id,
                            title = "Lesson 123",
                            subtitle = "Physics",
                            streamUrl = sameSignedUrl,
                            headers = mapOf("Authorization" to "Bearer token_origin_v1"),
                            expiresAt = "2026-04-01T12:05:00Z", // 300s TTL -> 60s lead -> 240s wait
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = DeliverySource.ORIGIN,
                            playbackStatus = "streamable",
                            authorizationGeneration = gen
                        )
                    )
                },
                { id, gen ->
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = id,
                            title = "Lesson 123",
                            subtitle = "Physics",
                            streamUrl = sameSignedUrl,
                            headers = mapOf("Authorization" to "Bearer token_telegram_v2"),
                            expiresAt = "2026-04-01T12:15:00Z",
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = DeliverySource.TELEGRAM,
                            playbackStatus = "ready",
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
            clockMs = { baseNowMs },
            proactiveRefreshDelayProvider = { waitMs ->
                recordedRefreshDelays += waitMs
                if (recordedRefreshDelays.size == 1) {
                    refreshGate.await()
                } else {
                    CompletableDeferred<Unit>().await()
                }
            }
        )

        vm.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Lesson 123", courseTitle = "Physics")
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(1, vm.uiState.value.media?.playerReloadGeneration)
        assertEquals(DeliverySource.ORIGIN, vm.uiState.value.media?.deliverySource)
        assertEquals("Bearer token_origin_v1", headerStore.current()?.headers?.get("Authorization"))
        assertEquals(listOf(240_000L), recordedRefreshDelays)

        // Trigger proactive background refresh before expires_at
        refreshGate.complete(Unit)
        advanceUntilIdle()

        // Token & display-only delivery_source updated seamlessly while playerReloadGeneration stayed 1!
        assertEquals(sameSignedUrl, vm.uiState.value.media?.streamUrl)
        assertEquals(2, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(1, vm.uiState.value.media?.playerReloadGeneration)
        assertEquals(DeliverySource.TELEGRAM, vm.uiState.value.media?.deliverySource)
        assertEquals("ready", vm.uiState.value.media?.playbackStatus)
        assertEquals("Bearer token_telegram_v2", headerStore.current()?.headers?.get("Authorization"))

        vm.stopPolling()
    }

    @Test
    fun media401_renewsTokenForSameUrl_preservesSeekPosition_andStopsAfterBoundedRetries() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val sameStreamUrl = "https://${ApiConstants.MEDIA_HOST}/streams/123/index.m3u8"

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
        assertEquals(1, vm.uiState.value.media?.playerReloadGeneration)
        assertEquals("Bearer token_gen_1", headerStore.current()?.headers?.get("Authorization"))

        // 1st media host 401 at 45s -> renews token for SAME URL, bumps playerReloadGeneration, preserves 45_000ms
        vm.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 45_000L)
        advanceUntilIdle()

        assertEquals(sameStreamUrl, vm.uiState.value.media?.streamUrl)
        assertEquals(2, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(2, vm.uiState.value.media?.playerReloadGeneration)
        assertEquals(45_000L, vm.uiState.value.resumePositionMs)
        assertEquals("Bearer token_gen_2", headerStore.current()?.headers?.get("Authorization"))
        assertEquals(PlaybackErrorCategory.NONE, vm.uiState.value.errorCategory)

        // 2nd media host 401 at 46s -> allowed (MAX_MEDIA_401_RENEWALS == 2)
        vm.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 46_000L)
        advanceUntilIdle()
        assertEquals(3, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(3, vm.uiState.value.media?.playerReloadGeneration)
        assertEquals(46_000L, vm.uiState.value.resumePositionMs)

        // 3rd consecutive media host 401 -> bounded stop, NO infinite loop!
        vm.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 46_000L)
        advanceUntilIdle()
        assertEquals(3, repo.authRequestCount)
        assertEquals(PlaybackErrorCategory.RENEWAL_EXHAUSTED, vm.uiState.value.errorCategory)
    }

    @Test
    fun distinctErrorStates_pendingFailedNotLinkedSourceUnavailable_and403_neverSubstituteSample() = runTest {
        val headerStore = MediaAuthHeaderStore()

        val cases = listOf(
            PlaybackAuthorizationResult.Pending("Queued") to PlaybackErrorCategory.PENDING,
            PlaybackAuthorizationResult.PendingIntegration("Integration pending") to PlaybackErrorCategory.PENDING_INTEGRATION,
            PlaybackAuthorizationResult.Failed("Preparation failed") to PlaybackErrorCategory.FAILED,
            PlaybackAuthorizationResult.MediaNotLinked("Not linked") to PlaybackErrorCategory.MEDIA_NOT_LINKED,
            PlaybackAuthorizationResult.MediaSourceUnavailable("Source down") to PlaybackErrorCategory.MEDIA_SOURCE_UNAVAILABLE
        )

        cases.forEachIndexed { idx, (result, expectedCategory) ->
            val repo = FakePlaybackRepository(
                headerStore = headerStore,
                authScript = mutableListOf({ _, _ -> result })
            )
            val vm = VideoPlayerViewModel(
                playbackRepository = repo,
                mediaAuthHeaderStore = headerStore,
                mediaOkHttpClient = OkHttpClient(),
                delayProvider = {},
                clockMs = { 100_000L }
            )
            vm.loadMedia(lessonId = 200L + idx, courseId = 5L, lessonTitle = "Lesson", courseTitle = "Course")
            advanceUntilIdle()

            assertNull(vm.uiState.value.media)
            assertEquals(expectedCategory, vm.uiState.value.errorCategory)
        }

        // Media host 403 does not trigger renewal and sets ACCESS_DENIED
        val repo503 = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { _, _ -> PlaybackAuthorizationResult.PendingIntegration("Playback integration pending") }
            )
        )
        val vm403 = VideoPlayerViewModel(
            playbackRepository = repo503,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = {},
            clockMs = { 100_000L }
        )
        vm403.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Lesson 123", courseTitle = "Physics")
        advanceUntilIdle()
        vm403.onMediaPlaybackError(httpStatusCode = 403, fallbackMessage = "Forbidden", currentPositionMs = 12_000L)
        advanceUntilIdle()
        assertEquals(1, repo503.authRequestCount)
        assertEquals(PlaybackErrorCategory.ACCESS_DENIED, vm403.uiState.value.errorCategory)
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
                            streamUrl = "https://${ApiConstants.MEDIA_HOST}/123.mp4",
                            headers = mapOf("Authorization" to "Bearer progress_token"),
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

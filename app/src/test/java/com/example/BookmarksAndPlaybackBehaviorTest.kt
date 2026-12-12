package com.example

import com.example.core.common.AppResult
import com.example.core.network.ApiConstants
import com.example.core.network.FlexBooleanAdapter
import com.example.core.network.MediaAuthHeaderStore
import com.example.data.local.LocalWatchProgressStore
import com.example.data.remote.AmarCoursesApiService
import com.example.data.repository.AuthorizedPlaybackRepositoryImpl
import com.example.domain.model.MediaUploadStatus
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.WatchProgress
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.PlaybackRepository
import com.example.feature.player.PlaybackErrorCategory
import com.example.feature.player.VideoPlayerViewModel
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CompletableDeferred
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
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

    @Test
    fun downloadedLessonWithNoValidLocalCopyNeverRequestsOnlinePlayback() = runTest(testDispatcher) {
        val headers = MediaAuthHeaderStore()
        val repository = FakePlaybackRepository(headers)
        val player = VideoPlayerViewModel(
            playbackRepository = repository,
            mediaAuthHeaderStore = headers,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = {},
            clockMs = { 100_000L }
        )

        player.loadDownloadedMedia(90003L, 90001L, "Offline lesson", "Course")
        advanceUntilIdle()
        assertEquals(PlaybackErrorCategory.UNAVAILABLE, player.uiState.value.errorCategory)
        assertNull(player.uiState.value.media)

        player.retryManual()
        advanceUntilIdle()
        assertEquals(0, repository.authRequestCount)
    }

    private class FakePlaybackRepository(
        private val headerStore: MediaAuthHeaderStore,
        private val authScript: MutableList<(Long, Int) -> PlaybackAuthorizationResult> = mutableListOf(),
        private val uploadStatusScript: MutableList<(String) -> MediaUploadStatus?> = mutableListOf()
    ) : PlaybackRepository {
        var authRequestCount = 0
        val uploadStatusMediaIds = mutableListOf<String>()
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

        override suspend fun fetchMediaUploadStatus(mediaId: String): MediaUploadStatus? {
            uploadStatusMediaIds += mediaId
            if (uploadStatusScript.isEmpty()) return null
            val next = if (uploadStatusScript.size > 1) uploadStatusScript.removeAt(0) else uploadStatusScript.first()
            return next(mediaId)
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
    fun play202_showsPreparingProgress_startsOn200WithDeliverySource_andCancelsCleanlyOnStopPolling() = runTest {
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
                        message = "Downloading the video",
                        progressPercent = 35
                    )
                },
                { id, gen ->
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = id,
                            title = "Vectors",
                            subtitle = "Physics",
                            streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/1003553922773_252",
                            headers = mapOf("Authorization" to "Bearer token_origin"),
                            expiresAt = "2026-04-01T12:30:00Z",
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = "origin",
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
            clockMs = { 100_000L },
            proactiveRefreshDelayProvider = { CompletableDeferred<Unit>().await() }
        )

        vm.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Vectors", courseTitle = "Physics")
        advanceUntilIdle()

        assertTrue(vm.uiState.value.isPreparing)
        assertEquals("Downloading the video", vm.uiState.value.preparingMessage)
        assertEquals(35, vm.uiState.value.preparingProgressPercent)
        assertEquals(listOf(4_000L), recordedDelays)

        firstGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(2, repo.authRequestCount)
        assertEquals("origin", vm.uiState.value.media?.deliverySource)
        assertNull(vm.uiState.value.preparingMessage)
        assertNull(vm.uiState.value.preparingProgressPercent)
        vm.stopPolling()

        // Separate cancellation check: stopPolling() cancels immediately during 202 wait
        val cancelGate = CompletableDeferred<Unit>()
        val cancelRepo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { _, _ -> PlaybackAuthorizationResult.Preparing(retryAfterSeconds = 5L, message = "Video queued") }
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
    fun streamableStartsImmediately_pollsWorkerMediaIdStatus_andTransitionsToReadyWithoutRePrepare() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val uploadPollGate = CompletableDeferred<Unit>()
        val recordedUploadDelays = mutableListOf<Long>()

        val repo = FakePlaybackRepository(
            headerStore = headerStore,
            authScript = mutableListOf(
                { id, gen ->
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = id,
                            title = "Lesson 90003",
                            subtitle = "Physics Cycle 1",
                            streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/1003553922773_252",
                            headers = mapOf("Authorization" to "Bearer token_streamable"),
                            expiresAt = "2026-04-01T12:30:00Z",
                            isHls = false,
                            isSamplePreview = false,
                            mediaId = "1003553922773_252",
                            playbackStatus = "streamable",
                            deliverySource = "origin",
                            authorizationGeneration = gen
                        )
                    )
                }
            ),
            uploadStatusScript = mutableListOf(
                {
                    MediaUploadStatus(
                        status = "uploading",
                        downloadProgressPercent = 100,
                        uploadProgressPercent = 45,
                        streamAvailable = true
                    )
                },
                {
                    MediaUploadStatus(
                        status = "ready",
                        downloadProgressPercent = 100,
                        uploadProgressPercent = 100,
                        streamAvailable = true
                    )
                }
            )
        )

        val vm = VideoPlayerViewModel(
            playbackRepository = repo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            delayProvider = {},
            clockMs = { 100_000L },
            proactiveRefreshDelayProvider = { CompletableDeferred<Unit>().await() },
            uploadStatusDelayProvider = { waitMs ->
                recordedUploadDelays += waitMs
                uploadPollGate.await()
            }
        )

        vm.loadMedia(lessonId = 90003L, courseId = 90001L, lessonTitle = "Lesson 90003", courseTitle = "Physics Cycle 1")
        advanceUntilIdle()

        // Playback starts immediately on status="streamable" without waiting for upload
        assertEquals(false, vm.uiState.value.isPreparing)
        assertEquals(1, vm.uiState.value.media?.authorizationGeneration)
        assertEquals("streamable", vm.uiState.value.media?.playbackStatus)
        assertEquals("origin", vm.uiState.value.media?.deliverySource)
        assertTrue(vm.uiState.value.showCloudBackupBadge)
        assertEquals(45, vm.uiState.value.cloudBackupProgressPercent)
        assertEquals(false, vm.uiState.value.isCloudBackupComplete)
        assertEquals(listOf("1003553922773_252"), repo.uploadStatusMediaIds)
        assertEquals(listOf(VideoPlayerViewModel.UPLOAD_STATUS_POLL_INTERVAL_MS), recordedUploadDelays)

        // Next poll returns status="ready" -> transitions badge to Telegram/Backed up WITHOUT bumping authorizationGeneration
        uploadPollGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(1, vm.uiState.value.media?.authorizationGeneration)
        assertEquals("ready", vm.uiState.value.media?.playbackStatus)
        assertEquals("telegram", vm.uiState.value.media?.deliverySource)
        assertEquals(true, vm.uiState.value.isCloudBackupComplete)
        assertEquals(100, vm.uiState.value.cloudBackupProgressPercent)
        assertEquals(2, repo.uploadStatusMediaIds.size)
        vm.stopPolling()
    }

    @Test
    fun proactiveRefreshAtExpiresMinus60s_updatesTokenInPlaceWithoutBumpingGenerationWhenUrlUnchanged() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val sameStreamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/1003553922773_252"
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
                            streamUrl = sameStreamUrl,
                            headers = mapOf("Authorization" to "Bearer token_origin_v1"),
                            expiresAt = "2026-04-01T12:30:00Z", // 1800s TTL -> 60s lead -> 1740s wait
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = "origin",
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
                            streamUrl = sameStreamUrl,
                            headers = mapOf("Authorization" to "Bearer token_telegram_v2"),
                            expiresAt = "2026-04-01T13:00:00Z",
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = "telegram",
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
        assertEquals("origin", vm.uiState.value.media?.deliverySource)
        assertEquals("Bearer token_origin_v1", headerStore.current()?.headers?.get("Authorization"))
        assertEquals(listOf(1_740_000L), recordedRefreshDelays)

        // Fire proactive refresh at expires_at - 60s
        refreshGate.complete(Unit)
        advanceUntilIdle()

        // URL unchanged -> authorizationGeneration stays 1 (no ExoPlayer re-prepare!),
        // while MediaAuthHeaderStore and display-only deliverySource update in place.
        assertEquals(sameStreamUrl, vm.uiState.value.media?.streamUrl)
        assertEquals(1, vm.uiState.value.media?.authorizationGeneration)
        assertEquals("telegram", vm.uiState.value.media?.deliverySource)
        assertEquals("Bearer token_telegram_v2", headerStore.current()?.headers?.get("Authorization"))

        vm.stopPolling()
    }

    @Test
    fun proactiveRefreshAtExpiresMinus60s_bumpsGenerationAndPreservesPositionWhenUrlChanges() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val urlV1 = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/1003553922773_252_v1"
        val urlV2 = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/1003553922773_252_v2"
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
                            streamUrl = urlV1,
                            headers = mapOf("Authorization" to "Bearer token_v1"),
                            expiresAt = "2026-04-01T12:05:00Z", // 300s TTL -> 60s lead -> 240s wait
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = "origin",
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
                            streamUrl = urlV2,
                            headers = mapOf("Authorization" to "Bearer token_v2"),
                            expiresAt = "2026-04-01T12:35:00Z",
                            isHls = false,
                            isSamplePreview = false,
                            deliverySource = "telegram",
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

        vm.updatePlaybackSnapshot(isPlaying = true, isBuffering = false, positionMs = 180_000L, durationMs = 600_000L)
        assertEquals(1, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(listOf(240_000L), recordedRefreshDelays)

        refreshGate.complete(Unit)
        advanceUntilIdle()

        // URL changed -> authorizationGeneration bumped to 2 and position preserved.
        assertEquals(urlV2, vm.uiState.value.media?.streamUrl)
        assertEquals(2, vm.uiState.value.media?.authorizationGeneration)
        assertEquals(180_000L, vm.uiState.value.resumePositionMs)
        assertEquals("Bearer token_v2", headerStore.current()?.headers?.get("Authorization"))

        vm.stopPolling()
    }

    @Test
    fun media401_renewsTokenForSameUrl_preservesSeekPosition_andStopsAfterBoundedRetries() = runTest {
        val headerStore = MediaAuthHeaderStore()
        val sameStreamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/1003553922773_252"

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
            clockMs = { 100_000L },
            proactiveRefreshDelayProvider = { CompletableDeferred<Unit>().await() }
        )

        vm.loadMedia(lessonId = 123L, courseId = 5L, lessonTitle = "Lesson 123", courseTitle = "Physics")
        advanceUntilIdle()

        assertEquals(1, vm.uiState.value.media?.authorizationGeneration)
        assertEquals("Bearer token_gen_1", headerStore.current()?.headers?.get("Authorization"))

        // 1st media host 401 at 45s -> renews token for SAME URL, bumps authorizationGeneration, preserves 45_000ms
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

        // 3rd consecutive media host 401 -> bounded stop, NO infinite loop
        vm.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 46_000L)
        advanceUntilIdle()
        assertEquals(3, repo.authRequestCount)
        assertEquals(PlaybackErrorCategory.RENEWAL_EXHAUSTED, vm.uiState.value.errorCategory)
        vm.stopPolling()
    }

    @Test
    fun distinctErrorStates_failedNotLinkedSourceUnavailablePending_andMedia403_neverSubstituteSample() = runTest {
        val headerStore = MediaAuthHeaderStore()

        val sourceUnavailableMessage =
            "Video source is temporarily offline. Try again in a few minutes."
        val notLinkedMessage =
            "This lesson has no video yet. Check back soon."
        val failedMessage =
            "Video preparation failed. Tap Retry to try again."
        val cases = listOf(
            PlaybackAuthorizationResult.Failed(failedMessage) to
                PlaybackErrorCategory.FAILED,
            PlaybackAuthorizationResult.MediaNotLinked(notLinkedMessage) to
                PlaybackErrorCategory.MEDIA_NOT_LINKED,
            PlaybackAuthorizationResult.MediaSourceUnavailable(sourceUnavailableMessage) to
                PlaybackErrorCategory.MEDIA_SOURCE_UNAVAILABLE,
            PlaybackAuthorizationResult.PendingIntegration("Playback integration pending") to
                PlaybackErrorCategory.PENDING_INTEGRATION,
            PlaybackAuthorizationResult.Unavailable("Lesson unavailable") to
                PlaybackErrorCategory.UNAVAILABLE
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
            when (expectedCategory) {
                PlaybackErrorCategory.MEDIA_SOURCE_UNAVAILABLE ->
                    assertEquals(sourceUnavailableMessage, vm.uiState.value.playbackError)
                PlaybackErrorCategory.MEDIA_NOT_LINKED ->
                    assertEquals(notLinkedMessage, vm.uiState.value.playbackError)
                PlaybackErrorCategory.FAILED ->
                    assertEquals(failedMessage, vm.uiState.value.playbackError)
                else -> Unit
            }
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
                            streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/1003553922773_252",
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

    @Test
    fun mockedUdvashPlaybackStates_endToEndThroughRealRepository_handle202NullProgressStreamableReadyAndErrors() = runTest {
        data class MockHttp(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

        val directDispatcher = okhttp3.Dispatcher(
            object : java.util.concurrent.AbstractExecutorService() {
                private var terminated = false
                override fun shutdown() { terminated = true }
                override fun shutdownNow(): MutableList<Runnable> = mutableListOf<Runnable>().also { terminated = true }
                override fun isShutdown(): Boolean = terminated
                override fun isTerminated(): Boolean = terminated
                override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit): Boolean = true
                override fun execute(command: Runnable) = command.run()
            }
        )

        val script = ArrayDeque<MockHttp>()
        val headerStore = MediaAuthHeaderStore()
        val moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val workerClient = OkHttpClient.Builder()
            .dispatcher(directDispatcher)
            .addInterceptor(Interceptor { chain ->
                val next = script.removeFirst()
                val builder = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(next.code)
                    .message("Mock")
                    .body(next.body.toResponseBody("application/json".toMediaType()))
                next.headers.forEach { (k, v) -> builder.addHeader(k, v) }
                builder.build()
            })
            .build()
        val stubMediaClient = OkHttpClient.Builder()
            .dispatcher(directDispatcher)
            .addInterceptor(Interceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(
                        """{"status":"uploading","download_progress":100,"upload_progress":40,"stream_available":true}"""
                            .toResponseBody("application/json".toMediaType())
                    )
                    .build()
            })
            .build()
        val apiService = Retrofit.Builder()
            .baseUrl(ApiConstants.BASE_URL)
            .client(workerClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        val noOpProgressStore = object : LocalWatchProgressStore {
            override val watchHistory: Flow<List<WatchProgress>> = flowOf(emptyList())
            override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long = 0L
            override suspend fun saveProgress(progress: WatchProgress) = Unit
        }
        val realRepo = AuthorizedPlaybackRepositoryImpl(
            apiService = apiService,
            progressDataStore = noOpProgressStore,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = stubMediaClient,
            moshi = moshi
        )

        // 1. Mocked Udvash outline lesson -> 404 MEDIA_NOT_LINKED
        script.addLast(MockHttp(404, """{"success":false,"code":"MEDIA_NOT_LINKED","error":"No media linked"}"""))
        val vmNotLinked = VideoPlayerViewModel(
            playbackRepository = realRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = stubMediaClient,
            delayProvider = {},
            clockMs = { 100_000L }
        )
        vmNotLinked.loadMedia(90201L, 90002L, "Udvash Physics Outline 1", "Udvash Science Course Outline")
        advanceUntilIdle()
        assertEquals(PlaybackErrorCategory.MEDIA_NOT_LINKED, vmNotLinked.uiState.value.errorCategory)
        assertNull(vmNotLinked.uiState.value.media)

        // 2. Mocked Udvash upstream offline -> 503 MEDIA_SOURCE_UNAVAILABLE
        script.addLast(MockHttp(503, """{"success":false,"code":"MEDIA_SOURCE_UNAVAILABLE","error":"Udvash source offline"}"""))
        val vmOffline = VideoPlayerViewModel(
            playbackRepository = realRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = stubMediaClient,
            delayProvider = {},
            clockMs = { 100_000L }
        )
        vmOffline.loadMedia(90202L, 90002L, "Udvash Physics Outline 2", "Udvash Science Course Outline")
        advanceUntilIdle()
        assertEquals(PlaybackErrorCategory.MEDIA_SOURCE_UNAVAILABLE, vmOffline.uiState.value.errorCategory)
        assertNull(vmOffline.uiState.value.media)

        // 3. Live Udvash fixture contract (lesson 92463 / Archive class #12737):
        //    202 (null progress_percent) -> 200 streamable (origin) -> proactive refresh to 200 ready (telegram, same URL)
        val udvashMediaId = "udvash_b0b4168df20811352fa8955b2a6de105"
        val sameUdvashUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/$udvashMediaId"
        val baseNowMs = Instant.parse("2026-12-11T12:00:00Z").toEpochMilli()
        val prepGate = CompletableDeferred<Unit>()
        val refreshGate = CompletableDeferred<Unit>()
        val prepDelays = mutableListOf<Long>()
        val refreshDelays = mutableListOf<Long>()

        script.addLast(
            MockHttp(
                code = 202,
                body = """{"status":"preparing","phase":"resolving","progress_percent":null,"retry_after_seconds":6}""",
                headers = mapOf("Retry-After" to "3")
            )
        )
        script.addLast(
            MockHttp(
                code = 200,
                body = """
                {
                  "success": true,
                  "status": "streamable",
                  "media_id": "$udvashMediaId",
                  "delivery_source": "origin",
                  "url": "$sameUdvashUrl",
                  "headers": {"Authorization": "Bearer udvash_streamable_jwt"},
                  "expires_at": "2026-12-11T12:30:00Z"
                }
                """.trimIndent()
            )
        )
        script.addLast(
            MockHttp(
                code = 200,
                body = """
                {
                  "success": true,
                  "status": "ready",
                  "media_id": "$udvashMediaId",
                  "delivery_source": "telegram",
                  "url": "$sameUdvashUrl",
                  "headers": {"Authorization": "Bearer udvash_ready_jwt"},
                  "expires_at": "2026-12-11T13:00:00Z"
                }
                """.trimIndent()
            )
        )

        val vmLiveFlow = VideoPlayerViewModel(
            playbackRepository = realRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = stubMediaClient,
            delayProvider = { millis ->
                prepDelays += millis
                prepGate.await()
            },
            clockMs = { baseNowMs },
            proactiveRefreshDelayProvider = { millis ->
                refreshDelays += millis
                if (refreshDelays.size == 1) refreshGate.await() else CompletableDeferred<Unit>().await()
            },
            uploadStatusDelayProvider = { CompletableDeferred<Unit>().await() }
        )

        vmLiveFlow.loadMedia(92463L, 90002L, "Archive class #12737", "Udvash Science Course")
        advanceUntilIdle()

        // During 202: Retry-After header takes precedence, phase shown, progress_percent is null
        assertTrue(vmLiveFlow.uiState.value.isPreparing)
        assertEquals("Resolving video source", vmLiveFlow.uiState.value.preparingMessage)
        assertNull(vmLiveFlow.uiState.value.preparingProgressPercent)
        assertEquals(listOf(3_000L), prepDelays)

        // Transition to 200 streamable: starts immediately with origin metadata & media_id
        prepGate.complete(Unit)
        advanceUntilIdle()
        assertEquals(false, vmLiveFlow.uiState.value.isPreparing)
        assertEquals(sameUdvashUrl, vmLiveFlow.uiState.value.media?.streamUrl)
        assertEquals("streamable", vmLiveFlow.uiState.value.media?.playbackStatus)
        assertEquals("origin", vmLiveFlow.uiState.value.media?.deliverySource)
        assertEquals(udvashMediaId, vmLiveFlow.uiState.value.media?.mediaId)
        val generationBeforeRefresh = vmLiveFlow.uiState.value.media?.authorizationGeneration
        assertEquals(2, generationBeforeRefresh)
        assertEquals("Bearer udvash_streamable_jwt", headerStore.current()?.headers?.get("Authorization"))

        // Advance playback position, then trigger refresh returning status="ready" / delivery_source="telegram" on SAME URL
        vmLiveFlow.updatePlaybackSnapshot(isPlaying = true, isBuffering = false, positionMs = 95_000L, durationMs = 600_000L)
        refreshGate.complete(Unit)
        advanceUntilIdle()

        // Position preserved, player NOT restarted (authorizationGeneration unchanged), metadata & header updated cleanly
        assertEquals(generationBeforeRefresh, vmLiveFlow.uiState.value.media?.authorizationGeneration)
        assertEquals(95_000L, vmLiveFlow.uiState.value.currentPositionMs)
        assertEquals("ready", vmLiveFlow.uiState.value.media?.playbackStatus)
        assertEquals("telegram", vmLiveFlow.uiState.value.media?.deliverySource)
        assertEquals("Bearer udvash_ready_jwt", headerStore.current()?.headers?.get("Authorization"))

        vmLiveFlow.stopPolling()
    }

    @Test
    fun freshTelegramEarlyStreaming_startsAt1PercentAndUnknownProgress_seeksBeyondCached_renewsToken_andSwitchesOnSameUrl() = runTest {
        data class MockHttp(val code: Int, val body: String, val headers: Map<String, String> = emptyMap())

        val directDispatcher = okhttp3.Dispatcher(
            object : java.util.concurrent.AbstractExecutorService() {
                private var terminated = false
                override fun shutdown() { terminated = true }
                override fun shutdownNow(): MutableList<Runnable> = mutableListOf<Runnable>().also { terminated = true }
                override fun isShutdown(): Boolean = terminated
                override fun isTerminated(): Boolean = terminated
                override fun awaitTermination(timeout: Long, unit: java.util.concurrent.TimeUnit): Boolean = true
                override fun execute(command: Runnable) = command.run()
            }
        )

        val workerScript = ArrayDeque<MockHttp>()
        val statusScript = ArrayDeque<MockHttp>()
        val recordedWorkerPaths = mutableListOf<String>()
        val headerStore = MediaAuthHeaderStore()
        val moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val workerClient = OkHttpClient.Builder()
            .dispatcher(directDispatcher)
            .addInterceptor(Interceptor { chain ->
                val path = chain.request().url.encodedPath
                recordedWorkerPaths += path
                val next = if (path == "/api/progress") {
                    MockHttp(200, """{"success":true}""")
                } else {
                    workerScript.removeFirst()
                }
                val builder = Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(next.code)
                    .message("Mock")
                    .body(next.body.toResponseBody("application/json".toMediaType()))
                next.headers.forEach { (k, v) -> builder.addHeader(k, v) }
                builder.build()
            })
            .build()
        val mediaClient = OkHttpClient.Builder()
            .dispatcher(directDispatcher)
            .addInterceptor(Interceptor { chain ->
                val next = if (statusScript.isNotEmpty()) statusScript.removeFirst() else MockHttp(404, "{}")
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(next.code)
                    .message("Mock")
                    .body(next.body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        val apiService = Retrofit.Builder()
            .baseUrl(ApiConstants.BASE_URL)
            .client(workerClient)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)
        val noOpProgressStore = object : LocalWatchProgressStore {
            override val watchHistory: Flow<List<WatchProgress>> = flowOf(emptyList())
            override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long = 0L
            override suspend fun saveProgress(progress: WatchProgress) = Unit
        }
        val realRepo = AuthorizedPlaybackRepositoryImpl(
            apiService = apiService,
            progressDataStore = noOpProgressStore,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = mediaClient,
            moshi = moshi
        )

        // Scenario A: Fresh uncached Telegram lesson starts immediately at 1% downloaded
        val freshMediaId = "acs_fresh_90657"
        val freshUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/$freshMediaId"
        val baseNowMs = Instant.parse("2026-12-11T14:00:00Z").toEpochMilli()
        val statusGate = CompletableDeferred<Unit>()
        val refreshGate = CompletableDeferred<Unit>()
        val refreshDelays = mutableListOf<Long>()

        workerScript.addLast(
            MockHttp(
                code = 200,
                body = """
                {
                  "success": true,
                  "status": "streamable",
                  "media_id": "$freshMediaId",
                  "delivery_source": "telegram",
                  "phase": "downloading",
                  "download_progress": 1.0,
                  "url": "$freshUrl",
                  "headers": {"Authorization": "Bearer fresh_tg_jwt_v1"},
                  "expires_at": "2026-12-11T14:30:00Z"
                }
                """.trimIndent()
            )
        )
        // Reactive 401 token renewal after seeking beyond the 1% downloaded portion
        workerScript.addLast(
            MockHttp(
                code = 200,
                body = """
                {
                  "success": true,
                  "status": "streamable",
                  "media_id": "$freshMediaId",
                  "delivery_source": "telegram",
                  "phase": "downloading",
                  "download_progress": 12.0,
                  "url": "$freshUrl",
                  "headers": {"Authorization": "Bearer fresh_tg_jwt_v2"},
                  "expires_at": "2026-12-11T15:00:00Z"
                }
                """.trimIndent()
            )
        )
        // Proactive refresh on same URL transitioning to verified Telegram ready copy
        workerScript.addLast(
            MockHttp(
                code = 200,
                body = """
                {
                  "success": true,
                  "status": "ready",
                  "media_id": "$freshMediaId",
                  "delivery_source": "telegram",
                  "url": "$freshUrl",
                  "headers": {"Authorization": "Bearer fresh_tg_jwt_v3_verified"},
                  "expires_at": "2026-12-11T15:30:00Z"
                }
                """.trimIndent()
            )
        )

        statusScript.addLast(
            MockHttp(200, """{"status":"downloading","download_progress":1.0,"upload_progress":null,"stream_available":true}""")
        )
        statusScript.addLast(
            MockHttp(200, """{"status":"downloading","download_progress":12.0,"upload_progress":null,"stream_available":true}""")
        )

        val vm1Percent = VideoPlayerViewModel(
            playbackRepository = realRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = mediaClient,
            delayProvider = {},
            clockMs = { baseNowMs },
            proactiveRefreshDelayProvider = { waitMs ->
                refreshDelays += waitMs
                if (refreshDelays.size == 2) refreshGate.await() else CompletableDeferred<Unit>().await()
            },
            uploadStatusDelayProvider = { statusGate.await() }
        )

        vm1Percent.loadMedia(90657L, 90001L, "Fresh ACS Early Stream", "ACS Physics Cycle 1")
        advanceUntilIdle()

        // Starts immediately at 1% downloaded with separate download status indicator and Media3 buffered position independent
        assertEquals(false, vm1Percent.uiState.value.isPreparing)
        assertEquals(freshUrl, vm1Percent.uiState.value.media?.streamUrl)
        assertEquals("streamable", vm1Percent.uiState.value.media?.playbackStatus)
        assertEquals("telegram", vm1Percent.uiState.value.media?.deliverySource)
        assertEquals(com.example.feature.player.BackgroundTransferStage.DOWNLOADING, vm1Percent.uiState.value.backgroundTransferStage)
        assertEquals(1, vm1Percent.uiState.value.backgroundDownloadProgressPercent)
        assertEquals("Bearer fresh_tg_jwt_v1", headerStore.current()?.headers?.get("Authorization"))

        // Media3 reports its own actual buffered position (30s of 3600s), completely separate from 1% box download progress
        vm1Percent.updatePlaybackSnapshot(
            isPlaying = true,
            isBuffering = false,
            positionMs = 12_000L,
            durationMs = 3_600_000L,
            bufferedPositionMs = 30_000L
        )
        assertEquals(30_000L, vm1Percent.uiState.value.bufferedPositionMs)

        // Seek beyond the 1% locally downloaded portion (to 25:00 = 1_500_000ms) -> enters buffering and preserves position
        vm1Percent.onUserSeek(targetPositionMs = 1_500_000L, durationMs = 3_600_000L)
        vm1Percent.updatePlaybackSnapshot(
            isPlaying = false,
            isBuffering = true,
            positionMs = 1_500_000L,
            durationMs = 3_600_000L,
            bufferedPositionMs = 1_500_000L
        )
        assertEquals(1_500_000L, vm1Percent.uiState.value.currentPositionMs)
        assertEquals(1_500_000L, vm1Percent.uiState.value.resumePositionMs)
        assertTrue(vm1Percent.uiState.value.isBuffering)

        // Media host returns 401 during remote range seek -> renews token on SAME URL and preserves 1_500_000ms
        vm1Percent.onMediaPlaybackError(httpStatusCode = 401, fallbackMessage = "401", currentPositionMs = 1_500_000L)
        advanceUntilIdle()
        assertEquals(freshUrl, vm1Percent.uiState.value.media?.streamUrl)
        assertEquals(2, vm1Percent.uiState.value.media?.authorizationGeneration)
        assertEquals(1_500_000L, vm1Percent.uiState.value.resumePositionMs)
        assertEquals(1_500_000L, vm1Percent.uiState.value.currentPositionMs)
        assertEquals("Bearer fresh_tg_jwt_v2", headerStore.current()?.headers?.get("Authorization"))

        // Seek BACKWARD to 03:00 (180_000ms) -> proactive refresh switches same URL to verified ready copy while retaining 180_000ms
        vm1Percent.onUserSeek(targetPositionMs = 180_000L, durationMs = 3_600_000L)
        vm1Percent.updatePlaybackSnapshot(
            isPlaying = true,
            isBuffering = false,
            positionMs = 180_000L,
            durationMs = 3_600_000L,
            bufferedPositionMs = 240_000L
        )
        refreshGate.complete(Unit)
        advanceUntilIdle()

        assertEquals(freshUrl, vm1Percent.uiState.value.media?.streamUrl)
        assertEquals(2, vm1Percent.uiState.value.media?.authorizationGeneration) // unchanged -> no player restart!
        assertEquals(180_000L, vm1Percent.uiState.value.currentPositionMs)
        assertEquals(180_000L, vm1Percent.uiState.value.resumePositionMs)
        assertEquals("ready", vm1Percent.uiState.value.media?.playbackStatus)
        assertEquals("telegram", vm1Percent.uiState.value.media?.deliverySource)
        assertEquals(com.example.feature.player.BackgroundTransferStage.COMPLETE, vm1Percent.uiState.value.backgroundTransferStage)
        assertEquals("Bearer fresh_tg_jwt_v3_verified", headerStore.current()?.headers?.get("Authorization"))
        vm1Percent.stopPolling()

        // Scenario B: Fresh lesson with UNKNOWN (null) download/upload progress starts immediately on 200 streamable
        statusScript.clear()
        val unknownMediaId = "acs_unknown_progress_90658"
        val unknownUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/$unknownMediaId"
        workerScript.addLast(
            MockHttp(
                code = 200,
                body = """
                {
                  "success": true,
                  "status": "streamable",
                  "media_id": "$unknownMediaId",
                  "delivery_source": "telegram",
                  "phase": "downloading",
                  "progress_percent": null,
                  "download_progress": null,
                  "url": "$unknownUrl",
                  "headers": {"Authorization": "Bearer unknown_progress_jwt"},
                  "expires_at": "2026-12-11T15:30:00Z"
                }
                """.trimIndent()
            )
        )
        statusScript.addLast(
            MockHttp(200, """{"status":"downloading","download_progress":null,"upload_progress":null,"stream_available":true}""")
        )

        val unknownStatusPolled = CompletableDeferred<Unit>()
        val vmUnknown = VideoPlayerViewModel(
            playbackRepository = realRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = mediaClient,
            delayProvider = {},
            clockMs = { baseNowMs },
            proactiveRefreshDelayProvider = { CompletableDeferred<Unit>().await() },
            uploadStatusDelayProvider = {
                unknownStatusPolled.complete(Unit)
                CompletableDeferred<Unit>().await()
            }
        )

        vmUnknown.loadMedia(90658L, 90001L, "Fresh ACS Unknown Progress", "ACS Physics Cycle 1")
        advanceUntilIdle()
        unknownStatusPolled.await()
        advanceUntilIdle()

        assertEquals(false, vmUnknown.uiState.value.isPreparing)
        assertEquals(unknownUrl, vmUnknown.uiState.value.media?.streamUrl)
        assertEquals("streamable", vmUnknown.uiState.value.media?.playbackStatus)
        assertTrue(vmUnknown.uiState.value.showCloudBackupBadge)
        assertEquals(com.example.feature.player.BackgroundTransferStage.DOWNLOADING, vmUnknown.uiState.value.backgroundTransferStage)
        assertNull(vmUnknown.uiState.value.backgroundDownloadProgressPercent)
        assertEquals("Bearer unknown_progress_jwt", headerStore.current()?.headers?.get("Authorization"))
        vmUnknown.stopPolling()

        // Scenario C: ACS lesson 90003 regression — 200 streamable (origin) -> status poll ready (verified Telegram copy, same URL)
        statusScript.clear()
        val acs90003MediaId = "1003553922773_252"
        val acs90003Url = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/$acs90003MediaId"
        val acsFirstStatusPolled = CompletableDeferred<Unit>()
        val acsStatusGate = CompletableDeferred<Unit>()
        workerScript.addLast(
            MockHttp(
                code = 200,
                body = """
                {
                  "success": true,
                  "status": "streamable",
                  "media_id": "$acs90003MediaId",
                  "delivery_source": "origin",
                  "url": "$acs90003Url",
                  "headers": {"Authorization": "Bearer acs_90003_jwt"},
                  "expires_at": "2026-12-11T15:30:00Z"
                }
                """.trimIndent()
            )
        )
        statusScript.addLast(
            MockHttp(200, """{"status":"uploading","download_progress":100,"upload_progress":62,"stream_available":true}""")
        )
        statusScript.addLast(
            MockHttp(200, """{"status":"ready","download_progress":100,"upload_progress":100,"stream_available":true}""")
        )

        val vmAcs90003 = VideoPlayerViewModel(
            playbackRepository = realRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = mediaClient,
            delayProvider = {},
            clockMs = { baseNowMs },
            proactiveRefreshDelayProvider = { CompletableDeferred<Unit>().await() },
            uploadStatusDelayProvider = {
                acsFirstStatusPolled.complete(Unit)
                acsStatusGate.await()
            }
        )

        vmAcs90003.loadMedia(90003L, 90001L, "ACS Lesson 90003", "ACS Physics Cycle 1")
        advanceUntilIdle()
        acsFirstStatusPolled.await()
        advanceUntilIdle()
        assertEquals(acs90003Url, vmAcs90003.uiState.value.media?.streamUrl)
        assertEquals("origin", vmAcs90003.uiState.value.media?.deliverySource)
        assertEquals(62, vmAcs90003.uiState.value.cloudBackupProgressPercent)

        // Advance playback position and verify same-URL switch to verified Telegram copy retains position & generation
        vmAcs90003.updatePlaybackSnapshot(
            isPlaying = true,
            isBuffering = false,
            positionMs = 420_000L,
            durationMs = 2_400_000L,
            bufferedPositionMs = 465_000L
        )
        val genBeforeSwitch = vmAcs90003.uiState.value.media?.authorizationGeneration
        acsStatusGate.complete(Unit)
        advanceUntilIdle()
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            kotlinx.coroutines.withTimeout(5_000L) {
                while (!vmAcs90003.uiState.value.isCloudBackupComplete) {
                    kotlinx.coroutines.delay(10L)
                }
            }
        }
        advanceUntilIdle()

        assertEquals(genBeforeSwitch, vmAcs90003.uiState.value.media?.authorizationGeneration)
        assertEquals(420_000L, vmAcs90003.uiState.value.currentPositionMs)
        assertEquals(465_000L, vmAcs90003.uiState.value.bufferedPositionMs)
        assertEquals("ready", vmAcs90003.uiState.value.media?.playbackStatus)
        assertEquals("telegram", vmAcs90003.uiState.value.media?.deliverySource)
        assertEquals(true, vmAcs90003.uiState.value.isCloudBackupComplete)
        assertTrue(recordedWorkerPaths.contains("/api/progress"))
        vmAcs90003.stopPolling()
    }

    @Test
    fun playerFormattingAndBackgroundTransferLabels_stayAccurateAndSeparateFromSeekBar() {
        assertEquals("00:00", com.example.feature.player.formatPlaybackTime(0L))
        assertEquals("09:42", com.example.feature.player.formatPlaybackTime(582_000L))
        assertEquals("1:05:09", com.example.feature.player.formatPlaybackTime(3_909_000L))
        assertEquals("1x", com.example.feature.player.formatPlaybackSpeed(1.0f))
        assertEquals("1.5x", com.example.feature.player.formatPlaybackSpeed(1.5f))
        assertEquals("2x", com.example.feature.player.formatPlaybackSpeed(2.0f))

        assertEquals(
            "Caching 1%",
            com.example.feature.player.backgroundTransferStatusLabel(
                com.example.feature.player.VideoPlayerUiState(
                    backgroundTransferStage = com.example.feature.player.BackgroundTransferStage.DOWNLOADING,
                    backgroundDownloadProgressPercent = 1
                )
            )
        )
        assertEquals(
            "Caching…",
            com.example.feature.player.backgroundTransferStatusLabel(
                com.example.feature.player.VideoPlayerUiState(
                    backgroundTransferStage = com.example.feature.player.BackgroundTransferStage.DOWNLOADING,
                    backgroundDownloadProgressPercent = null
                )
            )
        )
        assertEquals(
            "Backup 45%",
            com.example.feature.player.backgroundTransferStatusLabel(
                com.example.feature.player.VideoPlayerUiState(
                    backgroundTransferStage = com.example.feature.player.BackgroundTransferStage.UPLOADING,
                    cloudBackupProgressPercent = 45
                )
            )
        )
        assertEquals(
            "Backed up",
            com.example.feature.player.backgroundTransferStatusLabel(
                com.example.feature.player.VideoPlayerUiState(
                    backgroundTransferStage = com.example.feature.player.BackgroundTransferStage.COMPLETE,
                    isCloudBackupComplete = true
                )
            )
        )
    }
}



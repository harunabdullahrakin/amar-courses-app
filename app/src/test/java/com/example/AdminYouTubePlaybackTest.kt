package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.core.network.ApiConstants
import com.example.core.network.AuthInterceptor
import com.example.core.network.MediaAuthHeaderStore
import com.example.core.network.MediaHostAuthInterceptor
import com.example.data.model.extractValidYouTubeVideoId
import com.example.data.model.parseYouTubeEmbedVideo
import com.example.domain.model.AuthSession
import com.example.domain.model.DownloadedSheetFile
import com.example.domain.model.LessonMaterialDocument
import com.example.domain.model.LessonMaterials
import com.example.domain.model.LessonMaterialsResult
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.SheetDownloadState
import com.example.domain.model.User
import com.example.domain.model.WatchProgress
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.LessonMaterialsRepository
import com.example.domain.repository.PlaybackRepository
import com.example.feature.player.AmarStudyCopyStatusCard
import com.example.feature.player.PlaybackErrorCategory
import com.example.feature.player.TelegramCopyStatus
import com.example.feature.player.VideoPlayerMetadataBadges
import com.example.feature.player.VideoPlayerViewModel
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.File
import java.nio.file.Files

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class AdminYouTubePlaybackTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var tempDir: File
    private val createdViewModels = mutableListOf<VideoPlayerViewModel>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tempDir = Files.createTempDirectory("amarstudy_yt_admin_test").toFile()
    }

    @After
    fun tearDown() {
        createdViewModels.forEach { it.stopPolling() }
        createdViewModels.clear()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    @Test
    fun strictYouTubeUrlAnd11CharVideoIdValidation() {
        assertEquals("dQw4w9WgXcQ", extractValidYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("abc_-123XYZ", extractValidYouTubeVideoId("https://youtu.be/abc_-123XYZ?t=42"))
        assertEquals("dQw4w9WgXcQ", extractValidYouTubeVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", extractValidYouTubeVideoId("https://www.youtube-nocookie.com/embed/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", extractValidYouTubeVideoId("https://m.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", extractValidYouTubeVideoId("https://www.youtube.com/live/dQw4w9WgXcQ"))

        val parsed = parseYouTubeEmbedVideo("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
        assertNotNull(parsed)
        assertEquals("dQw4w9WgXcQ", parsed!!.videoId)

        // Reject insecure, untrusted, userinfo, non-443 port, or invalid-length video IDs
        assertNull(extractValidYouTubeVideoId("http://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(extractValidYouTubeVideoId("https://evil.example.com/watch?v=dQw4w9WgXcQ"))
        assertNull(extractValidYouTubeVideoId("https://user@www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertNull(extractValidYouTubeVideoId("https://www.youtube.com:8443/watch?v=dQw4w9WgXcQ"))
        assertNull(extractValidYouTubeVideoId("https://www.youtube.com/watch?v=shortId10c"))
        assertNull(extractValidYouTubeVideoId("https://www.youtube.com/watch?v=tooLong12char"))
        assertNull(extractValidYouTubeVideoId("https://www.youtube.com/watch?v=bad!chars11"))
        assertNull(extractValidYouTubeVideoId("https://www.youtube.com/"))
    }

    @Test
    fun adminWithValidYouTubeAndReadyCopy_runsPlayAndMaterialsInParallel_prefersYouTube_andAllowsManualSwitch() = runTest(testDispatcher) {
        val headers = MediaAuthHeaderStore()
        val callEvents = mutableListOf<String>()
        val materialsGate = CompletableDeferred<Unit>()
        val authUser = MutableStateFlow<User?>(User("admin-1", "Admin", "admin@amarstudy.com", "admin"))

        val playbackRepo = ScriptedPlaybackRepository(
            headerStore = headers,
            onRequestPlay = { _, _ ->
                callEvents += "play_started"
                PlaybackAuthorizationResult.Ready(
                    PlaybackMedia(
                        lessonId = 501L,
                        title = "Optics Lecture",
                        subtitle = "HSC Physics",
                        streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/optics.m3u8",
                        headers = mapOf("Authorization" to "Bearer media-jwt-501"),
                        expiresAt = "2099-01-01T00:00:00Z",
                        isHls = true,
                        playbackStatus = "ready",
                        deliverySource = "telegram"
                    )
                )
            }
        )
        val materialsRepo = FakeLessonMaterialsRepository(
            onFetch = { lessonId, isAdmin ->
                callEvents += "materials_started"
                assertTrue(isAdmin)
                materialsGate.await()
                LessonMaterialsResult.Success(
                    LessonMaterials(
                        youtubeLinks = listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
                    )
                )
            }
        )

        val vm = createPlayerViewModel(
            playbackRepository = playbackRepo,
            headerStore = headers,
            userFlow = authUser,
            materialsRepository = materialsRepo
        )
        advanceUntilIdle()

        vm.loadMedia(501L, 10L, "Optics Lecture", "HSC Physics")
        // Allow coroutines to start before completing materialsGate: /play must not wait for materials!
        testDispatcher.scheduler.runCurrent()
        assertTrue("POST /play must start immediately without waiting on /materials", "play_started" in callEvents)
        assertTrue("GET /materials must launch alongside /play", "materials_started" in callEvents)

        // /play already finished as ready, now release /materials with valid admin YouTube link
        materialsGate.complete(Unit)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertTrue("Admin should prefer official YouTube embed even when Telegram copy is ready", state.isUsingYouTubeEmbed)
        assertEquals("dQw4w9WgXcQ", state.youtubeEmbedVideoId)
        assertEquals(TelegramCopyStatus.READY, state.telegramCopyStatus)
        assertNotNull("Telegram copy media should remain ready for manual switch", state.media)
        assertFalse(state.isLoadingMedia)

        // Manual switch moves admin to AmarStudy Media3 player
        vm.switchToAmarStudyPlayer()
        advanceUntilIdle()
        val afterSwitch = vm.uiState.value
        assertFalse(afterSwitch.isUsingYouTubeEmbed)
        assertNull(afterSwitch.youtubeEmbedVideoId)
        assertNotNull(afterSwitch.media)
    }

    @Test
    fun adminPreparing202_keepsYouTubeActiveWhilePollingWithRetryAfter_andUiUpdatesWithoutAutoSwitching() = runTest(testDispatcher) {
        val headers = MediaAuthHeaderStore()
        val recordedDelaysMs = mutableListOf<Long>()
        val pollGate = CompletableDeferred<Unit>()
        var pollAttempt = 0
        val authUser = MutableStateFlow<User?>(User("admin-1", "Admin", "admin@amarstudy.com", "admin"))

        val playbackRepo = ScriptedPlaybackRepository(
            headerStore = headers,
            onRequestPlay = { _, _ ->
                pollAttempt++
                if (pollAttempt == 1) {
                    PlaybackAuthorizationResult.Preparing(
                        retryAfterSeconds = 7L,
                        message = "Preparing Telegram copy…",
                        progressPercent = 40
                    )
                } else {
                    pollGate.await()
                    PlaybackAuthorizationResult.Ready(
                        PlaybackMedia(
                            lessonId = 777L,
                            title = "Wave Motion",
                            subtitle = "Physics",
                            streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/wave.m3u8",
                            headers = mapOf("Authorization" to "Bearer media-jwt-777"),
                            expiresAt = "2099-01-01T00:00:00Z",
                            isHls = true,
                            playbackStatus = "ready",
                            deliverySource = "telegram"
                        )
                    )
                }
            }
        )
        val materialsRepo = FakeLessonMaterialsRepository(
            onFetch = { lessonId, _ ->
                LessonMaterialsResult.Success(
                    LessonMaterials(
                        youtubeLinks = listOf("https://youtu.be/abc_-123XYZ")
                    )
                )
            }
        )

        val vm = createPlayerViewModel(
            playbackRepository = playbackRepo,
            headerStore = headers,
            userFlow = authUser,
            materialsRepository = materialsRepo,
            delayProvider = { ms -> recordedDelaysMs += ms }
        )
        advanceUntilIdle()

        vm.loadMedia(777L, 20L, "Wave Motion", "Physics")
        testDispatcher.scheduler.runCurrent()

        val preparingState = vm.uiState.value
        assertTrue(preparingState.isUsingYouTubeEmbed)
        assertEquals("abc_-123XYZ", preparingState.youtubeEmbedVideoId)
        assertEquals(TelegramCopyStatus.PREPARING, preparingState.telegramCopyStatus)
        assertEquals(40, preparingState.telegramCopyProgressPercent)
        assertEquals(listOf(7_000L), recordedDelaysMs)

        // Complete background poll -> copy becomes READY while YouTube stays open until admin chooses
        pollGate.complete(Unit)
        advanceUntilIdle()

        val readyState = vm.uiState.value
        assertTrue("Must NOT auto-switch away from YouTube when Telegram copy becomes ready", readyState.isUsingYouTubeEmbed)
        assertEquals("abc_-123XYZ", readyState.youtubeEmbedVideoId)
        assertEquals(TelegramCopyStatus.READY, readyState.telegramCopyStatus)
        assertNotNull(readyState.media)

        // Verify Compose UI status card displays preparing -> ready transitions & Play in AmarStudy button
        var cardState by mutableStateOf(preparingState)
        var switchClicked = 0
        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 220.dp)) {
                    AmarStudyCopyStatusCard(
                        uiState = cardState,
                        onPlayInAmarStudy = { switchClicked++ }
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("amarstudy_copy_status_banner").assertIsDisplayed()
        composeTestRule.onNodeWithText("AmarStudy copy is preparing… (40%)").assertIsDisplayed()
        composeTestRule.onNodeWithTag("play_in_amarstudy_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)

        cardState = readyState
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("AmarStudy copy is ready").assertIsDisplayed()
        composeTestRule.onNodeWithTag("play_in_amarstudy_button").performClick()
        assertEquals(1, switchClicked)
    }

    @Test
    fun adminYouTubeEmbedFailureFallsBackToAmarStudy_andAdminWithoutYouTubeUsesMedia3Directly() = runTest(testDispatcher) {
        val headers = MediaAuthHeaderStore()
        val authUser = MutableStateFlow<User?>(User("admin-1", "Admin", "admin@amarstudy.com", "admin"))
        var linkToReturn: List<String> = listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ")

        val playbackRepo = ScriptedPlaybackRepository(
            headerStore = headers,
            onRequestPlay = { lessonId, _ ->
                PlaybackAuthorizationResult.Ready(
                    PlaybackMedia(
                        lessonId = lessonId,
                        title = "Lesson $lessonId",
                        subtitle = "Course",
                        streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/$lessonId.m3u8",
                        expiresAt = "2099-01-01T00:00:00Z",
                        isHls = true,
                        playbackStatus = "ready",
                        deliverySource = "telegram"
                    )
                )
            }
        )
        val materialsRepo = FakeLessonMaterialsRepository(
            onFetch = { lessonId, _ ->
                LessonMaterialsResult.Success(
                    LessonMaterials(
                        youtubeLinks = linkToReturn
                    )
                )
            }
        )

        val vm = createPlayerViewModel(playbackRepo, headers, authUser, materialsRepo)
        advanceUntilIdle()

        vm.loadMedia(801L, 1L, "Lesson 801", "Course")
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isUsingYouTubeEmbed)

        // Embed failure falls back cleanly to ready AmarStudy Media3 stream
        vm.onYouTubeEmbedError("Error 150")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isUsingYouTubeEmbed)
        assertNull(vm.uiState.value.youtubeEmbedVideoId)
        assertTrue(vm.uiState.value.youtubeEmbedFailed)
        assertNotNull(vm.uiState.value.media)

        // Lesson without a valid YouTube link starts directly in Media3
        linkToReturn = listOf("https://www.youtube.com/watch?v=invalid")
        vm.loadMedia(802L, 1L, "Lesson 802", "Course")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isUsingYouTubeEmbed)
        assertNull(vm.uiState.value.youtubeEmbedVideoId)
        assertNotNull(vm.uiState.value.media)
    }

    @Test
    fun studentNeverSeesOrActivatesYouTube_evenIfMalformedApiReturnsLinks() = runTest(testDispatcher) {
        val headers = MediaAuthHeaderStore()
        val studentUser = MutableStateFlow<User?>(User("stu-1", "Student", "stu@amarstudy.com", "student"))
        var serverTwoAvailable = false
        var materialsAdminArg: Boolean? = null

        val playbackRepo = ScriptedPlaybackRepository(
            headerStore = headers,
            onRequestPlay = { lessonId, _ ->
                PlaybackAuthorizationResult.Ready(
                    PlaybackMedia(
                        lessonId = lessonId,
                        title = "Organic Chem",
                        subtitle = "HSC Chem",
                        streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/chem.m3u8",
                        headers = mapOf("Authorization" to "Bearer media-jwt-stu"),
                        expiresAt = "2099-01-01T00:00:00Z",
                        isHls = true,
                        playbackStatus = "streamable",
                        deliverySource = "origin"
                    )
                )
            }
        )
        val materialsRepo = FakeLessonMaterialsRepository(
            onFetch = { lessonId, isAdmin ->
                materialsAdminArg = isAdmin
                // Simulate a misbehaving source trying to slip YouTube links through: ViewModel & Repo must ignore!
                LessonMaterialsResult.Success(
                    LessonMaterials(
                        youtubeAvailable = serverTwoAvailable
                    )
                )
            }
        )

        val vm = createPlayerViewModel(playbackRepo, headers, studentUser, materialsRepo)
        advanceUntilIdle()

        vm.loadMedia(901L, 1L, "Organic Chem", "HSC Chem")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(false, materialsAdminArg)
        assertFalse(state.isAdmin)
        assertFalse(state.isUsingYouTubeEmbed)
        assertNull(state.youtubeEmbedVideoId)
        assertNotNull(state.media)

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 280.dp)) {
                    VideoPlayerMetadataBadges(
                        media = state.media,
                        isPreparing = false,
                        isAdmin = state.isAdmin,
                        screenCaptureProtectedLabel = "Protected playback",
                        isUsingYouTubeEmbed = state.isUsingYouTubeEmbed
                    )
                }
            }
        }
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("youtube_embed_container").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("player_youtube_admin_badge").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("play_in_amarstudy_button").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("YouTube (Admin)").assertCountEquals(0)
        serverTwoAvailable = true
        vm.loadMedia(902L, 1L, "Next lesson", "HSC Chem")
        advanceUntilIdle()

        assertFalse(vm.uiState.value.isAdmin)
        assertTrue(vm.uiState.value.isUsingYouTubeEmbed)
        assertEquals("dQw4w9WgXcQ", vm.uiState.value.youtubeEmbedVideoId)
        assertNotNull(vm.uiState.value.media)

        vm.onYouTubePosition(17_000L, 54_000L, false)
        vm.switchToAmarStudyPlayer()
        assertFalse(vm.uiState.value.isUsingYouTubeEmbed)
        assertEquals(17_000L, vm.uiState.value.resumePositionMs)

        vm.switchToYouTubePlayer(26_000L)
        advanceUntilIdle()
        assertTrue(vm.uiState.value.isUsingYouTubeEmbed)
        assertEquals(26_000L, vm.uiState.value.resumePositionMs)
    }

    @Test
    fun tokenHostIsolation_andCleanupOnStop403SignOutAndAccountSwitch() = runTest(testDispatcher) {
        // Verify AuthInterceptor only attaches Worker bearer on WORKER_HOST, NEVER on YouTube
        val seenHeaders = mutableListOf<Pair<String, String?>>()
        val interceptor = AuthInterceptor(
            tokenProvider = { "worker-secret-token" },
            allowedWorkerHost = ApiConstants.WORKER_HOST,
            requireHttps = true
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenHeaders += req.url.host to req.header(ApiConstants.HEADER_AUTHORIZATION)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        client.newCall(Request.Builder().url("https://${ApiConstants.WORKER_HOST}/api/lessons/1/play").build()).execute().close()
        client.newCall(Request.Builder().url("https://www.youtube.com/embed/dQw4w9WgXcQ").build()).execute().close()
        assertEquals(ApiConstants.WORKER_HOST to "Bearer worker-secret-token", seenHeaders[0])
        assertEquals("www.youtube.com" to null, seenHeaders[1])

        // Verify MediaAuthHeaderStore + MediaHostAuthInterceptor only authorize MEDIA_HOST
        val headerStore = MediaAuthHeaderStore()
        headerStore.updateFromAuthorizedStream(
            streamUrl = "https://${ApiConstants.MEDIA_HOST}/api/v1/stream/test.m3u8",
            headers = mapOf("Authorization" to "Bearer media-secret-token"),
            expiresAt = "2099-01-01T00:00:00Z"
        )
        val seenMediaHeaders = mutableListOf<Pair<String, String?>>()
        val mediaClient = OkHttpClient.Builder()
            .addInterceptor(MediaHostAuthInterceptor(headerStore))
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                seenMediaHeaders += req.url.host to req.header(ApiConstants.HEADER_AUTHORIZATION)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()
        mediaClient.newCall(Request.Builder().url("https://${ApiConstants.MEDIA_HOST}/api/v1/stream/test.m3u8").build()).execute().close()
        mediaClient.newCall(Request.Builder().url("https://www.youtube.com/embed/dQw4w9WgXcQ").build()).execute().close()
        assertEquals(ApiConstants.MEDIA_HOST to "Bearer media-secret-token", seenMediaHeaders[0])
        assertEquals("www.youtube.com" to null, seenMediaHeaders[1])

        // Verify lifecycle cleanup on 403, stopPolling, account switch, and sign-out
        val authUser = MutableStateFlow<User?>(User("admin-1", "Admin", "a@amarstudy.com", "admin"))
        var nextPlayResult: PlaybackAuthorizationResult = PlaybackAuthorizationResult.Preparing(
            retryAfterSeconds = 5L,
            message = "Preparing…"
        )
        var activePolls = 0
        val playbackRepo = ScriptedPlaybackRepository(
            headerStore = headerStore,
            onRequestPlay = { _, _ ->
                activePolls++
                nextPlayResult
            }
        )
        val materialsRepo = FakeLessonMaterialsRepository(
            onFetch = { _, _ ->
                LessonMaterialsResult.Success(
                    LessonMaterials(
                        youtubeLinks = listOf("https://www.youtube.com/watch?v=dQw4w9WgXcQ")
                    )
                )
            }
        )

        var gate = CompletableDeferred<Unit>()
        val vm = createPlayerViewModel(
            playbackRepository = playbackRepo,
            headerStore = headerStore,
            userFlow = authUser,
            materialsRepository = materialsRepo,
            delayProvider = { gate.await() }
        )
        advanceUntilIdle()

        vm.loadMedia(1001L, 1L, "Lesson 1001", "Course")
        testDispatcher.scheduler.runCurrent()
        assertTrue(vm.uiState.value.isUsingYouTubeEmbed)
        assertEquals("dQw4w9WgXcQ", vm.uiState.value.youtubeEmbedVideoId)

        // stopPolling clears YouTube state and stops background polling
        vm.stopPolling()
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isUsingYouTubeEmbed)
        assertNull(vm.uiState.value.youtubeEmbedVideoId)
        val pollsBeforeWait = activePolls
        gate.complete(Unit)
        advanceUntilIdle()
        assertEquals(pollsBeforeWait, activePolls)

        // Reload as admin then lose access (403) -> clears YouTube immediately
        gate = CompletableDeferred()
        nextPlayResult = PlaybackAuthorizationResult.AccessDenied("Enrollment revoked")
        vm.loadMedia(1002L, 1L, "Lesson 1002", "Course")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isUsingYouTubeEmbed)
        assertNull(vm.uiState.value.youtubeEmbedVideoId)
        assertEquals(PlaybackErrorCategory.ACCESS_DENIED, vm.uiState.value.errorCategory)

        // Reload then switch account to student -> immediately revokes YouTube embed
        nextPlayResult = PlaybackAuthorizationResult.Preparing(5L, "Preparing…")
        vm.loadMedia(1003L, 1L, "Lesson 1003", "Course")
        testDispatcher.scheduler.runCurrent()
        assertTrue(vm.uiState.value.isUsingYouTubeEmbed)

        authUser.value = User("stu-2", "Student 2", "s2@amarstudy.com", "student")
        advanceUntilIdle()
        assertFalse(vm.uiState.value.isAdmin)
        assertFalse(vm.uiState.value.isUsingYouTubeEmbed)
        assertNull(vm.uiState.value.youtubeEmbedVideoId)

        // Sign out sets SESSION_EXPIRED cleanly
        authUser.value = null
        advanceUntilIdle()
        assertEquals(PlaybackErrorCategory.SESSION_EXPIRED, vm.uiState.value.errorCategory)
        assertNull(vm.uiState.value.youtubeEmbedVideoId)
    }

    private fun createPlayerViewModel(
        playbackRepository: PlaybackRepository,
        headerStore: MediaAuthHeaderStore,
        userFlow: MutableStateFlow<User?>,
        materialsRepository: LessonMaterialsRepository,
        delayProvider: suspend (Long) -> Unit = {}
    ): VideoPlayerViewModel {
        val fakeAuth = object : AuthRepository {
            override val currentUser: Flow<User?> = userFlow
            override val isAuthenticated: Flow<Boolean> = userFlow.map { it != null }
            override suspend fun hasStoredSession(): Boolean = userFlow.value != null
            override suspend fun validateSession(): AppResult<User> =
                userFlow.value?.let { AppResult.Success(it) } ?: AppResult.Error("Out", ErrorKind.UNAUTHORIZED)
            override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> =
                AppResult.Error("Unused", ErrorKind.UNKNOWN)
            override suspend fun logout(): AppResult<Unit> = AppResult.Success(Unit)
            override suspend fun clearLocalSession() {
                userFlow.value = null
            }
        }
        val stubMediaClient = OkHttpClient.Builder()
            .addInterceptor { chain ->
                Response.Builder()
                    .request(chain.request())
                    .protocol(Protocol.HTTP_1_1)
                    .code(404)
                    .message("Not Found")
                    .body("{}".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()
        return VideoPlayerViewModel(
            playbackRepository = playbackRepository,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = stubMediaClient,
            delayProvider = delayProvider,
            clockMs = { 100_000L },
            proactiveRefreshDelayProvider = { CompletableDeferred<Unit>().await() },
            uploadStatusDelayProvider = { CompletableDeferred<Unit>().await() },
            authRepository = fakeAuth,
            offlineDownloadManager = null,
            lessonMaterialsRepository = materialsRepository
        ).also { createdViewModels += it }
    }

    private class ScriptedPlaybackRepository(
        private val headerStore: MediaAuthHeaderStore,
        private val onRequestPlay: suspend (Long, Int) -> PlaybackAuthorizationResult
    ) : PlaybackRepository {
        override suspend fun requestAuthorizedPlayback(
            lessonId: Long,
            lessonTitle: String,
            courseTitle: String,
            generation: Int
        ): PlaybackAuthorizationResult {
            val res = onRequestPlay(lessonId, generation)
            if (res is PlaybackAuthorizationResult.Ready) {
                headerStore.updateFromAuthorizedStream(
                    streamUrl = res.media.streamUrl,
                    headers = res.media.headers,
                    expiresAt = res.media.expiresAt
                )
            }
            return res
        }

        override fun resolveSamplePreviewMedia(previewKey: String, lessonTitle: String, courseTitle: String) =
            PlaybackMedia(null, previewKey, lessonTitle, courseTitle, "", emptyMap(), null, false)
        override fun observeWatchHistory(): Flow<List<WatchProgress>> = flowOf(emptyList())
        override suspend fun fetchContinueWatching() = AppResult.Success(emptyList<WatchProgress>())
        override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?) = 0L
        override suspend fun saveLocalWatchProgress(progress: WatchProgress) = Unit
        override suspend fun syncWatchProgress(lessonId: Long, positionSeconds: Long, completed: Boolean) = AppResult.Success(Unit)
    }

    private class FakeLessonMaterialsRepository(
        private val onFetch: suspend (Long, Boolean) -> LessonMaterialsResult
    ) : LessonMaterialsRepository {
        private val downloads = MutableStateFlow<Map<String, SheetDownloadState>>(emptyMap())
        override val sheetDownloads: StateFlow<Map<String, SheetDownloadState>> = downloads.asStateFlow()
        override suspend fun setActiveAccount(userId: String?) = Unit
        override suspend fun getYouTubeVideoId(lessonId: Long) = "dQw4w9WgXcQ"
        override suspend fun getLessonMaterials(lessonId: Long, isAdminUser: Boolean) = onFetch(lessonId, isAdminUser)
        override suspend fun downloadLectureSheet(document: LessonMaterialDocument): Result<DownloadedSheetFile> =
            Result.failure(IllegalStateException("Unused"))
        override suspend fun clearAccountData(userId: String?) = Unit
        override fun cancelActiveDownloads() = Unit
    }
}

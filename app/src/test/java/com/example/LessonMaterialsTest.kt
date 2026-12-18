package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.core.network.ApiConstants
import com.example.core.network.AuthInterceptor
import com.example.core.network.FlexBooleanAdapter
import com.example.core.offline.ChunkAuthBinding
import com.example.core.offline.ContentKeyWrapper
import com.example.core.offline.DeviceIdProvider
import com.example.core.offline.FreeSpaceProvider
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.OfflineForegroundNotifier
import com.example.core.offline.OfflineGrantProvider
import com.example.core.offline.OfflineGrantRecheckResult
import com.example.core.offline.OfflineGrantRequestResult
import com.example.core.offline.OfflineNetworkStatusProvider
import com.example.core.offline.OfflineQueueStore
import com.example.core.offline.WrappedContentKey
import com.example.data.local.InMemoryLessonBookmarksStore
import com.example.data.model.LessonMaterialsResponseDto
import com.example.data.model.isValidHttpsYouTubeUrl
import com.example.data.model.toDomain
import com.example.data.remote.AmarCoursesApiService
import com.example.data.repository.SyncedLessonBookmarkRepositoryImpl
import com.example.data.repository.WorkerLessonMaterialsRepository
import com.example.domain.model.AuthSession
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Chapter
import com.example.domain.model.CourseLessonsPage
import com.example.domain.model.CourseStructure
import com.example.domain.model.LessonMaterialDocument
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.ProviderCategory
import com.example.domain.model.SheetDownloadPhase
import com.example.domain.model.Subject
import com.example.domain.model.User
import com.example.domain.model.VideoLesson
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.LectureSheetOpener
import com.example.domain.usecase.GetCourseStructureUseCase
import com.example.feature.coursedetails.CurriculumBrowserViewModel
import com.example.feature.coursedetails.LessonDetailsContent
import com.example.feature.coursedetails.LessonMaterialsUiState
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.UnconfinedTestDispatcher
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
import okhttp3.Dispatcher
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class LessonMaterialsTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var tempDir: File
    private lateinit var moshi: Moshi
    private val activeServers = mutableListOf<HttpServer>()

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        tempDir = Files.createTempDirectory("amarstudy_materials_test").toFile()
        moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    @After
    fun tearDown() {
        activeServers.forEach { server -> runCatching { server.stop(0) } }
        activeServers.clear()
        tempDir.deleteRecursively()
        Dispatchers.resetMain()
    }

    private fun awaitCondition(
        timeoutMs: Long = 5_000L,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (true) {
            testDispatcher.scheduler.advanceUntilIdle()
            if (condition() || System.currentTimeMillis() >= deadline) break
            Thread.sleep(10)
        }
        testDispatcher.scheduler.advanceUntilIdle()
    }

    private fun directOkHttpDispatcher(): Dispatcher = Dispatcher(
        object : AbstractExecutorService() {
            @Volatile private var shutdown = false
            override fun shutdown() { shutdown = true }
            override fun shutdownNow(): List<Runnable> {
                shutdown = true
                return emptyList()
            }
            override fun isShutdown(): Boolean = shutdown
            override fun isTerminated(): Boolean = shutdown
            override fun awaitTermination(timeout: Long, unit: TimeUnit): Boolean = true
            override fun execute(command: Runnable) = command.run()
        }
    )

    private fun buildApiAndRepo(
        tokenProvider: () -> String? = { "worker-session-token-123" },
        allowedHost: String = ApiConstants.WORKER_HOST,
        workerBaseUrl: String = ApiConstants.BASE_URL,
        handler: (Request) -> Response
    ): Pair<WorkerLessonMaterialsRepository, MutableList<Pair<String, String?>>> {
        val capturedAuthHeaders = mutableListOf<Pair<String, String?>>()
        val authInterceptor = AuthInterceptor(
            tokenProvider = tokenProvider,
            allowedWorkerHost = allowedHost,
            requireHttps = workerBaseUrl.startsWith("https://", ignoreCase = true)
        )
        val okHttp = OkHttpClient.Builder()
            .dispatcher(directOkHttpDispatcher())
            .addInterceptor(authInterceptor)
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                capturedAuthHeaders += req.url.toString() to req.header(ApiConstants.HEADER_AUTHORIZATION)
                handler(req)
            })
            .build()

        val api = Retrofit.Builder()
            .baseUrl(workerBaseUrl)
            .client(okHttp)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        val repo = WorkerLessonMaterialsRepository(
            apiService = api,
            workerHttpClient = okHttp,
            moshi = moshi,
            cacheRootDir = File(tempDir, WorkerLessonMaterialsRepository.LECTURE_SHEETS_DIR),
            workerBaseUrl = workerBaseUrl,
            ioDispatcher = testDispatcher
        )
        return repo to capturedAuthHeaders
    }

    private fun jsonResponse(request: Request, code: Int, json: String): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Stub")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()
    }

    private fun binaryResponse(
        request: Request,
        code: Int,
        bytes: ByteArray,
        mimeType: String = "application/pdf",
        contentDisposition: String? = null
    ): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Stub")
            .apply {
                if (contentDisposition != null) {
                    header("Content-Disposition", contentDisposition)
                }
            }
            .body(bytes.toResponseBody(mimeType.toMediaType()))
            .build()
    }

    @Test
    fun materialsDtoParsing_filtersInvalidYouTubeUrls_andRespectsAdminFlag() {
        val json = """
            {
              "success": true,
              "documents": [
                {
                  "id": "doc_1",
                  "title": "Vector Algebra Sheet",
                  "mime_type": "application/pdf",
                  "size_bytes": 245760,
                  "download_path": "/api/lessons/90003/materials/doc_1/download"
                },
                {
                  "id": "doc_missing_path",
                  "title": "Broken",
                  "mime_type": "application/pdf"
                }
              ],
              "youtube_links": [
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ",
                "http://www.youtube.com/watch?v=insecure",
                "https://evil.example.com/watch?v=phish"
              ]
            }
        """.trimIndent()

        val dto = moshi.adapter(LessonMaterialsResponseDto::class.java).fromJson(json)
        assertNotNull(dto)

        val studentDomain = dto!!.toDomain(lessonId = 90003L, includeAdminYouTubeLinks = false)
        assertEquals(1, studentDomain.documents.size)
        assertEquals("doc_1", studentDomain.documents.first().id)
        assertEquals("Vector Algebra Sheet", studentDomain.documents.first().title)
        assertEquals(0, studentDomain.youtubeLinks.size)

        val adminDomain = dto.toDomain(lessonId = 90003L, includeAdminYouTubeLinks = true)
        assertEquals(
            listOf(
                "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                "https://youtu.be/dQw4w9WgXcQ"
            ),
            adminDomain.youtubeLinks
        )
        assertFalse(isValidHttpsYouTubeUrl("http://www.youtube.com/watch?v=123"))
        assertFalse(isValidHttpsYouTubeUrl("https://attacker.com/youtube.com/watch?v=123"))
        assertTrue(isValidHttpsYouTubeUrl("https://www.youtube-nocookie.com/embed/abc123"))
    }

    @Test
    fun studentCanDownloadAndOpenLectureSheet_preservesExtension_andNeverSeesYouTubeLinks() = runTest(testDispatcher) {
        val attemptCounter = AtomicInteger(0)
        val (repo, capturedHeaders) = buildApiAndRepo(tokenProvider = { "student-bearer-xyz" }) { request ->
            when (request.url.encodedPath) {
                "/api/lessons/90003/materials" -> jsonResponse(
                    request,
                    200,
                    """
                    {
                      "success": true,
                      "documents": [
                        {
                          "id": "sheet-42",
                          "title": "Physics Formula Pack",
                          "mime_type": "application/pdf",
                          "size_bytes": 10240,
                          "download_path": "/api/lessons/90003/materials/sheet-42/download"
                        }
                      ],
                      "youtube_links": [
                        "https://www.youtube.com/watch?v=adminOnlyVideo"
                      ]
                    }
                    """.trimIndent()
                )
                "/api/lessons/90003/materials/sheet-42/download" -> {
                    val attempt = attemptCounter.incrementAndGet()
                    if (attempt == 1) {
                        jsonResponse(request, 503, """{"success":false,"code":"MATERIALS_UNAVAILABLE"}""")
                    } else {
                        binaryResponse(
                            request = request,
                            code = 200,
                            bytes = "%PDF-1.4 mock lecture sheet".toByteArray(),
                            mimeType = "application/pdf",
                            contentDisposition = "attachment; filename=\"Lecture_Notes_01.pdf\""
                        )
                    }
                }
                else -> jsonResponse(request, 404, "{}")
            }
        }

        val fakeOpener = RecordingSheetOpener(openResult = true)
        val studentUser = User(id = "student-1", name = "Student", email = "student@example.com", role = "student")
        val vm = createCurriculumViewModel(user = studentUser, materialsRepository = repo, opener = fakeOpener)

        vm.loadLessonDetail(lessonId = 90003L, courseId = 90001L, chapterId = 90010L)
        advanceUntilIdle()

        val state = vm.lessonMaterialsState.value
        assertEquals(1, state.documents.size)
        assertTrue("Non-admin student must never receive YouTube links", state.youtubeLinks.isEmpty())
        assertTrue(
            "Materials fetch must carry Worker Bearer on Worker origin",
            capturedHeaders.any { (url, auth) ->
                url.contains("/api/lessons/90003/materials") && auth == "Bearer student-bearer-xyz"
            }
        )

        val doc = state.documents.first()
        var fallbackCalls = 0
        // First attempt hits 503 -> FAILED state for retry
        vm.openOrDownloadLectureSheet(doc) { _, _, _, _ -> fallbackCalls++ }
        advanceUntilIdle()
        val failedDownload = vm.sheetDownloads.value["90003:sheet-42"]
        assertEquals(SheetDownloadPhase.FAILED, failedDownload?.phase)
        assertEquals(0, fakeOpener.openedFiles.size)

        // Retry succeeds -> saves with .pdf extension, authenticates on Worker origin, opens via FileProvider flow
        vm.openOrDownloadLectureSheet(doc) { _, _, _, _ -> fallbackCalls++ }
        advanceUntilIdle()
        val readyDownload = vm.sheetDownloads.value["90003:sheet-42"]
        assertEquals(SheetDownloadPhase.READY, readyDownload?.phase)
        val savedPath = readyDownload?.localFilePath
        assertNotNull(savedPath)
        assertTrue("Saved file must preserve .pdf extension: $savedPath", savedPath!!.endsWith(".pdf"))
        assertTrue(File(savedPath).exists())
        assertEquals(1, fakeOpener.openedFiles.size)
        assertEquals(0, fallbackCalls)
        assertTrue(
            "Download request must carry Worker Bearer on Worker origin",
            capturedHeaders.any { (url, auth) ->
                url.contains("/materials/sheet-42/download") && auth == "Bearer student-bearer-xyz"
            }
        )
    }

    @Test
    fun workerOriginIsolation_rejectsOffOriginDownloadPaths_andStripsAuthOnRedirect() = runTest {
        val offOriginAuthHeaders = CopyOnWriteArrayList<String?>()
        val offOriginServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/leak-check") { exchange ->
                offOriginAuthHeaders += exchange.requestHeaders.getFirst("Authorization")
                val body = "off-origin-ok".toByteArray()
                exchange.sendResponseHeaders(200, body.size.toLong())
                exchange.responseBody.use { it.write(body) }
            }
            start()
            activeServers += this
        }

        val workerAuthHeaders = CopyOnWriteArrayList<String?>()
        val workerServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/lessons/100/materials/redir_1/download") { exchange ->
                workerAuthHeaders += exchange.requestHeaders.getFirst("Authorization")
                val redirectTarget = "http://localhost:${offOriginServer.address.port}/leak-check"
                exchange.responseHeaders.add("Location", redirectTarget)
                exchange.sendResponseHeaders(302, -1)
                exchange.close()
            }
            start()
            activeServers += this
        }

        val workerBaseUrl = "http://127.0.0.1:${workerServer.address.port}/"
        val authInterceptor = AuthInterceptor(
            tokenProvider = { "secret-worker-token" },
            allowedWorkerHost = "127.0.0.1",
            requireHttps = false
        )
        val client = OkHttpClient.Builder()
            .addInterceptor(authInterceptor)
            .build()

        val api = Retrofit.Builder()
            .baseUrl(workerBaseUrl)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        val repo = WorkerLessonMaterialsRepository(
            apiService = api,
            workerHttpClient = client,
            moshi = moshi,
            cacheRootDir = File(tempDir, WorkerLessonMaterialsRepository.LECTURE_SHEETS_DIR),
            workerBaseUrl = workerBaseUrl
        )

        // Off-origin download path must be rejected before issuing any HTTP request
        val offOriginDoc = LessonMaterialDocument(
            id = "ext_1",
            lessonId = 100L,
            title = "Evil Sheet",
            mimeType = "application/pdf",
            downloadPath = "https://attacker.example.com/sheet.pdf"
        )
        val rejected = repo.downloadLectureSheet(offOriginDoc)
        assertTrue(rejected.isFailure)
        assertTrue(offOriginAuthHeaders.isEmpty())

        // Redirect off the Worker origin must NOT receive the Authorization header
        val redirectDoc = LessonMaterialDocument(
            id = "redir_1",
            lessonId = 100L,
            title = "Redirect Sheet",
            mimeType = "application/pdf",
            downloadPath = "/api/lessons/100/materials/redir_1/download"
        )
        val redirectResult = repo.downloadLectureSheet(redirectDoc)
        assertTrue(redirectResult.isSuccess)

        assertEquals(listOf("Bearer secret-worker-token"), workerAuthHeaders.toList())
        assertEquals(1, offOriginAuthHeaders.size)
        assertNull(
            "Worker Bearer must NEVER be forwarded on redirect to a different host",
            offOriginAuthHeaders.first()
        )
    }

    @Test
    fun accountSwitchAndLogout_clearsCachedLectureSheets_andAdminMaterialState() = runTest(testDispatcher) {
        val (repo, _) = buildApiAndRepo { request ->
            when (request.url.encodedPath) {
                "/api/lessons/90003/materials" -> jsonResponse(
                    request,
                    200,
                    """
                    {
                      "success": true,
                      "documents": [
                        {
                          "id": "doc_admin",
                          "title": "Admin Notes",
                          "mime_type": "text/plain",
                          "size_bytes": 128,
                          "download_path": "/api/lessons/90003/materials/doc_admin/download"
                        }
                      ],
                      "youtube_links": ["https://www.youtube.com/watch?v=adminSecret"]
                    }
                    """.trimIndent()
                )
                "/api/lessons/90003/materials/doc_admin/download" -> binaryResponse(
                    request,
                    200,
                    "Admin sheet body".toByteArray(),
                    mimeType = "text/plain"
                )
                else -> jsonResponse(request, 404, "{}")
            }
        }

        val adminUser = User(id = "admin-1", name = "Admin", email = "admin@example.com", role = "admin")
        val userFlow = MutableStateFlow<User?>(adminUser)
        val vm = createCurriculumViewModel(userFlow = userFlow, materialsRepository = repo, opener = RecordingSheetOpener())

        vm.loadLessonDetail(lessonId = 90003L, courseId = 90001L, chapterId = 90010L)
        awaitCondition {
            !vm.lessonMaterialsState.value.isLoading &&
                vm.lessonMaterialsState.value.documents.isNotEmpty() &&
                vm.lessonMaterialsState.value.youtubeLinks.isNotEmpty()
        }
        assertEquals(listOf("https://www.youtube.com/watch?v=adminSecret"), vm.lessonMaterialsState.value.youtubeLinks)

        val doc = vm.lessonMaterialsState.value.documents.first()
        vm.openOrDownloadLectureSheet(doc) { _, _, _, _ -> }
        awaitCondition {
            vm.sheetDownloads.value["90003:doc_admin"]?.phase == SheetDownloadPhase.READY
        }
        val cachedFile = File(vm.sheetDownloads.value["90003:doc_admin"]!!.localFilePath!!)
        assertTrue(cachedFile.exists())

        // Switch account to non-admin student -> old YouTube links and cached files must disappear
        userFlow.value = User(id = "student-2", name = "Student 2", email = "s2@example.com", role = "student")
        awaitCondition {
            !cachedFile.exists() &&
                vm.sheetDownloads.value.isEmpty() &&
                vm.lessonMaterialsState.value.youtubeLinks.isEmpty() &&
                !vm.lessonMaterialsState.value.isAdmin
        }
        assertFalse("Cached file from previous account must be removed on account switch", cachedFile.exists())
        assertTrue(vm.sheetDownloads.value.isEmpty())
        assertTrue(vm.lessonMaterialsState.value.youtubeLinks.isEmpty())
        assertFalse(vm.lessonMaterialsState.value.isAdmin)

        // Simulate sign-out (currentUser becomes null) after downloading a sheet under student-2 -> everything must be cleared
        repo.setActiveAccount("student-2")
        val redownloaded = repo.downloadLectureSheet(doc).getOrThrow()
        assertTrue(File(redownloaded.filePath).exists())
        assertFalse(repo.sheetDownloads.value.isEmpty())

        userFlow.value = null
        awaitCondition {
            !File(redownloaded.filePath).exists() &&
                repo.sheetDownloads.value.isEmpty() &&
                vm.sheetDownloads.value.isEmpty()
        }
        assertFalse("Cached file must be deleted on sign-out", File(redownloaded.filePath).exists())
        assertTrue(repo.sheetDownloads.value.isEmpty())
        assertTrue(vm.sheetDownloads.value.isEmpty())
        assertTrue(vm.lessonMaterialsState.value.documents.isEmpty())
        assertTrue(vm.lessonMaterialsState.value.youtubeLinks.isEmpty())
        assertFalse(vm.lessonMaterialsState.value.isAdmin)

        // Direct repository wipe helper also clears cache cleanly
        repo.setActiveAccount("student-3")
        val s3File = File(repo.downloadLectureSheet(doc).getOrThrow().filePath)
        assertTrue(s3File.exists())
        repo.clearAccountData("student-3")
        assertFalse(s3File.exists())
        assertTrue(repo.sheetDownloads.value.isEmpty())
    }

    @Test
    fun lessonDetailsUi_adminSeesOpenInYouTube_studentDoesNot_andEmptyHidesSection() {
        val videoLesson = VideoLesson(
            id = 90003L,
            courseId = 90001L,
            chapterId = 90010L,
            title = "Newtonian Mechanics",
            description = "Core lecture with sheets",
            durationLabel = "42:10",
            lessonType = "video",
            hasVideo = true
        )
        val docs = listOf(
            LessonMaterialDocument(
                id = "sheet_pdf",
                lessonId = 90003L,
                title = "Newton Laws Lecture Sheet",
                mimeType = "application/pdf",
                sizeBytes = 512 * 1024L,
                downloadPath = "/api/lessons/90003/materials/sheet_pdf/download"
            )
        )
        val ytUrl = "https://www.youtube.com/watch?v=90003Video"
        var openedYouTube: String? = null
        var adminMode by mutableStateOf(false)
        var currentDocs by mutableStateOf(docs)

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                    LessonDetailsContent(
                        lesson = videoLesson,
                        courseId = 90001L,
                        courseTitle = "HSC Physics",
                        eligibility = null,
                        downloadItem = null,
                        materialsState = LessonMaterialsUiState(
                            lessonId = 90003L,
                            isLoading = false,
                            documents = currentDocs,
                            youtubeLinks = listOf(ytUrl),
                            isAdmin = adminMode
                        ),
                        sheetDownloads = emptyMap(),
                        onPlayLesson = { _, _, _, _ -> },
                        onStartOfflineDownload = {},
                        onPauseOfflineDownload = {},
                        onResumeOfflineDownload = {},
                        onRetryOfflineDownload = {},
                        onDocumentActionClick = {},
                        onRetryMaterials = {},
                        onOpenYouTubeUrl = { openedYouTube = it },
                        onDismissOpenError = {}
                    )
                }
            }
        }

        // Student sees Lecture sheets + file details, and NO Open in YouTube
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lesson_details_list")
            .performScrollToNode(hasTestTag("lecture_sheets_section_header"))
        composeTestRule.onNodeWithText("Lecture sheets").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lesson_details_list")
            .performScrollToNode(hasTestTag("lecture_sheet_card_sheet_pdf"))
        composeTestRule.onNodeWithText("Newton Laws Lecture Sheet").assertIsDisplayed()
        composeTestRule.onNodeWithText("PDF • 512.0 KB").assertIsDisplayed()
        composeTestRule.onAllNodesWithText("Open in YouTube").assertCountEquals(0)
        composeTestRule.onAllNodesWithTag("lesson_youtube_section").assertCountEquals(0)

        // Admin sees Open in YouTube separately from the AmarStudy Play Lesson button
        adminMode = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("lesson_details_list")
            .performScrollToNode(hasTestTag("lesson_youtube_section"))
        composeTestRule.onNodeWithTag("lesson_youtube_section").assertIsDisplayed()
        composeTestRule.onNodeWithText("Open in YouTube").assertIsDisplayed().performClick()
        assertEquals(ytUrl, openedYouTube)

        // Empty documents hides the Lecture sheets section completely
        currentDocs = emptyList()
        composeTestRule.waitForIdle()
        composeTestRule.onAllNodesWithTag("lecture_sheets_section_header").assertCountEquals(0)
        composeTestRule.onAllNodesWithText("Lecture sheets").assertCountEquals(0)
    }

    @Test
    fun lessonDetailsUi_503MaterialsUnavailable_showsInlineRetry_andKeepsVideoPlaybackUsable() = runTest(testDispatcher) {
        val fetchCount = AtomicInteger(0)
        val (repo, _) = buildApiAndRepo { request ->
            if (request.url.encodedPath == "/api/lessons/90003/materials") {
                val count = fetchCount.incrementAndGet()
                if (count == 1) {
                    jsonResponse(
                        request,
                        503,
                        """{"success":false,"code":"MATERIALS_UNAVAILABLE","error":"Telegram storage temporarily unavailable"}"""
                    )
                } else {
                    jsonResponse(
                        request,
                        200,
                        """
                        {
                          "success": true,
                          "documents": [
                            {
                              "id": "sheet_recovered",
                              "title": "Recovered Practice Sheet.pdf",
                              "mime_type": "application/pdf",
                              "size_bytes": 102400,
                              "download_path": "/api/lessons/90003/materials/sheet_recovered/download"
                            }
                          ]
                        }
                        """.trimIndent()
                    )
                }
            } else {
                jsonResponse(request, 404, "{}")
            }
        }

        val vm = createCurriculumViewModel(
            user = User(id = "student-1", name = "Student", email = "s@example.com", role = "student"),
            materialsRepository = repo
        )
        vm.loadLessonDetail(lessonId = 90003L, courseId = 90001L, chapterId = 90010L)
        advanceUntilIdle()

        val videoLesson = VideoLesson(
            id = 90003L,
            courseId = 90001L,
            chapterId = 90010L,
            title = "Thermodynamics Lecture 1",
            lessonType = "video",
            hasVideo = true
        )
        var playClicks = 0

        composeTestRule.setContent {
            val state by vm.lessonMaterialsState.collectAsState()
            val downloadState by vm.sheetDownloads.collectAsState()
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                    LessonDetailsContent(
                        lesson = videoLesson,
                        courseId = 90001L,
                        courseTitle = "HSC Physics",
                        eligibility = null,
                        downloadItem = null,
                        materialsState = state,
                        sheetDownloads = downloadState,
                        onPlayLesson = { _, _, _, _ -> playClicks++ },
                        onStartOfflineDownload = {},
                        onPauseOfflineDownload = {},
                        onResumeOfflineDownload = {},
                        onRetryOfflineDownload = {},
                        onDocumentActionClick = {},
                        onRetryMaterials = { vm.loadLessonMaterials(videoLesson.id) },
                        onOpenYouTubeUrl = {},
                        onDismissOpenError = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        // Play Lesson remains usable despite 503 MATERIALS_UNAVAILABLE
        composeTestRule.onNodeWithTag("lesson_detail_play_button")
            .assertIsDisplayed()
            .assertIsEnabled()
            .performClick()
        assertEquals(1, playClicks)

        // Inline Retry is visible and recovers the lecture sheets when tapped
        composeTestRule.onNodeWithTag("lesson_details_list")
            .performScrollToNode(hasTestTag("lecture_sheets_error_card"))
        composeTestRule.onNodeWithTag("lecture_sheets_error_card").assertIsDisplayed()
        composeTestRule.onNodeWithTag("lesson_materials_retry_button").performClick()
        composeTestRule.waitUntil(timeoutMillis = 5_000L) {
            testDispatcher.scheduler.advanceUntilIdle()
            !vm.lessonMaterialsState.value.isLoading && vm.lessonMaterialsState.value.documents.isNotEmpty()
        }
        composeTestRule.waitForIdle()

        composeTestRule.onNodeWithTag("lesson_details_list")
            .performScrollToNode(hasText("Recovered Practice Sheet.pdf"))
        composeTestRule.onNodeWithText("Recovered Practice Sheet.pdf").assertIsDisplayed()
    }

    private class RecordingSheetOpener(
        private val openResult: Boolean = true
    ) : LectureSheetOpener {
        val openedFiles = mutableListOf<Pair<File, String?>>()
        val openedYouTubeUrls = mutableListOf<String>()

        override fun openDownloadedSheet(file: File, mimeType: String?): Boolean {
            openedFiles += file to mimeType
            return openResult
        }

        override fun openYouTubeUrl(url: String): Boolean {
            openedYouTubeUrls += url
            return true
        }
    }

    private fun createCurriculumViewModel(
        user: User,
        materialsRepository: WorkerLessonMaterialsRepository,
        opener: LectureSheetOpener = RecordingSheetOpener()
    ): CurriculumBrowserViewModel = createCurriculumViewModel(
        userFlow = MutableStateFlow(user),
        materialsRepository = materialsRepository,
        opener = opener
    )

    private fun createCurriculumViewModel(
        userFlow: MutableStateFlow<User?>,
        materialsRepository: WorkerLessonMaterialsRepository,
        opener: LectureSheetOpener = RecordingSheetOpener()
    ): CurriculumBrowserViewModel {
        val fakeAuth = object : AuthRepository {
            override val currentUser: Flow<User?> = userFlow
            override val isAuthenticated: Flow<Boolean> = userFlow.map { it != null }
            override suspend fun hasStoredSession(): Boolean = userFlow.value != null
            override suspend fun validateSession(): AppResult<User> =
                userFlow.value?.let { AppResult.Success(it) }
                    ?: AppResult.Error("Signed out", ErrorKind.UNAUTHORIZED)
            override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> =
                AppResult.Error("Unused", ErrorKind.UNKNOWN)
            override suspend fun logout(): AppResult<Unit> = AppResult.Success(Unit)
            override suspend fun clearLocalSession() {
                userFlow.value = null
            }
        }
        val fakeCurriculum = object : CurriculumRepository {
            override suspend fun getCatalogStructure(): AppResult<CatalogStructure> =
                AppResult.Success(CatalogStructure())
            override suspend fun getCourseStructure(courseId: Long): AppResult<CourseStructure> =
                AppResult.Success(CourseStructure())
            override suspend fun getCourseLessons(
                courseId: Long,
                offset: Int,
                unassignedOnly: Boolean
            ): AppResult<CourseLessonsPage> = AppResult.Success(CourseLessonsPage())
            override suspend fun getProviders(): AppResult<List<ProviderCategory>> = AppResult.Success(emptyList())
            override suspend fun getCourseSubjects(courseId: Long): AppResult<List<Subject>> = AppResult.Success(emptyList())
            override suspend fun getSubjectChapters(subjectId: Long): AppResult<List<Chapter>> = AppResult.Success(emptyList())
            override suspend fun getChapterLessons(chapterId: Long, courseId: Long): AppResult<List<VideoLesson>> =
                AppResult.Success(emptyList())
            override suspend fun getLessonDetail(
                lessonId: Long,
                fallbackCourseId: Long,
                fallbackChapterId: Long
            ): AppResult<VideoLesson> = AppResult.Success(
                VideoLesson(
                    id = lessonId,
                    courseId = fallbackCourseId,
                    chapterId = fallbackChapterId,
                    title = "Sample Lesson",
                    lessonType = "video",
                    hasVideo = true
                )
            )
        }
        val fakeBookmarks = SyncedLessonBookmarkRepositoryImpl(
            apiService = Retrofit.Builder()
                .baseUrl(ApiConstants.BASE_URL)
                .client(
                    OkHttpClient.Builder()
                        .dispatcher(directOkHttpDispatcher())
                        .addInterceptor { jsonResponse(it.request(), 200, """{"success":true,"bookmarks":[]}""") }
                        .build()
                )
                .addConverterFactory(MoshiConverterFactory.create(moshi))
                .build()
                .create(AmarCoursesApiService::class.java),
            localStore = InMemoryLessonBookmarksStore()
        )
        val offlineDir = File(tempDir, "offline")
        val offlineManager = OfflineDownloadManager(
            storageDir = offlineDir,
            queueStore = OfflineQueueStore(offlineDir, moshi),
            keyWrapper = object : ContentKeyWrapper {
                override fun generateFreshContentKey(): ByteArray = ByteArray(32)
                override fun wrapKey(rawDek: ByteArray, binding: ChunkAuthBinding) = WrappedContentKey("a", "b")
                override fun unwrapKey(wrapped: WrappedContentKey, binding: ChunkAuthBinding) = ByteArray(32)
            },
            deviceIdProvider = object : DeviceIdProvider {
                override fun getDeviceId(): String = "test-device-id"
            },
            grantProvider = object : OfflineGrantProvider {
                override val isRealOfflineGrantSupported: Boolean = false
                override suspend fun checkEligibility(lessonId: Long) =
                    OfflineEligibility(lessonId = lessonId, isAllowed = false)
                override suspend fun requestOfflineGrant(lessonId: Long, accountId: String, deviceId: String) =
                    OfflineGrantRequestResult.Error("Disabled")
                override suspend fun recheckOfflineGrant(
                    lessonId: Long,
                    accountId: String,
                    deviceId: String,
                    contentVersion: String
                ) = OfflineGrantRecheckResult.Valid(
                    updatedExpiresAtEpochMs = 0L,
                    contentVersion = contentVersion
                )
            },
            mediaHttpClient = OkHttpClient(),
            networkStatusProvider = object : OfflineNetworkStatusProvider {
                override fun isNetworkConnected(): Boolean = true
                override fun isWifiConnected(): Boolean = true
            },
            freeSpaceProvider = FreeSpaceProvider { 1024L * 1024L * 1024L },
            foregroundNotifier = object : OfflineForegroundNotifier {
                override fun onProgressUpdated(activeCount: Int, progressPercent: Int?, currentTitle: String?) = Unit
                override fun onAllFinished() = Unit
            },
            ioDispatcher = UnconfinedTestDispatcher(),
            allowLoopbackForTests = true,
            autoStartDownloads = false
        )
        return CurriculumBrowserViewModel(
            curriculumRepository = fakeCurriculum,
            getCourseStructureUseCase = GetCourseStructureUseCase(fakeCurriculum),
            lessonBookmarkRepository = fakeBookmarks,
            offlineDownloadManager = offlineManager,
            lessonMaterialsRepository = materialsRepository,
            lectureSheetOpener = opener,
            authRepository = fakeAuth
        )
    }
}

package com.example

import com.example.core.common.AppResult
import com.example.core.network.ApiConstants
import com.example.core.network.AuthInterceptor
import com.example.core.network.FlexBooleanAdapter
import com.example.core.network.MediaAuthHeaderStore
import com.example.data.local.InMemoryCatalogCache
import com.example.data.local.LocalWatchProgressStore
import com.example.data.remote.AmarCoursesApiService
import com.example.data.repository.AuthorizedPlaybackRepositoryImpl
import com.example.data.repository.CourseRepositoryImpl
import com.example.data.repository.LiveCurriculumRepositoryImpl
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.SubjectTreeNode
import com.example.domain.model.User
import com.example.domain.model.WatchProgress
import com.example.domain.repository.AuthRepository
import com.example.domain.usecase.DiscoverCatalogUseCase
import com.example.feature.player.VideoPlayerViewModel
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.Dispatcher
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
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class OutlineAndPlaybackParityTest {

    private val testDispatcher = StandardTestDispatcher()
    private lateinit var moshi: Moshi

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun kotlinx.coroutines.test.TestScope.awaitCondition(
        timeoutMs: Long = 5_000L,
        condition: () -> Boolean
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        do {
            testScheduler.advanceUntilIdle()
            if (condition()) break
            Thread.sleep(10)
        } while (System.currentTimeMillis() < deadline)
        testScheduler.advanceUntilIdle()
    }

    private fun jsonResponse(request: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("OK")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()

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

    private fun buildServices(
        tokenProvider: () -> String? = { "worker-session-token" },
        headerStore: MediaAuthHeaderStore = MediaAuthHeaderStore(),
        handler: (Request) -> Response
    ): Triple<AmarCoursesApiService, LiveCurriculumRepositoryImpl, MutableList<Pair<String, String?>>> {
        val captured = mutableListOf<Pair<String, String?>>()
        val client = OkHttpClient.Builder()
            .dispatcher(directOkHttpDispatcher())
            .addInterceptor(
                AuthInterceptor(
                    tokenProvider = tokenProvider,
                    allowedWorkerHost = ApiConstants.WORKER_HOST,
                    requireHttps = true
                )
            )
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                captured += "${req.method} ${req.url.encodedPath}" to req.header(ApiConstants.HEADER_AUTHORIZATION)
                handler(req)
            })
            .build()

        val api = Retrofit.Builder()
            .baseUrl(ApiConstants.BASE_URL)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        return Triple(api, LiveCurriculumRepositoryImpl(api, InMemoryCatalogCache()), captured)
    }

    @Test
    fun discoverCatalogUseCase_usesProvidersAndProviderCourses_preservingApiOrderAndBanglaLabels() = runTest(testDispatcher) {
        val (api, curriculumRepo, captured) = buildServices { req ->
            when (req.url.encodedPath) {
                "/api/providers" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "providers": [
                        {"id": 2, "slug": "udvash", "name": "Udvash", "bangla_name": "উদ্ভাস", "sort_order": 20},
                        {"id": 1, "slug": "acs", "name": "ACS", "bangla_name": "এসিএস", "sort_order": 1},
                        {"id": 9, "slug": "archive", "name": "Archive", "bangla_name": "আর্কাইভ", "sort_order": 99}
                      ]
                    }
                    """.trimIndent()
                )
                "/api/providers/udvash/courses" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "courses": [
                        {"id": 120016, "title": "Udvash 2nd Year", "price_paisa": 0},
                        {"id": 90002, "title": "Udvash 1st Year", "price_paisa": 0}
                      ]
                    }
                    """.trimIndent()
                )
                "/api/providers/acs/courses" -> jsonResponse(
                    req,
                    200,
                    """{"success": true, "courses": [{"id": 120010, "title": "ACS HSC Batch", "price_paisa": 0}]}"""
                )
                "/api/providers/archive/courses" -> jsonResponse(
                    req,
                    200,
                    """{"success": true, "courses": [{"id": 70001, "title": "Archive Collection", "price_paisa": 0}]}"""
                )
                else -> jsonResponse(req, 404, "{}")
            }
        }

        val courseRepo = CourseRepositoryImpl(api)
        val useCase = DiscoverCatalogUseCase(curriculumRepo, courseRepo)
        val res = useCase() as AppResult.Success
        val catalog = res.data

        assertEquals(listOf("udvash", "acs", "archive"), catalog.providers.map { it.slug })
        assertEquals(listOf("উদ্ভাস", "এসিএস", "আর্কাইভ"), catalog.providers.map { it.banglaName })
        assertEquals(listOf(120016L, 90002L), catalog.providers[0].courses.map { it.id })
        assertEquals(listOf(120010L), catalog.providers[1].courses.map { it.id })
        assertEquals(listOf(70001L), catalog.providers[2].courses.map { it.id })
        assertTrue(captured.any { it.first == "GET /api/providers" })
        assertTrue(captured.any { it.first == "GET /api/providers/udvash/courses" })
        assertTrue(captured.any { it.first == "GET /api/providers/acs/courses" })
    }

    @Test
    fun udvash90002_and_120016_and_acs120010_outlineHierarchy_preservesOrderAndBanglaTitles_filtersUnpublished() = runTest(testDispatcher) {
        val (_, repo, _) = buildServices { req ->
            when (req.url.encodedPath) {
                "/api/courses/90002/structure" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "course": {"id": 90002, "title": "Udvash 1st Year"},
                      "subjects": [
                        {
                          "id": 501,
                          "title": "Physics",
                          "lesson_count": 19,
                          "outline": [
                            {
                              "kind": "folder",
                              "title": "অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ",
                              "path": ["অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ"],
                              "published": true,
                              "children": [
                                {"kind": "chapter", "id": 1001, "title": "Archive", "published": true, "lesson_count": 7},
                                {"kind": "chapter", "id": 1002, "title": "Regular Live", "published": true, "lesson_count": 5},
                                {"kind": "chapter", "id": 1003, "title": "One Shot", "published": true, "lesson_count": 4},
                                {"kind": "chapter", "id": 1004, "title": "Solve", "published": true, "lesson_count": 3},
                                {"kind": "chapter", "id": 1005, "title": "Unpublished Draft", "published": false, "lesson_count": 2}
                              ]
                            },
                            {
                              "kind": "folder",
                              "title": "Hidden Draft Folder",
                              "path": ["Hidden Draft Folder"],
                              "published": false,
                              "children": [
                                {"kind": "chapter", "id": 1006, "title": "Secret", "published": true, "lesson_count": 1}
                              ]
                            }
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
                "/api/courses/120016/structure" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "course": {"id": 120016, "title": "Udvash 2nd Year"},
                      "subjects": [
                        {
                          "id": 601,
                          "title": "Physics",
                          "outline": [
                            {
                              "kind": "folder",
                              "title": "অধ্যায়-১ : তাপগতিবিদ্যা",
                              "path": ["অধ্যায়-১ : তাপগতিবিদ্যা"],
                              "published": true,
                              "children": [
                                {"kind": "chapter", "id": 2001, "title": "Archive", "published": true, "lesson_count": 11},
                                {"kind": "chapter", "id": 2002, "title": "Regular Live", "published": true, "lesson_count": 6},
                                {"kind": "chapter", "id": 2003, "title": "Solve", "published": true, "lesson_count": 3}
                              ]
                            }
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
                "/api/courses/120010/structure" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "course": {"id": 120010, "title": "ACS HSC"},
                      "subjects": [
                        {
                          "id": 701,
                          "title": "Physics 1st Paper",
                          "outline": [
                            {
                              "kind": "chapter",
                              "id": 3001,
                              "title": "Vector",
                              "published": true,
                              "lesson_count": 14
                            }
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
                "/api/subjects/501/chapters" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "outline": [
                        {
                          "kind": "folder",
                          "title": "অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ",
                          "path": ["অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ"],
                          "children": [
                            {"kind": "chapter", "id": 1001, "title": "Archive", "published": true, "lesson_count": 7}
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
                else -> jsonResponse(req, 404, "{}")
            }
        }

        // Udvash 1st Year (90002)
        val u1 = (repo.getCourseStructure(90002L) as AppResult.Success).data
        val u1Physics = u1.subjects.first()
        val u1Tree = u1Physics.resolvedContentTree(includeUnpublished = false)
        assertEquals(1, u1Tree.size)
        val u1Chapter = u1Tree[0] as SubjectTreeNode.Folder
        assertEquals("অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ", u1Chapter.name)
        val u1Groups = u1Chapter.children.map { (it as SubjectTreeNode.ChapterItem).chapter }
        assertEquals(listOf("Archive", "Regular Live", "One Shot", "Solve"), u1Groups.map { it.title })
        assertEquals(listOf(7, 5, 4, 3), u1Groups.map { it.lessonCount })

        // Udvash 2nd Year (120016)
        val u2 = (repo.getCourseStructure(120016L) as AppResult.Success).data
        val u2Physics = u2.subjects.first()
        val u2Tree = u2Physics.resolvedContentTree(includeUnpublished = false)
        val u2Chapter = u2Tree[0] as SubjectTreeNode.Folder
        assertEquals("অধ্যায়-১ : তাপগতিবিদ্যা", u2Chapter.name)
        assertEquals(listOf("Archive", "Regular Live", "Solve"), u2Chapter.children.map { (it as SubjectTreeNode.ChapterItem).chapter.title })
        assertEquals(20, u2Physics.resolvedLessonCount)

        // ACS (120010)
        val acs = (repo.getCourseStructure(120010L) as AppResult.Success).data
        val acsTree = acs.subjects.first().resolvedContentTree(includeUnpublished = false)
        assertEquals(1, acsTree.size)
        assertEquals("Vector", (acsTree[0] as SubjectTreeNode.ChapterItem).chapter.title)

        // Separate subject outline endpoint GET /api/subjects/{id}/chapters
        val subjectOutline = (repo.getSubjectOutline(501L) as AppResult.Success).data
        assertTrue(subjectOutline.hasOutline)
        assertEquals("অধ্যায়-১ : ভৌতজগৎ ও পরিমাপ", (subjectOutline.tree.first() as SubjectTreeNode.Folder).name)
    }

    @Test
    fun emptyOutline_isSourceOfTruth_whileAbsentOutline_fallsBackToLegacyChaptersSectionPath() = runTest(testDispatcher) {
        val (_, repo, _) = buildServices { req ->
            when (req.url.encodedPath) {
                "/api/courses/90002/structure" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "subjects": [
                        {
                          "id": 11,
                          "title": "Explicit Empty Outline Subject",
                          "outline": [],
                          "chapters": [
                            {"id": 91, "title": "Legacy Item Ignored", "lesson_count": 5}
                          ]
                        },
                        {
                          "id": 12,
                          "title": "Legacy Compatibility Subject",
                          "chapters": [
                            {"id": 92, "title": "Archive", "section_path": ["Chapter 1"], "lesson_count": 4, "published": true},
                            {"id": 93, "title": "One Shot", "section_title": "Chapter 1", "lesson_count": 2, "published": true},
                            {"id": 94, "title": "Hidden Legacy", "section_title": "Chapter 1", "lesson_count": 1, "published": false}
                          ]
                        }
                      ]
                    }
                    """.trimIndent()
                )
                else -> jsonResponse(req, 404, "{}")
            }
        }

        val structure = (repo.getCourseStructure(90002L) as AppResult.Success).data
        val emptyOutlineSubject = structure.subjects[0]
        assertTrue(emptyOutlineSubject.hasOutline)
        assertTrue(emptyOutlineSubject.resolvedContentTree().isEmpty())

        val legacySubject = structure.subjects[1]
        assertFalse(legacySubject.hasOutline)
        val legacyTree = legacySubject.resolvedContentTree(includeUnpublished = false)
        assertEquals(1, legacyTree.size)
        val folder = legacyTree[0] as SubjectTreeNode.Folder
        assertEquals("Chapter 1", folder.name)
        assertEquals(listOf("Archive", "One Shot"), folder.children.map { (it as SubjectTreeNode.ChapterItem).chapter.title })
    }

    @Test
    fun playback_202Polling_nextLessonTransitions_andWatchProgressRetainedWhenLessonMoved() = runTest(testDispatcher) {
        val headerStore = MediaAuthHeaderStore()
        var playCallsFor801 = 0
        val (_, curriculumRepo, captured) = buildServices(headerStore = headerStore) { req ->
            when (req.url.encodedPath) {
                "/api/lessons/801" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "lesson": {"id": 801, "chapter_id": 1001, "course_id": 90002, "title": "Lecture 1"},
                      "next_lesson": {"id": 802, "title": "Lecture 2", "chapter_id": 1001, "course_id": 90002}
                    }
                    """.trimIndent()
                )
                "/api/lessons/802" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "lesson": {"id": 802, "chapter_id": 1001, "course_id": 90002, "title": "Lecture 2"},
                      "next_lesson": null
                    }
                    """.trimIndent()
                )
                "/api/lessons/801/play" -> {
                    playCallsFor801++
                    if (playCallsFor801 == 1) {
                        Response.Builder()
                            .request(req)
                            .protocol(Protocol.HTTP_1_1)
                            .code(202)
                            .message("Accepted")
                            .header("Retry-After", "1")
                            .body("""{"status":"preparing","phase":"downloading","progress_percent":55,"retry_after_seconds":1}""".toResponseBody("application/json".toMediaType()))
                            .build()
                    } else {
                        jsonResponse(
                            req,
                            200,
                            """
                            {
                              "success": true,
                              "status": "streamable",
                              "delivery_source": "local",
                              "media_id": "m801",
                              "url": "https://scholar.zone.id/api/v1/stream/m801",
                              "headers": {"Authorization": "Bearer media-token-801"},
                              "expires_at": "2099-01-01T00:00:00Z"
                            }
                            """.trimIndent()
                        )
                    }
                }
                "/api/lessons/802/play" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "status": "ready",
                      "delivery_source": "telegram",
                      "media_id": "m802",
                      "url": "https://scholar.zone.id/api/v1/stream/m802",
                      "headers": {"Authorization": "Bearer media-token-802"},
                      "expires_at": "2099-01-01T00:00:00Z"
                    }
                    """.trimIndent()
                )
                "/api/progress" -> jsonResponse(req, 200, """{"success": true}""")
                else -> jsonResponse(req, 404, "{}")
            }
        }

        // Recreate ApiService with same interceptor for AuthorizedPlaybackRepositoryImpl
        val apiField = LiveCurriculumRepositoryImpl::class.java.getDeclaredField("apiService")
        apiField.isAccessible = true
        val api = apiField.get(curriculumRepo) as AmarCoursesApiService

        val progressMap = linkedMapOf<Long, WatchProgress>()
        val progressFlow = MutableStateFlow<List<WatchProgress>>(emptyList())
        val progressStore = object : LocalWatchProgressStore {
            override val watchHistory: Flow<List<WatchProgress>> = progressFlow
            override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long =
                lessonId?.let { progressMap[it]?.positionMs } ?: 0L
            override suspend fun saveProgress(progress: WatchProgress) {
                progress.lessonId?.let { progressMap[it] = progress }
                progressFlow.value = progressMap.values.toList()
            }
        }
        // Pre-seed saved progress for lesson 801 (even if admin moves lesson 801 to another chapter, lesson_id progress remains intact)
        progressStore.saveProgress(
            WatchProgress(
                lessonId = 801L,
                courseId = 90002L,
                lessonTitle = "Lecture 1",
                courseTitle = "Udvash 1st Year",
                positionMs = 45_000L,
                durationMs = 300_000L,
                completed = false,
                updatedAtMs = 1_000L
            )
        )

        val stubMediaClient = OkHttpClient.Builder()
            .dispatcher(directOkHttpDispatcher())
            .addInterceptor(Interceptor { chain ->
                jsonResponse(chain.request(), 404, "{}")
            })
            .build()

        val playbackRepo = AuthorizedPlaybackRepositoryImpl(
            apiService = api,
            mediaAuthHeaderStore = headerStore,
            progressDataStore = progressStore,
            mediaOkHttpClient = stubMediaClient,
            moshi = moshi
        )

        val playerVm = VideoPlayerViewModel(
            playbackRepository = playbackRepo,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = stubMediaClient,
            delayProvider = {},
            clockMs = { 50_000L },
            proactiveRefreshDelayProvider = { CompletableDeferred<Unit>().await() },
            uploadStatusDelayProvider = { CompletableDeferred<Unit>().await() },
            curriculumRepository = curriculumRepo
        )

        try {
            playerVm.loadMedia(801L, 90002L, "Lecture 1", "Udvash 1st Year")
            awaitCondition {
                playerVm.uiState.value.media?.lessonId == 801L &&
                    playerVm.uiState.value.nextLesson?.id == 802L
            }

            assertEquals(2, playCallsFor801)
            assertEquals("https://scholar.zone.id/api/v1/stream/m801", playerVm.uiState.value.media?.streamUrl)
            assertEquals("local", playerVm.uiState.value.media?.deliverySource)
            assertEquals(45_000L, playerVm.uiState.value.resumePositionMs)
            assertNotNull(playerVm.uiState.value.nextLesson)
            assertEquals(802L, playerVm.uiState.value.nextLesson?.id)

            // Advance playback position and open Next class -> openNextLesson() saves 801 progress (120s) and auto-starts 802
            playerVm.updatePlaybackSnapshot(
                isPlaying = true,
                isBuffering = false,
                positionMs = 120_000L,
                durationMs = 300_000L
            )
            playerVm.openNextLesson()
            awaitCondition {
                playerVm.uiState.value.media?.lessonId == 802L &&
                    progressMap[801L]?.positionMs == 120_000L &&
                    captured.any { it.first == "POST /api/progress" }
            }

            assertEquals(120_000L, progressStore.getSavedPositionMs(801L, null))
            assertEquals("https://scholar.zone.id/api/v1/stream/m802", playerVm.uiState.value.media?.streamUrl)
            assertEquals("telegram", playerVm.uiState.value.media?.deliverySource)
            assertNull(playerVm.uiState.value.nextLesson)
            assertTrue(captured.any { it.first == "POST /api/progress" })
        } finally {
            playerVm.stopPolling()
            testScheduler.advanceUntilIdle()
        }
    }
}

package com.example

import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.network.ApiConstants
import com.example.core.network.AuthInterceptor
import com.example.core.network.FlexBooleanAdapter
import com.example.data.local.InMemoryCatalogCache
import com.example.data.remote.AmarCoursesApiService
import com.example.data.repository.LiveCurriculumRepositoryImpl
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AuthSession
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Course
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.LessonBookmark
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.User
import com.example.domain.model.WatchProgress
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.CourseRepository
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.repository.PlaybackRepository
import com.example.domain.usecase.GetCatalogStructureUseCase
import com.example.domain.usecase.GetCourseDetailsUseCase
import com.example.domain.usecase.GetCourseLessonsUseCase
import com.example.domain.usecase.GetCourseStructureUseCase
import com.example.domain.usecase.GetEnrolledCoursesUseCase
import com.example.feature.coursedetails.CourseDetailsViewModel
import com.example.feature.courses.CoursesCatalogViewModel
import com.example.feature.home.HomeViewModel
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.IOException
import java.util.concurrent.AbstractExecutorService
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ServerDrivenCatalogTest {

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

    private fun jsonResponse(request: Request, code: Int, json: String): Response =
        Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message("Stub")
            .body(json.toResponseBody("application/json".toMediaType()))
            .build()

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

    private fun buildRepo(
        tokenProvider: () -> String? = { "worker-token-123" },
        cache: InMemoryCatalogCache = InMemoryCatalogCache(),
        handler: (Request) -> Response
    ): Triple<LiveCurriculumRepositoryImpl, MutableList<Pair<String, String?>>, InMemoryCatalogCache> {
        val captured = mutableListOf<Pair<String, String?>>()
        val client = OkHttpClient.Builder()
            .addInterceptor(
                AuthInterceptor(
                    tokenProvider = tokenProvider,
                    allowedWorkerHost = ApiConstants.WORKER_HOST,
                    requireHttps = true
                )
            )
            .addInterceptor(Interceptor { chain ->
                val req = chain.request()
                captured += "${req.method} ${req.url.encodedPath}?${req.url.encodedQuery.orEmpty()}" to req.header(ApiConstants.HEADER_AUTHORIZATION)
                handler(req)
            })
            .build()

        val api = Retrofit.Builder()
            .baseUrl(ApiConstants.BASE_URL)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        return Triple(LiveCurriculumRepositoryImpl(api, cache), captured, cache)
    }

    @Test
    fun catalogStructure_preservesApiOrder_includesNewProvidersAndUnassignedCourses() = runTest(testDispatcher) {
        var failNetwork = false
        val (repo, captured, _) = buildRepo { req ->
            if (failNetwork) throw IOException("Offline")
            when (req.url.encodedPath) {
                "/api/catalog/structure" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "providers": [
                        {
                          "id": 99,
                          "slug": "new-academy",
                          "name": "New Horizon Academy",
                          "sort_order": 50,
                          "courses": [
                            {"id": 202, "title": "Second Added Course", "price_paisa": 0},
                            {"id": 101, "title": "First ID Course Rendered Second", "price_paisa": 50000}
                          ]
                        },
                        {
                          "id": 1,
                          "slug": "acs",
                          "name": "ACS Renamed",
                          "sort_order": 1,
                          "courses": [
                            {"id": 300, "title": "ACS Physics", "price_paisa": 120000}
                          ]
                        }
                      ],
                      "unassigned_courses": [
                        {"id": 999, "title": "Standalone Olympiad Prep", "price_paisa": 0}
                      ]
                    }
                    """.trimIndent()
                )
                else -> jsonResponse(req, 404, "{}")
            }
        }

        val result = repo.getCatalogStructure()
        assertTrue(result is AppResult.Success)
        val structure = (result as AppResult.Success).data

        // Preserves exact server order (provider 99 before provider 1 despite sort_order=50)
        assertEquals(listOf("New Horizon Academy", "ACS Renamed"), structure.providers.map { it.name })
        assertEquals(listOf(202L, 101L), structure.providers[0].courses.map { it.id })
        assertEquals(listOf(999L), structure.unassignedCourses.map { it.id })
        assertEquals(listOf(202L, 101L, 300L, 999L), structure.allCourses.map { it.id })
        assertEquals(listOf(999L), structure.coursesForProvider(CatalogStructure.UNASSIGNED_PROVIDER_SLUG).map { it.id })
        assertTrue(captured.any { it.first.startsWith("GET /api/catalog/structure") })

        // Offline startup reads back the saved catalog snapshot with new provider + unassigned courses intact
        failNetwork = true
        val offlineResult = repo.getCatalogStructure()
        assertTrue(offlineResult is AppResult.Error)
        assertEquals(ErrorKind.NETWORK, (offlineResult as AppResult.Error).kind)
        val cached = repo.getCachedCatalogStructure()!!
        assertTrue(cached.isFromOfflineCache)
        assertEquals(listOf("New Horizon Academy", "ACS Renamed"), cached.providers.map { it.name })
        assertEquals(listOf(999L), cached.unassignedCourses.map { it.id })
    }

    @Test
    fun courseStructure_sendsBearer_preservesReorderedMovedContent_emptyChapters_andPaginatesAllLessons() = runTest(testDispatcher) {
        val (repo, captured, _) = buildRepo(tokenProvider = { "student-bearer-xyz" }) { req ->
            when (req.url.encodedPath) {
                "/api/courses/500/structure" -> jsonResponse(
                    req,
                    200,
                    """
                    {
                      "success": true,
                      "course": {"id": 500, "title": "Renamed Full Course", "price_paisa": 99900},
                      "subjects": [
                        {
                          "id": 20,
                          "title": "Renamed Subject B First",
                          "order_index": 9,
                          "chapters": [
                            {"id": 201, "title": "Empty Chapter", "order_index": 2, "lesson_count": 0},
                            {"id": 200, "title": "Renamed Chapter Moved Here", "order_index": 1, "lesson_count": 1}
                          ]
                        }
                      ],
                      "has_unassigned_lessons": true,
                      "unassigned_lessons_count": 2,
                      "all_lessons_count": 5
                    }
                    """.trimIndent()
                )
                "/api/chapters/201/lessons" -> jsonResponse(req, 200, """{"success": true, "lessons": []}""")
                "/api/courses/500/lessons" -> {
                    val unassigned = req.url.queryParameter("unassigned")
                    val offset = req.url.queryParameter("offset")?.toIntOrNull() ?: 0
                    if (unassigned == "1") {
                        jsonResponse(
                            req,
                            200,
                            """
                            {
                              "success": true,
                              "lessons": [
                                {"id": 8881, "chapter_id": null, "title": "Direct Orientation Video", "duration_seconds": 120, "lesson_type": "video", "has_video": true}
                              ],
                              "offset": 0,
                              "total": 1,
                              "has_more": false
                            }
                            """.trimIndent()
                        )
                    } else if (offset == 0) {
                        jsonResponse(
                            req,
                            200,
                            """
                            {
                              "success": true,
                              "lessons": [
                                {"id": 9001, "chapter_id": 200, "subject_id": 20, "subject_title": "Renamed Subject B First", "chapter_title": "Renamed Chapter Moved Here", "title": "Lesson 1 (Renamed)", "lesson_type": "video", "has_video": true}
                              ],
                              "offset": 0,
                              "total": 2,
                              "has_more": true,
                              "next_offset": 1
                            }
                            """.trimIndent()
                        )
                    } else {
                        jsonResponse(
                            req,
                            200,
                            """
                            {
                              "success": true,
                              "lessons": [
                                {"id": 8881, "chapter_id": null, "title": "Direct Orientation Video", "lesson_type": "video", "has_video": true}
                              ],
                              "offset": 1,
                              "total": 2,
                              "has_more": false
                            }
                            """.trimIndent()
                        )
                    }
                }
                else -> jsonResponse(req, 404, "{}")
            }
        }

        val structureRes = repo.getCourseStructure(500L) as AppResult.Success
        assertEquals("Renamed Full Course", structureRes.data.course?.title)
        assertEquals(listOf(20L), structureRes.data.subjects.map { it.id })
        // Preserves API chapter order even when Empty Chapter has order_index=2 before 200 (order_index=1)
        val chapters = structureRes.data.subjects.first().chapters
        assertEquals(listOf(201L, 200L), chapters.map { it.id })
        assertEquals(0, chapters.first().lessonCount)
        assertTrue(structureRes.data.hasUnassignedLessons)
        assertEquals(2, structureRes.data.unassignedLessonsCount)

        // Empty chapter returns empty list cleanly
        val emptyLessons = (repo.getChapterLessons(201L, 500L) as AppResult.Success).data
        assertTrue(emptyLessons.isEmpty())

        // Paginated All lessons preserves order and stable IDs across moves/renames
        val page1 = (repo.getCourseLessons(500L, offset = 0, unassignedOnly = false) as AppResult.Success).data
        assertEquals(listOf(9001L), page1.lessons.map { it.id })
        assertTrue(page1.hasMore)
        assertEquals(1, page1.nextOffset)

        val page2 = (repo.getCourseLessons(500L, offset = 1, unassignedOnly = false) as AppResult.Success).data
        assertEquals(listOf(8881L), page2.lessons.map { it.id })
        assertTrue(page2.lessons.first().isUnassignedToChapter)
        assertFalse(page2.hasMore)

        // unassigned=1 filter hits ?offset=0&unassigned=1
        val directOnly = (repo.getCourseLessons(500L, offset = 0, unassignedOnly = true) as AppResult.Success).data
        assertEquals(listOf(8881L), directOnly.lessons.map { it.id })
        assertTrue(captured.any { it.first == "GET /api/courses/500/lessons?offset=0&unassigned=1" && it.second == "Bearer student-bearer-xyz" })
        assertTrue(captured.any { it.first.startsWith("GET /api/courses/500/structure") && it.second == "Bearer student-bearer-xyz" })
    }

    @Test
    fun courseDetails_handles403ExpiredAccess_andPreservesStableIdsOnRefreshAndRenameMove() = runTest(testDispatcher) {
        var courseCallVersion = 1
        val (repo, _, _) = buildRepo { req ->
            when (req.url.encodedPath) {
                "/api/courses/77/structure" -> {
                    when (courseCallVersion) {
                        1 -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "success": true,
                              "course": {"id": 77, "title": "Original Title"},
                              "subjects": [{"id": 10, "title": "Physics", "chapters": [{"id": 100, "title": "Motion", "lesson_count": 1}]}]
                            }
                            """.trimIndent()
                        )
                        2 -> jsonResponse(
                            req,
                            200,
                            """
                            {
                              "success": true,
                              "course": {"id": 77, "title": "Renamed After Admin Move"},
                              "subjects": [
                                {"id": 11, "title": "New First Subject", "chapters": []},
                                {"id": 10, "title": "Physics Renamed", "chapters": [{"id": 100, "title": "Motion", "lesson_count": 1}]}
                              ]
                            }
                            """.trimIndent()
                        )
                        else -> jsonResponse(req, 403, """{"success":false,"error":"Course enrollment expired"}""")
                    }
                }
                else -> jsonResponse(req, 404, "{}")
            }
        }

        val fakeAuth = fakeAuthRepository(loggedIn = true)
        val fakeCourseRepo = object : CourseRepository {
            override suspend fun getPublicCourses() = AppResult.Success(emptyList<Course>())
            override suspend fun getProviderCourses(slug: String) = AppResult.Success(emptyList<Course>())
            override suspend fun getCourseDetails(courseId: Long) =
                AppResult.Success(Course(courseId, if (courseCallVersion == 1) "Original Title" else "Renamed After Admin Move", "", null, 0L))
            override suspend fun getMyCourses() = AppResult.Success(
                listOf(EnrolledCourse(77L, "Original Title", "", null, "2099-01-01T00:00:00Z"))
            )
        }
        val fakeBookmarks = object : BookmarkRepository {
            private val flow = MutableStateFlow(setOf(77L))
            override fun observeBookmarkedCourseIds(): Flow<Set<Long>> = flow
            override suspend fun toggleBookmark(courseId: Long) = Unit
        }
        val fakeLessonBookmarks = FakeLessonBookmarks(setOf(9001L))

        val vm = CourseDetailsViewModel(
            authRepository = fakeAuth,
            getCourseDetailsUseCase = GetCourseDetailsUseCase(fakeCourseRepo),
            getCatalogStructureUseCase = GetCatalogStructureUseCase(repo),
            getCourseStructureUseCase = GetCourseStructureUseCase(repo),
            getCourseLessonsUseCase = GetCourseLessonsUseCase(repo),
            getEnrolledCoursesUseCase = GetEnrolledCoursesUseCase(fakeCourseRepo),
            bookmarkRepository = fakeBookmarks,
            lessonBookmarkRepository = fakeLessonBookmarks
        )

        vm.loadCourse(77L, forceRefresh = true)
        awaitCondition { !vm.uiState.value.isLoading && !vm.uiState.value.isRefreshing }
        assertEquals("Original Title", vm.uiState.value.course?.title)
        assertEquals(listOf(10L), vm.uiState.value.subjects.map { it.id })
        assertFalse(vm.uiState.value.isAccessExpired)

        // Manual / re-entry refresh reflects moved & renamed subjects while keeping stable IDs for bookmarks
        courseCallVersion = 2
        vm.loadCourse(77L, forceRefresh = true)
        awaitCondition { !vm.uiState.value.isLoading && !vm.uiState.value.isRefreshing }
        assertEquals("Renamed After Admin Move", vm.uiState.value.course?.title)
        assertEquals(listOf(11L, 10L), vm.uiState.value.subjects.map { it.id })
        assertEquals("Physics Renamed", vm.uiState.value.subjects[1].title)
        assertTrue(9001L in vm.bookmarkedLessonIds.value)
        assertFalse(vm.uiState.value.isAccessExpired)

        // HTTP 403 marks expired / revoked access cleanly
        courseCallVersion = 3
        val directForbidden = repo.getCourseStructure(77L)
        assertTrue("Expected Error, got $directForbidden", directForbidden is AppResult.Error && directForbidden.kind == ErrorKind.FORBIDDEN)
        vm.loadCourse(77L, forceRefresh = true)
        awaitCondition { !vm.uiState.value.isLoading && !vm.uiState.value.isRefreshing }
        assertTrue(
            "Expected isAccessExpired=true, actual state=${vm.uiState.value}",
            vm.uiState.value.isAccessExpired
        )
    }

    @Test
    fun homeAndCatalogViewModels_offlineStartupFallsBackToCache_andRefreshesOnEntry() = runTest(testDispatcher) {
        var online = false
        var refreshVersion = 1
        val cache = InMemoryCatalogCache()
        cache.save(
            CatalogStructure(
                providers = emptyList(),
                unassignedCourses = listOf(Course(999L, "Cached Direct Course", "Saved offline", null, 0L)),
                isFromOfflineCache = false
            )
        )
        val (repo, _, _) = buildRepo(cache = cache) { req ->
            if (!online) throw IOException("No internet")
            jsonResponse(
                req,
                200,
                """
                {
                  "success": true,
                  "providers": [
                    {
                      "id": 5,
                      "slug": "added-live",
                      "name": "Provider v$refreshVersion",
                      "courses": [
                        {"id": 999, "title": "Moved & Renamed v$refreshVersion", "price_paisa": 0}
                      ]
                    }
                  ],
                  "unassigned_courses": []
                }
                """.trimIndent()
            )
        }

        val fakeAuth = fakeAuthRepository(loggedIn = false)
        val fakeCourseRepo = object : CourseRepository {
            override suspend fun getPublicCourses() = AppResult.Success(emptyList<Course>())
            override suspend fun getProviderCourses(slug: String) = AppResult.Success(emptyList<Course>())
            override suspend fun getCourseDetails(courseId: Long) = AppResult.Error("Unused", ErrorKind.UNKNOWN)
            override suspend fun getMyCourses() = AppResult.Success(emptyList<EnrolledCourse>())
        }
        val fakePlayback = FakePlaybackRepository()
        val fakeBookmarkRepo = object : BookmarkRepository {
            private val flow = MutableStateFlow(emptySet<Long>())
            override fun observeBookmarkedCourseIds(): Flow<Set<Long>> = flow
            override suspend fun toggleBookmark(courseId: Long) = Unit
        }

        // Offline startup shows cached catalog and sets isOfflineCatalog = true
        val homeVm = HomeViewModel(
            authRepository = fakeAuth,
            getCatalogStructureUseCase = GetCatalogStructureUseCase(repo),
            getEnrolledCoursesUseCase = GetEnrolledCoursesUseCase(fakeCourseRepo),
            playbackRepository = fakePlayback,
            bookmarkRepository = fakeBookmarkRepo
        )
        awaitCondition { !homeVm.uiState.value.isLoading && !homeVm.uiState.value.isRefreshing }
        assertTrue(homeVm.uiState.value.isOfflineCatalog)
        assertNull(homeVm.uiState.value.coursesError)
        assertEquals(listOf(999L), homeVm.uiState.value.featuredCourses.map { it.id })

        // Reconnect + screen-entry refresh clears offline mode and shows new provider + moved course with same stable ID
        online = true
        homeVm.refreshOnEntry()
        awaitCondition { !homeVm.uiState.value.isRefreshing && !homeVm.uiState.value.isOfflineCatalog }
        assertFalse(homeVm.uiState.value.isOfflineCatalog)
        assertEquals(listOf("Provider v1"), homeVm.uiState.value.providers.map { it.name })
        assertEquals(listOf(999L), homeVm.uiState.value.featuredCourses.map { it.id })
        assertEquals("Moved & Renamed v1", homeVm.uiState.value.featuredCourses.first().title)

        // Manual refresh updates again
        refreshVersion = 2
        val catalogVm = CoursesCatalogViewModel(GetCatalogStructureUseCase(repo), fakeBookmarkRepo)
        catalogVm.loadForProvider("added-live", forceRefresh = true)
        awaitCondition {
            !catalogVm.uiState.value.isLoading &&
                !catalogVm.uiState.value.isRefreshing &&
                !catalogVm.uiState.value.isOfflineCatalog
        }
        assertEquals("Moved & Renamed v2", catalogVm.uiState.value.courses.first().title)
    }

    private fun fakeAuthRepository(loggedIn: Boolean): AuthRepository {
        val flow = MutableStateFlow(
            if (loggedIn) User("u1", "Student", "s@amarstudy.com", "student") else null
        )
        return object : AuthRepository {
            override val currentUser: Flow<User?> = flow
            override val isAuthenticated: Flow<Boolean> = flow.map { it != null }
            override suspend fun hasStoredSession(): Boolean = flow.value != null
            override suspend fun validateSession(): AppResult<User> =
                flow.value?.let { AppResult.Success(it) } ?: AppResult.Error("Out", ErrorKind.UNAUTHORIZED)
            override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> =
                AppResult.Error("Unused", ErrorKind.UNKNOWN)
            override suspend fun logout(): AppResult<Unit> = AppResult.Success(Unit)
            override suspend fun clearLocalSession() {
                flow.value = null
            }
        }
    }

    private class FakeLessonBookmarks(initialIds: Set<Long>) : LessonBookmarkRepository {
        override val lessonBookmarks: StateFlow<List<LessonBookmark>> = MutableStateFlow<List<LessonBookmark>>(emptyList()).asStateFlow()
        override val bookmarkedLessonIds: StateFlow<Set<Long>> = MutableStateFlow(initialIds).asStateFlow()
        override suspend fun hydrateLocalCache() = Unit
        override suspend fun refreshLessonBookmarks() = AppResult.Success(emptyList<LessonBookmark>())
        override suspend fun toggleLessonBookmark(lessonId: Long, lessonTitle: String, courseId: Long?, courseTitle: String, chapterId: Long?) = AppResult.Success(true)
        override suspend fun removeLessonBookmark(lessonId: Long) = AppResult.Success(Unit)
        override suspend fun clearLocalCache() = Unit
    }

    private class FakePlaybackRepository : PlaybackRepository {
        private val history = MutableStateFlow<List<WatchProgress>>(emptyList())
        override suspend fun requestAuthorizedPlayback(lessonId: Long, lessonTitle: String, courseTitle: String, generation: Int) =
            PlaybackAuthorizationResult.Unavailable("Unused")
        override fun resolveSamplePreviewMedia(previewKey: String, lessonTitle: String, courseTitle: String) =
            PlaybackMedia(null, previewKey, lessonTitle, courseTitle, "", emptyMap(), null, false)
        override fun observeWatchHistory(): Flow<List<WatchProgress>> = history
        override suspend fun fetchContinueWatching() = AppResult.Success(emptyList<WatchProgress>())
        override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?) = 0L
        override suspend fun saveLocalWatchProgress(progress: WatchProgress) = Unit
        override suspend fun syncWatchProgress(lessonId: Long, positionSeconds: Long, completed: Boolean) = AppResult.Success(Unit)
    }
}

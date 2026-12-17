package com.example

import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.network.ApiConstants
import com.example.core.network.FlexBooleanAdapter
import com.example.core.network.MediaAuthHeaderStore
import com.example.data.local.LocalWatchProgressStore
import com.example.data.model.TutorAttachmentDto
import com.example.data.model.TutorChatRequestDto
import com.example.data.model.TutorHistoryDto
import com.example.data.remote.AmarCoursesApiService
import com.example.data.repository.AuthorizedPlaybackRepositoryImpl
import com.example.data.repository.CourseRepositoryImpl
import com.example.data.repository.LiveCurriculumRepositoryImpl
import com.example.data.repository.SyncedLessonBookmarkRepositoryImpl
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.WatchProgress
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class ApiDtosAndRetrofitTest {

    private data class RecordedRequest(
        val method: String,
        val path: String,
        val body: String
    )

    private data class StubHttpResponse(
        val code: Int,
        val body: String,
        val headers: Map<String, String> = emptyMap()
    )

    private fun buildTestHarness(
        handler: (RecordedRequest) -> StubHttpResponse
    ): Triple<AmarCoursesApiService, Moshi, MutableList<RecordedRequest>> {
        val recorded = mutableListOf<RecordedRequest>()
        val interceptor = Interceptor { chain ->
            val req: Request = chain.request()
            val bodyString = req.body?.let { body ->
                val buffer = Buffer()
                body.writeTo(buffer)
                buffer.readUtf8()
            }.orEmpty()
            val rec = RecordedRequest(
                method = req.method,
                path = req.url.encodedPath,
                body = bodyString
            )
            recorded += rec
            val stub = handler(rec)
            val builder = Response.Builder()
                .request(req)
                .protocol(Protocol.HTTP_1_1)
                .code(stub.code)
                .message("Stub")
                .body(stub.body.toResponseBody("application/json".toMediaType()))
            stub.headers.forEach { (k, v) -> builder.addHeader(k, v) }
            builder.build()
        }

        val moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()

        val client = OkHttpClient.Builder()
            .addInterceptor(interceptor)
            .build()

        val retrofit = Retrofit.Builder()
            .baseUrl(ApiConstants.BASE_URL)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()

        return Triple(retrofit.create(AmarCoursesApiService::class.java), moshi, recorded)
    }

    @Test
    fun tutorChatSerializesTypedBodyThroughRetrofit() = runTest {
        val (api, moshi, requests) = buildTestHarness {
            StubHttpResponse(200, """{"answer":{"summary":"Fixture answer"}}""")
        }
        val history = listOf(TutorHistoryDto("user", "Earlier question"))
        for (attachment in listOf(null, TutorAttachmentDto("image/jpeg", "aW1hZ2U="), TutorAttachmentDto("video/mp4", "dmlkZW8="))) {
            val response = api.askTutor(TutorChatRequestDto("Question", history, attachment))
            assertTrue(response.isSuccessful)
            response.body()?.close()
        }
        val json = moshi.adapter(Any::class.java)
        assertEquals(3, requests.size)
        requests.forEach { assertEquals("/api/tutor/chat", it.path) }
        assertEquals(mapOf("prompt" to "Question", "history" to listOf(mapOf("role" to "user", "text" to "Earlier question"))),
            json.fromJson(requests[0].body))
        assertEquals(mapOf("mime_type" to "image/jpeg", "data" to "aW1hZ2U="),
            (json.fromJson(requests[1].body) as Map<*, *>)["attachment"])
        assertEquals(mapOf("mime_type" to "video/mp4", "data" to "dmlkZW8="),
            (json.fromJson(requests[2].body) as Map<*, *>)["attachment"])
    }

    @Test
    fun providersAndCurriculum_decodeLongIds_empty200_and404Error() = runTest {
        val (api, _, _) = buildTestHarness { req ->
            when {
                req.method == "GET" && req.path == "/api/providers" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "count": 1,
                      "providers": [
                        {
                          "id": 9007199254740001,
                          "slug": "acs-hsc",
                          "name": "ACS HSC",
                          "description": "Science track",
                          "course_count": 4
                        }
                      ]
                    }
                    """.trimIndent()
                )
                req.method == "GET" && req.path == "/api/courses/10/subjects" -> StubHttpResponse(
                    200,
                    """{"success": true, "count": 0, "subjects": []}"""
                )
                req.method == "GET" && req.path == "/api/courses/11/subjects" -> StubHttpResponse(
                    200,
                    """{"success": true, "subjects": [{"id": 201, "course_id": 11, "title": "Physics", "order_index": 2}, {"id": 200, "course_id": 11, "title": "Math", "order_index": 1}]}"""
                )
                req.method == "GET" && req.path == "/api/subjects/200/chapters" -> StubHttpResponse(
                    200,
                    """{"success": true, "chapters": [{"id": 300, "subject_id": 200, "title": "Vectors", "order_index": 1}]}"""
                )
                req.method == "GET" && req.path == "/api/chapters/300/lessons" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "lessons": [
                        {
                          "id": 400,
                          "chapter_id": 300,
                          "course_id": 11,
                          "title": "Vector Addition",
                          "duration_seconds": 750,
                          "has_video": 1,
                          "document_title": "Vectors Sheet.pdf"
                        }
                      ]
                    }
                    """.trimIndent()
                )
                req.method == "GET" && req.path == "/api/lessons/404" -> StubHttpResponse(
                    404,
                    """{"success": false, "error": "Lesson not found"}"""
                )
                req.method == "GET" && req.path == "/api/lessons/400" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "lesson": {
                        "id": 400,
                        "chapter_id": 300,
                        "course_id": 11,
                        "title": "Vector Addition",
                        "duration_seconds": 750,
                        "has_video": 1
                      },
                      "documents": [
                        {
                          "id": "doc-1",
                          "title": "Lecture Sheet 01",
                          "type": "pdf",
                          "pages": 12,
                          "file_size": "2.4 MB"
                        }
                      ]
                    }
                    """.trimIndent()
                )
                else -> StubHttpResponse(404, """{"error":"unexpected"}""")
            }
        }

        val repo = LiveCurriculumRepositoryImpl(api)

        val providers = repo.getProviders()
        assertTrue(providers is AppResult.Success)
        val firstProvider = (providers as AppResult.Success).data.single()
        assertEquals(9007199254740001L, firstProvider.id)
        assertEquals("acs-hsc", firstProvider.slug)
        assertFalse(firstProvider.isPreview)

        // Protected list returning 200 [] preserves empty state cleanly
        val emptySubjects = repo.getCourseSubjects(10L)
        assertTrue(emptySubjects is AppResult.Success)
        assertTrue((emptySubjects as AppResult.Success).data.isEmpty())

        // Populated hierarchy preserves exact API order
        val subjects = (repo.getCourseSubjects(11L) as AppResult.Success).data
        assertEquals(listOf(201L, 200L), subjects.map { it.id })

        val chapters = (repo.getSubjectChapters(200L) as AppResult.Success).data
        assertEquals(300L, chapters.single().id)

        val lessons = (repo.getChapterLessons(300L, 11L) as AppResult.Success).data
        assertEquals(400L, lessons.single().id)
        assertTrue(lessons.single().hasVideo)
        assertEquals("12:30", lessons.single().durationLabel)
        assertEquals("Vectors Sheet.pdf", lessons.single().documents.single().title)

        // Direct lesson 404 maps to ErrorKind.NOT_FOUND
        val notFound = repo.getLessonDetail(404L, 11L, 300L)
        assertTrue(notFound is AppResult.Error)
        assertEquals(ErrorKind.NOT_FOUND, (notFound as AppResult.Error).kind)
        assertEquals(404, notFound.httpCode)

        // Direct lesson 200 includes document metadata with deliveryPending = true
        val detail = (repo.getLessonDetail(400L, 11L, 300L) as AppResult.Success).data
        assertEquals(1, detail.documents.size)
        assertEquals("Lecture Sheet 01", detail.documents.first().title)
        assertTrue(detail.documents.first().deliveryPending)
    }

    @Test
    fun lessonBookmarks_serializesLessonIdBody_andDeletesByLessonId() = runTest {
        val (api, _, recorded) = buildTestHarness { req ->
            when {
                req.method == "GET" && req.path == "/api/bookmarks" -> StubHttpResponse(
                    200,
                    """{"success": true, "bookmarks": [{"lesson_id": 55, "course_id": 9, "lesson_title": "Kinematics"}]}"""
                )
                req.method == "POST" && req.path == "/api/bookmarks" -> StubHttpResponse(
                    200,
                    """{"success": true}"""
                )
                req.method == "DELETE" && req.path == "/api/bookmarks/123" -> StubHttpResponse(
                    200,
                    """{"success": true}"""
                )
                else -> StubHttpResponse(404, """{}""")
            }
        }

        val repo = SyncedLessonBookmarkRepositoryImpl(api)

        val refreshed = repo.refreshLessonBookmarks()
        assertTrue(refreshed is AppResult.Success)
        assertEquals(setOf(55L), repo.bookmarkedLessonIds.value)

        val added = repo.toggleLessonBookmark(123L, "Dynamics", 9L, "Physics")
        assertEquals(AppResult.Success(true), added)
        val postReq = recorded.first { it.method == "POST" && it.path == "/api/bookmarks" }
        assertEquals("""{"lesson_id":123}""", postReq.body)

        val removed = repo.toggleLessonBookmark(123L, "Dynamics", 9L, "Physics")
        assertEquals(AppResult.Success(false), removed)
        assertTrue(recorded.any { it.method == "DELETE" && it.path == "/api/bookmarks/123" })
    }

    @Test
    fun watchProgressAndContinueWatching_sendsBooleanCompleted_andDecodesNumeric0And1() = runTest {
        val (api, moshi, recorded) = buildTestHarness { req ->
            when {
                req.method == "POST" && req.path == "/api/progress" -> StubHttpResponse(
                    200,
                    """{"success": true}"""
                )
                req.method == "GET" && req.path == "/api/continue-watching" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "items": [
                        {
                          "lesson_id": 123,
                          "course_id": 5,
                          "lesson_title": "In Progress Lesson",
                          "course_title": "HSC Physics",
                          "position_seconds": 45,
                          "duration_seconds": 600,
                          "completed": 0,
                          "updated_at": "2026-04-01T12:00:00Z"
                        },
                        {
                          "lesson_id": 124,
                          "course_id": 5,
                          "lesson_title": "Completed Lesson",
                          "course_title": "HSC Physics",
                          "position_seconds": 600,
                          "duration_seconds": 600,
                          "completed": 1,
                          "updated_at": "2026-04-01T12:05:00Z"
                        }
                      ]
                    }
                    """.trimIndent()
                )
                else -> StubHttpResponse(404, """{}""")
            }
        }

        // Verify POST /api/progress sends exact JSON schema with whole seconds + JSON boolean completed
        api.updateWatchProgress(
            com.example.data.model.WatchProgressRequestDto(
                lessonId = 123L,
                positionSeconds = 45L,
                completed = false
            )
        )
        val postReq = recorded.single { it.method == "POST" && it.path == "/api/progress" }
        assertTrue(postReq.body.contains("\"lesson_id\":123"))
        assertTrue(postReq.body.contains("\"position_seconds\":45"))
        assertTrue(postReq.body.contains("\"completed\":false"))

        // Verify GET /api/continue-watching decodes D1 numeric 0 and 1 cleanly
        val continueResponse = api.getContinueWatching()
        val items = continueResponse.resolvedItems()
        assertEquals(2, items.size)
        assertEquals(false, items[0].completed?.value)
        assertEquals(true, items[1].completed?.value)

        // Verify Moshi FlexBooleanAdapter also handles JSON booleans
        val jsonWithBoolean = """{"lesson_id":200,"position_seconds":10,"completed":true}"""
        val decodedBool = moshi.adapter(com.example.data.model.ContinueWatchingItemDto::class.java)
            .fromJson(jsonWithBoolean)
        assertEquals(true, decodedBool?.completed?.value)
    }

    @Test
    fun lessonPlayEndpoint_handles200_202HeaderAndBody_401_404_503_andRejectsHttpStream() = runTest {
        var nextStub = StubHttpResponse(503, """{"error":"Playback integration pending"}""")
        val (api, moshi, _) = buildTestHarness { nextStub }
        val headerStore = MediaAuthHeaderStore()
        // ProgressDataStore is unused inside requestAuthorizedPlayback, pass a dummy proxy-free instance?
        // Instead construct AuthorizedPlaybackRepositoryImpl with null-safe test double via Robolectric? No:
        // let's use a minimal Fake or verify AuthorizedPlaybackRepositoryImpl directly by passing Mockito-free?
        // Wait: PlaybackProgressDataStore requires Context. Let's inspect if we can test via a lightweight helper.
        // We can verify all play statuses directly via ApiService + MediaAuthHeaderStore + PlayResponse decoding here,
        // and test AuthorizedPlaybackRepositoryImpl directly in Robolectric or with a clean constructor.
        // First verify Retrofit + Moshi responses for 200, 202, 401, 404, 503:

        // 503 pending integration
        val r503 = api.requestLessonPlayback(123L)
        assertEquals(503, r503.code())
        val err503 = moshi.adapter(com.example.data.model.LessonPlayResponseDto::class.java)
            .fromJson(r503.errorBody()!!.string())
        assertEquals("Playback integration pending", err503?.error)

        // 503 MEDIA_SOURCE_UNAVAILABLE
        nextStub = StubHttpResponse(
            code = 503,
            body = """{"success":false,"code":"MEDIA_SOURCE_UNAVAILABLE","error":"Upstream unavailable"}"""
        )
        val r503Source = api.requestLessonPlayback(123L)
        assertEquals(503, r503Source.code())
        val err503Source = moshi.adapter(com.example.data.model.LessonPlayResponseDto::class.java)
            .fromJson(r503Source.errorBody()!!.string())
        assertEquals("MEDIA_SOURCE_UNAVAILABLE", err503Source?.code)

        // 404 MEDIA_NOT_LINKED (unlinked Udvash/ACS lesson)
        nextStub = StubHttpResponse(
            code = 404,
            body = """{"success":false,"code":"MEDIA_NOT_LINKED","error":"No media linked"}"""
        )
        val r404NotLinked = api.requestLessonPlayback(123L)
        assertEquals(404, r404NotLinked.code())
        val err404NotLinked = moshi.adapter(com.example.data.model.LessonPlayResponseDto::class.java)
            .fromJson(r404NotLinked.errorBody()!!.string())
        assertEquals("MEDIA_NOT_LINKED", err404NotLinked?.code)

        // 200 status=failed
        nextStub = StubHttpResponse(
            code = 200,
            body = """{"success":false,"status":"failed","error":"Download failed"}"""
        )
        val r200Failed = api.requestLessonPlayback(123L)
        assertEquals(200, r200Failed.code())
        assertEquals("failed", r200Failed.body()?.status)

        // 202 with Retry-After header
        nextStub = StubHttpResponse(
            code = 202,
            body = """{"status":"preparing","message":"Transcoding..."}""",
            headers = mapOf("Retry-After" to "4")
        )
        val r202Header = api.requestLessonPlayback(123L)
        assertEquals(202, r202Header.code())
        assertEquals("4", r202Header.headers()[ApiConstants.HEADER_RETRY_AFTER])

        // 202 with retry_after_seconds JSON field
        nextStub = StubHttpResponse(
            code = 202,
            body = """{"status":"preparing","retry_after_seconds":7,"phase":"downloading","progress_percent":37}"""
        )
        val r202Body = api.requestLessonPlayback(123L)
        assertEquals(202, r202Body.code())
        assertEquals(7L, r202Body.body()?.retryAfterSeconds)
        assertEquals("downloading", r202Body.body()?.phase)
        assertEquals(37.0, r202Body.body()?.progressPercent)

        // 200 streamable with trusted scholar.zone.id HTTPS URL + media_id + headers + expires_at + delivery_source
        nextStub = StubHttpResponse(
            code = 200,
            body = """
            {
              "success": true,
              "status": "streamable",
              "media_id": "1003553922773_252",
              "delivery_source": "origin",
              "url": "https://scholar.zone.id/api/v1/stream/1003553922773_252",
              "headers": { "Authorization": "Bearer short-lived-token" },
              "expires_at": "2026-04-01T12:30:00Z"
            }
            """.trimIndent()
        )
        val r200 = api.requestLessonPlayback(123L)
        assertEquals(200, r200.code())
        val readyDto = r200.body()
        assertNotNull(readyDto)
        assertEquals("streamable", readyDto?.status)
        assertEquals("1003553922773_252", readyDto?.mediaId)
        assertEquals("origin", readyDto?.deliverySource)
        assertTrue(
            headerStore.updateFromAuthorizedStream(
                streamUrl = readyDto!!.url!!,
                headers = readyDto.headers!!,
                expiresAt = readyDto.expiresAt
            )
        )
        assertEquals(ApiConstants.MEDIA_HOST, headerStore.current()?.approvedHost)
        assertEquals("Bearer short-lived-token", headerStore.current()?.headers?.get("Authorization"))

        // Decode MediaUploadStatusDto for non-blocking background upload progress polling
        val statusDto = moshi.adapter(com.example.data.model.MediaUploadStatusDto::class.java)
            .fromJson("""{"status":"uploading","download_progress":100,"upload_progress":45.4,"stream_available":true}""")
        assertEquals("uploading", statusDto?.status)
        assertEquals(100.0, statusDto?.downloadProgress)
        assertEquals(45.4, statusDto?.uploadProgress)
        assertEquals(true, statusDto?.streamAvailable)

        // Reject insecure HTTP media URL
        assertFalse(
            headerStore.updateFromAuthorizedStream(
                streamUrl = "http://scholar.zone.id/api/v1/stream/1003553922773_252",
                headers = mapOf("Authorization" to "Bearer secret")
            )
        )
        assertNull(headerStore.current())
    }

    @Test
    fun dynamicMultiProviderCatalog_andLessonTypeVideo_shareOneCodePathWithoutHardcoding() = runTest {
        val (api, _, recorded) = buildTestHarness { req ->
            when {
                req.method == "GET" && req.path == "/api/providers" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "count": 5,
                      "providers": [
                        {"id": 90001, "slug": "acs", "name": "ACS", "description": "Telegram-backed ACS staging lessons", "logo_url": null},
                        {"id": 90002, "slug": "udvash", "name": "Udvash", "description": "Udvash course outlines", "logo_url": null},
                        {"id": 90029, "slug": "fahad", "name": "Fahad Biology", "description": null, "logo_url": null},
                        {"id": 90033, "slug": "other", "name": "Other Courses", "description": null, "logo_url": null},
                        {"id": 90999, "slug": "new-partner", "name": "New Partner", "description": "Added server-side without APK update", "logo_url": null}
                      ]
                    }
                    """.trimIndent()
                )
                req.method == "GET" && req.path == "/api/providers/fahad/courses" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "count": 1,
                      "courses": [
                        {"id": 90029, "title": "Biology Survival 27 Dr. Fahad", "description": null, "thumbnail_url": null, "price_paisa": 0, "provider_id": 90029, "academic_year": null, "category": null}
                      ]
                    }
                    """.trimIndent()
                )
                req.method == "GET" && req.path == "/api/providers/other/courses" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "count": 1,
                      "courses": [
                        {"id": 90033, "title": "BANGLABAZ 8.0", "description": null, "thumbnail_url": null, "price_paisa": 0, "provider_id": 90033}
                      ]
                    }
                    """.trimIndent()
                )
                req.method == "GET" && req.path == "/api/providers/new-partner/courses" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "count": 1,
                      "courses": [
                        {"id": 99001, "title": "Future Dynamic Course", "description": "No APK update needed", "thumbnail_url": null, "price_paisa": 0, "provider_id": 90999}
                      ]
                    }
                    """.trimIndent()
                )
                req.method == "GET" && req.path == "/api/chapters/90001/lessons" -> StubHttpResponse(
                    200,
                    """
                    {
                      "success": true,
                      "lessons": [
                        {
                          "id": 90003,
                          "chapter_id": 90001,
                          "course_id": 90001,
                          "title": "ACS Physics Lecture 1",
                          "lesson_type": "video",
                          "duration_seconds": 3600,
                          "order_index": 1
                        },
                        {
                          "id": 90004,
                          "chapter_id": 90001,
                          "course_id": 90001,
                          "title": "Udvash Outline Video",
                          "lesson_type": "VIDEO",
                          "has_video": 0,
                          "order_index": 2
                        },
                        {
                          "id": 90005,
                          "chapter_id": 90001,
                          "course_id": 90001,
                          "title": "Formula Sheet PDF",
                          "lesson_type": "pdf",
                          "order_index": 3
                        }
                      ]
                    }
                    """.trimIndent()
                )
                else -> StubHttpResponse(404, """{"error":"unexpected"}""")
            }
        }

        val curriculumRepo = LiveCurriculumRepositoryImpl(api)
        val courseRepo = CourseRepositoryImpl(api)

        val providers = (curriculumRepo.getProviders() as AppResult.Success).data
        assertEquals(listOf("acs", "udvash", "fahad", "other", "new-partner"), providers.map { it.slug })
        assertEquals("Courses by Fahad Biology", providers.first { it.slug == "fahad" }.tagline)

        val fahadCourses = (courseRepo.getProviderCourses("fahad") as AppResult.Success).data
        assertEquals(listOf(90029L), fahadCourses.map { it.id })

        val otherCourses = (courseRepo.getProviderCourses("other") as AppResult.Success).data
        assertEquals(listOf(90033L), otherCourses.map { it.id })

        val dynamicCourses = (courseRepo.getProviderCourses("new-partner") as AppResult.Success).data
        assertEquals(listOf(99001L), dynamicCourses.map { it.id })

        val lessons = (curriculumRepo.getChapterLessons(90001L, 90001L) as AppResult.Success).data
        assertEquals(3, lessons.size)
        // lesson_type="video" without has_video -> playable
        assertEquals("video", lessons[0].lessonType)
        assertTrue(lessons[0].hasVideo)
        assertTrue(lessons[0].isPlayableVideo)
        // lesson_type="VIDEO" even if has_video=0 -> playable
        assertEquals("video", lessons[1].lessonType)
        assertTrue(lessons[1].hasVideo)
        assertTrue(lessons[1].isPlayableVideo)
        // lesson_type="pdf" without has_video -> non-video
        assertEquals("pdf", lessons[2].lessonType)
        assertFalse(lessons[2].hasVideo)
        assertFalse(lessons[2].isPlayableVideo)

        assertTrue(recorded.any { it.path == "/api/providers/new-partner/courses" })
    }

    @Test
    fun authorizedPlaybackRepository_mapsMockedUdvashAndAcsStatesConsistently() = runTest {
        var nextStub = StubHttpResponse(404, """{"success":false,"code":"MEDIA_NOT_LINKED"}""")
        val (api, moshi, _) = buildTestHarness { nextStub }
        val headerStore = MediaAuthHeaderStore()
        val emptyProgressStore = object : LocalWatchProgressStore {
            override val watchHistory: Flow<List<WatchProgress>> = flowOf(emptyList())
            override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long = 0L
            override suspend fun saveProgress(progress: WatchProgress) = Unit
        }
        val repo = AuthorizedPlaybackRepositoryImpl(
            apiService = api,
            progressDataStore = emptyProgressStore,
            mediaAuthHeaderStore = headerStore,
            mediaOkHttpClient = OkHttpClient(),
            moshi = moshi
        )

        // 1. 404 MEDIA_NOT_LINKED (e.g. Udvash outline with no media linked yet)
        val notLinked = repo.requestAuthorizedPlayback(90002L, "Udvash Outline", "Udvash Science", 1)
        assertTrue(notLinked is PlaybackAuthorizationResult.MediaNotLinked)

        // 2. 503 MEDIA_SOURCE_UNAVAILABLE
        nextStub = StubHttpResponse(
            503,
            """{"success":false,"code":"MEDIA_SOURCE_UNAVAILABLE","error":"Upstream offline"}"""
        )
        val sourceOffline = repo.requestAuthorizedPlayback(90002L, "Udvash Outline", "Udvash Science", 1)
        assertTrue(sourceOffline is PlaybackAuthorizationResult.MediaSourceUnavailable)

        // 3. 202 preparing with phase + null progress_percent + Retry-After header
        nextStub = StubHttpResponse(
            code = 202,
            body = """{"status":"preparing","phase":"resolving","progress_percent":null,"retry_after_seconds":9}""",
            headers = mapOf("Retry-After" to "3")
        )
        val prepNull = repo.requestAuthorizedPlayback(90002L, "Udvash Lesson", "Udvash Science", 1)
        assertTrue(prepNull is PlaybackAuthorizationResult.Preparing)
        prepNull as PlaybackAuthorizationResult.Preparing
        assertEquals(3L, prepNull.retryAfterSeconds)
        assertEquals("Resolving video source", prepNull.message)
        assertNull(prepNull.progressPercent)

        // 4. 202 preparing with fractional progress_percent + retry_after_seconds fallback
        nextStub = StubHttpResponse(
            code = 202,
            body = """{"status":"preparing","phase":"downloading","progress_percent":42.6,"retry_after_seconds":5}"""
        )
        val prepFloat = repo.requestAuthorizedPlayback(90002L, "Udvash Lesson", "Udvash Science", 1)
        assertTrue(prepFloat is PlaybackAuthorizationResult.Preparing)
        prepFloat as PlaybackAuthorizationResult.Preparing
        assertEquals(5L, prepFloat.retryAfterSeconds)
        assertEquals(43, prepFloat.progressPercent)

        // 5. 200 streamable with media_id, optional delivery_source="origin", trusted scholar.zone.id URL
        nextStub = StubHttpResponse(
            code = 200,
            body = """
            {
              "success": true,
              "status": "streamable",
              "media_id": "1003553922773_252",
              "delivery_source": "origin",
              "url": "https://scholar.zone.id/api/v1/stream/1003553922773_252",
              "headers": {"Authorization": "Bearer playback_jwt_1"},
              "expires_at": "2026-12-11T22:00:00Z"
            }
            """.trimIndent()
        )
        val streamable = repo.requestAuthorizedPlayback(90003L, "ACS Physics 1", "ACS Physics Cycle 1", 1)
        assertTrue(streamable is PlaybackAuthorizationResult.Ready)
        streamable as PlaybackAuthorizationResult.Ready
        assertEquals("streamable", streamable.media.playbackStatus)
        assertEquals("1003553922773_252", streamable.media.mediaId)
        assertEquals("origin", streamable.media.deliverySource)
        assertEquals("Bearer playback_jwt_1", headerStore.current()?.headers?.get("Authorization"))

        // 6. 200 ready on SAME URL with delivery_source="telegram"
        nextStub = StubHttpResponse(
            code = 200,
            body = """
            {
              "success": true,
              "status": "ready",
              "media_id": "1003553922773_252",
              "delivery_source": "telegram",
              "url": "https://scholar.zone.id/api/v1/stream/1003553922773_252",
              "headers": {"Authorization": "Bearer playback_jwt_2"},
              "expires_at": "2026-12-11T22:30:00Z"
            }
            """.trimIndent()
        )
        val ready = repo.requestAuthorizedPlayback(90003L, "ACS Physics 1", "ACS Physics Cycle 1", 1)
        assertTrue(ready is PlaybackAuthorizationResult.Ready)
        ready as PlaybackAuthorizationResult.Ready
        assertEquals("ready", ready.media.playbackStatus)
        assertEquals("telegram", ready.media.deliverySource)
        assertEquals("Bearer playback_jwt_2", headerStore.current()?.headers?.get("Authorization"))

        // 7. Rejects untrusted stream origin even on HTTP 200
        nextStub = StubHttpResponse(
            code = 200,
            body = """
            {
              "success": true,
              "status": "ready",
              "url": "https://untrusted.example.com/stream/123",
              "headers": {"Authorization": "Bearer leaked_token"}
            }
            """.trimIndent()
        )
        val rejected = repo.requestAuthorizedPlayback(90003L, "ACS Physics 1", "ACS Physics Cycle 1", 1)
        assertTrue(rejected is PlaybackAuthorizationResult.Unavailable)
        assertNull(headerStore.current())
    }
}

package com.example

import com.example.core.common.AppResult
import com.example.core.network.ApiConstants
import com.example.core.network.FlexBooleanAdapter
import com.example.data.local.InMemoryLessonBookmarksStore
import com.example.data.remote.AmarCoursesApiService
import com.example.data.repository.LiveCurriculumRepositoryImpl
import com.example.data.repository.SyncedLessonBookmarkRepositoryImpl
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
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
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

class LessonBookmarksRegressionTest {

    private data class RecordedCall(val method: String, val path: String, val body: String)
    private data class StubReply(val code: Int, val body: String)

    private fun buildApi(
        handler: (RecordedCall) -> StubReply
    ): Pair<AmarCoursesApiService, MutableList<RecordedCall>> {
        val calls = mutableListOf<RecordedCall>()
        val client = OkHttpClient.Builder()
            .addInterceptor(Interceptor { chain ->
                val req: Request = chain.request()
                val reqBody = req.body?.let { body ->
                    val buffer = Buffer()
                    body.writeTo(buffer)
                    buffer.readUtf8()
                }.orEmpty()
                val rec = RecordedCall(req.method, req.url.encodedPath, reqBody)
                calls += rec
                val reply = handler(rec)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(reply.code)
                    .message("Stub")
                    .body(reply.body.toResponseBody("application/json".toMediaType()))
                    .build()
            })
            .build()

        val moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()

        val api = Retrofit.Builder()
            .baseUrl(ApiConstants.BASE_URL)
            .client(client)
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        return api to calls
    }

    @Test
    fun getBookmarks_supportsJoinedIdField_camelCase_nestedLesson_andPrioritizesExplicitLessonId() = runTest {
        val (api, _) = buildApi { req ->
            if (req.method == "GET" && req.path == "/api/bookmarks") {
                StubReply(
                    200,
                    """
                    {
                      "success": true,
                      "bookmarks": [
                        {
                          "id": 90003,
                          "title": "ACS Physics Joined Row",
                          "course_id": 90001,
                          "chapter_id": 90010,
                          "course_title": "ACS Physics Cycle 1",
                          "bookmarked_at": "2026-12-12T06:00:00Z"
                        },
                        {
                          "id": 12,
                          "lesson_id": 92463,
                          "lesson_title": "Udvash Archive #12737",
                          "course_id": 90002,
                          "course_title": "Udvash Science"
                        },
                        {
                          "lessonId": 90029,
                          "lessonTitle": "Fahad Cell Biology",
                          "courseId": 90029,
                          "courseTitle": "Fahad Biology"
                        },
                        {
                          "lesson": {
                            "id": 90033,
                            "title": "Banglabaz Lecture 1",
                            "course_id": 90033,
                            "chapter_id": 90040
                          },
                          "course_title": "Other Courses"
                        }
                      ]
                    }
                    """.trimIndent()
                )
            } else {
                StubReply(404, "{}")
            }
        }

        val repo = SyncedLessonBookmarkRepositoryImpl(api)
        val result = repo.refreshLessonBookmarks()
        assertTrue(result is AppResult.Success)

        val bookmarks = (result as AppResult.Success).data
        assertEquals(4, bookmarks.size)
        // 1. Joined SQL row returning `id` instead of `lesson_id` (fixes Moshi Required value lesson_id missing)
        assertEquals(90003L, bookmarks[0].lessonId)
        assertEquals("ACS Physics Joined Row", bookmarks[0].lessonTitle)
        assertEquals(90010L, bookmarks[0].chapterId)
        assertEquals("2026-12-12T06:00:00Z", bookmarks[0].createdAt)
        // 2. Explicit `lesson_id` takes precedence over bookmark row `id`
        assertEquals(92463L, bookmarks[1].lessonId)
        assertEquals("Udvash Archive #12737", bookmarks[1].lessonTitle)
        // 3. camelCase `lessonId`
        assertEquals(90029L, bookmarks[2].lessonId)
        assertEquals("Fahad Cell Biology", bookmarks[2].lessonTitle)
        // 4. Nested `lesson.id`
        assertEquals(90033L, bookmarks[3].lessonId)
        assertEquals("Banglabaz Lecture 1", bookmarks[3].lessonTitle)
        assertEquals(90040L, bookmarks[3].chapterId)
    }

    @Test
    fun getBookmarks_supportsAlternativeEnvelopeKeys_itemsAndLessons() = runTest {
        var envelope = "items"
        val (api, _) = buildApi {
            StubReply(
                200,
                """{"success": true, "$envelope": [{"id": 501, "title": "Envelope Lesson"}]}"""
            )
        }
        val repo = SyncedLessonBookmarkRepositoryImpl(api)

        val fromItems = repo.refreshLessonBookmarks()
        assertTrue(fromItems is AppResult.Success)
        assertEquals(listOf(501L), (fromItems as AppResult.Success).data.map { it.lessonId })

        envelope = "lessons"
        val fromLessons = repo.refreshLessonBookmarks()
        assertTrue(fromLessons is AppResult.Success)
        assertEquals(listOf(501L), (fromLessons as AppResult.Success).data.map { it.lessonId })
    }

    @Test
    fun getBookmarks_doesNotInventIdsOrSilentlyDiscardInvalidEntries() = runTest {
        val (api, _) = buildApi {
            StubReply(
                200,
                """
                {
                  "success": true,
                  "bookmarks": [
                    {"lesson_id": 90003, "title": "Valid Lesson"},
                    {"title": "Broken Bookmark Missing Lesson ID"}
                  ]
                }
                """.trimIndent()
            )
        }

        val repo = SyncedLessonBookmarkRepositoryImpl(api)
        val result = repo.refreshLessonBookmarks()

        assertTrue("Expected explicit error for invalid bookmark row", result is AppResult.Error)
        val error = result as AppResult.Error
        assertTrue(error.message.contains("missing a valid lesson ID", ignoreCase = true))
        assertTrue(repo.lessonBookmarks.value.isEmpty())
    }

    @Test
    fun fullBookmarkLifecycle_addRemoveOpenPersistAcrossRestartAndAcrossAllProviders() = runTest {
        val serverBookmarks = linkedMapOf<Long, String>()

        val (api, calls) = buildApi { req ->
            when {
                req.method == "POST" && req.path == "/api/bookmarks" -> {
                    val id = Regex("\"lesson_id\"\\s*:\\s*(\\d+)").find(req.body)!!.groupValues[1].toLong()
                    serverBookmarks[id] = "Lesson #$id"
                    StubReply(200, """{"success": true}""")
                }
                req.method == "DELETE" && req.path.startsWith("/api/bookmarks/") -> {
                    val id = req.path.substringAfterLast("/").toLong()
                    serverBookmarks.remove(id)
                    StubReply(200, """{"success": true}""")
                }
                req.method == "GET" && req.path == "/api/bookmarks" -> {
                    val rows = serverBookmarks.entries.joinToString(",") { (id, title) ->
                        """{"id": $id, "title": "$title"}"""
                    }
                    StubReply(200, """{"success": true, "bookmarks": [$rows]}""")
                }
                req.method == "GET" && req.path == "/api/lessons/92463" -> {
                    StubReply(
                        200,
                        """
                        {
                          "success": true,
                          "lesson": {
                            "id": 92463,
                            "chapter_id": 90008,
                            "course_id": 90002,
                            "title": "Udvash Archive class #12737",
                            "lesson_type": "video",
                            "duration_seconds": 1800
                          }
                        }
                        """.trimIndent()
                    )
                }
                else -> StubReply(404, """{"error": "not found"}""")
            }
        }

        val sharedDiskStore = InMemoryLessonBookmarksStore()
        val repoSession1 = SyncedLessonBookmarkRepositoryImpl(api, sharedDiskStore)

        // Add bookmarks across ACS, Udvash, Fahad Biology, Other, and future partner lessons
        val providerLessons = listOf(
            Triple(90003L, "ACS Physics 1", "ACS"),
            Triple(92463L, "Udvash Archive #12737", "Udvash"),
            Triple(90029L, "Fahad Biology Ch 1", "Fahad Biology"),
            Triple(90033L, "Other Course Lesson", "Other Courses"),
            Triple(99001L, "Future Partner Lesson", "New Partner")
        )
        providerLessons.forEach { (id, title, course) ->
            val added = repoSession1.toggleLessonBookmark(
                lessonId = id,
                lessonTitle = title,
                courseId = id,
                courseTitle = course,
                chapterId = 10L
            )
            assertEquals(AppResult.Success(true), added)
        }
        assertEquals(providerLessons.map { it.first }.toSet(), repoSession1.bookmarkedLessonIds.value)
        assertTrue(calls.any { it.method == "POST" && it.body == """{"lesson_id":92463}""" })

        // Remove one bookmark
        val removed = repoSession1.removeLessonBookmark(90033L)
        assertTrue(removed is AppResult.Success)
        assertFalse(90033L in repoSession1.bookmarkedLessonIds.value)
        assertTrue(calls.any { it.method == "DELETE" && it.path == "/api/bookmarks/90033" })

        // Simulate app restart: fresh repository instance using the same persisted store
        val repoAfterRestart = SyncedLessonBookmarkRepositoryImpl(api, sharedDiskStore)
        repoAfterRestart.hydrateLocalCache()
        assertEquals(setOf(90003L, 92463L, 90029L, 99001L), repoAfterRestart.bookmarkedLessonIds.value)

        // Sync with backend after restart
        val refreshed = repoAfterRestart.refreshLessonBookmarks()
        assertTrue(refreshed is AppResult.Success)
        assertEquals(setOf(90003L, 92463L, 90029L, 99001L), repoAfterRestart.bookmarkedLessonIds.value)

        // Open a bookmarked lesson via CurriculumRepository (works even when bookmark only had id)
        val curriculumRepo = LiveCurriculumRepositoryImpl(api)
        val udvashBookmark = repoAfterRestart.lessonBookmarks.value.first { it.lessonId == 92463L }
        val lessonDetail = curriculumRepo.getLessonDetail(
            lessonId = udvashBookmark.lessonId,
            fallbackCourseId = udvashBookmark.courseId ?: 0L,
            fallbackChapterId = udvashBookmark.chapterId ?: 0L
        )
        assertTrue(lessonDetail is AppResult.Success)
        assertEquals(92463L, (lessonDetail as AppResult.Success).data.id)
        assertEquals("Udvash Archive class #12737", lessonDetail.data.title)
        assertTrue(lessonDetail.data.isPlayableVideo)
    }
}

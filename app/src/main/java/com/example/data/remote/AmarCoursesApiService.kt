package com.example.data.remote

import com.example.data.model.TutorAppTicketDto
import com.example.data.model.TutorChatRequestDto
import com.example.data.model.BookmarkLessonRequestDto
import com.example.data.model.BookmarkMutationResponseDto
import com.example.data.model.BookmarksResponseDto
import com.example.data.model.CatalogStructureResponseDto
import com.example.data.model.ChaptersResponseDto
import com.example.data.model.ContinueWatchingResponseDto
import com.example.data.model.CourseDetailsResponseDto
import com.example.data.model.CourseLessonsResponseDto
import com.example.data.model.CourseStructureResponseDto
import com.example.data.model.CoursesListResponseDto
import com.example.data.model.GoogleAuthRequestDto
import com.example.data.model.GoogleAuthResponseDto
import com.example.data.model.LessonDetailResponseDto
import com.example.data.model.LessonMaterialsResponseDto
import com.example.data.model.YouTubePlaybackDto
import com.example.data.model.LessonPlayResponseDto
import com.example.data.model.LessonsResponseDto
import com.example.data.model.LogoutResponseDto
import com.example.data.model.McqAnswerRequestDto
import com.example.data.model.McqAnswerResponseDto
import com.example.data.model.McqCatalogResponseDto
import com.example.data.model.McqQuestionsResponseDto
import com.example.data.model.MeResponseDto
import com.example.data.model.MyCoursesResponseDto
import com.example.data.model.OfflineCapabilitiesResponseDto
import com.example.data.model.OfflineEligibilityResponseDto
import com.example.data.model.OfflineGrantRequestDto
import com.example.data.model.OfflineGrantResponseDto
import com.example.data.model.OfflineRecheckRequestDto
import com.example.data.model.OfflineRecheckResponseDto
import com.example.data.model.ProvidersResponseDto
import com.example.data.model.SubjectsResponseDto
import com.example.data.model.WatchProgressMutationResponseDto
import com.example.data.model.WatchProgressRequestDto
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST
import retrofit2.http.Path
import retrofit2.http.Query

interface AmarCoursesApiService {

    @POST("api/auth/google")
    suspend fun authenticateWithGoogle(
        @Body request: GoogleAuthRequestDto
    ): GoogleAuthResponseDto

    @POST("api/app/beta/join")
    suspend fun joinBeta(): com.example.data.model.BetaPreferenceDto

    @POST("api/app/beta/leave")
    suspend fun leaveBeta(): com.example.data.model.BetaPreferenceDto

    @POST("api/profile/avatar")
    suspend fun setAvatar(@Body selection: com.example.data.model.AvatarSelectionDto): MeResponseDto

    @GET("api/auth/me")
    suspend fun getMe(): MeResponseDto

    @GET("api/app/updates?platform=android")
    suspend fun managedUpdate(
        @Query("version_code") versionCode: Int,
        @Query("sdk") sdk: Int
    ): com.example.core.update.ManagedUpdateDto

    @POST("api/app/bug-reports")
    suspend fun submitBugReport(@Body report: com.example.core.update.AppBugReportDto): retrofit2.Response<Unit>

    @retrofit2.http.Streaming
    @GET("api/lessons/{id}/thumbnail")
    suspend fun lessonThumbnail(@Path("id") id: Long): okhttp3.ResponseBody

    @POST("api/auth/logout")
    suspend fun logout(): Response<LogoutResponseDto>

    @GET("api/catalog/structure")
    suspend fun getCatalogStructure(): CatalogStructureResponseDto

    @GET("api/courses/{courseId}/structure")
    suspend fun getCourseStructure(
        @Path("courseId") courseId: Long
    ): CourseStructureResponseDto

    @GET("api/courses/{courseId}/lessons")
    suspend fun getCourseLessons(
        @Path("courseId") courseId: Long,
        @Query("offset") offset: Int = 0,
        @Query("unassigned") unassigned: Int? = null
    ): CourseLessonsResponseDto

    @GET("api/providers")
    suspend fun getProviders(): ProvidersResponseDto

    @GET("api/providers/{slug}/courses")
    suspend fun getProviderCourses(
        @Path("slug") slug: String
    ): CoursesListResponseDto

    @GET("api/courses")
    suspend fun getPublicCourses(): CoursesListResponseDto

    @GET("api/courses/{id}")
    suspend fun getCourseDetails(
        @Path("id") courseId: Long
    ): CourseDetailsResponseDto

    @GET("api/my-courses")
    suspend fun getMyCourses(): MyCoursesResponseDto

    @GET("api/courses/{courseId}/subjects")
    suspend fun getCourseSubjects(
        @Path("courseId") courseId: Long
    ): SubjectsResponseDto

    @GET("api/subjects/{subjectId}/chapters")
    suspend fun getSubjectChapters(
        @Path("subjectId") subjectId: Long
    ): ChaptersResponseDto

    @GET("api/chapters/{chapterId}/lessons")
    suspend fun getChapterLessons(
        @Path("chapterId") chapterId: Long
    ): LessonsResponseDto

    @GET("api/lessons/{lessonId}")
    suspend fun getLessonDetail(
        @Path("lessonId") lessonId: Long
    ): LessonDetailResponseDto

    @GET("api/lessons/{lessonId}/materials")
    suspend fun getLessonMaterials(
        @Path("lessonId") lessonId: Long
    ): Response<LessonMaterialsResponseDto>

    @POST("api/tutor/app-ticket")
    suspend fun tutorAppTicket(): TutorAppTicketDto

    @POST("api/tutor/chat")
    suspend fun askTutor(@Body payload: TutorChatRequestDto): Response<okhttp3.ResponseBody>

    @GET("api/lessons/{lessonId}/youtube")
    suspend fun getYouTubePlayback(@Path("lessonId") lessonId: Long): Response<YouTubePlaybackDto>

    @GET("api/bookmarks")
    suspend fun getLessonBookmarks(): BookmarksResponseDto

    @POST("api/bookmarks")
    suspend fun addLessonBookmark(
        @Body request: BookmarkLessonRequestDto
    ): BookmarkMutationResponseDto

    @DELETE("api/bookmarks/{lessonId}")
    suspend fun removeLessonBookmark(
        @Path("lessonId") lessonId: Long
    ): BookmarkMutationResponseDto

    @POST("api/progress")
    suspend fun updateWatchProgress(
        @Body request: WatchProgressRequestDto
    ): WatchProgressMutationResponseDto

    @GET("api/continue-watching")
    suspend fun getContinueWatching(): ContinueWatchingResponseDto

    @POST("api/lessons/{lessonId}/play")
    suspend fun requestLessonPlayback(
        @Path("lessonId") lessonId: Long,
        @Query("mode") mode: String? = null
    ): Response<LessonPlayResponseDto>

    @GET("api/mcq/catalog")
    suspend fun getMcqCatalog(
        @Query("subject") subject: String? = null,
        @Query("chapter") chapter: String? = null
    ): McqCatalogResponseDto

    @GET("api/mcq/questions")
    suspend fun getMcqQuestions(
        @Query("subject") subject: String? = null,
        @Query("chapter") chapter: String? = null,
        @Query("topic") topic: String? = null,
        @Query("exam_type") examType: String? = null,
        @Query("board") board: String? = null,
        @Query("year") year: Int? = null,
        @Query("tag") tag: String? = null,
        @Query("limit") limit: Int? = null,
        @Query("after") after: String? = null
    ): McqQuestionsResponseDto

    @POST("api/mcq/questions/{id}/answer")
    suspend fun submitMcqAnswer(
        @Path("id") questionId: String,
        @Body request: McqAnswerRequestDto
    ): McqAnswerResponseDto

    @GET("api/offline/capabilities")
    suspend fun getOfflineCapabilities(): Response<OfflineCapabilitiesResponseDto>

    @GET("api/lessons/{lessonId}/offline/eligibility")
    suspend fun getLessonOfflineEligibility(
        @Path("lessonId") lessonId: Long
    ): Response<OfflineEligibilityResponseDto>

    @POST("api/lessons/{lessonId}/offline/grant")
    suspend fun requestLessonOfflineGrant(
        @Path("lessonId") lessonId: Long,
        @Body request: OfflineGrantRequestDto
    ): Response<OfflineGrantResponseDto>

    @POST("api/lessons/{lessonId}/offline/recheck")
    suspend fun recheckLessonOfflineGrant(
        @Path("lessonId") lessonId: Long,
        @Body request: OfflineRecheckRequestDto
    ): Response<OfflineRecheckResponseDto>

    @GET("health")
    suspend fun checkHealth(): Response<ResponseBody>
}

package com.example.domain.repository

import com.example.core.common.AppResult
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AuthSession
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Chapter
import com.example.domain.model.Course
import com.example.domain.model.CourseLessonsPage
import com.example.domain.model.CourseStructure
import com.example.domain.model.DownloadedSheetFile
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.HealthStatus
import com.example.domain.model.LessonBookmark
import com.example.domain.model.LessonMaterialDocument
import com.example.domain.model.LessonMaterialsResult
import com.example.domain.model.McqAnswerFeedback
import com.example.domain.model.McqCatalog
import com.example.domain.model.McqFilterSelection
import com.example.domain.model.McqQuestionsPage
import com.example.domain.model.MediaUploadStatus
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.ProviderCategory
import com.example.domain.model.SheetDownloadState
import com.example.domain.model.Subject
import com.example.domain.model.SubjectOutlineResult
import com.example.domain.model.User
import com.example.domain.model.VideoLesson
import com.example.domain.model.WatchProgress
import com.example.domain.model.buildSubjectContentTree
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

interface AuthRepository {
    suspend fun refreshProfile() = Unit
    suspend fun setBetaEnrollment(enrolled: Boolean): AppResult<User> = AppResult.Error("Beta enrollment is unavailable.")
    suspend fun setAvatar(avatarId: String?): AppResult<User> = AppResult.Error("Profile pictures are unavailable.")

    val currentUser: Flow<User?>
    val isAuthenticated: Flow<Boolean>
    suspend fun hasStoredSession(): Boolean
    suspend fun validateSession(): AppResult<User>
    suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession>
    suspend fun logout(): AppResult<Unit>
    suspend fun clearLocalSession()
}

interface CourseRepository {
    suspend fun getPublicCourses(): AppResult<List<Course>>
    suspend fun getProviderCourses(slug: String): AppResult<List<Course>>
    suspend fun getCourseDetails(courseId: Long): AppResult<Course>
    suspend fun getMyCourses(): AppResult<List<EnrolledCourse>>
}

interface HealthRepository {
    suspend fun checkHealth(): AppResult<HealthStatus>
}

interface CurriculumRepository {
    suspend fun getCatalogStructure(): AppResult<CatalogStructure>
    suspend fun getCachedCatalogStructure(): CatalogStructure? = null
    suspend fun saveCatalogStructure(structure: CatalogStructure) {}
    suspend fun getCourseStructure(courseId: Long): AppResult<CourseStructure>
    suspend fun getCourseLessons(
        courseId: Long,
        offset: Int = 0,
        unassignedOnly: Boolean = false
    ): AppResult<CourseLessonsPage>
    suspend fun getProviders(): AppResult<List<ProviderCategory>>
    suspend fun getCourseSubjects(courseId: Long): AppResult<List<Subject>>
    suspend fun getSubjectChapters(subjectId: Long): AppResult<List<Chapter>>
    suspend fun getSubjectOutline(subjectId: Long): AppResult<SubjectOutlineResult> {
        return when (val result = getSubjectChapters(subjectId)) {
            is AppResult.Success -> AppResult.Success(
                SubjectOutlineResult(
                    tree = buildSubjectContentTree(result.data),
                    chapters = result.data,
                    hasOutline = false
                )
            )
            is AppResult.Error -> result
        }
    }
    suspend fun getChapterLessons(chapterId: Long, courseId: Long): AppResult<List<VideoLesson>>
    suspend fun getLessonDetail(
        lessonId: Long,
        fallbackCourseId: Long = 0L,
        fallbackChapterId: Long = 0L
    ): AppResult<VideoLesson>
}

interface PlaybackRepository {
    suspend fun requestAuthorizedPlayback(
        lessonId: Long,
        lessonTitle: String,
        courseTitle: String,
        generation: Int = 1
    ): PlaybackAuthorizationResult

    suspend fun requestServerPlayback(
        lessonId: Long, lessonTitle: String, courseTitle: String, generation: Int, mode: String?
    ): PlaybackAuthorizationResult = requestAuthorizedPlayback(lessonId, lessonTitle, courseTitle, generation)

    fun resolveSamplePreviewMedia(
        previewKey: String,
        lessonTitle: String,
        courseTitle: String
    ): PlaybackMedia

    suspend fun fetchMediaUploadStatus(mediaId: String): MediaUploadStatus? = null

    fun observeWatchHistory(): Flow<List<WatchProgress>>
    suspend fun fetchContinueWatching(): AppResult<List<WatchProgress>>
    suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String? = null): Long
    suspend fun saveLocalWatchProgress(progress: WatchProgress)
    suspend fun syncWatchProgress(
        lessonId: Long,
        positionSeconds: Long,
        completed: Boolean
    ): AppResult<Unit>
}

/**
 * Local device-only course favorites repository.
 * Strictly separate from synced lesson bookmarks — never uploads course IDs to /api/bookmarks.
 */
interface BookmarkRepository {
    fun observeBookmarkedCourseIds(): Flow<Set<Long>>
    suspend fun toggleBookmark(courseId: Long)
}

/**
 * Synced lesson bookmarks backed by GET/POST /api/bookmarks and DELETE /api/bookmarks/{lessonId}.
 */
interface LessonBookmarkRepository {
    val lessonBookmarks: StateFlow<List<LessonBookmark>>
    val bookmarkedLessonIds: StateFlow<Set<Long>>
    suspend fun hydrateLocalCache()
    suspend fun refreshLessonBookmarks(): AppResult<List<LessonBookmark>>
    suspend fun toggleLessonBookmark(
        lessonId: Long,
        lessonTitle: String = "",
        courseId: Long? = null,
        courseTitle: String = "",
        chapterId: Long? = null
    ): AppResult<Boolean>
    suspend fun removeLessonBookmark(lessonId: Long): AppResult<Unit>
    suspend fun clearLocalCache()
}

interface UserPreferencesRepository {
    val themeMode: Flow<AppThemeMode>
    val accent: Flow<com.example.domain.model.AppAccent>
    val language: Flow<AppLanguage>
    suspend fun setThemeMode(mode: AppThemeMode)
    suspend fun setAccent(accent: com.example.domain.model.AppAccent)
    suspend fun setLanguage(language: AppLanguage)
}

interface McqRepository {
    suspend fun getCatalog(
        subject: String? = null,
        chapter: String? = null
    ): AppResult<McqCatalog>

    suspend fun getQuestions(
        filters: McqFilterSelection,
        limit: Int = 10,
        after: String? = null
    ): AppResult<McqQuestionsPage>

    suspend fun submitAnswer(
        questionId: String,
        choiceIndex: Int
    ): AppResult<McqAnswerFeedback>
}

interface LessonMaterialsRepository {
    suspend fun getYouTubeVideoId(lessonId: Long): String? = null
    val sheetDownloads: StateFlow<Map<String, SheetDownloadState>>
    suspend fun getLessonMaterials(
        lessonId: Long,
        isAdminUser: Boolean
    ): LessonMaterialsResult

    suspend fun downloadLectureSheet(
        document: LessonMaterialDocument
    ): Result<DownloadedSheetFile>

    suspend fun setActiveAccount(userId: String?)
    suspend fun clearAccountData(userId: String? = null)
    fun cancelActiveDownloads()
}

interface LectureSheetOpener {
    fun openDownloadedSheet(file: File, mimeType: String?): Boolean
    fun openYouTubeUrl(url: String): Boolean
}

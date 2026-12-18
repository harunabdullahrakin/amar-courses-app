package com.example.data.model

import com.example.core.network.FlexBool
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Chapter
import com.example.domain.model.Course
import com.example.domain.model.CourseLessonsPage
import com.example.domain.model.CourseStructure
import com.example.domain.model.DocumentType
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.LessonBookmark
import com.example.domain.model.NextLessonRef
import com.example.domain.model.ProviderCategory
import com.example.domain.model.StudyDocument
import com.example.domain.model.Subject
import com.example.domain.model.SubjectTreeNode
import com.example.domain.model.User
import com.example.domain.model.VideoLesson
import com.example.domain.model.WatchProgress
import com.example.domain.model.collectOutlineLessonCounts
import com.example.domain.model.countSubjectTreeChapters
import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.time.Instant
import java.util.Locale

@JsonClass(generateAdapter = true)
data class TutorAppTicketDto(val ticket: String)

@JsonClass(generateAdapter = true)
data class TutorChatRequestDto(
    val prompt: String,
    val history: List<TutorHistoryDto>,
    val attachment: TutorAttachmentDto? = null
)

@JsonClass(generateAdapter = true)
data class TutorHistoryDto(val role: String, val text: String)

@JsonClass(generateAdapter = true)
data class TutorAttachmentDto(@Json(name = "mime_type") val mimeType: String, val data: String)

@JsonClass(generateAdapter = true)
data class GoogleAuthRequestDto(
    @Json(name = "id_token") val idToken: String
)

@JsonClass(generateAdapter = true)
data class UserDto(
    @Json(name = "id") val id: String,
    @Json(name = "name") val name: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "role") val role: String? = null,
    @Json(name = "avatar_id") val avatarId: String? = null,
    @Json(name = "beta_enrolled") val betaEnrolled: Boolean = false
)

@JsonClass(generateAdapter = true)
data class AvatarSelectionDto(@Json(name = "avatar_id") val avatarId: String?)

@JsonClass(generateAdapter = true)
data class BetaPreferenceDto(@Json(name = "preferred_channel") val preferredChannel: String)

@JsonClass(generateAdapter = true)
data class GoogleAuthResponseDto(
    @Json(name = "success") val success: Boolean = false,
    @Json(name = "token") val token: String? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    @Json(name = "user") val user: UserDto? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

/**
 * Flexible DTO for GET /api/auth/me supporting either `{ "success": true, "user": {...} }`
 * or top-level user properties.
 */
@JsonClass(generateAdapter = true)
data class MeResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "user") val user: UserDto? = null,
    @Json(name = "id") val id: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "email") val email: String? = null,
    @Json(name = "role") val role: String? = null
)

@JsonClass(generateAdapter = true)
data class LogoutResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class ProviderDto(
    @Json(name = "id") val id: Long,
    @Json(name = "slug") val slug: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "bangla_name") val banglaName: String? = null,
    @Json(name = "name_bn") val nameBn: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "logo_url") val logoUrl: String? = null,
    @Json(name = "course_count") val courseCount: Int? = null,
    @Json(name = "sort_order") val sortOrder: Int? = null,
    @Json(name = "order_index") val orderIndex: Int? = null,
    @Json(name = "courses") val courses: List<CourseDto>? = null
)

@JsonClass(generateAdapter = true)
data class ProvidersResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "providers") val providers: List<ProviderDto>? = null
)

@JsonClass(generateAdapter = true)
data class CatalogStructureResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "providers") val providers: List<ProviderDto>? = null,
    @Json(name = "unassigned_courses") val unassignedCourses: List<CourseDto>? = null
)

@JsonClass(generateAdapter = true)
data class CourseDto(
    @Json(name = "id") val id: Long,
    @Json(name = "title") val title: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "thumbnail_url") val thumbnailUrl: String? = null,
    @Json(name = "price_paisa") val pricePaisa: Long? = null,
    @Json(name = "provider_id") val providerId: Long? = null,
    @Json(name = "provider_slug") val providerSlug: String? = null,
    @Json(name = "sort_order") val sortOrder: Int? = null,
    @Json(name = "order_index") val orderIndex: Int? = null,
    @Json(name = "academic_year") val academicYear: String? = null,
    @Json(name = "archive_year") val archiveYear: String? = null,
    @Json(name = "year") val year: String? = null,
    @Json(name = "category") val category: String? = null,
    @Json(name = "is_archived") val isArchived: FlexBool? = null,
    @Json(name = "unassigned_lessons_count") val unassignedLessonsCount: Int? = null
)

@JsonClass(generateAdapter = true)
data class CoursesListResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "provider") val provider: ProviderDto? = null,
    @Json(name = "courses") val courses: List<CourseDto>? = null
)

@JsonClass(generateAdapter = true)
data class CourseDetailsResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "course") val course: CourseDto? = null
)

@JsonClass(generateAdapter = true)
data class EnrolledCourseDto(
    @Json(name = "id") val id: Long,
    @Json(name = "title") val title: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "thumbnail_url") val thumbnailUrl: String? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    @Json(name = "academic_year") val academicYear: String? = null,
    @Json(name = "archive_year") val archiveYear: String? = null,
    @Json(name = "year") val year: String? = null,
    @Json(name = "category") val category: String? = null,
    @Json(name = "is_archived") val isArchived: FlexBool? = null
)

@JsonClass(generateAdapter = true)
data class MyCoursesResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "courses") val courses: List<EnrolledCourseDto>? = null
)

@JsonClass(generateAdapter = true)
data class OutlineNodeDto(
    @Json(name = "kind") val kind: String? = null,
    @Json(name = "id") val id: Long? = null,
    @Json(name = "chapter_id") val chapterId: Long? = null,
    @Json(name = "subject_id") val subjectId: Long? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "path") val path: List<String>? = null,
    @Json(name = "children") val children: List<OutlineNodeDto>? = null,
    @Json(name = "published") val published: FlexBool? = null,
    @Json(name = "is_published") val isPublished: FlexBool? = null,
    @Json(name = "lesson_count") val lessonCount: Int? = null,
    @Json(name = "order_index") val orderIndex: Int? = null,
    @Json(name = "sort_order") val sortOrder: Int? = null,
    @Json(name = "position") val position: Int? = null
)

@JsonClass(generateAdapter = true)
data class SubjectDto(
    @Json(name = "id") val id: Long,
    @Json(name = "course_id") val courseId: Long? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "order_index") val orderIndex: Int? = null,
    @Json(name = "sort_order") val sortOrder: Int? = null,
    @Json(name = "position") val position: Int? = null,
    @Json(name = "chapter_count") val chapterCount: Int? = null,
    @Json(name = "lesson_count") val lessonCount: Int? = null,
    @Json(name = "chapters") val chapters: List<ChapterDto>? = null,
    @Json(name = "outline") val outline: List<OutlineNodeDto>? = null
)

@JsonClass(generateAdapter = true)
data class SubjectsResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "subjects") val subjects: List<SubjectDto>? = null
)

@JsonClass(generateAdapter = true)
data class CourseStructureResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "course") val course: CourseDto? = null,
    @Json(name = "subjects") val subjects: List<SubjectDto>? = null,
    @Json(name = "chapters") val chapters: List<ChapterDto>? = null,
    @Json(name = "outline") val outline: List<OutlineNodeDto>? = null,
    @Json(name = "unassigned_lessons_count") val unassignedLessonsCount: Int? = null,
    @Json(name = "direct_lessons_count") val directLessonsCount: Int? = null,
    @Json(name = "has_unassigned_lessons") val hasUnassignedLessons: FlexBool? = null,
    @Json(name = "all_lessons_count") val allLessonsCount: Int? = null,
    @Json(name = "total_lessons") val totalLessons: Int? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "code") val code: String? = null
)

@JsonClass(generateAdapter = true)
data class ChapterDto(
    @Json(name = "id") val id: Long,
    @Json(name = "subject_id") val subjectId: Long? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "order_index") val orderIndex: Int? = null,
    @Json(name = "sort_order") val sortOrder: Int? = null,
    @Json(name = "position") val position: Int? = null,
    @Json(name = "lesson_count") val lessonCount: Int? = null,
    @Json(name = "section_path") val sectionPath: List<String>? = null,
    @Json(name = "section_title") val sectionTitle: String? = null,
    @Json(name = "published") val published: FlexBool? = null,
    @Json(name = "is_published") val isPublished: FlexBool? = null
)

@JsonClass(generateAdapter = true)
data class ChaptersResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "chapters") val chapters: List<ChapterDto>? = null,
    @Json(name = "outline") val outline: List<OutlineNodeDto>? = null
)

@JsonClass(generateAdapter = true)
data class LessonDocumentDto(
    @Json(name = "id") val id: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "file_name") val fileName: String? = null,
    @Json(name = "type") val type: String? = null,
    @Json(name = "mime_type") val mimeType: String? = null,
    @Json(name = "pages") val pages: Int? = null,
    @Json(name = "file_size") val fileSize: String? = null,
    @Json(name = "summary") val summary: String? = null
)

@JsonClass(generateAdapter = true)
data class NextLessonDto(
    @Json(name = "id") val id: Long? = null,
    @Json(name = "lesson_id") val lessonId: Long? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "course_id") val courseId: Long? = null,
    @Json(name = "chapter_id") val chapterId: Long? = null
)

@JsonClass(generateAdapter = true)
data class LessonDto(
    @Json(name = "id") val id: Long,
    @Json(name = "chapter_id") val chapterId: Long? = null,
    @Json(name = "course_id") val courseId: Long? = null,
    @Json(name = "subject_id") val subjectId: Long? = null,
    @Json(name = "subject_title") val subjectTitle: String? = null,
    @Json(name = "chapter_title") val chapterTitle: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "description") val description: String? = null,
    @Json(name = "duration_seconds") val durationSeconds: Long? = null,
    @Json(name = "duration") val duration: Long? = null,
    @Json(name = "order_index") val orderIndex: Int? = null,
    @Json(name = "sort_order") val sortOrder: Int? = null,
    @Json(name = "position") val position: Int? = null,
    @Json(name = "lesson_type") val lessonType: String? = null,
    @Json(name = "has_video") val hasVideo: FlexBool? = null,
    @Json(name = "document_title") val documentTitle: String? = null,
    @Json(name = "lecture_sheet_title") val lectureSheetTitle: String? = null,
    @Json(name = "pdf_title") val pdfTitle: String? = null,
    @Json(name = "file_name") val fileName: String? = null,
    @Json(name = "file_size") val fileSize: String? = null,
    @Json(name = "documents") val documents: List<LessonDocumentDto>? = null,
    @Json(name = "next_lesson") val nextLesson: NextLessonDto? = null
)

@JsonClass(generateAdapter = true)
data class LessonsResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "lessons") val lessons: List<LessonDto>? = null
)

@JsonClass(generateAdapter = true)
data class CourseLessonsResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "lessons") val lessons: List<LessonDto>? = null,
    @Json(name = "items") val items: List<LessonDto>? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "total") val total: Int? = null,
    @Json(name = "limit") val limit: Int? = null,
    @Json(name = "offset") val offset: Int? = null,
    @Json(name = "has_more") val hasMore: FlexBool? = null,
    @Json(name = "next_offset") val nextOffset: Int? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "code") val code: String? = null
)

@JsonClass(generateAdapter = true)
data class LessonDetailResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "lesson") val lesson: LessonDto? = null,
    @Json(name = "documents") val documents: List<LessonDocumentDto>? = null,
    @Json(name = "next_lesson") val nextLesson: NextLessonDto? = null,
    val playlist: List<NextLessonDto>? = null
)

@JsonClass(generateAdapter = true)
data class BookmarkLessonRequestDto(
    @Json(name = "lesson_id") val lessonId: Long
)

@JsonClass(generateAdapter = true)
data class LessonBookmarkDto(
    @Json(name = "lesson_id") val lessonId: Long? = null,
    @Json(name = "lessonId") val lessonIdCamel: Long? = null,
    @Json(name = "id") val id: Long? = null,
    @Json(name = "lesson") val lesson: LessonDto? = null,
    @Json(name = "course") val course: CourseDto? = null,
    @Json(name = "course_id") val courseId: Long? = null,
    @Json(name = "courseId") val courseIdCamel: Long? = null,
    @Json(name = "chapter_id") val chapterId: Long? = null,
    @Json(name = "chapterId") val chapterIdCamel: Long? = null,
    @Json(name = "lesson_title") val lessonTitle: String? = null,
    @Json(name = "lessonTitle") val lessonTitleCamel: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "course_title") val courseTitle: String? = null,
    @Json(name = "courseTitle") val courseTitleCamel: String? = null,
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "createdAt") val createdAtCamel: String? = null,
    @Json(name = "bookmarked_at") val bookmarkedAt: String? = null
) {
    /**
     * Resolves the real lesson ID from the backend payload in priority order:
     * explicit `lesson_id` / `lessonId`, then nested `lesson.id`, then joined row `id`.
     * Returns null if no valid positive lesson ID is present (never invents an ID).
     */
    fun resolvedLessonId(): Long? = listOf(lessonId, lessonIdCamel, lesson?.id, id)
        .firstOrNull { it != null && it > 0L }
}

@JsonClass(generateAdapter = true)
data class BookmarksResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "bookmarks") val bookmarks: List<LessonBookmarkDto>? = null,
    @Json(name = "items") val items: List<LessonBookmarkDto>? = null,
    @Json(name = "lessons") val lessons: List<LessonBookmarkDto>? = null,
    @Json(name = "data") val data: List<LessonBookmarkDto>? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
) {
    fun resolvedBookmarks(): List<LessonBookmarkDto> =
        bookmarks ?: items ?: lessons ?: data ?: emptyList()
}

@JsonClass(generateAdapter = true)
data class BookmarkMutationResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "message") val message: String? = null,
    @Json(name = "error") val error: String? = null
)

@JsonClass(generateAdapter = true)
data class WatchProgressRequestDto(
    @Json(name = "lesson_id") val lessonId: Long,
    @Json(name = "position_seconds") val positionSeconds: Long,
    @Json(name = "completed") val completed: Boolean
)

@JsonClass(generateAdapter = true)
data class WatchProgressMutationResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "message") val message: String? = null,
    @Json(name = "error") val error: String? = null
)

@JsonClass(generateAdapter = true)
data class ContinueWatchingItemDto(
    @Json(name = "lesson_id") val lessonId: Long,
    @Json(name = "course_id") val courseId: Long? = null,
    @Json(name = "chapter_id") val chapterId: Long? = null,
    @Json(name = "lesson_title") val lessonTitle: String? = null,
    @Json(name = "title") val title: String? = null,
    @Json(name = "course_title") val courseTitle: String? = null,
    @Json(name = "position_seconds") val positionSeconds: Long? = null,
    @Json(name = "duration_seconds") val durationSeconds: Long? = null,
    @Json(name = "completed") val completed: FlexBool? = null,
    @Json(name = "updated_at") val updatedAt: String? = null,
    @Json(name = "thumbnail_url") val thumbnailUrl: String? = null,
    @Json(name = "lesson_thumbnail_url") val lessonThumbnailUrl: String? = null,
    @Json(name = "course_thumbnail_url") val courseThumbnailUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class ContinueWatchingResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "count") val count: Int? = null,
    @Json(name = "items") val items: List<ContinueWatchingItemDto>? = null,
    @Json(name = "continue_watching") val continueWatching: List<ContinueWatchingItemDto>? = null,
    @Json(name = "lessons") val lessons: List<ContinueWatchingItemDto>? = null,
    @Json(name = "progress") val progress: List<ContinueWatchingItemDto>? = null
) {
    fun resolvedItems(): List<ContinueWatchingItemDto> =
        items ?: continueWatching ?: lessons ?: progress ?: emptyList()
}

@JsonClass(generateAdapter = true)
data class LessonPlayResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "media_id") val mediaId: String? = null,
    @Json(name = "delivery_source") val deliverySource: String? = null,
    @Json(name = "url") val url: String? = null,
    @Json(name = "headers") val headers: Map<String, String>? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    @Json(name = "retry_after_seconds") val retryAfterSeconds: Long? = null,
    @Json(name = "phase") val phase: String? = null,
    @Json(name = "progress_percent") val progressPercent: Double? = null,
    @Json(name = "download_progress") val downloadProgress: Double? = null,
    @Json(name = "upload_progress") val uploadProgress: Double? = null,
    @Json(name = "code") val code: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class MediaUploadStatusDto(
    @Json(name = "status") val status: String? = null,
    @Json(name = "download_progress") val downloadProgress: Double? = null,
    @Json(name = "upload_progress") val uploadProgress: Double? = null,
    @Json(name = "stream_available") val streamAvailable: Boolean? = null
)

fun UserDto.toDomain(): User = User(
    id = id,
    name = name?.takeIf { it.isNotBlank() } ?: "Student",
    email = email.orEmpty(),
    role = role?.takeIf { it.isNotBlank() } ?: "student",
    avatarId = avatarId,
    betaEnrolled = betaEnrolled
)

fun MeResponseDto.toDomainUser(): User? {
    if (user != null) return user.toDomain()
    val resolvedId = id ?: return null
    return User(
        id = resolvedId,
        name = name?.takeIf { it.isNotBlank() } ?: "Student",
        email = email.orEmpty(),
        role = role?.takeIf { it.isNotBlank() } ?: "student"
    )
}

private val PROVIDER_ACCENT_PALETTE = listOf(
    0xFF0D9488L,
    0xFFD97706L,
    0xFF059669L,
    0xFFEA580CL,
    0xFF0284C7L
)

fun ProviderDto.toDomain(index: Int = 0): ProviderCategory {
    val resolvedName = name?.takeIf { it.isNotBlank() }
        ?: title?.takeIf { it.isNotBlank() }
        ?: "Provider #$id"
    val resolvedBanglaName = banglaName?.takeIf { it.isNotBlank() }
        ?: nameBn?.takeIf { it.isNotBlank() }
        ?: resolvedName
    val resolvedSlug = slug?.takeIf { it.isNotBlank() }
        ?: resolvedName.lowercase(Locale.US).replace(Regex("[^a-z0-9]+"), "-").trim('-')
    val accent = PROVIDER_ACCENT_PALETTE[(id.toInt().let { if (it < 0) -it else it } + index) % PROVIDER_ACCENT_PALETTE.size]
    val nestedCourses = courses.orEmpty().map { dto ->
        dto.toDomain(fallbackProviderId = id, fallbackProviderSlug = resolvedSlug)
    }
    return ProviderCategory(
        id = id,
        slug = resolvedSlug,
        name = resolvedName,
        banglaName = resolvedBanglaName,
        tagline = description?.takeIf { it.isNotBlank() } ?: "Courses by $resolvedName",
        logoUrl = logoUrl?.takeIf { it.isNotBlank() },
        accentHex = accent,
        courseCount = courseCount ?: courses?.size,
        isPreview = false,
        sortOrder = sortOrder ?: orderIndex ?: index,
        courses = nestedCourses
    )
}

fun CourseDto.toDomain(
    fallbackProviderId: Long? = null,
    fallbackProviderSlug: String? = null
): Course = Course(
    id = id,
    title = title?.takeIf { it.isNotBlank() } ?: "Untitled Course",
    description = description.orEmpty(),
    thumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() },
    pricePaisa = pricePaisa ?: 0L,
    providerId = providerId ?: fallbackProviderId,
    providerSlug = providerSlug?.takeIf { it.isNotBlank() } ?: fallbackProviderSlug,
    academicYear = listOf(academicYear, archiveYear, year).firstOrNull { !it.isNullOrBlank() }?.trim(),
    category = category?.trim()?.takeIf { it.isNotEmpty() },
    isArchivedFlag = isArchived?.value == true || !archiveYear.isNullOrBlank()
)

fun CatalogStructureResponseDto.toDomain(): CatalogStructure {
    val mappedProviders = providers.orEmpty().mapIndexed { idx, dto -> dto.toDomain(idx) }
    val mappedUnassigned = unassignedCourses.orEmpty().map { it.toDomain() }
    return CatalogStructure(
        providers = mappedProviders,
        unassignedCourses = mappedUnassigned,
        isFromOfflineCache = false
    )
}

fun CourseStructureResponseDto.toDomain(fallbackCourseId: Long): CourseStructure {
    val mappedSubjects = subjects.orEmpty().map { it.toDomain(fallbackCourseId) }
    val mappedDirectChapters = chapters.orEmpty().map { it.toDomain(fallbackSubjectId = 0L) }
    val hasDirectOutlineField = outline != null
    val mappedDirectOutline = outline.orEmpty().mapIndexedNotNull { idx, node ->
        node.toDomain(fallbackSubjectId = 0L, parentPathKey = "", index = idx)
    }
    val resolvedUnassignedCount = unassignedLessonsCount ?: directLessonsCount
    val resolvedHasUnassigned = hasUnassignedLessons?.value
        ?: ((resolvedUnassignedCount ?: 0) > 0)
    return CourseStructure(
        course = course?.toDomain(),
        subjects = mappedSubjects,
        directChapters = mappedDirectChapters,
        directOutline = mappedDirectOutline,
        hasDirectOutline = hasDirectOutlineField,
        unassignedLessonsCount = resolvedUnassignedCount,
        hasUnassignedLessons = resolvedHasUnassigned,
        allLessonsCount = allLessonsCount ?: totalLessons
    )
}

fun CourseLessonsResponseDto.toDomain(fallbackCourseId: Long, requestedOffset: Int): CourseLessonsPage {
    val rawLessons = lessons ?: items ?: emptyList()
    val mapped = rawLessons.map { dto ->
        dto.toDomain(fallbackCourseId = fallbackCourseId, fallbackChapterId = 0L)
    }
    val resolvedOffset = offset ?: requestedOffset
    val resolvedLimit = limit?.takeIf { it > 0 } ?: mapped.size
    val resolvedHasMore = hasMore?.value ?: when {
        nextOffset != null -> nextOffset > resolvedOffset && mapped.isNotEmpty()
        total != null && mapped.isNotEmpty() -> (resolvedOffset + mapped.size) < total
        else -> false
    }
    val resolvedNextOffset = nextOffset ?: if (resolvedHasMore) resolvedOffset + resolvedLimit.coerceAtLeast(1) else null
    return CourseLessonsPage(
        lessons = mapped,
        offset = resolvedOffset,
        total = total ?: count,
        hasMore = resolvedHasMore,
        nextOffset = resolvedNextOffset
    )
}

fun EnrolledCourseDto.toDomain(): EnrolledCourse = EnrolledCourse(
    id = id,
    title = title?.takeIf { it.isNotBlank() } ?: "Untitled Course",
    description = description.orEmpty(),
    thumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() },
    expiresAt = expiresAt?.takeIf { it.isNotBlank() },
    academicYear = listOf(academicYear, archiveYear, year).firstOrNull { !it.isNullOrBlank() }?.trim(),
    category = category?.trim()?.takeIf { it.isNotEmpty() },
    isArchivedFlag = isArchived?.value == true || !archiveYear.isNullOrBlank()
)

fun OutlineNodeDto.toDomain(
    fallbackSubjectId: Long,
    parentPathKey: String = "",
    index: Int = 0
): SubjectTreeNode? {
    val resolvedPublished = published?.value ?: isPublished?.value ?: true
    val normalizedKind = kind?.trim()?.lowercase(Locale.US)
    val resolvedId = id ?: chapterId
    val isChapterNode = normalizedKind == "chapter" ||
        (normalizedKind == null && resolvedId != null && children == null)

    if (isChapterNode) {
        val cid = resolvedId ?: return null
        val resolvedTitle = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: "Group #$cid"
        val cleanPath = path.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
        val chapter = Chapter(
            id = cid,
            subjectId = subjectId ?: fallbackSubjectId,
            title = resolvedTitle,
            description = description.orEmpty(),
            orderIndex = orderIndex ?: sortOrder ?: position ?: index,
            lessonCount = lessonCount,
            isPreview = false,
            sectionPath = cleanPath,
            sectionTitle = null,
            published = resolvedPublished
        )
        return SubjectTreeNode.ChapterItem(
            chapter = chapter,
            published = resolvedPublished
        )
    }

    val cleanPath = path.orEmpty().map { it.trim() }.filter { it.isNotEmpty() }
    val resolvedTitle = title?.takeIf { it.isNotBlank() }
        ?: name?.takeIf { it.isNotBlank() }
        ?: cleanPath.lastOrNull()
        ?: "Folder"
    val basePathKey = when {
        cleanPath.isNotEmpty() -> cleanPath.joinToString("/")
        parentPathKey.isEmpty() -> resolvedTitle
        else -> "$parentPathKey/$resolvedTitle"
    }
    val mappedChildren = children.orEmpty().mapIndexedNotNull { childIdx, child ->
        child.toDomain(
            fallbackSubjectId = fallbackSubjectId,
            parentPathKey = basePathKey,
            index = childIdx
        )
    }
    return SubjectTreeNode.Folder(
        name = resolvedTitle,
        pathKey = basePathKey,
        path = cleanPath,
        children = mappedChildren,
        totalChapterCount = countSubjectTreeChapters(mappedChildren),
        totalLessonCount = collectOutlineLessonCounts(mappedChildren).takeIf { it.isNotEmpty() }?.sum(),
        published = resolvedPublished
    )
}

fun SubjectDto.toDomain(fallbackCourseId: Long): Subject {
    val hasOutlineField = outline != null
    val mappedOutline = outline.orEmpty().mapIndexedNotNull { idx, node ->
        node.toDomain(fallbackSubjectId = id, parentPathKey = "", index = idx)
    }
    val mappedChapters = chapters.orEmpty().map { it.toDomain(fallbackSubjectId = id) }
    return Subject(
        id = id,
        courseId = courseId ?: fallbackCourseId,
        title = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: "Subject #$id",
        description = description.orEmpty(),
        orderIndex = orderIndex ?: sortOrder ?: position ?: 0,
        chapterCount = chapterCount ?: chapters?.size,
        lessonCount = lessonCount,
        isPreview = false,
        chapters = mappedChapters,
        outline = mappedOutline,
        hasOutline = hasOutlineField
    )
}

fun ChapterDto.toDomain(fallbackSubjectId: Long): Chapter {
    val cleanSectionPath = sectionPath.orEmpty()
        .map { it.trim() }
        .filter { it.isNotEmpty() }
    val cleanSectionTitle = sectionTitle?.trim()?.takeIf { it.isNotEmpty() }
    val resolvedPublished = published?.value ?: isPublished?.value ?: true
    return Chapter(
        id = id,
        subjectId = subjectId ?: fallbackSubjectId,
        title = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: "Chapter #$id",
        description = description.orEmpty(),
        orderIndex = orderIndex ?: sortOrder ?: position ?: 0,
        lessonCount = lessonCount,
        isPreview = false,
        sectionPath = cleanSectionPath,
        sectionTitle = cleanSectionTitle,
        published = resolvedPublished
    )
}

fun LessonDocumentDto.toDomain(lessonId: Long, index: Int): StudyDocument {
    val resolvedTitle = title?.takeIf { it.isNotBlank() }
        ?: name?.takeIf { it.isNotBlank() }
        ?: fileName?.takeIf { it.isNotBlank() }
        ?: "Document ${index + 1}"
    val typeStr = (type ?: mimeType ?: fileName).orEmpty().lowercase(Locale.US)
    val docType = if ("pdf" in typeStr) DocumentType.PDF_DOCUMENT else DocumentType.LECTURE_SHEET
    return StudyDocument(
        id = id?.takeIf { it.isNotBlank() } ?: "lesson_${lessonId}_doc_$index",
        lessonId = lessonId,
        title = resolvedTitle,
        type = docType,
        pagesCount = pages,
        fileSizeLabel = fileSize?.takeIf { it.isNotBlank() },
        summary = summary?.takeIf { it.isNotBlank() }
            ?: "Document metadata from course syllabus. Authorized file delivery is pending on the backend.",
        deliveryPending = true,
        isPreview = false
    )
}

fun NextLessonDto.toDomainOrNull(): NextLessonRef? {
    val resolvedId = (id ?: lessonId)?.takeIf { it > 0L } ?: return null
    return NextLessonRef(
        id = resolvedId,
        title = title?.takeIf { it.isNotBlank() } ?: name?.takeIf { it.isNotBlank() },
        courseId = courseId?.takeIf { it > 0L },
        chapterId = chapterId?.takeIf { it > 0L }
    )
}

fun LessonDto.toDomain(
    fallbackCourseId: Long,
    fallbackChapterId: Long,
    extraDocuments: List<LessonDocumentDto>? = null,
    overrideNextLesson: NextLessonDto? = null
): VideoLesson {
    val sec = (durationSeconds ?: duration ?: 0L).coerceAtLeast(0L)
    val docsFromArray = (documents.orEmpty() + extraDocuments.orEmpty())
        .mapIndexed { idx, dto -> dto.toDomain(id, idx) }
    val synthesizedDocs = buildList {
        addAll(docsFromArray)
        val inlineDocTitle = documentTitle?.takeIf { it.isNotBlank() }
            ?: lectureSheetTitle?.takeIf { it.isNotBlank() }
            ?: pdfTitle?.takeIf { it.isNotBlank() }
            ?: fileName?.takeIf { it.isNotBlank() }
        if (isEmpty() && inlineDocTitle != null) {
            val isPdf = pdfTitle != null || inlineDocTitle.lowercase(Locale.US).endsWith(".pdf")
            add(
                StudyDocument(
                    id = "lesson_${id}_doc_meta",
                    lessonId = id,
                    title = inlineDocTitle,
                    type = if (isPdf) DocumentType.PDF_DOCUMENT else DocumentType.LECTURE_SHEET,
                    fileSizeLabel = fileSize?.takeIf { it.isNotBlank() },
                    summary = "Document metadata linked to this lesson. Authorized file delivery is pending on the backend.",
                    deliveryPending = true,
                    isPreview = false
                )
            )
        }
    }

    val normalizedLessonType = lessonType?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
    val resolvedHasVideo = when {
        normalizedLessonType == "video" -> true
        hasVideo != null -> hasVideo.value
        normalizedLessonType == null -> true
        else -> false
    }

    return VideoLesson(
        id = id,
        chapterId = chapterId ?: fallbackChapterId,
        courseId = courseId ?: fallbackCourseId,
        title = title?.takeIf { it.isNotBlank() }
            ?: name?.takeIf { it.isNotBlank() }
            ?: "Lesson #$id",
        description = description.orEmpty(),
        durationLabel = formatDurationSeconds(sec),
        durationSeconds = sec,
        orderIndex = orderIndex ?: sortOrder ?: position ?: 0,
        lessonType = normalizedLessonType,
        hasVideo = resolvedHasVideo,
        documents = synthesizedDocs,
        isPreview = false,
        previewKey = null,
        subjectId = subjectId,
        subjectTitle = subjectTitle?.takeIf { it.isNotBlank() },
        chapterTitle = chapterTitle?.takeIf { it.isNotBlank() },
        nextLesson = (overrideNextLesson ?: nextLesson)?.toDomainOrNull()
    )
}

fun LessonBookmarkDto.toDomainOrNull(): LessonBookmark? {
    val resolvedId = resolvedLessonId() ?: return null
    val resolvedCourseId = listOf(courseId, courseIdCamel, lesson?.courseId, course?.id)
        .firstOrNull { it != null && it > 0L }
    val resolvedChapterId = listOf(chapterId, chapterIdCamel, lesson?.chapterId)
        .firstOrNull { it != null && it > 0L }
    val resolvedTitle = listOf(
        lessonTitle,
        lessonTitleCamel,
        title,
        name,
        lesson?.title,
        lesson?.name
    ).firstOrNull { !it.isNullOrBlank() }?.trim() ?: "Lesson #$resolvedId"
    val resolvedCourseTitle = listOf(
        courseTitle,
        courseTitleCamel,
        course?.title
    ).firstOrNull { !it.isNullOrBlank() }?.trim().orEmpty()
    val resolvedCreatedAt = listOf(createdAt, createdAtCamel, bookmarkedAt)
        .firstOrNull { !it.isNullOrBlank() }?.trim()

    return LessonBookmark(
        lessonId = resolvedId,
        courseId = resolvedCourseId,
        chapterId = resolvedChapterId,
        lessonTitle = resolvedTitle,
        courseTitle = resolvedCourseTitle,
        createdAt = resolvedCreatedAt
    )
}

fun LessonBookmarkDto.toDomain(): LessonBookmark =
    toDomainOrNull()
        ?: throw IllegalArgumentException("Lesson bookmark entry is missing a valid positive lesson ID.")

fun ContinueWatchingItemDto.toDomain(): WatchProgress {
    val updatedMs = updatedAt?.let { raw ->
        runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
    } ?: System.currentTimeMillis()
    return WatchProgress(
        lessonId = lessonId,
        previewKey = null,
        courseId = courseId ?: 0L,
        lessonTitle = lessonTitle?.takeIf { it.isNotBlank() }
            ?: title?.takeIf { it.isNotBlank() }
            ?: "Lesson #$lessonId",
        courseTitle = courseTitle.orEmpty(),
        positionMs = (positionSeconds ?: 0L).coerceAtLeast(0L) * 1000L,
        durationMs = (durationSeconds ?: 0L).coerceAtLeast(0L) * 1000L,
        completed = completed?.value ?: false,
        updatedAtMs = updatedMs,
        isSyncedFromServer = true,
        thumbnailUrl = thumbnailUrl?.takeIf { it.isNotBlank() }
            ?: lessonThumbnailUrl?.takeIf { it.isNotBlank() }
            ?: courseThumbnailUrl?.takeIf { it.isNotBlank() }
    )
}

fun formatDurationSeconds(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return ""
    val hours = totalSeconds / 3600L
    val minutes = (totalSeconds % 3600L) / 60L
    val seconds = totalSeconds % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

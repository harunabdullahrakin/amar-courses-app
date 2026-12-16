package com.example.domain.model

data class User(
    val id: String,
    val name: String,
    val email: String,
    val role: String
) {
    val isAdmin: Boolean
        get() = role.trim().lowercase() in ADMIN_ROLES

    companion object {
        private val ADMIN_ROLES = setOf("admin", "superadmin", "super_admin", "owner", "staff")
    }
}

data class AuthSession(
    val token: String,
    val expiresAt: String?,
    val user: User
)

data class Course(
    val id: Long,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val pricePaisa: Long,
    val providerId: Long? = null,
    val providerSlug: String? = null,
    val academicYear: String? = null,
    val category: String? = null,
    val isArchivedFlag: Boolean = false
) {
    val isArchived: Boolean
        get() = isArchivedFlag ||
            category?.contains("archive", ignoreCase = true) == true ||
            title.contains("archive", ignoreCase = true)

    val archiveYear: String?
        get() {
            if (!isArchived) return null
            return extractFourDigitYear(academicYear)
                ?: extractFourDigitYear(title)
                ?: extractFourDigitYear(category)
        }

    val archiveYearLabel: String?
        get() {
            if (!isArchived) return null
            return archiveYear?.let { "$it Archive" } ?: "Archive"
        }
}

data class EnrolledCourse(
    val id: Long,
    val title: String,
    val description: String,
    val thumbnailUrl: String?,
    val expiresAt: String?,
    val academicYear: String? = null,
    val category: String? = null,
    val isArchivedFlag: Boolean = false
) {
    val isArchived: Boolean
        get() = isArchivedFlag ||
            category?.contains("archive", ignoreCase = true) == true ||
            title.contains("archive", ignoreCase = true)

    val archiveYear: String?
        get() {
            if (!isArchived) return null
            return extractFourDigitYear(academicYear)
                ?: extractFourDigitYear(title)
                ?: extractFourDigitYear(category)
        }

    val archiveYearLabel: String?
        get() {
            if (!isArchived) return null
            return archiveYear?.let { "$it Archive" } ?: "Archive"
        }
}

private val FOUR_DIGIT_YEAR_REGEX = Regex("\\b(20\\d{2})\\b")

internal fun extractFourDigitYear(raw: String?): String? =
    raw?.let { FOUR_DIGIT_YEAR_REGEX.find(it)?.groupValues?.getOrNull(1) }

fun sortArchiveYearLabels(labels: Iterable<String>): List<String> =
    labels.distinct().sortedWith(
        compareByDescending<String> { extractFourDigitYear(it)?.toIntOrNull() ?: Int.MIN_VALUE }
            .thenBy { it }
    )

fun groupCoursesByArchiveYear(courses: List<Course>): List<Pair<String, List<Course>>> {
    if (courses.isEmpty()) return emptyList()
    val grouped = courses.groupBy { it.archiveYearLabel ?: "Archive" }
    return sortArchiveYearLabels(grouped.keys).map { label ->
        label to grouped.getValue(label)
    }
}

fun groupEnrolledCoursesByArchiveYear(courses: List<EnrolledCourse>): List<Pair<String, List<EnrolledCourse>>> {
    if (courses.isEmpty()) return emptyList()
    val grouped = courses.groupBy { it.archiveYearLabel ?: "Archive" }
    return sortArchiveYearLabels(grouped.keys).map { label ->
        label to grouped.getValue(label)
    }
}

data class HealthStatus(
    val isHealthy: Boolean,
    val latencyMs: Long,
    val statusText: String,
    val checkedAtMillis: Long = System.currentTimeMillis()
)

data class ProviderCategory(
    val id: Long,
    val slug: String,
    val name: String,
    val banglaName: String,
    val tagline: String,
    val logoUrl: String? = null,
    val accentHex: Long,
    val courseCount: Int? = null,
    val isPreview: Boolean = false,
    val sortOrder: Int = 0,
    val courses: List<Course> = emptyList()
)

data class Subject(
    val id: Long,
    val courseId: Long,
    val title: String,
    val description: String = "",
    val orderIndex: Int = 0,
    val chapterCount: Int? = null,
    val lessonCount: Int? = null,
    val isPreview: Boolean = false,
    val chapters: List<Chapter> = emptyList()
)

data class Chapter(
    val id: Long,
    val subjectId: Long,
    val title: String,
    val description: String = "",
    val orderIndex: Int = 0,
    val lessonCount: Int? = null,
    val isPreview: Boolean = false
)

data class StudyDocument(
    val id: String,
    val lessonId: Long? = null,
    val title: String,
    val type: DocumentType,
    val pagesCount: Int? = null,
    val fileSizeLabel: String? = null,
    val summary: String = "",
    val deliveryPending: Boolean = true,
    val isPreview: Boolean = false
)

enum class DocumentType {
    LECTURE_SHEET,
    PDF_DOCUMENT
}

data class VideoLesson(
    val id: Long,
    val chapterId: Long,
    val courseId: Long,
    val title: String,
    val description: String = "",
    val durationLabel: String = "",
    val durationSeconds: Long = 0L,
    val orderIndex: Int = 0,
    val lessonType: String? = null,
    val hasVideo: Boolean = true,
    val documents: List<StudyDocument> = emptyList(),
    val isPreview: Boolean = false,
    val previewKey: String? = null,
    val subjectId: Long? = null,
    val subjectTitle: String? = null,
    val chapterTitle: String? = null
) {
    val isPlayableVideo: Boolean
        get() = lessonType.equals("video", ignoreCase = true) || hasVideo

    val isUnassignedToChapter: Boolean
        get() = chapterId <= 0L
}

data class CatalogStructure(
    val providers: List<ProviderCategory> = emptyList(),
    val unassignedCourses: List<Course> = emptyList(),
    val isFromOfflineCache: Boolean = false
) {
    val allCourses: List<Course>
        get() = (providers.flatMap { it.courses } + unassignedCourses).distinctBy { it.id }

    fun findCourse(courseId: Long): Course? = allCourses.firstOrNull { it.id == courseId }

    fun coursesForProvider(providerSlug: String?): List<Course> {
        if (providerSlug.isNullOrBlank()) return allCourses
        if (providerSlug == UNASSIGNED_PROVIDER_SLUG) return unassignedCourses
        return providers.firstOrNull { it.slug.equals(providerSlug, ignoreCase = true) }?.courses
            ?: emptyList()
    }

    companion object {
        const val UNASSIGNED_PROVIDER_SLUG = "__unassigned__"
    }
}

data class CourseStructure(
    val course: Course? = null,
    val subjects: List<Subject> = emptyList(),
    val directChapters: List<Chapter> = emptyList(),
    val unassignedLessonsCount: Int? = null,
    val hasUnassignedLessons: Boolean = false,
    val allLessonsCount: Int? = null
)

data class CourseLessonsPage(
    val lessons: List<VideoLesson> = emptyList(),
    val offset: Int = 0,
    val total: Int? = null,
    val hasMore: Boolean = false,
    val nextOffset: Int? = null
)

data class LessonBookmark(
    val lessonId: Long,
    val courseId: Long? = null,
    val chapterId: Long? = null,
    val lessonTitle: String,
    val courseTitle: String = "",
    val createdAt: String? = null
)

data class PlaybackMedia(
    val lessonId: Long?,
    val previewKey: String? = null,
    val title: String,
    val subtitle: String,
    val streamUrl: String,
    val headers: Map<String, String> = emptyMap(),
    val expiresAt: String? = null,
    val isHls: Boolean,
    val isSamplePreview: Boolean = false,
    val mediaId: String? = null,
    val playbackStatus: String? = null,
    val deliverySource: String? = null,
    val phase: String? = null,
    val downloadProgressPercent: Int? = null,
    val uploadProgressPercent: Int? = null,
    val authorizationGeneration: Int = 1
)

data class MediaUploadStatus(
    val status: String,
    val downloadProgressPercent: Int? = null,
    val uploadProgressPercent: Int? = null,
    val streamAvailable: Boolean = true
)

sealed interface PlaybackAuthorizationResult {
    data class Ready(val media: PlaybackMedia) : PlaybackAuthorizationResult
    data class Preparing(
        val retryAfterSeconds: Long,
        val message: String,
        val progressPercent: Int? = null
    ) : PlaybackAuthorizationResult
    data class Failed(val message: String) : PlaybackAuthorizationResult
    data class MediaNotLinked(val message: String) : PlaybackAuthorizationResult
    data class PendingIntegration(val message: String) : PlaybackAuthorizationResult
    data class MediaSourceUnavailable(val message: String) : PlaybackAuthorizationResult
    data class Unavailable(val message: String) : PlaybackAuthorizationResult
    data class AccessDenied(val message: String) : PlaybackAuthorizationResult
    data class SessionExpired(val message: String) : PlaybackAuthorizationResult
    data class NetworkError(val message: String) : PlaybackAuthorizationResult
}

data class WatchProgress(
    val lessonId: Long?,
    val previewKey: String? = null,
    val courseId: Long,
    val lessonTitle: String,
    val courseTitle: String,
    val positionMs: Long,
    val durationMs: Long,
    val completed: Boolean = false,
    val updatedAtMs: Long,
    val isSyncedFromServer: Boolean = false
) {
    val storageKey: String
        get() = previewKey ?: "lesson_${lessonId ?: 0L}"

    val positionSeconds: Long
        get() = (positionMs / 1000L).coerceAtLeast(0L)

    val progressFraction: Float
        get() = if (durationMs > 0L) (positionMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f) else 0f
}

enum class AppThemeMode {
    SYSTEM,
    LIGHT,
    DARK
}

enum class AppLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    BANGLA("bn", "বাংলা")
}

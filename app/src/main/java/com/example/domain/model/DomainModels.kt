package com.example.domain.model

data class User(
    val id: String,
    val name: String,
    val email: String,
    val role: String,
    val avatarId: String? = null,
    val betaEnrolled: Boolean = false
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
    val chapters: List<Chapter> = emptyList(),
    val outline: List<SubjectTreeNode> = emptyList(),
    val hasOutline: Boolean = false
) {
    fun resolvedContentTree(includeUnpublished: Boolean = false): List<SubjectTreeNode> {
        val rawTree = if (hasOutline) outline else buildSubjectContentTree(chapters)
        return filterSubjectTree(rawTree, includeUnpublished = includeUnpublished)
    }

    val resolvedLessonCount: Int?
        get() = lessonCount ?: if (hasOutline) {
            val publishedTree = filterSubjectTree(outline, includeUnpublished = false)
            val counts = collectOutlineLessonCounts(publishedTree)
            if (counts.isNotEmpty()) counts.sum() else if (publishedTree.isEmpty()) 0 else null
        } else {
            chapters
                .filter { it.published }
                .mapNotNull { it.lessonCount }
                .takeIf { it.isNotEmpty() }
                ?.sum()
        }
}

data class Chapter(
    val id: Long,
    val subjectId: Long,
    val title: String,
    val description: String = "",
    val orderIndex: Int = 0,
    val lessonCount: Int? = null,
    val isPreview: Boolean = false,
    val sectionPath: List<String> = emptyList(),
    val sectionTitle: String? = null,
    val published: Boolean = true
) {
    val resolvedSectionPath: List<String>
        get() = sectionPath
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty {
                listOfNotNull(sectionTitle?.trim()?.takeIf { it.isNotEmpty() })
            }
}

sealed interface SubjectTreeNode {
    val published: Boolean

    data class Folder(
        val name: String,
        val pathKey: String,
        val children: List<SubjectTreeNode>,
        val totalChapterCount: Int,
        val totalLessonCount: Int?,
        val path: List<String> = emptyList(),
        override val published: Boolean = true
    ) : SubjectTreeNode

    data class ChapterItem(
        val chapter: Chapter,
        override val published: Boolean = chapter.published
    ) : SubjectTreeNode
}

fun filterSubjectTree(
    nodes: List<SubjectTreeNode>,
    includeUnpublished: Boolean = false
): List<SubjectTreeNode> {
    if (nodes.isEmpty()) return emptyList()
    val filtered = mutableListOf<SubjectTreeNode>()
    for (node in nodes) {
        when (node) {
            is SubjectTreeNode.Folder -> {
                if (!includeUnpublished && !node.published) continue
                val filteredChildren = filterSubjectTree(node.children, includeUnpublished)
                val chapterCount = countSubjectTreeChapters(filteredChildren)
                val lessonCounts = collectOutlineLessonCounts(filteredChildren)
                // If folder had children before filtering and all were unpublished, skip empty shell.
                if (!includeUnpublished && node.children.isNotEmpty() && filteredChildren.isEmpty()) {
                    continue
                }
                filtered += node.copy(
                    children = filteredChildren,
                    totalChapterCount = chapterCount,
                    totalLessonCount = lessonCounts.takeIf { it.isNotEmpty() }?.sum()
                )
            }
            is SubjectTreeNode.ChapterItem -> {
                if (includeUnpublished || (node.published && node.chapter.published)) {
                    filtered += node
                }
            }
        }
    }
    return filtered
}

fun countSubjectTreeChapters(nodes: List<SubjectTreeNode>): Int = nodes.sumOf { node ->
    when (node) {
        is SubjectTreeNode.Folder -> node.totalChapterCount
        is SubjectTreeNode.ChapterItem -> 1
    }
}

fun collectOutlineLessonCounts(nodes: List<SubjectTreeNode>): List<Int> = nodes.flatMap { node ->
    when (node) {
        is SubjectTreeNode.Folder -> collectOutlineLessonCounts(node.children)
        is SubjectTreeNode.ChapterItem -> listOfNotNull(node.chapter.lessonCount)
    }
}

private class MutableSubjectFolder(
    val name: String,
    val pathKey: String
) {
    val children = mutableListOf<Any>() // Either MutableSubjectFolder or Chapter
    private val subFoldersByName = LinkedHashMap<String, MutableSubjectFolder>()

    fun getOrCreateFolder(segment: String): MutableSubjectFolder {
        return subFoldersByName.getOrPut(segment) {
            MutableSubjectFolder(
                name = segment,
                pathKey = if (pathKey.isEmpty()) segment else "$pathKey/$segment"
            ).also { children += it }
        }
    }

    fun addChapter(chapter: Chapter) {
        children += chapter
    }

    fun buildChildren(): List<SubjectTreeNode> = children.map { entry ->
        when (entry) {
            is MutableSubjectFolder -> entry.toImmutable()
            is Chapter -> SubjectTreeNode.ChapterItem(entry)
            else -> error("Unexpected tree entry")
        }
    }

    fun toImmutable(): SubjectTreeNode.Folder {
        val builtChildren = buildChildren()
        val chaptersCount = countSubjectTreeChapters(builtChildren)
        val lessonCounts = collectOutlineLessonCounts(builtChildren)
        return SubjectTreeNode.Folder(
            name = name,
            pathKey = pathKey,
            children = builtChildren,
            totalChapterCount = chaptersCount,
            totalLessonCount = lessonCounts.takeIf { it.isNotEmpty() }?.sum()
        )
    }
}

fun buildSubjectContentTree(chapters: List<Chapter>): List<SubjectTreeNode> {
    if (chapters.isEmpty()) return emptyList()
    val root = MutableSubjectFolder(name = "", pathKey = "")
    for (chapter in chapters) {
        val segments = chapter.resolvedSectionPath
        if (segments.isEmpty()) {
            root.addChapter(chapter)
        } else {
            var current = root
            for (segment in segments) {
                current = current.getOrCreateFolder(segment)
            }
            current.addChapter(chapter)
        }
    }
    return root.buildChildren()
}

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

data class NextLessonRef(
    val id: Long,
    val title: String? = null,
    val courseId: Long? = null,
    val chapterId: Long? = null
)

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
    val chapterTitle: String? = null,
    val nextLesson: NextLessonRef? = null,
    val playlist: List<NextLessonRef> = emptyList()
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
    val directOutline: List<SubjectTreeNode> = emptyList(),
    val hasDirectOutline: Boolean = false,
    val unassignedLessonsCount: Int? = null,
    val hasUnassignedLessons: Boolean = false,
    val allLessonsCount: Int? = null
)

data class SubjectOutlineResult(
    val tree: List<SubjectTreeNode> = emptyList(),
    val chapters: List<Chapter> = emptyList(),
    val hasOutline: Boolean = false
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
    val authorizationGeneration: Int = 1,
    val mimeType: String? = null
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
    val isSyncedFromServer: Boolean = false,
    val thumbnailUrl: String? = null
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
    DARK,
    AMOLED
}

enum class AppAccent(val label: String, val light: Long, val dark: Long) {
    AMAR("Amar Green", 0xFF047857, 0xFF6EE7B7),
    OCEAN("Ocean Blue", 0xFF075985, 0xFF7DD3FC),
    MIDNIGHT("Midnight Blue", 0xFF3730A3, 0xFFB6BDFF),
    ROYAL("Royal Purple", 0xFF6B21A8, 0xFFD8B4FE),
    ROSE("Rose Pink", 0xFF9D174D, 0xFFF9A8D4),
    CRIMSON("Crimson Red", 0xFF991B1B, 0xFFFCA5A5),
    SUNSET("Sunset Orange", 0xFF9A3412, 0xFFFDBA74),
    EMERALD("Emerald Green", 0xFF166534, 0xFF86EFAC),
    CYAN("Cyan", 0xFF155E75, 0xFF67E8F9),
    LAVENDER("Lavender", 0xFF5B21B6, 0xFFC4B5FD),
    GRAPHITE("Graphite", 0xFF374151, 0xFFD1D5DB),
    MINIMAL("Minimal", 0xFF292524, 0xFFE7E5E4),
    DYNAMIC("Material You", 0xFF047857, 0xFF6EE7B7)
}
enum class AppLanguage(val code: String, val displayName: String) {
    ENGLISH("en", "English"),
    BANGLA("bn", "বাংলা")
}

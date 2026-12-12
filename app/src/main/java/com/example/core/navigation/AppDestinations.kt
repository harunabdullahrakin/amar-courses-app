package com.example.core.navigation

import kotlinx.serialization.Serializable

@Serializable
data object SplashRoute

@Serializable
data class LoginRoute(val sessionExpired: Boolean = false)

@Serializable
data object HomeRoute

@Serializable
data object MyCoursesRoute

@Serializable
data object SavedRoute

@Serializable
data object ProfileRoute

@Serializable
data object CoursesCatalogRoute

@Serializable
data class ProviderCoursesRoute(
    val providerSlug: String,
    val providerName: String
)

@Serializable
data class CourseDetailsRoute(
    val courseId: Long
)

@Serializable
data class SubjectDetailsRoute(
    val courseId: Long,
    val subjectId: Long,
    val subjectTitle: String,
    val courseTitle: String
)

@Serializable
data class ChapterDetailsRoute(
    val courseId: Long,
    val subjectId: Long,
    val chapterId: Long,
    val chapterTitle: String,
    val courseTitle: String
)

@Serializable
data class LessonDetailsRoute(
    val lessonId: Long,
    val courseId: Long,
    val chapterId: Long,
    val courseTitle: String
)

@Serializable
data class VideoPlayerRoute(
    val lessonId: Long,
    val courseId: Long,
    val lessonTitle: String,
    val courseTitle: String,
    val previewKey: String? = null,
    val offlineOnly: Boolean = false
)

@Serializable
data class DocumentViewerRoute(
    val lessonId: Long,
    val documentTitle: String,
    val documentType: String,
    val summary: String
)

@Serializable
data object AskAiRoute

@Serializable
data class CourseAskAiRoute(
    val courseTitle: String
)

@Serializable
data object McqPracticeRoute

@Serializable
data object DownloadsRoute


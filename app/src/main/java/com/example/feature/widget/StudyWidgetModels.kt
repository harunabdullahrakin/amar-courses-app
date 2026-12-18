package com.example.feature.widget

import kotlinx.serialization.Serializable

@Serializable
data class WidgetLessonRef(
    val lessonId: Long,
    val courseId: Long,
    val chapterId: Long = 0L,
    val lessonTitle: String,
    val courseTitle: String = "",
    val subjectId: Long? = null,
    val subjectTitle: String? = null
)

@Serializable
data class WidgetSubjectConfig(
    val appWidgetId: Int,
    val subjectId: Long? = null,
    val subjectTitle: String? = null,
    val courseId: Long = 0L,
    val courseTitle: String = ""
)

@Serializable
data class WidgetPlaybackSnapshot(
    val lessonId: Long,
    val lessonTitle: String,
    val courseId: Long,
    val courseTitle: String,
    val subjectId: Long? = null,
    val subjectTitle: String? = null,
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val completed: Boolean = false,
    val nextLesson: WidgetLessonRef? = null,
    val updatedAtMs: Long = 0L
)

@Serializable
data class WidgetSubjectCache(
    val subjectId: Long,
    val subjectTitle: String,
    val courseId: Long,
    val courseTitle: String,
    val orderedLessons: List<WidgetLessonRef> = emptyList(),
    val updatedAtMs: Long = 0L
)

@Serializable
data class StudyWidgetStatePayload(
    val widgetConfigs: Map<Int, WidgetSubjectConfig> = emptyMap(),
    val globalPlayback: WidgetPlaybackSnapshot? = null,
    val subjectPlayback: Map<Long, WidgetPlaybackSnapshot> = emptyMap(),
    val subjectCaches: Map<Long, WidgetSubjectCache> = emptyMap(),
    val pendingPinConfig: WidgetSubjectConfig? = null,
    val isSignedIn: Boolean = true
)

enum class WidgetDisplayMode {
    SIGNED_OUT,
    ACTIVE_PROGRESS,
    SUBJECT_READY,
    EMPTY
}

data class StudyWidgetRenderState(
    val appWidgetId: Int,
    val mode: WidgetDisplayMode,
    val badgeText: String,
    val headline: String,
    val subtitle: String,
    val progressPercent: Int?,
    val primaryActionLabel: String,
    val primaryLesson: WidgetLessonRef?,
    val nextLesson: WidgetLessonRef?,
    val nextActionLabel: String,
    val subjectTargetCourseId: Long? = null,
    val subjectTargetId: Long? = null,
    val subjectTargetTitle: String? = null,
    val subjectTargetCourseTitle: String? = null
)

sealed interface StudyWidgetLaunchRequest {
    val requestId: Long

    data class Player(
        override val requestId: Long,
        val lessonId: Long,
        val courseId: Long,
        val lessonTitle: String,
        val courseTitle: String
    ) : StudyWidgetLaunchRequest

    data class Subject(
        override val requestId: Long,
        val courseId: Long,
        val subjectId: Long,
        val subjectTitle: String,
        val courseTitle: String
    ) : StudyWidgetLaunchRequest

    data class Home(
        override val requestId: Long
    ) : StudyWidgetLaunchRequest

    data class Login(
        override val requestId: Long
    ) : StudyWidgetLaunchRequest
}

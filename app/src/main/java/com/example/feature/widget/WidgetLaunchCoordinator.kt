package com.example.feature.widget

import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.MainActivity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WidgetLaunchCoordinator @Inject constructor() {
    private val requestCounter = AtomicLong(1L)

    private val _pendingRequest = MutableStateFlow<StudyWidgetLaunchRequest?>(null)
    val pendingRequest: StateFlow<StudyWidgetLaunchRequest?> = _pendingRequest.asStateFlow()

    fun handleIntent(intent: Intent?) {
        val parsed = parseIntent(intent) ?: return
        _pendingRequest.value = parsed
    }

    fun markHandled(requestId: Long) {
        if (_pendingRequest.value?.requestId == requestId) {
            _pendingRequest.value = null
        }
    }

    private fun parseIntent(intent: Intent?): StudyWidgetLaunchRequest? {
        if (intent == null || intent.action != ACTION_WIDGET_LAUNCH) return null
        val dest = intent.getStringExtra(EXTRA_DESTINATION)?.trim().orEmpty()
        val reqId = requestCounter.getAndIncrement()
        return when (dest) {
            DEST_PLAYER -> {
                val lessonId = intent.getLongExtra(EXTRA_LESSON_ID, -1L)
                val courseId = intent.getLongExtra(EXTRA_COURSE_ID, 0L)
                if (lessonId <= 0L) null else StudyWidgetLaunchRequest.Player(
                    requestId = reqId,
                    lessonId = lessonId,
                    courseId = courseId,
                    lessonTitle = intent.getStringExtra(EXTRA_LESSON_TITLE).orEmpty().ifBlank { "Class" },
                    courseTitle = intent.getStringExtra(EXTRA_COURSE_TITLE).orEmpty()
                )
            }
            DEST_SUBJECT -> {
                val courseId = intent.getLongExtra(EXTRA_COURSE_ID, 0L)
                val subjectId = intent.getLongExtra(EXTRA_SUBJECT_ID, -1L)
                if (subjectId <= 0L) null else StudyWidgetLaunchRequest.Subject(
                    requestId = reqId,
                    courseId = courseId,
                    subjectId = subjectId,
                    subjectTitle = intent.getStringExtra(EXTRA_SUBJECT_TITLE).orEmpty().ifBlank { "Subject" },
                    courseTitle = intent.getStringExtra(EXTRA_COURSE_TITLE).orEmpty()
                )
            }
            DEST_LOGIN -> StudyWidgetLaunchRequest.Login(requestId = reqId)
            DEST_HOME -> StudyWidgetLaunchRequest.Home(requestId = reqId)
            else -> StudyWidgetLaunchRequest.Home(requestId = reqId)
        }
    }

    companion object {
        const val ACTION_WIDGET_LAUNCH = "com.example.action.WIDGET_LAUNCH"
        const val EXTRA_DESTINATION = "widget_destination"
        const val EXTRA_LESSON_ID = "widget_lesson_id"
        const val EXTRA_COURSE_ID = "widget_course_id"
        const val EXTRA_LESSON_TITLE = "widget_lesson_title"
        const val EXTRA_COURSE_TITLE = "widget_course_title"
        const val EXTRA_SUBJECT_ID = "widget_subject_id"
        const val EXTRA_SUBJECT_TITLE = "widget_subject_title"

        const val DEST_PLAYER = "player"
        const val DEST_SUBJECT = "subject"
        const val DEST_HOME = "home"
        const val DEST_LOGIN = "login"

        fun buildPlayerIntent(
            context: Context,
            lesson: WidgetLessonRef,
            slotKey: String
        ): Intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_WIDGET_LAUNCH
            data = Uri.parse("amarstudy://widget/player/${lesson.lessonId}/$slotKey")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_DESTINATION, DEST_PLAYER)
            putExtra(EXTRA_LESSON_ID, lesson.lessonId)
            putExtra(EXTRA_COURSE_ID, lesson.courseId)
            putExtra(EXTRA_LESSON_TITLE, lesson.lessonTitle)
            putExtra(EXTRA_COURSE_TITLE, lesson.courseTitle)
        }

        fun buildSubjectIntent(
            context: Context,
            courseId: Long,
            subjectId: Long,
            subjectTitle: String,
            courseTitle: String
        ): Intent = Intent(context, MainActivity::class.java).apply {
            action = ACTION_WIDGET_LAUNCH
            data = Uri.parse("amarstudy://widget/subject/$courseId/$subjectId")
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_DESTINATION, DEST_SUBJECT)
            putExtra(EXTRA_COURSE_ID, courseId)
            putExtra(EXTRA_SUBJECT_ID, subjectId)
            putExtra(EXTRA_SUBJECT_TITLE, subjectTitle)
            putExtra(EXTRA_COURSE_TITLE, courseTitle)
        }

        fun buildHomeIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_WIDGET_LAUNCH
                data = Uri.parse("amarstudy://widget/home")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_DESTINATION, DEST_HOME)
            }

        fun buildLoginIntent(context: Context): Intent =
            Intent(context, MainActivity::class.java).apply {
                action = ACTION_WIDGET_LAUNCH
                data = Uri.parse("amarstudy://widget/login")
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_DESTINATION, DEST_LOGIN)
            }
    }
}

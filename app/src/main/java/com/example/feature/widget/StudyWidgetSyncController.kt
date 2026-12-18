package com.example.feature.widget

import android.content.Context
import androidx.glance.appwidget.GlanceAppWidgetManager
import androidx.glance.appwidget.updateAll
import com.example.domain.model.VideoLesson
import com.example.domain.model.WatchProgress
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class StudyWidgetSyncController @Inject constructor(
    @ApplicationContext private val context: Context,
    val store: StudyWidgetStore
) {
    suspend fun onWatchProgressSaved(
        lessonId: Long,
        lessonTitle: String,
        courseId: Long,
        courseTitle: String,
        positionMs: Long,
        durationMs: Long,
        completed: Boolean,
        updatedAtMs: Long
    ) {
        store.recordWatchProgress(
            lessonId = lessonId,
            lessonTitle = lessonTitle,
            courseId = courseId,
            courseTitle = courseTitle,
            positionMs = positionMs,
            durationMs = durationMs,
            completed = completed,
            updatedAtMs = updatedAtMs
        )
        refreshAllWidgets()
    }

    suspend fun onLessonDetailLoaded(lesson: VideoLesson, courseTitleFallback: String = "") {
        store.recordLessonDetail(lesson = lesson, courseTitleFallback = courseTitleFallback)
        refreshAllWidgets()
    }

    suspend fun onSubjectLessonsLoaded(
        subjectId: Long,
        subjectTitle: String,
        courseId: Long,
        courseTitle: String,
        lessons: List<VideoLesson>,
        replaceAll: Boolean = false
    ) {
        store.cacheSubjectLessons(
            subjectId = subjectId,
            subjectTitle = subjectTitle,
            courseId = courseId,
            courseTitle = courseTitle,
            lessons = lessons,
            replaceAll = replaceAll
        )
        refreshAllWidgets()
    }

    suspend fun onRemoteContinueWatchingSynced(items: List<WatchProgress>) {
        store.syncRemoteContinueWatching(items)
        refreshAllWidgets()
    }

    suspend fun onSignedInSessionVerified() {
        store.setSignedIn(true)
        refreshAllWidgets()
    }

    suspend fun onUserSignedOut() {
        store.clearUserProgress()
        refreshAllWidgets()
    }

    suspend fun refreshWidget(appWidgetId: Int) {
        try {
            val manager = GlanceAppWidgetManager(context)
            val glanceId = manager.getGlanceIdBy(appWidgetId)
            StudyWidget().update(context, glanceId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            refreshAllWidgets()
        }
    }

    suspend fun refreshAllWidgets() {
        try {
            StudyWidget().updateAll(context)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Safe no-op in unit tests / launchers without active widget host.
        }
    }
}

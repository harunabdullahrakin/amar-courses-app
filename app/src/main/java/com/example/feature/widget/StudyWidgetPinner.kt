package com.example.feature.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidgetManager
import dagger.hilt.android.EntryPointAccessors
import java.util.concurrent.atomic.AtomicInteger

enum class PinWidgetOutcome {
    REQUESTED,
    UNSUPPORTED
}

object StudyWidgetPinner {
    private val requestCodeCounter = AtomicInteger(9100)

    suspend fun pinSubjectWidget(
        context: Context,
        courseId: Long,
        subjectId: Long,
        subjectTitle: String,
        courseTitle: String
    ): PinWidgetOutcome {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        if (!appWidgetManager.isRequestPinAppWidgetSupported) {
            return PinWidgetOutcome.UNSUPPORTED
        }

        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            StudyWidgetEntryPoint::class.java
        )
        val store = entryPoint.studyWidgetStore()
        val config = WidgetSubjectConfig(
            appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
            subjectId = subjectId,
            subjectTitle = subjectTitle,
            courseId = courseId,
            courseTitle = courseTitle
        )
        store.savePendingPinConfig(config)

        val callbackIntent = Intent(context, PinWidgetSuccessReceiver::class.java)
        val callback = PendingIntent.getBroadcast(
            context,
            requestCodeCounter.getAndIncrement(),
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )

        val previewPayload = store.loadPayload().let { existing ->
            existing.copy(
                widgetConfigs = existing.widgetConfigs + (AppWidgetManager.INVALID_APPWIDGET_ID to config)
            )
        }
        val previewState = StudyWidgetStore.resolveRenderState(
            payload = previewPayload,
            appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID
        )

        val requested = GlanceAppWidgetManager(context).requestPinGlanceAppWidget(
            receiver = StudyWidgetReceiver::class.java,
            preview = StudyWidget(previewStateOverride = previewState),
            successCallback = callback
        )
        return if (requested) PinWidgetOutcome.REQUESTED else PinWidgetOutcome.UNSUPPORTED
    }

    suspend fun pinQuickResumeWidget(context: Context): PinWidgetOutcome {
        val appWidgetManager = AppWidgetManager.getInstance(context)
        if (!appWidgetManager.isRequestPinAppWidgetSupported) {
            return PinWidgetOutcome.UNSUPPORTED
        }

        val entryPoint = EntryPointAccessors.fromApplication(
            context.applicationContext,
            StudyWidgetEntryPoint::class.java
        )
        val store = entryPoint.studyWidgetStore()
        val config = WidgetSubjectConfig(
            appWidgetId = AppWidgetManager.INVALID_APPWIDGET_ID,
            subjectId = null,
            subjectTitle = null,
            courseId = 0L,
            courseTitle = ""
        )
        store.savePendingPinConfig(config)

        val callback = PendingIntent.getBroadcast(
            context,
            requestCodeCounter.getAndIncrement(),
            Intent(context, PinWidgetSuccessReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
        )
        val previewState = store.resolveRenderState(AppWidgetManager.INVALID_APPWIDGET_ID)

        val requested = GlanceAppWidgetManager(context).requestPinGlanceAppWidget(
            receiver = StudyWidgetReceiver::class.java,
            preview = StudyWidget(previewStateOverride = previewState),
            successCallback = callback
        )
        return if (requested) PinWidgetOutcome.REQUESTED else PinWidgetOutcome.UNSUPPORTED
    }
}

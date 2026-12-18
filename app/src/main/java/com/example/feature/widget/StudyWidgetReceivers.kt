package com.example.feature.widget

import android.appwidget.AppWidgetManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import dagger.hilt.android.EntryPointAccessors
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class StudyWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StudyWidget()

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        runCatching {
            EntryPointAccessors.fromApplication(
                context.applicationContext,
                StudyWidgetEntryPoint::class.java
            ).studyWidgetStore().removeWidgetConfigs(appWidgetIds)
        }
        super.onDeleted(context, appWidgetIds)
    }
}

class PinWidgetSuccessReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val appWidgetId = intent.getIntExtra(
            AppWidgetManager.EXTRA_APPWIDGET_ID,
            AppWidgetManager.INVALID_APPWIDGET_ID
        )
        CoroutineScope(Dispatchers.Default).launch {
            try {
                val entryPoint = EntryPointAccessors.fromApplication(
                    context.applicationContext,
                    StudyWidgetEntryPoint::class.java
                )
                val store = entryPoint.studyWidgetStore()
                val sync = entryPoint.studyWidgetSyncController()
                val pending = store.consumePendingPinConfig()
                if (pending != null && appWidgetId != AppWidgetManager.INVALID_APPWIDGET_ID) {
                    store.saveWidgetConfig(pending.copy(appWidgetId = appWidgetId))
                    sync.refreshWidget(appWidgetId)
                } else {
                    sync.refreshAllWidgets()
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}

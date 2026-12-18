package com.example.core.offline

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.R

interface OfflineForegroundNotifier {
    fun onProgressUpdated(activeCount: Int, progressPercent: Int?, currentTitle: String?)
    fun onProgressUpdated(
        activeCount: Int,
        progressPercent: Int?,
        currentTitle: String?,
        transferDetail: String?
    ) = onProgressUpdated(activeCount, progressPercent, currentTitle)

    fun onAllFinished()
}

class AndroidOfflineForegroundNotifier(
    private val context: Context
) : OfflineForegroundNotifier {

    override fun onProgressUpdated(activeCount: Int, progressPercent: Int?, currentTitle: String?) {
        onProgressUpdated(activeCount, progressPercent, currentTitle, null)
    }

    override fun onProgressUpdated(
        activeCount: Int,
        progressPercent: Int?,
        currentTitle: String?,
        transferDetail: String?
    ) {
        if (activeCount <= 0) {
            onAllFinished()
            return
        }
        runCatching {
            val intent = Intent(context, OfflineDownloadService::class.java).apply {
                action = OfflineDownloadService.ACTION_UPDATE_PROGRESS
                putExtra(OfflineDownloadService.EXTRA_ACTIVE_COUNT, activeCount)
                putExtra(OfflineDownloadService.EXTRA_PROGRESS_PERCENT, progressPercent ?: -1)
                putExtra(OfflineDownloadService.EXTRA_TITLE, currentTitle.orEmpty())
                putExtra(OfflineDownloadService.EXTRA_TRANSFER_DETAIL, transferDetail.orEmpty())
            }
            ContextCompat.startForegroundService(context, intent)
        }
    }

    override fun onAllFinished() {
        runCatching {
            val intent = Intent(context, OfflineDownloadService::class.java).apply {
                action = OfflineDownloadService.ACTION_STOP
            }
            context.startService(intent)
        }
    }
}

class OfflineDownloadService : Service() {

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        ensureChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
                return START_NOT_STICKY
            }
            else -> {
                val activeCount = intent?.getIntExtra(EXTRA_ACTIVE_COUNT, 1)?.coerceAtLeast(1) ?: 1
                val percent = intent?.getIntExtra(EXTRA_PROGRESS_PERCENT, -1) ?: -1
                val title = intent?.getStringExtra(EXTRA_TITLE).orEmpty()
                val detail = intent?.getStringExtra(EXTRA_TRANSFER_DETAIL).orEmpty()
                val notification = buildNotification(activeCount, percent, title, detail)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    startForeground(
                        NOTIFICATION_ID,
                        notification,
                        ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
                    )
                } else {
                    startForeground(NOTIFICATION_ID, notification)
                }
            }
        }
        return START_NOT_STICKY
    }

    private fun buildNotification(
        activeCount: Int,
        progressPercent: Int,
        title: String,
        transferDetail: String
    ): Notification {
        val contentTitle = if (activeCount == 1 && title.isNotBlank()) {
            "Downloading $title"
        } else {
            "Downloading $activeCount lesson${if (activeCount == 1) "" else "s"}"
        }
        val contentText = when {
            transferDetail.isNotBlank() && progressPercent in 0..100 -> "$progressPercent% • $transferDetail"
            progressPercent in 0..100 -> "Encrypted offline save • $progressPercent%"
            transferDetail.isNotBlank() -> transferDetail
            else -> "Saving encrypted video for offline study"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(contentTitle)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_PROGRESS)

        if (progressPercent in 0..100) {
            builder.setProgress(100, progressPercent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun ensureChannel() {
        val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) == null) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Offline Video Downloads",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows progress for encrypted offline lesson downloads"
                setShowBadge(false)
            }
            manager.createNotificationChannel(channel)
        }
    }

    companion object {
        const val CHANNEL_ID = "amarstudy_offline_downloads"
        const val NOTIFICATION_ID = 4201
        const val ACTION_UPDATE_PROGRESS = "com.example.offline.ACTION_UPDATE_PROGRESS"
        const val ACTION_STOP = "com.example.offline.ACTION_STOP"
        const val EXTRA_ACTIVE_COUNT = "extra_active_count"
        const val EXTRA_PROGRESS_PERCENT = "extra_progress_percent"
        const val EXTRA_TITLE = "extra_title"
        const val EXTRA_TRANSFER_DETAIL = "extra_transfer_detail"
    }
}

package com.example.feature.player

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.AppResult
import com.example.core.offline.DeviceCodecCapabilities
import com.example.core.offline.OfflineDownloadManager
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.VideoLesson
import com.example.feature.coursedetails.LessonOfflineDownloadSection
import com.example.feature.downloads.OfflineQualityPickerSheet

@Composable
internal fun PlayerOfflineActions(
    manager: OfflineDownloadManager,
    lessonId: Long,
    courseId: Long,
    lessonTitle: String,
    courseTitle: String,
    serverOneAvailable: Boolean = false
) {
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    val defaultQuality by manager.defaultQuality.collectAsStateWithLifecycle()
    val rememberChoice by manager.rememberQualityChoice.collectAsStateWithLifecycle()
    val download = downloads.firstOrNull { it.lessonId == lessonId }
    var eligibility by remember(lessonId) { mutableStateOf<OfflineEligibility?>(null) }
    var error by remember(lessonId) { mutableStateOf<String?>(null) }
    var confirmRemoval by remember(lessonId) { mutableStateOf(false) }
    var showQualitySheet by remember(lessonId) { mutableStateOf(false) }
    val hevcSupported = remember { DeviceCodecCapabilities.supportsHevc() }

    LaunchedEffect(manager, lessonId) { eligibility = manager.checkLessonOfflineEligibility(lessonId) }

    Column {
        LessonOfflineDownloadSection(
            lesson = VideoLesson(id = lessonId, chapterId = 0, courseId = courseId, title = lessonTitle),
            eligibility = eligibility,
            downloadItem = download,
            onDownloadClick = {
                if (rememberChoice) {
                    error = (manager.enqueueDownload(
                        lessonId = lessonId,
                        courseId = courseId,
                        courseTitle = courseTitle,
                        lessonTitle = lessonTitle,
                        preferredQuality = defaultQuality.key
                    ) as? AppResult.Error)?.message
                } else {
                    showQualitySheet = true
                }
            },
            onPauseClick = { manager.pauseDownload(lessonId) },
            onResumeClick = { manager.resumeDownload(lessonId) },
            onRetryClick = { manager.retryDownload(lessonId) },
            preferredQualityLabel = defaultQuality.shortLabel,
            onChangeQualityClick = { showQualitySheet = true }
        )
        if (download != null && download.status in setOf(
                OfflineDownloadStatus.QUEUED, OfflineDownloadStatus.DOWNLOADING,
                OfflineDownloadStatus.PAUSED, OfflineDownloadStatus.WAITING_FOR_WIFI
            )
        ) {
            if (serverOneAvailable) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = download.preferServerOne, onClick = { manager.switchDownloadServer(lessonId, true) },
                        label = { Text("SRV-1") })
                    FilterChip(selected = !download.preferServerOne, onClick = { manager.switchDownloadServer(lessonId, false) },
                        label = { Text("SRV-2") })
                    TextButton(onClick = { manager.cancelDownload(lessonId) }) { Text("Cancel") }
                }
                Text("Changing servers starts a fresh encrypted copy.", style = MaterialTheme.typography.labelSmall)
            } else {
                TextButton(onClick = { manager.cancelDownload(lessonId) }) { Text("Cancel download") }
            }
        }
        if (download?.status == OfflineDownloadStatus.READY) {
            TextButton(
                onClick = { confirmRemoval = true },
                modifier = Modifier.height(48.dp)
            ) {
                Text("Remove offline copy")
            }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }

    if (showQualitySheet) {
        OfflineQualityPickerSheet(
            lessonTitle = lessonTitle,
            eligibility = eligibility,
            existingDownload = download,
            initialQuality = defaultQuality,
            initialRememberChoice = rememberChoice,
            hevcSupported = hevcSupported,
            onConfirmDownload = { preset, rememberSelection ->
                showQualitySheet = false
                manager.setDefaultQuality(preset, rememberSelection)
                error = (manager.enqueueDownload(
                    lessonId = lessonId,
                    courseId = courseId,
                    courseTitle = courseTitle,
                    lessonTitle = lessonTitle,
                    preferredQuality = preset.key,
                    forceRedownload = download?.status == OfflineDownloadStatus.READY
                ) as? AppResult.Error)?.message
            },
            onDismiss = { showQualitySheet = false },
            onDeleteExisting = if (download != null) {
                {
                    showQualitySheet = false
                    confirmRemoval = true
                }
            } else null
        )
    }

    if (confirmRemoval) AlertDialog(
        onDismissRequest = { confirmRemoval = false },
        title = { Text("Remove this offline copy?") },
        text = { Text("You can download the lesson again while you have offline access.") },
        confirmButton = {
            TextButton(
                onClick = {
                    manager.deleteDownload(lessonId)
                    confirmRemoval = false
                }
            ) { Text("Remove") }
        },
        dismissButton = {
            TextButton(onClick = { confirmRemoval = false }) { Text("Cancel") }
        }
    )
}

package com.example.feature.player

import androidx.compose.foundation.layout.Column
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.common.AppResult
import com.example.core.offline.OfflineDownloadManager
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.VideoLesson
import com.example.feature.coursedetails.LessonOfflineDownloadSection

@Composable
internal fun PlayerOfflineActions(
    manager: OfflineDownloadManager,
    lessonId: Long,
    courseId: Long,
    lessonTitle: String,
    courseTitle: String
) {
    val downloads by manager.downloads.collectAsStateWithLifecycle()
    val download = downloads.firstOrNull { it.lessonId == lessonId }
    var eligibility by remember(lessonId) { mutableStateOf<OfflineEligibility?>(null) }
    var error by remember(lessonId) { mutableStateOf<String?>(null) }
    var confirmRemoval by remember(lessonId) { mutableStateOf(false) }
    LaunchedEffect(manager, lessonId) { eligibility = manager.checkLessonOfflineEligibility(lessonId) }
    Column {
        LessonOfflineDownloadSection(
            lesson = VideoLesson(id = lessonId, chapterId = 0, courseId = courseId, title = lessonTitle),
            eligibility = eligibility,
            downloadItem = download,
            onDownloadClick = {
                error = (manager.enqueueDownload(lessonId, courseId, courseTitle, lessonTitle) as? AppResult.Error)?.message
            },
            onPauseClick = { manager.pauseDownload(lessonId) },
            onResumeClick = { manager.resumeDownload(lessonId) },
            onRetryClick = { manager.retryDownload(lessonId) }
        )
        if (download?.status == OfflineDownloadStatus.READY) {
            TextButton(onClick = { confirmRemoval = true }) { Text("Remove offline copy") }
        }
        error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    if (confirmRemoval) AlertDialog(
        onDismissRequest = { confirmRemoval = false },
        title = { Text("Remove this offline copy?") },
        text = { Text("You can download the lesson again while you have offline access.") },
        confirmButton = { TextButton(onClick = {
            manager.deleteDownload(lessonId)
            confirmRemoval = false
        }) { Text("Remove") } },
        dismissButton = { TextButton(onClick = { confirmRemoval = false }) { Text("Cancel") } }
    )
}

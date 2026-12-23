package com.example.feature.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.offline.OfflineDownloadManager
import com.example.domain.model.VideoLesson
import com.example.domain.model.LessonMaterialDocument
import com.example.feature.coursedetails.CurriculumBrowserViewModel
import com.example.feature.coursedetails.DriveReaderButtons

@Composable
internal fun PulseLessonTools(
    lessonId: Long,
    courseId: Long,
    title: String,
    courseTitle: String,
    onAsk: () -> Unit,
    onOpenDocument: (Long, String, String, String) -> Unit,
    viewModel: CurriculumBrowserViewModel = hiltViewModel()
) {
    val bookmarks by viewModel.bookmarkedLessonIds.collectAsStateWithLifecycle()
    val bookmarkError by viewModel.bookmarkError.collectAsStateWithLifecycle()
    val materials by viewModel.lessonMaterialsState.collectAsStateWithLifecycle()
    var preview by remember(lessonId) { mutableStateOf<LessonMaterialDocument?>(null) }
    LaunchedEffect(lessonId) { viewModel.loadLessonMaterials(lessonId) }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onAsk, modifier = Modifier.weight(1f)) { Text("Ask AI") }
        OutlinedButton(
            onClick = {
                viewModel.toggleLessonBookmark(
                    VideoLesson(id = lessonId, chapterId = 0, courseId = courseId, title = title),
                    courseTitle
                )
            },
            modifier = Modifier.weight(1f)
        ) { Text(if (lessonId in bookmarks) "Saved" else "Save") }
    }
    bookmarkError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    if (materials.lessonId == lessonId) {
        if (materials.documents.isNotEmpty()) {
            Text("Lecture sheets", style = MaterialTheme.typography.titleMedium)
        }
        materials.documents.forEach { document ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Lecture Sheet", style = MaterialTheme.typography.titleSmall)
                        Text(document.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.labelSmall)
                        document.sizeBytes?.let {
                            Text(OfflineDownloadManager.formatBytes(it), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    TextButton(onClick = { preview = document }) { Text("View") }
                }
            }
        }
        DriveReaderButtons(materials.drivePreviews)
        materials.openErrorMessage?.let { Text(it, color = MaterialTheme.colorScheme.error) }
    }
    preview?.let { document ->
        PulseSheetPreview(
            title, document,
            fetchFile = { viewModel.downloadSheetForPlayer(document) },
            onOpenFull = { viewModel.openOrDownloadLectureSheet(document, onOpenDocument) },
            onDismiss = { preview = null }
        )
    }
}

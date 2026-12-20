package com.example.feature.coursedetails

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.components.SectionHeader
import com.example.core.offline.OfflineDownloadManager
import com.example.data.model.isValidHttpsYouTubeUrl
import com.example.data.repository.WorkerLessonMaterialsRepository
import com.example.domain.model.LessonMaterialDocument
import com.example.domain.model.SheetDownloadPhase
import com.example.domain.model.SheetDownloadState
import com.example.domain.model.lessonSheetStateKey
import java.util.Locale

data class LessonMaterialsUiState(
    val lessonId: Long = -1L,
    val isLoading: Boolean = false,
    val documents: List<LessonMaterialDocument> = emptyList(),
    val youtubeLinks: List<String> = emptyList(),
    val isAdmin: Boolean = false,
    val errorMessage: String? = null,
    val errorCode: String? = null,
    val openErrorMessage: String? = null,
    val driveLinks: List<String> = emptyList()
)

fun LazyListScope.lessonAdminYouTubeItems(
    materialsState: LessonMaterialsUiState,
    onOpenYouTubeUrl: (String) -> Unit
) {
    val validLinks = if (materialsState.isAdmin) {
        materialsState.youtubeLinks.filter { isValidHttpsYouTubeUrl(it) }
    } else {
        emptyList()
    }
    if (!materialsState.isAdmin || validLinks.isEmpty()) return

    item(key = "lesson_youtube_section") {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .testTag("lesson_youtube_section"),
            shape = MaterialTheme.shapes.large,
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f)
            ),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OndemandVideo,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = "Admin YouTube Reference",
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                validLinks.forEachIndexed { index, link ->
                    val label = if (validLinks.size == 1) {
                        "Open in YouTube"
                    } else {
                        "Open in YouTube (${index + 1})"
                    }
                    OutlinedButton(
                        onClick = { onOpenYouTubeUrl(link) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("lesson_youtube_button_$index")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = label)
                    }
                }
            }
        }
    }
}

fun LazyListScope.lessonDriveResourceItems(materialsState: LessonMaterialsUiState) {
    val links = materialsState.driveLinks
    if (links.isEmpty()) return

    item(key = "lesson_drive_resources") {
        val uriHandler = LocalUriHandler.current
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Google Drive resources", style = MaterialTheme.typography.titleSmall)
            links.forEachIndexed { index, link ->
                OutlinedButton(onClick = { uriHandler.openUri(link) }) {
                    Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(if (links.size == 1) "Open in Google Drive" else "Open resource ${index + 1}")
                }
            }
        }
    }
}

fun LazyListScope.lessonLectureSheetsItems(
    lessonId: Long,
    materialsState: LessonMaterialsUiState,
    sheetDownloads: Map<String, SheetDownloadState>,
    onDocumentActionClick: (LessonMaterialDocument) -> Unit,
    onRetryMaterials: () -> Unit,
    onDismissOpenError: () -> Unit
) {
    if (materialsState.isLoading &&
        materialsState.documents.isEmpty() &&
        materialsState.errorMessage == null
    ) {
        item(key = "lecture_sheets_loading") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lecture_sheets_loading"),
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp
                    )
                    Text(
                        text = "Checking lecture sheets…",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        return
    }

    if (materialsState.errorMessage != null && materialsState.documents.isEmpty()) {
        item(key = "lecture_sheets_header_error") {
            SectionHeader(
                title = "Lecture sheets",
                modifier = Modifier.testTag("lecture_sheets_section_header")
            )
        }
        item(key = "lecture_sheets_error_card") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lecture_sheets_error_card"),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudOff,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                        Text(
                            text = materialsState.errorMessage,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    OutlinedButton(
                        onClick = onRetryMaterials,
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("lesson_materials_retry_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Retry")
                    }
                }
            }
        }
        return
    }

    if (materialsState.documents.isEmpty()) {
        // Hide the Lecture sheets section completely when the list is empty.
        return
    }

    item(key = "lecture_sheets_header") {
        SectionHeader(
            title = "Lecture sheets",
            modifier = Modifier.testTag("lecture_sheets_section_header")
        )
    }

    if (!materialsState.openErrorMessage.isNullOrBlank()) {
        item(key = "lecture_sheets_open_error") {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lecture_sheets_open_error")
                    .clickable(onClick = onDismissOpenError),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.errorContainer
            ) {
                Text(
                    text = materialsState.openErrorMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }

    items(
        items = materialsState.documents,
        key = { "sheet_${lessonId}_${it.id}" }
    ) { doc ->
        val downloadState = sheetDownloads[lessonSheetStateKey(lessonId, doc.id)]
        LectureSheetCard(
            document = doc,
            downloadState = downloadState,
            onActionClick = { onDocumentActionClick(doc) }
        )
    }
}

@Composable
fun LectureSheetCard(
    document: LessonMaterialDocument,
    downloadState: SheetDownloadState?,
    onActionClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val mimeLower = document.mimeType?.lowercase(Locale.US).orEmpty()
    val isPdf = "pdf" in mimeLower || document.title.lowercase(Locale.US).endsWith(".pdf")
    val isImage = mimeLower.startsWith("image/")

    val typeLabel = WorkerLessonMaterialsRepository.formatMimeLabel(document.mimeType)
    val sizeLabel = document.sizeBytes?.takeIf { it > 0L }?.let { OfflineDownloadManager.formatBytes(it) }
    val metadataText = listOfNotNull(typeLabel, sizeLabel).joinToString(" • ")

    val phase = downloadState?.phase ?: SheetDownloadPhase.IDLE

    Card(
        modifier = modifier
            .fillMaxWidth()
            .testTag("lecture_sheet_card_${document.id}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Surface(
                    modifier = Modifier.size(44.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = when {
                        isPdf -> MaterialTheme.colorScheme.errorContainer
                        isImage -> MaterialTheme.colorScheme.tertiaryContainer
                        else -> MaterialTheme.colorScheme.secondaryContainer
                    }
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = when {
                                isPdf -> Icons.Rounded.PictureAsPdf
                                isImage -> Icons.Rounded.Image
                                else -> Icons.Rounded.Description
                            },
                            contentDescription = typeLabel ?: "Lecture sheet",
                            tint = when {
                                isPdf -> MaterialTheme.colorScheme.error
                                isImage -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.secondary
                            }
                        )
                    }
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = document.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (metadataText.isNotBlank()) {
                        Text(
                            text = metadataText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                when (phase) {
                    SheetDownloadPhase.IDLE -> {
                        FilledTonalButton(
                            onClick = onActionClick,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("lecture_sheet_action_${document.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = "Open or download ${document.title}",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open")
                        }
                    }
                    SheetDownloadPhase.DOWNLOADING -> {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("lecture_sheet_downloading_${document.id}"),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.5.dp
                            )
                        }
                    }
                    SheetDownloadPhase.READY -> {
                        FilledTonalButton(
                            onClick = onActionClick,
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                            colors = ButtonDefaults.filledTonalButtonColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("lecture_sheet_open_${document.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = "Open saved ${document.title}",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Open")
                        }
                    }
                    SheetDownloadPhase.FAILED -> {
                        TextButton(
                            onClick = onActionClick,
                            modifier = Modifier
                                .defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
                                .testTag("lecture_sheet_retry_${document.id}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = "Retry ${document.title}",
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Retry")
                        }
                    }
                }
            }

            if (phase == SheetDownloadPhase.DOWNLOADING && downloadState != null) {
                val fraction = downloadState.progressFraction
                if (fraction != null) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .testTag("lecture_sheet_progress_${document.id}")
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .testTag("lecture_sheet_progress_${document.id}")
                    )
                }
                val progressText = when {
                    downloadState.totalBytes != null && downloadState.totalBytes > 0L -> {
                        val pct = downloadState.progressPercent ?: 0
                        "Downloading ${OfflineDownloadManager.formatBytes(downloadState.downloadedBytes)} / ${OfflineDownloadManager.formatBytes(downloadState.totalBytes)} ($pct%)"
                    }
                    downloadState.downloadedBytes > 0L -> {
                        "Downloading ${OfflineDownloadManager.formatBytes(downloadState.downloadedBytes)}…"
                    }
                    else -> "Downloading lecture sheet…"
                }
                Text(
                    text = progressText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            if (phase == SheetDownloadPhase.FAILED && !downloadState?.errorMessage.isNullOrBlank()) {
                Text(
                    text = downloadState.errorMessage.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.testTag("lecture_sheet_error_text_${document.id}")
                )
            }
        }
    }
}

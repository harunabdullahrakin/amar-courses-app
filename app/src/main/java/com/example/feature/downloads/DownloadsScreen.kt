package com.example.feature.downloads

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.offline.DeviceCodecCapabilities
import com.example.core.offline.OfflineDownloadManager
import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineQualityPreset

@Composable
fun DownloadsScreen(
    onNavigateBack: () -> Unit,
    onPlayOfflineLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) -> Unit,
    viewModel: DownloadsViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { /* Gracefully continue even if notification permission is declined */ }

    LaunchedEffect(uiState.groupedDownloads.isNotEmpty()) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU && uiState.groupedDownloads.isNotEmpty()) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            }
        }
    }

    DownloadsContent(
        uiState = uiState,
        onNavigateBack = onNavigateBack,
        onPlayOfflineLesson = onPlayOfflineLesson,
        onPause = viewModel::pauseDownload,
        onResume = viewModel::resumeDownload,
        onRetry = viewModel::retryDownload,
        onCancel = viewModel::cancelDownload,
        onDelete = viewModel::deleteDownload,
        onToggleWifiOnly = viewModel::setWifiOnly,
        onRecheckGrants = viewModel::recheckGrants,
        onSelectDefaultQuality = viewModel::setDefaultQuality,
        onChangeItemQuality = viewModel::changeDownloadQuality
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DownloadsContent(
    uiState: DownloadsUiState,
    onNavigateBack: () -> Unit,
    onPlayOfflineLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) -> Unit,
    onPause: (Long) -> Unit,
    onResume: (Long) -> Unit,
    onRetry: (Long) -> Unit,
    onCancel: (Long) -> Unit,
    onDelete: (Long) -> Unit,
    onToggleWifiOnly: (Boolean) -> Unit,
    onRecheckGrants: () -> Unit,
    onSelectDefaultQuality: (OfflineQualityPreset) -> Unit = {},
    onChangeItemQuality: (OfflineDownloadItem, OfflineQualityPreset) -> Unit = { _, _ -> }
) {
    var qualitySheetItem by remember { mutableStateOf<OfflineDownloadItem?>(null) }
    val hevcSupported = remember { DeviceCodecCapabilities.supportsHevc() }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = "Offline Downloads",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = onNavigateBack,
                        modifier = Modifier.testTag("downloads_back_button")
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Navigate back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = onRecheckGrants,
                        enabled = !uiState.isRefreshingGrants,
                        modifier = Modifier.testTag("downloads_refresh_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Recheck offline access"
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                )
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .testTag("downloads_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Storage & Wi-Fi-only settings card
            item(key = "storage_and_wifi_card") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Storage,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = "Encrypted Offline Storage",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Stored in private app storage • Never in Gallery",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = OfflineDownloadManager.formatBytes(uiState.totalStorageBytes),
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier
                                        .padding(horizontal = 10.dp, vertical = 5.dp)
                                        .testTag("downloads_storage_used_text")
                                )
                            }
                        }

                        val available = uiState.availableStorageBytes
                        if (available != null && available >= 0L) {
                            val totalDeviceCapacity = (uiState.totalStorageBytes + available).coerceAtLeast(1L)
                            val storageFraction = (uiState.totalStorageBytes.toFloat() / totalDeviceCapacity.toFloat())
                                .coerceIn(0f, 1f)
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                LinearProgressIndicator(
                                    progress = { storageFraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(RoundedCornerShape(3.dp))
                                )
                                val lessonCount = uiState.groupedDownloads.sumOf { it.items.size }
                                Text(
                                    text = "$lessonCount offline lesson${if (lessonCount == 1) "" else "s"} • ${OfflineDownloadManager.formatBytes(available)} free on device",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.HighQuality,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "Default download quality",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                OfflineQualityPreset.entries.forEach { preset ->
                                    val selected = uiState.defaultQuality == preset
                                    val label = if (preset == OfflineQualityPreset.RECOMMENDED) {
                                        "${preset.shortLabel} • Rec"
                                    } else {
                                        preset.shortLabel
                                    }
                                    FilterChip(
                                        selected = selected,
                                        onClick = { onSelectDefaultQuality(preset) },
                                        label = { Text(label) },
                                        modifier = Modifier
                                            .minimumInteractiveComponentSize()
                                            .testTag("downloads_default_quality_${preset.key}")
                                    )
                                }
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Wifi,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.secondary
                                )
                                Column {
                                    Text(
                                        text = "Download on Wi-Fi only",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "Pause mobile-data transfers automatically",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Switch(
                                checked = uiState.wifiOnly,
                                onCheckedChange = onToggleWifiOnly,
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .testTag("downloads_wifi_only_switch")
                            )
                        }
                    }
                }
            }

            if (!uiState.isOfflineFeatureEnabled) {
                item(key = "offline_disabled_notice") {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("downloads_disabled_notice"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = "New downloads are unavailable right now. Existing downloads remain available until their offline access expires.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer
                            )
                        }
                    }
                }
            }

            if (uiState.groupedDownloads.isEmpty()) {
                item(key = "downloads_empty") {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 32.dp)
                            .testTag("downloads_empty_state"),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateView(
                            icon = Icons.Rounded.CloudOff,
                            title = "No offline downloads yet",
                            subtitle = "Authorized video lessons you save for offline study will appear here, grouped by course."
                        )
                    }
                }
            } else {
                uiState.groupedDownloads.forEach { group ->
                    item(key = "course_header_${group.courseId}") {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("downloads_course_group_${group.courseId}"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = group.courseTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onBackground,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = OfflineDownloadManager.formatBytes(group.totalStorageBytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    items(group.items, key = { "${it.accountId}_${it.lessonId}" }) { item ->
                        OfflineDownloadCard(
                            item = item,
                            onPlay = {
                                onPlayOfflineLesson(
                                    item.lessonId,
                                    item.courseId,
                                    item.lessonTitle,
                                    item.courseTitle
                                )
                            },
                            onPause = { onPause(item.lessonId) },
                            onResume = { onResume(item.lessonId) },
                            onRetry = { onRetry(item.lessonId) },
                            onCancel = { onCancel(item.lessonId) },
                            onDelete = { onDelete(item.lessonId) },
                            onChangeQuality = { qualitySheetItem = item }
                        )
                    }
                }
            }
        }
    }

    val editingItem = qualitySheetItem
    if (editingItem != null) {
        OfflineQualityPickerSheet(
            lessonTitle = editingItem.lessonTitle,
            eligibility = null,
            existingDownload = editingItem,
            initialQuality = OfflineQualityPreset.fromKey(editingItem.resolvedQuality.ifBlank { editingItem.requestedQuality }),
            initialRememberChoice = false,
            hevcSupported = hevcSupported,
            onConfirmDownload = { preset, _ ->
                qualitySheetItem = null
                onChangeItemQuality(editingItem, preset)
            },
            onDismiss = { qualitySheetItem = null },
            onPlayExisting = if (editingItem.status == OfflineDownloadStatus.READY) {
                {
                    qualitySheetItem = null
                    onPlayOfflineLesson(
                        editingItem.lessonId,
                        editingItem.courseId,
                        editingItem.lessonTitle,
                        editingItem.courseTitle
                    )
                }
            } else null,
            onDeleteExisting = {
                qualitySheetItem = null
                onDelete(editingItem.lessonId)
            }
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OfflineDownloadCard(
    item: OfflineDownloadItem,
    onPlay: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onRetry: () -> Unit,
    onCancel: () -> Unit,
    onDelete: () -> Unit,
    onChangeQuality: () -> Unit
) {
    val statusMeta = downloadStatusUiMeta(item.status)
    val showProgressBar = item.status == OfflineDownloadStatus.DOWNLOADING ||
        item.status == OfflineDownloadStatus.VERIFYING ||
        item.status == OfflineDownloadStatus.QUEUED ||
        item.status == OfflineDownloadStatus.PAUSED ||
        item.status == OfflineDownloadStatus.WAITING_FOR_WIFI

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("download_item_card_${item.lessonId}"),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = item.lessonTitle,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(10.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = statusMeta.containerColor,
                    modifier = Modifier.testTag("download_status_${item.lessonId}")
                ) {
                    Text(
                        text = statusMeta.label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = statusMeta.contentColor,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    )
                }
            }

            // Quality, codec & stream cache reuse metadata badges
            if (item.qualityBadgeText.isNotBlank() || item.reusedCachedBytes > 0L || item.activeConcurrency > 1) {
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (item.qualityBadgeText.isNotBlank()) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            modifier = Modifier.testTag("download_quality_badge_${item.lessonId}")
                        ) {
                            Text(
                                text = item.qualityBadgeText,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Medium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                    if (item.status == OfflineDownloadStatus.DOWNLOADING && item.activeConcurrency > 1) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.tertiaryContainer
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Speed,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.size(12.dp)
                                )
                                Text(
                                    text = "${item.activeConcurrency}x threads",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                            }
                        }
                    }
                    if (item.reusedCachedBytes > 0L) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                        ) {
                            Text(
                                text = "Reused ${OfflineDownloadManager.formatBytes(item.reusedCachedBytes)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
            }

            // Size + percentage + speed + ETA + 202 preparing phase/progress
            val speedText = item.downloadSpeedBytesPerSec.takeIf {
                it > 0L && item.status == OfflineDownloadStatus.DOWNLOADING
            }?.let { OfflineDownloadManager.formatSpeed(it) }
            val etaText = item.etaSeconds?.takeIf {
                it > 0L && item.status == OfflineDownloadStatus.DOWNLOADING
            }?.let { OfflineDownloadManager.formatEta(it) }

            val sizeLabel = when {
                item.status == OfflineDownloadStatus.DOWNLOADING && !item.preparingPhase.isNullOrBlank() -> {
                    val phaseText = item.preparingPhase
                    val prepPct = item.preparingProgressPercent
                    if (prepPct != null && !phaseText.contains("%")) {
                        "$phaseText • $prepPct%"
                    } else {
                        phaseText
                    }
                }
                item.totalBytes != null && item.totalBytes > 0L -> {
                    val pct = item.progressPercent ?: 0
                    val base = "${OfflineDownloadManager.formatBytes(item.downloadedBytes)} / ${OfflineDownloadManager.formatBytes(item.totalBytes)} ($pct%)"
                    listOfNotNull(base, speedText, etaText).joinToString(" • ")
                }
                item.downloadedBytes > 0L -> {
                    val base = "${OfflineDownloadManager.formatBytes(item.downloadedBytes)} downloaded"
                    listOfNotNull(base, speedText, etaText).joinToString(" • ")
                }
                else -> {
                    "Size pending"
                }
            }

            Text(
                text = if (item.grantId.isNotBlank() && item.downloadUrl.isBlank()) "Server 1 · $sizeLabel" else sizeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.testTag("download_size_${item.lessonId}")
            )

            if (showProgressBar) {
                val prepFraction = item.preparingProgressPercent?.let { (it / 100f).coerceIn(0f, 1f) }
                val fraction = if (!item.preparingPhase.isNullOrBlank()) prepFraction else item.progressFraction
                if (fraction != null && item.status != OfflineDownloadStatus.VERIFYING) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .testTag("download_progress_determinate_${item.lessonId}")
                    )
                } else {
                    LinearProgressIndicator(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(7.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .testTag("download_progress_indeterminate_${item.lessonId}")
                    )
                }
            }

            if (!item.errorMessage.isNullOrBlank()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = item.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }

            // Action row (strictly Play/Pause/Resume/Retry/Cancel/Delete — never Share/Export/Open With)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                when (item.status) {
                    OfflineDownloadStatus.READY -> {
                        Button(
                            onClick = onPlay,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("download_play_${item.lessonId}")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Play Offline")
                        }
                        IconButton(
                            onClick = onChangeQuality,
                            modifier = Modifier.testTag("download_quality_button_${item.lessonId}")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Tune,
                                contentDescription = "Change download quality",
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("download_delete_${item.lessonId}")
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }

                    OfflineDownloadStatus.DOWNLOADING,
                    OfflineDownloadStatus.QUEUED,
                    OfflineDownloadStatus.WAITING_FOR_WIFI -> {
                        OutlinedButton(
                            onClick = onPause,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("download_pause_${item.lessonId}")
                        ) {
                            Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Pause")
                        }
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("download_cancel_${item.lessonId}")
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    }

                    OfflineDownloadStatus.PAUSED -> {
                        Button(
                            onClick = onResume,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("download_resume_${item.lessonId}")
                        ) {
                            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("Resume")
                        }
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("download_cancel_${item.lessonId}")
                        ) {
                            Icon(Icons.Rounded.Cancel, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Cancel")
                        }
                    }

                    OfflineDownloadStatus.VERIFYING -> {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Authenticating encrypted chunks...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = onCancel,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("download_cancel_${item.lessonId}")
                        ) {
                            Text("Cancel")
                        }
                    }

                    OfflineDownloadStatus.EXPIRED,
                    OfflineDownloadStatus.FAILED -> {
                        if (!item.accessRevoked) {
                            val actionLabel = when {
                                item.needsRedownload -> "Re-download"
                                item.status == OfflineDownloadStatus.EXPIRED -> "Renew"
                                else -> "Retry"
                            }
                            Button(
                                onClick = onRetry,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("download_retry_${item.lessonId}")
                            ) {
                                Icon(
                                    imageVector = if (item.status == OfflineDownloadStatus.EXPIRED && !item.needsRedownload) {
                                        Icons.Rounded.Schedule
                                    } else {
                                        Icons.Rounded.Refresh
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(actionLabel)
                            }
                        }
                        OutlinedButton(
                            onClick = onDelete,
                            modifier = Modifier
                                .let { if (item.accessRevoked) it.weight(1f) else it }
                                .height(48.dp)
                                .testTag("download_delete_${item.lessonId}")
                        ) {
                            Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Delete")
                        }
                    }
                }
            }
        }
    }
}

private data class DownloadStatusMeta(
    val label: String,
    val containerColor: androidx.compose.ui.graphics.Color,
    val contentColor: androidx.compose.ui.graphics.Color
)

@Composable
private fun downloadStatusUiMeta(status: OfflineDownloadStatus): DownloadStatusMeta = when (status) {
    OfflineDownloadStatus.QUEUED -> DownloadStatusMeta(
        label = "Queued",
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    OfflineDownloadStatus.WAITING_FOR_WIFI -> DownloadStatusMeta(
        label = "Waiting for Wi-Fi",
        containerColor = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer
    )
    OfflineDownloadStatus.DOWNLOADING -> DownloadStatusMeta(
        label = "Downloading",
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.onPrimaryContainer
    )
    OfflineDownloadStatus.PAUSED -> DownloadStatusMeta(
        label = "Paused",
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    OfflineDownloadStatus.VERIFYING -> DownloadStatusMeta(
        label = "Verifying",
        containerColor = MaterialTheme.colorScheme.tertiaryContainer,
        contentColor = MaterialTheme.colorScheme.onTertiaryContainer
    )
    OfflineDownloadStatus.READY -> DownloadStatusMeta(
        label = "Ready Offline",
        containerColor = MaterialTheme.colorScheme.primaryContainer,
        contentColor = MaterialTheme.colorScheme.primary
    )
    OfflineDownloadStatus.EXPIRED -> DownloadStatusMeta(
        label = "Expired",
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    )
    OfflineDownloadStatus.FAILED -> DownloadStatusMeta(
        label = "Failed",
        containerColor = MaterialTheme.colorScheme.errorContainer,
        contentColor = MaterialTheme.colorScheme.onErrorContainer
    )
}

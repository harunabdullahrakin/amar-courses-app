package com.example.feature.downloads

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.offline.OfflineDownloadManager
import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.OfflineQualityPreset
import com.example.domain.model.OfflineVideoVariant

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OfflineQualityPickerSheet(
    lessonTitle: String,
    eligibility: OfflineEligibility?,
    existingDownload: OfflineDownloadItem?,
    initialQuality: OfflineQualityPreset = OfflineQualityPreset.DEFAULT,
    initialRememberChoice: Boolean = false,
    hevcSupported: Boolean = false,
    onConfirmDownload: (preset: OfflineQualityPreset, rememberChoice: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onPlayExisting: (() -> Unit)? = null,
    onDeleteExisting: (() -> Unit)? = null
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        OfflineQualityPickerContent(
            lessonTitle = lessonTitle,
            eligibility = eligibility,
            existingDownload = existingDownload,
            initialQuality = initialQuality,
            initialRememberChoice = initialRememberChoice,
            hevcSupported = hevcSupported,
            onConfirmDownload = onConfirmDownload,
            onDismiss = onDismiss,
            onPlayExisting = onPlayExisting,
            onDeleteExisting = onDeleteExisting
        )
    }
}

@Composable
internal fun OfflineQualityPickerContent(
    lessonTitle: String,
    eligibility: OfflineEligibility?,
    existingDownload: OfflineDownloadItem?,
    initialQuality: OfflineQualityPreset = OfflineQualityPreset.DEFAULT,
    initialRememberChoice: Boolean = false,
    hevcSupported: Boolean = false,
    onConfirmDownload: (preset: OfflineQualityPreset, rememberChoice: Boolean) -> Unit,
    onDismiss: () -> Unit,
    onPlayExisting: (() -> Unit)? = null,
    onDeleteExisting: (() -> Unit)? = null
) {
    var selectedPreset by remember(initialQuality) { mutableStateOf(initialQuality) }
    var rememberChoice by remember(initialRememberChoice) { mutableStateOf(initialRememberChoice) }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .navigationBarsPadding()
            .padding(horizontal = 20.dp)
            .padding(bottom = 20.dp)
            .testTag("quality_picker_sheet"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.Download,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Download video",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = lessonTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (existingDownload?.status == OfflineDownloadStatus.READY) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("quality_existing_download_banner"),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        val badge = existingDownload.qualityBadgeText.ifBlank {
                            existingDownload.resolvedQuality.uppercase()
                        }
                        Text(
                            text = "Already downloaded ($badge • ${OfflineDownloadManager.formatBytes(existingDownload.downloadedBytes)})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    }
                    if (onPlayExisting != null || onDeleteExisting != null) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            if (onPlayExisting != null) {
                                OutlinedButton(
                                    onClick = onPlayExisting,
                                    modifier = Modifier.height(48.dp)
                                ) {
                                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Play Offline")
                                }
                            }
                            if (onDeleteExisting != null) {
                                TextButton(
                                    onClick = onDeleteExisting,
                                    modifier = Modifier.height(48.dp)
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

        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OfflineQualityPreset.entries.forEach { preset ->
                val matchedVariant = findBestVariantForPreset(
                    variants = eligibility?.variants.orEmpty(),
                    preset = preset,
                    hevcSupported = hevcSupported
                )
                val sizeLabel = resolveVariantSizeLabel(
                    preset = preset,
                    variant = matchedVariant,
                    durationSeconds = eligibility?.durationSeconds
                )
                val codecTag = matchedVariant?.codec?.uppercase()?.takeIf { it.isNotBlank() }
                    ?.let { if (it == "H265" || it == "HEVC") "HEVC" else "H.264" }
                val isSelected = selectedPreset == preset

                QualityOptionCard(
                    preset = preset,
                    isSelected = isSelected,
                    sizeLabel = sizeLabel,
                    codecTag = codecTag,
                    onClick = { selectedPreset = preset }
                )
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clipSafeClickable(
                    role = Role.Checkbox,
                    onClick = { rememberChoice = !rememberChoice }
                )
                .padding(vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(
                checked = rememberChoice,
                onCheckedChange = { rememberChoice = it },
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("quality_remember_checkbox")
            )
            Text(
                text = "Remember my choice (don't ask again)",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedButton(
                onClick = onDismiss,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("quality_cancel_button")
            ) {
                Text("Cancel")
            }
            Button(
                onClick = { onConfirmDownload(selectedPreset, rememberChoice) },
                modifier = Modifier
                    .weight(1.4f)
                    .height(48.dp)
                    .testTag("quality_confirm_download_button")
            ) {
                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Download (${selectedPreset.shortLabel})")
            }
        }
    }
}

@Composable
private fun QualityOptionCard(
    preset: OfflineQualityPreset,
    isSelected: Boolean,
    sizeLabel: String?,
    codecTag: String?,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("quality_option_${preset.key}"),
        shape = RoundedCornerShape(14.dp),
        color = if (isSelected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
        },
        border = BorderStroke(
            width = if (isSelected) 1.5.dp else 1.dp,
            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
        ),
        onClick = onClick
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            RadioButton(
                selected = isSelected,
                onClick = onClick,
                modifier = Modifier.minimumInteractiveComponentSize()
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Text(
                        text = preset.label,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (preset == OfflineQualityPreset.RECOMMENDED) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = "Recommended",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (codecTag != null) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = codecTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = preset.subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (sizeLabel != null) {
                Text(
                    text = sizeLabel,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun Modifier.clipSafeClickable(
    role: Role,
    onClick: () -> Unit
): Modifier = this
    .minimumInteractiveComponentSize()
    .clickable(role = role, onClick = onClick)

private fun findBestVariantForPreset(
    variants: List<OfflineVideoVariant>,
    preset: OfflineQualityPreset,
    hevcSupported: Boolean
): OfflineVideoVariant? {
    val matching = variants.filter {
        it.qualityKey.equals(preset.key, ignoreCase = true) ||
            (preset.targetHeightPx != null && it.height == preset.targetHeightPx)
    }
    if (matching.isEmpty()) return null
    if (hevcSupported) {
        matching.firstOrNull { it.codec.equals("h265", ignoreCase = true) }?.let { return it }
    }
    return matching.firstOrNull { it.codec.equals("h264", ignoreCase = true) } ?: matching.first()
}

private fun resolveVariantSizeLabel(
    preset: OfflineQualityPreset,
    variant: OfflineVideoVariant?,
    durationSeconds: Long?
): String? {
    val exact = variant?.estimatedBytes?.takeIf { it > 0L }
    if (exact != null) return OfflineDownloadManager.formatBytes(exact)
    val bitrate = variant?.bitrateBps?.takeIf { it > 0L } ?: preset.estimatedBitrateBps
    val dur = durationSeconds?.takeIf { it > 0L }
    if (bitrate != null && dur != null) {
        val est = ((bitrate.toDouble() / 8.0) * dur.toDouble()).toLong().coerceAtLeast(1L)
        return "~${OfflineDownloadManager.formatBytes(est)}"
    }
    return null
}

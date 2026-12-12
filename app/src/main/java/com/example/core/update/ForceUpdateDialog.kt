package com.example.core.update

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.core.designsystem.components.AmarStudyLogoBadge
import com.example.core.offline.OfflineDownloadManager

/**
 * Non-dismissible full-force update host shown whenever a newer GitHub Release is available.
 * Asks the user to allow downloading the update package, then automatically downloads, verifies
 * SHA-256 integrity, and opens Android's system Package Installer.
 */
@Composable
fun ForceUpdateHost(
    updateState: AppUpdateState,
    onAllowAndUpdate: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onInstallNow: () -> Unit,
    onOpenReleasePage: (String) -> Unit
) {
    val isBlocking = when (updateState) {
        is AppUpdateState.UpdateRequired,
        is AppUpdateState.Downloading,
        is AppUpdateState.Verifying,
        is AppUpdateState.NeedsInstallPermission,
        is AppUpdateState.ReadyToInstall -> true
        is AppUpdateState.Error -> updateState.isMandatory
        AppUpdateState.Idle,
        AppUpdateState.Checking,
        is AppUpdateState.UpToDate -> false
    }

    if (!isBlocking) return

    // Prevent hardware/gesture back press from bypassing a mandatory update.
    BackHandler(enabled = true) {}

    Dialog(
        onDismissRequest = { /* Mandatory update cannot be dismissed */ },
        properties = DialogProperties(
            dismissOnBackPress = false,
            dismissOnClickOutside = false,
            usePlatformDefaultWidth = false
        )
    ) {
        ForceUpdateCard(
            updateState = updateState,
            onAllowAndUpdate = onAllowAndUpdate,
            onOpenInstallPermissionSettings = onOpenInstallPermissionSettings,
            onInstallNow = onInstallNow,
            onOpenReleasePage = onOpenReleasePage,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
                .testTag("force_update_dialog")
        )
    }
}

@Composable
internal fun ForceUpdateCard(
    updateState: AppUpdateState,
    onAllowAndUpdate: () -> Unit,
    onOpenInstallPermissionSettings: () -> Unit,
    onInstallNow: () -> Unit,
    onOpenReleasePage: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val release = when (updateState) {
        is AppUpdateState.UpdateRequired -> updateState.release
        is AppUpdateState.Downloading -> updateState.release
        is AppUpdateState.Verifying -> updateState.release
        is AppUpdateState.NeedsInstallPermission -> updateState.release
        is AppUpdateState.ReadyToInstall -> updateState.release
        is AppUpdateState.Error -> updateState.release
        else -> null
    }

    Card(
        modifier = modifier,
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        elevation = CardDefaults.cardElevation(defaultElevation = 8.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                AmarStudyLogoBadge(
                    size = 46.dp,
                    cornerRadius = 12.dp,
                    innerPadding = 6.dp,
                    shadowElevation = 2.dp,
                    contentDescription = "AmarStudy"
                )
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Update Required",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = release?.title ?: "A newer version of AmarStudy is available",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            if (release != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = release.tagName,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                                .testTag("force_update_version_badge")
                        )
                    }
                    if (release.apkSizeBytes > 0L) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant
                        ) {
                            Text(
                                text = OfflineDownloadManager.formatBytes(release.apkSizeBytes),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                if (release.releaseNotes.isNotBlank()) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = release.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier
                                .heightIn(max = 140.dp)
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp)
                        )
                    }
                }
            }

            when (updateState) {
                is AppUpdateState.UpdateRequired -> {
                    Text(
                        text = "Please update AmarStudy to continue. Tap Allow & Update Now to automatically download the verified package from GitHub Releases and install the update.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Button(
                        onClick = onAllowAndUpdate,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("force_update_allow_button")
                    ) {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Allow & Update Now")
                    }
                }

                is AppUpdateState.Downloading -> {
                    val fraction = updateState.progressFraction
                    val pctText = fraction?.let { "${(it * 100).toInt()}%" } ?: "Downloading..."
                    val sizeText = if (updateState.totalBytes > 0L) {
                        "${OfflineDownloadManager.formatBytes(updateState.downloadedBytes)} / ${OfflineDownloadManager.formatBytes(updateState.totalBytes)}"
                    } else {
                        OfflineDownloadManager.formatBytes(updateState.downloadedBytes)
                    }
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("force_update_downloading_section")
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = "Downloading update...",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = pctText,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        if (fraction != null) {
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp))
                            )
                        }
                        Text(
                            text = sizeText,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                is AppUpdateState.Verifying -> {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.testTag("force_update_verifying_section")
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = "Verifying package SHA-256 checksum...",
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        LinearProgressIndicator(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(RoundedCornerShape(4.dp))
                        )
                    }
                }

                is AppUpdateState.NeedsInstallPermission -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = "Allow AmarStudy to install app updates in Android Settings, then return here to finish updating automatically.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Button(
                            onClick = onOpenInstallPermissionSettings,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("force_update_permission_button")
                        ) {
                            Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Allow App Installs")
                        }
                    }
                }

                is AppUpdateState.ReadyToInstall -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "The verified update package is ready. Confirm installation to upgrade AmarStudy.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Button(
                            onClick = onInstallNow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("force_update_install_button")
                        ) {
                            Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Install Update Now")
                        }
                    }
                }

                is AppUpdateState.Error -> {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.errorContainer
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error
                                )
                                Text(
                                    text = updateState.message,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }
                        Button(
                            onClick = onAllowAndUpdate,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("force_update_retry_button")
                        ) {
                            Text("Retry Update")
                        }
                    }
                }

                else -> Unit
            }

            if (release != null && release.htmlUrl.isNotBlank() &&
                updateState !is AppUpdateState.Downloading &&
                updateState !is AppUpdateState.Verifying
            ) {
                TextButton(
                    onClick = { onOpenReleasePage(release.htmlUrl) },
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .testTag("force_update_open_release_button")
                ) {
                    Icon(Icons.Rounded.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("View Release on GitHub")
                }
            }
        }
    }
}

package com.example.feature.profile

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Login
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DownloadForOffline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.BuildConfig
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.UserAvatar
import com.example.core.designsystem.theme.Emerald100
import com.example.core.designsystem.theme.Emerald600
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AppAccent
import com.example.feature.settings.AboutAmarStudyDialog
import com.example.feature.settings.LanguageSelectorDialog
import com.example.feature.settings.ThemeSelectorDialog
import kotlinx.coroutines.launch

@Composable
fun ProfileScreen(
    onLoggedOut: () -> Unit,
    onSignInClick: () -> Unit,
    onOpenDownloads: () -> Unit = {},
    viewModel: ProfileViewModel = hiltViewModel()
) {
    val user by viewModel.currentUser.collectAsStateWithLifecycle()
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle()
    val accent by viewModel.accent.collectAsStateWithLifecycle()
    val language by viewModel.language.collectAsStateWithLifecycle()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current

    var showThemeDialog by remember { mutableStateOf(false) }
    var showAccentDialog by remember { mutableStateOf(false) }
    if (showAccentDialog) AccentDialog(accent, viewModel::setAccent) { showAccentDialog = false }
    var showLanguageDialog by remember { mutableStateOf(false) }
    var showLogoutConfirm by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showAvatarPicker by remember { mutableStateOf(false) }
    var showBugReport by remember { mutableStateOf(false) }
    if (showBugReport) BugReportDialog(
        send = viewModel::submitBugReport,
        close = { showBugReport = false }
    )
    var showBetaConfirmation by remember { mutableStateOf(false) }
    if (showBetaConfirmation) {
        AlertDialog(
            onDismissRequest = { showBetaConfirmation = false },
            title = { Text("Join the AmarStudy Beta Program?") },
            text = { Text("Beta builds give you early access to new features and may contain bugs or performance issues. You can leave at any time.") },
            confirmButton = { TextButton(onClick = {
                showBetaConfirmation = false
                viewModel.setBetaEnrollment(true)
            }) { Text("Join Beta") } },
            dismissButton = { TextButton(onClick = { showBetaConfirmation = false }) { Text("Cancel") } }
        )
    }
    val avatarUser = user
    if (showAvatarPicker && avatarUser != null) {
        AvatarPicker(avatarUser, uiState.savingAvatar, uiState.avatarError,
            onDismiss = { showAvatarPicker = false },
            onSave = { choice -> viewModel.saveAvatar(choice) { showAvatarPicker = false } })
    }

    LaunchedEffect(uiState.loggedOut) {
        if (uiState.loggedOut) {
            viewModel.consumeLogoutEvent()
            onLoggedOut()
        }
    }

    if (showThemeDialog) {
        ThemeSelectorDialog(
            selectedTheme = themeMode,
            onSelect = viewModel::setThemeMode,
            onDismiss = { showThemeDialog = false }
        )
    }

    if (showLanguageDialog) {
        LanguageSelectorDialog(
            selectedLanguage = language,
            onSelect = viewModel::setLanguage,
            onDismiss = { showLanguageDialog = false }
        )
    }

    if (showAboutDialog) {
        AboutAmarStudyDialog(
            onDismiss = { showAboutDialog = false }
        )
    }

    if (showLogoutConfirm) {
        AlertDialog(
            onDismissRequest = { showLogoutConfirm = false },
            title = { Text(text = strings.logoutConfirmTitle) },
            text = { Text(text = strings.logoutConfirmMessage) },
            confirmButton = {
                Button(
                    onClick = {
                        showLogoutConfirm = false
                        viewModel.logout()
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                    modifier = Modifier.testTag("confirm_logout_button")
                ) {
                    Text(text = strings.logout)
                }
            },
            dismissButton = {
                TextButton(onClick = { showLogoutConfirm = false }) {
                    Text(text = strings.cancel)
                }
            }
        )
    }

    val themeLabel = when (themeMode) {
        AppThemeMode.SYSTEM -> strings.themeSystem
        AppThemeMode.LIGHT -> strings.themeLight
        AppThemeMode.DARK -> strings.themeDark
        AppThemeMode.AMOLED -> "AMOLED Black"
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .testTag("profile_screen_list"),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item(key = "profile_title") {
            Text(
                text = strings.profileTitle,
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        // User identity card
        item(key = "user_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                if (user != null) {
                    val activeUser = user!!
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        UserAvatar(name = activeUser.name, size = 60.dp, avatarId = activeUser.avatarId)
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = activeUser.name,
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = activeUser.email,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            TextButton(onClick = {
                                viewModel.clearAvatarError()
                                showAvatarPicker = true
                            }) { Text("Change profile picture") }
                            Spacer(modifier = Modifier.height(2.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = activeUser.role.replaceFirstChar { it.uppercase() },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = strings.signInRequired,
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.signInRequiredHint,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onSignInClick,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("profile_sign_in_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.Login, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = strings.goToLogin)
                        }
                    }
                }
            }
        }

        // Preferences Card (Theme & Language)
        item(key = "preferences_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column {
                    ProfileSettingRow(
                        icon = Icons.Rounded.DarkMode,
                        title = strings.appearance,
                        value = themeLabel,
                        onClick = { showThemeDialog = true },
                        modifier = Modifier.testTag("profile_theme_row")
                    )
                    ProfileSettingRow(
                        icon = Icons.Rounded.DarkMode,
                        title = "Accent color",
                        value = accent.label,
                        onClick = { showAccentDialog = true }
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    ProfileSettingRow(
                        icon = Icons.Rounded.Language,
                        title = strings.language,
                        value = language.displayName,
                        onClick = { showLanguageDialog = true },
                        modifier = Modifier.testTag("profile_language_row")
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    ProfileSettingRow(
                        icon = Icons.Rounded.DownloadForOffline,
                        title = "Offline Downloads",
                        value = "Manage encrypted lessons & Wi-Fi settings",
                        onClick = onOpenDownloads,
                        modifier = Modifier.testTag("profile_downloads_row")
                    )
                    HorizontalDivider(
                        modifier = Modifier.padding(horizontal = 16.dp),
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                    val updateSubtitle = when (val st = updateState) {
                        com.example.core.update.AppUpdateState.Checking -> "Checking GitHub Releases..."
                        is com.example.core.update.AppUpdateState.UpToDate -> "Up to date (v${st.currentVersionLabel})"
                        is com.example.core.update.AppUpdateState.UpdateRequired -> "Update available: ${st.release.tagName}"
                        is com.example.core.update.AppUpdateState.Error -> st.message
                        else -> "Current v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})"
                    }
                    ProfileSettingRow(
                        icon = Icons.Rounded.SystemUpdate,
                        title = "Check for Updates",
                        value = updateSubtitle,
                        onClick = viewModel::checkForUpdates,
                        modifier = Modifier.testTag("profile_check_updates_row")
                    )
                    user?.let { activeUser ->
                        ProfileSettingRow(
                            icon = Icons.Rounded.SystemUpdate,
                            title = "AmarStudy Beta Program",
                            value = if (activeUser.betaEnrolled) "Beta updates preferred · Tap to leave" else "Stable updates preferred · Tap to join",
                            onClick = {
                                if (!uiState.savingBeta) {
                                    if (activeUser.betaEnrolled) viewModel.setBetaEnrollment(false)
                                    else showBetaConfirmation = true
                                }
                            },
                            modifier = Modifier.testTag("profile_beta_program_row")
                        )
                        Text("Installed ${BuildConfig.VERSION_NAME} · ${BuildConfig.RELEASE_CHANNEL}",
                            modifier = Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
                        uiState.betaMessage?.let { Text(it, modifier = Modifier.padding(horizontal = 16.dp)) }
                        TextButton(onClick = { showBugReport = true }, modifier = Modifier.padding(horizontal = 8.dp)) {
                            Text("Report a bug")
                        }
                    }
                }
            }
        }

        // Server Connectivity Diagnostics (/health)
        item(key = "connectivity_card") {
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
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            val healthy = uiState.healthStatus?.isHealthy == true
                            Surface(
                                modifier = Modifier.size(40.dp),
                                shape = CircleShape,
                                color = when {
                                    uiState.isCheckingHealth -> MaterialTheme.colorScheme.surfaceVariant
                                    healthy -> Emerald100
                                    else -> MaterialTheme.colorScheme.errorContainer
                                }
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (uiState.isCheckingHealth) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = if (healthy) Icons.Rounded.CloudDone else Icons.Rounded.CloudOff,
                                            contentDescription = null,
                                            tint = if (healthy) Emerald600 else MaterialTheme.colorScheme.error,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                            }
                            Column {
                                Text(
                                    text = strings.serverStatus,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = when {
                                        uiState.isCheckingHealth -> strings.checkingServer
                                        uiState.healthStatus?.isHealthy == true ->
                                            "${strings.serverOnline} • ${uiState.healthStatus!!.latencyMs} ms"
                                        else -> strings.serverOffline
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = when {
                                        uiState.healthStatus?.isHealthy == true -> Emerald600
                                        uiState.isCheckingHealth -> MaterialTheme.colorScheme.onSurfaceVariant
                                        else -> MaterialTheme.colorScheme.error
                                    }
                                )
                            }
                        }
                        TextButton(
                            onClick = viewModel::checkHealth,
                            enabled = !uiState.isCheckingHealth,
                            modifier = Modifier.testTag("profile_check_health_button")
                        ) {
                            Text(text = strings.checkNow)
                        }
                    }

                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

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
                                imageVector = Icons.Rounded.Info,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = strings.appVersion,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "v${BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        // About AmarStudy card
        item(key = "about_amarstudy_card") {
            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("profile_about_row")
                    .clickable { showAboutDialog = true },
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    com.example.core.designsystem.components.AmarStudyLogoBadge(
                        size = 42.dp,
                        cornerRadius = 11.dp,
                        innerPadding = 5.dp,
                        shadowElevation = 2.dp,
                        contentDescription = strings.appName
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = strings.aboutTitle,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = strings.aboutSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Logout CTA when signed in
        if (user != null) {
            item(key = "logout_button") {
                OutlinedButton(
                    onClick = { showLogoutConfirm = true },
                    enabled = !uiState.isLoggingOut,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.6f)),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .testTag("profile_logout_button")
                ) {
                    if (uiState.isLoggingOut) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.error
                        )
                    } else {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.Logout,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = strings.logout)
                    }
                }
            }
        }
    }
}

@Composable
private fun BugReportDialog(
    send: suspend (String, String) -> com.example.core.common.AppResult<Unit>,
    close: () -> Unit
) {
    val scope = rememberCoroutineScope()
    var title by remember { mutableStateOf("") }
    var description by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    var submitted by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    AlertDialog(
        onDismissRequest = { if (!sending) close() },
        title = { Text(if (submitted) "Report sent" else "Report a bug") },
        text = {
            if (submitted) Text("Your report is available to the AmarStudy team.")
            else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(title, { title = it.take(150) }, label = { Text("Title") }, singleLine = true)
                OutlinedTextField(description, { description = it.take(4000) },
                    label = { Text("What happened? Include steps to reproduce it.") }, minLines = 3, maxLines = 6)
                Text("Your installed app version is included. Leave passwords and private links out of the report.",
                    style = MaterialTheme.typography.bodySmall)
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = submitted || (!sending && title.isNotBlank() && description.isNotBlank()),
                onClick = {
                    if (submitted) close()
                    else {
                        sending = true
                        error = null
                        scope.launch {
                            when (val result = send(title, description)) {
                                is com.example.core.common.AppResult.Success -> submitted = true
                                is com.example.core.common.AppResult.Error -> error = result.message
                            }
                            sending = false
                        }
                    }
                }
            ) { Text(if (submitted) "Done" else if (sending) "Sending…" else "Send report") }
        },
        dismissButton = { if (!submitted) TextButton(onClick = close, enabled = !sending) { Text("Cancel") } }
    )
}

@Composable
private fun AccentDialog(current: AppAccent, save: (AppAccent) -> Unit, close: () -> Unit) {
    var next by remember(current) { mutableStateOf(current) }
    val choices = AppAccent.entries.filter { it != AppAccent.DYNAMIC || android.os.Build.VERSION.SDK_INT >= 31 }
    AlertDialog(
        onDismissRequest = close,
        title = { Text("Accent color") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(color = Color(next.dark), contentColor = Color.Black, shape = MaterialTheme.shapes.medium) {
                    Text(next.label, modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
                LazyColumn(Modifier.heightIn(max = 320.dp)) {
                    items(choices, key = { it.name }) { choice ->
                        TextButton(onClick = { next = choice }, modifier = Modifier.fillMaxWidth()) {
                            Surface(Modifier.size(18.dp), shape = CircleShape, color = Color(choice.light)) {}
                            Spacer(Modifier.width(8.dp))
                            Text(choice.label + if (choice == next) " · Selected" else "")
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { save(next); close() }) { Text("Apply") } },
        dismissButton = { TextButton(onClick = close) { Text("Cancel") } }
    )
}

@Composable
private fun ProfileSettingRow(
    icon: ImageVector,
    title: String,
    value: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary
        )
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

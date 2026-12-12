package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.example.core.ai.configureAppCheck
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.core.navigation.AmarCoursesAppRoot
import com.example.core.security.SessionEvent
import com.example.core.security.SessionManager
import com.example.core.update.AppUpdateManager
import com.example.core.update.AppUpdateState
import com.example.core.update.ForceUpdateHost
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.repository.UserPreferencesRepository
import dagger.hilt.android.AndroidEntryPoint
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import javax.inject.Inject

@HiltViewModel
class MainViewModel @Inject constructor(
    preferencesRepository: UserPreferencesRepository,
    sessionManager: SessionManager,
    private val appUpdateManager: AppUpdateManager
) : ViewModel() {

    val themeMode: StateFlow<AppThemeMode> = preferencesRepository.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppThemeMode.SYSTEM)

    val language: StateFlow<AppLanguage> = preferencesRepository.language
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.ENGLISH)

    val sessionEvents: SharedFlow<SessionEvent> = sessionManager.sessionEvents

    val updateState: StateFlow<AppUpdateState> = appUpdateManager.state

    fun checkForUpdates() = appUpdateManager.checkForUpdates(isManualCheck = false)
    fun allowAndDownloadUpdate() = appUpdateManager.allowAndDownloadUpdate()
    fun openInstallPermissionSettings() = appUpdateManager.openInstallPermissionSettings()
    fun onAppResumed() = appUpdateManager.onReturnFromSettings()
    fun installDownloadedUpdate() = appUpdateManager.retriggerInstall()
    fun openReleasePage(url: String) = appUpdateManager.openReleasePage(url)
}

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private val mainViewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        configureAppCheck(this, intent)
        enableEdgeToEdge()
        mainViewModel.checkForUpdates()
        setContent {
            val themeMode by mainViewModel.themeMode.collectAsStateWithLifecycle()
            val language by mainViewModel.language.collectAsStateWithLifecycle()
            val updateState by mainViewModel.updateState.collectAsStateWithLifecycle()

            AmarCoursesTheme(
                themeMode = themeMode,
                language = language
            ) {
                AmarCoursesAppRoot(
                    language = language,
                    sessionEvents = mainViewModel.sessionEvents
                )
                ForceUpdateHost(
                    updateState = updateState,
                    onAllowAndUpdate = mainViewModel::allowAndDownloadUpdate,
                    onOpenInstallPermissionSettings = mainViewModel::openInstallPermissionSettings,
                    onInstallNow = mainViewModel::installDownloadedUpdate,
                    onOpenReleasePage = mainViewModel::openReleasePage
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        mainViewModel.onAppResumed()
    }
}

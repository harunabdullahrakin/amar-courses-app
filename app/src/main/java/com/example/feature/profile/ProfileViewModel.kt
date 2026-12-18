package com.example.feature.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.update.AppUpdateManager
import com.example.core.update.AppUpdateState
import com.example.BuildConfig
import com.example.core.update.AppBugReportDto
import com.example.core.network.safeApiCall
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.HealthStatus
import com.example.domain.model.User
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.UserPreferencesRepository
import com.example.domain.usecase.CheckServerHealthUseCase
import com.example.domain.usecase.LogoutUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class ProfileUiState(
    val isCheckingHealth: Boolean = true,
    val healthStatus: HealthStatus? = null,
    val healthError: String? = null,
    val isLoggingOut: Boolean = false,
    val savingAvatar: Boolean = false,
    val savingBeta: Boolean = false,
    val betaMessage: String? = null,
    val avatarError: String? = null,
    val loggedOut: Boolean = false
)

@HiltViewModel
class ProfileViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val checkServerHealthUseCase: CheckServerHealthUseCase,
    private val logoutUseCase: LogoutUseCase,
    private val appUpdateManager: AppUpdateManager,
    private val api: AmarCoursesApiService
) : ViewModel() {

    val currentUser: StateFlow<User?> = authRepository.currentUser
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    val themeMode: StateFlow<AppThemeMode> = preferencesRepository.themeMode
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppThemeMode.SYSTEM)
    val accent = preferencesRepository.accent.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000),
        com.example.domain.model.AppAccent.AMAR)

    val language: StateFlow<AppLanguage> = preferencesRepository.language
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppLanguage.ENGLISH)

    val updateState: StateFlow<AppUpdateState> = appUpdateManager.state

    private val _uiState = MutableStateFlow(ProfileUiState())
    val uiState: StateFlow<ProfileUiState> = _uiState.asStateFlow()

    fun setBetaEnrollment(join: Boolean) {
        if (_uiState.value.savingBeta) return
        _uiState.update { it.copy(savingBeta = true, betaMessage = null) }
        viewModelScope.launch {
            val result = authRepository.setBetaEnrollment(join)
            val message = when (result) {
                is AppResult.Error -> result.message
                is AppResult.Success -> if (join) "You joined the Beta Program."
                    else "You will receive the next compatible stable update. Your installed app and account data stay available."
            }
            _uiState.update { it.copy(savingBeta = false, betaMessage = message) }
        }
    }

    fun saveAvatar(avatarId: String?, onSaved: () -> Unit) {
        if (_uiState.value.savingAvatar) return
        _uiState.update { it.copy(savingAvatar = true, avatarError = null) }
        viewModelScope.launch {
            when (val result = authRepository.setAvatar(avatarId)) {
                is AppResult.Success -> {
                    _uiState.update { it.copy(savingAvatar = false) }
                    onSaved()
                }
                is AppResult.Error -> _uiState.update {
                    it.copy(savingAvatar = false, avatarError = result.message)
                }
            }
        }
    }

    fun clearAvatarError() {
        _uiState.update { it.copy(avatarError = null) }
    }

    fun checkForUpdates() {
        appUpdateManager.checkForUpdates(isManualCheck = true)
    }

    suspend fun submitBugReport(title: String, description: String): AppResult<Unit> = safeApiCall {
        val response = api.submitBugReport(AppBugReportDto(title.trim(), description.trim(), BuildConfig.VERSION_CODE))
        if (!response.isSuccessful) throw retrofit2.HttpException(response)
        Unit
    }

    init {
        checkHealth()
        viewModelScope.launch { authRepository.refreshProfile() }
    }

    fun checkHealth() {
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingHealth = true, healthError = null) }
            when (val result = checkServerHealthUseCase()) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isCheckingHealth = false,
                            healthStatus = result.data,
                            healthError = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isCheckingHealth = false,
                            healthStatus = null,
                            healthError = result.message
                        )
                    }
                }
            }
        }
    }

    fun setThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            preferencesRepository.setThemeMode(mode)
        }
    }

    fun setAccent(accent: com.example.domain.model.AppAccent) {
        viewModelScope.launch { preferencesRepository.setAccent(accent) }
    }

    fun setLanguage(language: AppLanguage) {
        viewModelScope.launch {
            preferencesRepository.setLanguage(language)
        }
    }

    fun logout() {
        if (_uiState.value.isLoggingOut) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoggingOut = true) }
            logoutUseCase()
            _uiState.update { it.copy(isLoggingOut = false, loggedOut = true) }
        }
    }

    fun consumeLogoutEvent() {
        _uiState.update { it.copy(loggedOut = false) }
    }
}

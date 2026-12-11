package com.example.feature.auth

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.usecase.ValidateSessionUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

sealed interface SplashUiState {
    data object Checking : SplashUiState
    data object Authenticated : SplashUiState
    data class Unauthenticated(val sessionExpired: Boolean) : SplashUiState
    data class NetworkError(val message: String) : SplashUiState
}

@HiltViewModel
class SplashViewModel @Inject constructor(
    private val validateSessionUseCase: ValidateSessionUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow<SplashUiState>(SplashUiState.Checking)
    val uiState: StateFlow<SplashUiState> = _uiState.asStateFlow()

    init {
        checkSession()
    }

    fun checkSession() {
        viewModelScope.launch {
            _uiState.value = SplashUiState.Checking
            val hasStored = validateSessionUseCase.hasStoredSession()
            if (!hasStored) {
                _uiState.value = SplashUiState.Unauthenticated(sessionExpired = false)
                return@launch
            }

            when (val result = validateSessionUseCase()) {
                is AppResult.Success -> {
                    _uiState.value = SplashUiState.Authenticated
                }
                is AppResult.Error -> {
                    if (result.kind == ErrorKind.UNAUTHORIZED) {
                        _uiState.value = SplashUiState.Unauthenticated(sessionExpired = true)
                    } else {
                        // Separate network/server outages from expired sessions so users can retry
                        // without losing their stored session.
                        _uiState.value = SplashUiState.NetworkError(result.message)
                    }
                }
            }
        }
    }
}

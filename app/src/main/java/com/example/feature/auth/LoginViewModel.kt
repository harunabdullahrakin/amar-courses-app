package com.example.feature.auth

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.usecase.SignInWithGoogleUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class LoginUiState(
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val isConfigMissing: Boolean = false,
    val isAuthenticated: Boolean = false
)

@HiltViewModel
class LoginViewModel @Inject constructor(
    private val googleCredentialHelper: GoogleCredentialHelper,
    private val signInWithGoogleUseCase: SignInWithGoogleUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(
        LoginUiState(isConfigMissing = !googleCredentialHelper.isWebClientIdConfigured())
    )
    val uiState: StateFlow<LoginUiState> = _uiState.asStateFlow()

    fun signInWithGoogle(activityContext: Context) {
        if (_uiState.value.isLoading) return

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, errorMessage = null) }

            when (val tokenResult = googleCredentialHelper.requestGoogleIdToken(activityContext)) {
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            errorMessage = tokenResult.message,
                            isConfigMissing = tokenResult.kind == ErrorKind.CONFIG
                        )
                    }
                }
                is AppResult.Success -> {
                    when (val authResult = signInWithGoogleUseCase(tokenResult.data)) {
                        is AppResult.Success -> {
                            _uiState.update {
                                it.copy(isLoading = false, isAuthenticated = true, errorMessage = null)
                            }
                        }
                        is AppResult.Error -> {
                            _uiState.update {
                                it.copy(isLoading = false, errorMessage = authResult.message)
                            }
                        }
                    }
                }
            }
        }
    }

    fun dismissError() {
        _uiState.update { it.copy(errorMessage = null) }
    }
}

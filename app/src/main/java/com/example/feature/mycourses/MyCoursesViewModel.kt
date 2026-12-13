package com.example.feature.mycourses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.EnrolledCourse
import com.example.domain.repository.AuthRepository
import com.example.domain.usecase.GetEnrolledCoursesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MyCoursesUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val isAuthenticated: Boolean = true,
    val courses: List<EnrolledCourse> = emptyList(),
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
)

@HiltViewModel
class MyCoursesViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val getEnrolledCoursesUseCase: GetEnrolledCoursesUseCase
) : ViewModel() {

    private val _uiState = MutableStateFlow(MyCoursesUiState())
    val uiState: StateFlow<MyCoursesUiState> = _uiState.asStateFlow()

    private var loadJob: kotlinx.coroutines.Job? = null

    init {
        loadMyCourses(isRefresh = false)
    }

    fun refreshOnEntry() {
        if (loadJob?.isActive == true) return
        loadMyCourses(isRefresh = _uiState.value.courses.isNotEmpty())
    }

    fun refresh() = loadMyCourses(isRefresh = true)

    private fun loadMyCourses(isRefresh: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val hasSession = authRepository.hasStoredSession()
            if (!hasSession) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        isAuthenticated = false,
                        courses = emptyList(),
                        errorMessage = null
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && it.courses.isEmpty(),
                    isRefreshing = isRefresh,
                    isAuthenticated = true,
                    errorMessage = null
                )
            }

            when (val result = getEnrolledCoursesUseCase()) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            courses = result.data,
                            errorMessage = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            isAuthenticated = result.kind != ErrorKind.UNAUTHORIZED,
                            errorMessage = if (result.kind == ErrorKind.UNAUTHORIZED) null else result.message,
                            errorKind = result.kind
                        )
                    }
                }
            }
        }
    }
}

package com.example.feature.coursedetails

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.Course
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.Subject
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.usecase.GetCourseDetailsUseCase
import com.example.domain.usecase.GetEnrolledCoursesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class CourseDetailsUiState(
    val isLoading: Boolean = true,
    val course: Course? = null,
    val isAuthenticated: Boolean = false,
    val enrollment: EnrolledCourse? = null,
    val isEnrollmentKnown: Boolean = false,
    val isLoadingSubjects: Boolean = false,
    val subjects: List<Subject> = emptyList(),
    val subjectsError: String? = null,
    val subjectsErrorKind: ErrorKind = ErrorKind.UNKNOWN,
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
)

@HiltViewModel
class CourseDetailsViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val getCourseDetailsUseCase: GetCourseDetailsUseCase,
    private val getEnrolledCoursesUseCase: GetEnrolledCoursesUseCase,
    private val curriculumRepository: CurriculumRepository,
    private val bookmarkRepository: BookmarkRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CourseDetailsUiState())
    val uiState: StateFlow<CourseDetailsUiState> = _uiState.asStateFlow()

    val bookmarkedIds: StateFlow<Set<Long>> = bookmarkRepository.observeBookmarkedCourseIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private var loadedCourseId: Long? = null
    private var loadJob: Job? = null

    fun loadCourse(courseId: Long, forceRefresh: Boolean = false) {
        if (!forceRefresh && loadedCourseId == courseId && _uiState.value.course != null) return
        loadedCourseId = courseId

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val hasSession = authRepository.hasStoredSession()
            _uiState.update {
                it.copy(
                    isLoading = true,
                    isAuthenticated = hasSession,
                    isEnrollmentKnown = false,
                    enrollment = null,
                    isLoadingSubjects = hasSession,
                    errorMessage = null,
                    subjectsError = null
                )
            }

            val courseDeferred = async { getCourseDetailsUseCase(courseId) }
            val enrollmentDeferred = if (hasSession) async { getEnrolledCoursesUseCase() } else null
            val subjectsDeferred = if (hasSession) {
                async { curriculumRepository.getCourseSubjects(courseId) }
            } else {
                null
            }

            val courseResult = courseDeferred.await()
            val subjectsResult = subjectsDeferred?.await()
            val enrollmentResult = enrollmentDeferred?.await()
            val enrollment = when (enrollmentResult) {
                is AppResult.Success -> enrollmentResult.data.firstOrNull { it.id == courseId }
                else -> null
            }

            when (courseResult) {
                is AppResult.Success -> {
                    val (subjectsList, subjErr, subjErrKind) = when (subjectsResult) {
                        is AppResult.Success -> Triple(subjectsResult.data, null, ErrorKind.UNKNOWN)
                        is AppResult.Error -> Triple(emptyList(), subjectsResult.message, subjectsResult.kind)
                        null -> Triple(emptyList(), null, ErrorKind.UNKNOWN)
                    }
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isAuthenticated = hasSession,
                            isLoadingSubjects = false,
                            enrollment = enrollment,
                            isEnrollmentKnown = enrollmentResult is AppResult.Success,
                            course = courseResult.data,
                            subjects = subjectsList,
                            subjectsError = subjErr,
                            subjectsErrorKind = subjErrKind,
                            errorMessage = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isAuthenticated = hasSession,
                            isLoadingSubjects = false,
                            errorMessage = courseResult.message,
                            errorKind = courseResult.kind
                        )
                    }
                }
            }
        }
    }

    fun toggleBookmark(courseId: Long) {
        viewModelScope.launch {
            // Local course favorites only — never uploaded as a lesson bookmark.
            bookmarkRepository.toggleBookmark(courseId)
        }
    }
}

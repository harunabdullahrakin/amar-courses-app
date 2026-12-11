package com.example.feature.courses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.Course
import com.example.domain.repository.BookmarkRepository
import com.example.domain.usecase.GetProviderCoursesUseCase
import com.example.domain.usecase.GetPublicCoursesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

enum class CourseFilter { ALL, FREE, SAVED }

data class CoursesCatalogUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val query: String = "",
    val filter: CourseFilter = CourseFilter.ALL,
    val courses: List<Course> = emptyList(),
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
) {
    fun visibleCourses(savedIds: Set<Long>): List<Course> {
        val queryTerms = query.trim().split(Regex("\\s+")).filter(String::isNotEmpty)
        return courses.filter { course ->
            val matchesFilter = when (filter) {
                CourseFilter.ALL -> true
                CourseFilter.FREE -> course.pricePaisa == 0L
                CourseFilter.SAVED -> course.id in savedIds
            }
            matchesFilter && queryTerms.all { term ->
                course.title.contains(term, ignoreCase = true) || course.description.contains(term, ignoreCase = true)
            }
        }
    }
}

@HiltViewModel
class CoursesCatalogViewModel @Inject constructor(
    private val getPublicCoursesUseCase: GetPublicCoursesUseCase,
    private val getProviderCoursesUseCase: GetProviderCoursesUseCase,
    private val bookmarkRepository: BookmarkRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CoursesCatalogUiState())
    val uiState: StateFlow<CoursesCatalogUiState> = _uiState.asStateFlow()

    val bookmarkedIds: StateFlow<Set<Long>> = bookmarkRepository.observeBookmarkedCourseIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private var activeProviderSlug: String? = null
    private var hasInitialized = false
    private var loadJob: Job? = null

    fun loadForProvider(providerSlug: String?) {
        if (hasInitialized && activeProviderSlug == providerSlug) return
        hasInitialized = true
        activeProviderSlug = providerSlug
        _uiState.update { it.copy(courses = emptyList(), query = "", filter = CourseFilter.ALL) }
        loadCourses(isRefresh = false)
    }

    fun refresh() = loadCourses(isRefresh = true)

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun selectFilter(filter: CourseFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun resetFilters() {
        _uiState.update { it.copy(query = "", filter = CourseFilter.ALL) }
    }

    fun toggleBookmark(courseId: Long) {
        viewModelScope.launch {
            bookmarkRepository.toggleBookmark(courseId)
        }
    }

    private fun loadCourses(isRefresh: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && it.courses.isEmpty(),
                    isRefreshing = isRefresh,
                    errorMessage = null
                )
            }
            val slug = activeProviderSlug
            val result = if (!slug.isNullOrBlank()) {
                getProviderCoursesUseCase(slug)
            } else {
                getPublicCoursesUseCase()
            }
            when (result) {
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
                            errorMessage = result.message,
                            errorKind = result.kind
                        )
                    }
                }
            }
        }
    }
}

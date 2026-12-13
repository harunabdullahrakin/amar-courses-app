package com.example.feature.bookmarks

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.Course
import com.example.domain.model.LessonBookmark
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.usecase.GetCatalogStructureUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class SavedCoursesUiState(
    val isLoadingCourses: Boolean = true,
    val isLoadingLessonBookmarks: Boolean = false,
    val isRefreshing: Boolean = false,
    val isAuthenticated: Boolean = false,
    val favoriteCourses: List<Course> = emptyList(),
    val lessonBookmarks: List<LessonBookmark> = emptyList(),
    val coursesError: String? = null,
    val coursesErrorKind: ErrorKind = ErrorKind.UNKNOWN,
    val lessonBookmarksError: String? = null,
    val lessonBookmarksErrorKind: ErrorKind = ErrorKind.UNKNOWN
)

private data class SavedLoadStatus(
    val isLoadingCourses: Boolean = true,
    val isLoadingLessons: Boolean = false,
    val isRefreshing: Boolean = false,
    val isAuthenticated: Boolean = false,
    val coursesError: String? = null,
    val coursesErrorKind: ErrorKind = ErrorKind.UNKNOWN,
    val lessonsError: String? = null,
    val lessonsErrorKind: ErrorKind = ErrorKind.UNKNOWN
)

/**
 * Keeps local Course Favorites (on-device DataStore) strictly separated from
 * synced Lesson Bookmarks (GET/POST /api/bookmarks, DELETE /api/bookmarks/{lessonId}).
 */
@HiltViewModel
class SavedViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val getCatalogStructureUseCase: GetCatalogStructureUseCase,
    private val courseFavoritesRepository: BookmarkRepository,
    private val lessonBookmarkRepository: LessonBookmarkRepository
) : ViewModel() {

    private val allCourses = MutableStateFlow<List<Course>>(emptyList())
    private val statusFlow = MutableStateFlow(SavedLoadStatus())
    private var loadJob: Job? = null

    val uiState: StateFlow<SavedCoursesUiState> = combine(
        allCourses,
        courseFavoritesRepository.observeBookmarkedCourseIds(),
        lessonBookmarkRepository.lessonBookmarks,
        statusFlow
    ) { courses, favoriteCourseIds, syncedLessons, status ->
        SavedCoursesUiState(
            isLoadingCourses = status.isLoadingCourses,
            isLoadingLessonBookmarks = status.isLoadingLessons,
            isRefreshing = status.isRefreshing,
            isAuthenticated = status.isAuthenticated,
            favoriteCourses = courses.filter { it.id in favoriteCourseIds },
            lessonBookmarks = syncedLessons,
            coursesError = status.coursesError,
            coursesErrorKind = status.coursesErrorKind,
            lessonBookmarksError = status.lessonsError,
            lessonBookmarksErrorKind = status.lessonsErrorKind
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SavedCoursesUiState())

    init {
        load(isRefresh = false)
    }

    fun refreshOnEntry() {
        if (loadJob?.isActive == true) return
        load(isRefresh = allCourses.value.isNotEmpty())
    }

    fun refresh() = load(isRefresh = true)

    fun removeCourseFavorite(courseId: Long) {
        viewModelScope.launch {
            // Strictly local — never touches /api/bookmarks
            courseFavoritesRepository.toggleBookmark(courseId)
        }
    }

    fun removeLessonBookmark(lessonId: Long) {
        viewModelScope.launch {
            when (val result = lessonBookmarkRepository.removeLessonBookmark(lessonId)) {
                is AppResult.Success -> {
                    statusFlow.update { it.copy(lessonsError = null) }
                }
                is AppResult.Error -> {
                    statusFlow.update {
                        it.copy(
                            lessonsError = result.message,
                            lessonsErrorKind = result.kind
                        )
                    }
                }
            }
        }
    }

    private fun load(isRefresh: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val hasSession = authRepository.hasStoredSession()
            if (hasSession) {
                lessonBookmarkRepository.hydrateLocalCache()
            } else {
                lessonBookmarkRepository.clearLocalCache()
            }
            if (allCourses.value.isEmpty()) {
                getCatalogStructureUseCase.getCached()?.let { cached ->
                    allCourses.value = cached.allCourses
                }
            }
            statusFlow.update {
                it.copy(
                    isLoadingCourses = !isRefresh && allCourses.value.isEmpty(),
                    isLoadingLessons = hasSession && !isRefresh && lessonBookmarkRepository.lessonBookmarks.value.isEmpty(),
                    isRefreshing = isRefresh,
                    isAuthenticated = hasSession,
                    coursesError = null,
                    lessonsError = null
                )
            }

            val catalogDeferred = async { getCatalogStructureUseCase() }
            val lessonsDeferred = if (hasSession) {
                async { lessonBookmarkRepository.refreshLessonBookmarks() }
            } else {
                null
            }

            val catalogResult = catalogDeferred.await()
            val lessonsResult = lessonsDeferred?.await()

            var coursesError: String? = null
            var coursesErrorKind = ErrorKind.UNKNOWN
            when (catalogResult) {
                is AppResult.Success -> allCourses.value = catalogResult.data.allCourses
                is AppResult.Error -> {
                    if (allCourses.value.isEmpty()) {
                        coursesError = catalogResult.message
                        coursesErrorKind = catalogResult.kind
                    }
                }
            }

            var lessonsError: String? = null
            var lessonsErrorKind = ErrorKind.UNKNOWN
            if (lessonsResult is AppResult.Error) {
                lessonsError = lessonsResult.message
                lessonsErrorKind = lessonsResult.kind
            }

            statusFlow.value = SavedLoadStatus(
                isLoadingCourses = false,
                isLoadingLessons = false,
                isRefreshing = false,
                isAuthenticated = hasSession,
                coursesError = coursesError,
                coursesErrorKind = coursesErrorKind,
                lessonsError = lessonsError,
                lessonsErrorKind = lessonsErrorKind
            )
        }
    }
}

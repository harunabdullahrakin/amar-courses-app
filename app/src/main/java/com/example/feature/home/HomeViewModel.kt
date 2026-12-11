package com.example.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.Course
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.ProviderCategory
import com.example.domain.model.User
import com.example.domain.model.WatchProgress
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.PlaybackRepository
import com.example.domain.usecase.GetEnrolledCoursesUseCase
import com.example.domain.usecase.GetProvidersUseCase
import com.example.domain.usecase.GetPublicCoursesUseCase
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class HomeUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val searchQuery: String = "",
    val featuredCourses: List<Course> = emptyList(),
    val enrolledCourses: List<EnrolledCourse> = emptyList(),
    val isLoadingProviders: Boolean = true,
    val providers: List<ProviderCategory> = emptyList(),
    val providersError: String? = null,
    val coursesError: String? = null,
    val coursesErrorKind: ErrorKind = ErrorKind.UNKNOWN
) {
    val filteredFeaturedCourses: List<Course>
        get() {
            val q = searchQuery.trim()
            if (q.isEmpty()) return featuredCourses
            return featuredCourses.filter {
                it.title.contains(q, ignoreCase = true) ||
                    it.description.contains(q, ignoreCase = true)
            }
        }
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val getProvidersUseCase: GetProvidersUseCase,
    private val getPublicCoursesUseCase: GetPublicCoursesUseCase,
    private val getEnrolledCoursesUseCase: GetEnrolledCoursesUseCase,
    private val playbackRepository: PlaybackRepository,
    private val bookmarkRepository: BookmarkRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    private val remoteContinueWatching = MutableStateFlow<List<WatchProgress>>(emptyList())

    val currentUser: StateFlow<User?> = authRepository.currentUser
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), null)

    /**
     * Merges cross-device incomplete progress from GET /api/continue-watching with local watch history,
     * preferring server entries for real lessons so progress stays synced across devices.
     */
    val watchHistory: StateFlow<List<WatchProgress>> = combine(
        remoteContinueWatching,
        playbackRepository.observeWatchHistory()
    ) { remote, local ->
        val remoteLessonIds = remote.mapNotNull { it.lessonId }.toSet()
        val localNonDuplicate = local.filter { entry ->
            !entry.completed && (entry.lessonId == null || entry.lessonId !in remoteLessonIds)
        }
        (remote + localNonDuplicate)
            .sortedByDescending { it.updatedAtMs }
            .take(10)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val bookmarkedIds: StateFlow<Set<Long>> = bookmarkRepository.observeBookmarkedCourseIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    init {
        loadHomeData(isRefresh = false)
    }

    fun refresh() {
        loadHomeData(isRefresh = true)
    }

    fun onSearchQueryChange(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun toggleBookmark(courseId: Long) {
        viewModelScope.launch {
            bookmarkRepository.toggleBookmark(courseId)
        }
    }

    private fun loadHomeData(isRefresh: Boolean) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && it.featuredCourses.isEmpty(),
                    isLoadingProviders = !isRefresh && it.providers.isEmpty(),
                    isRefreshing = isRefresh,
                    coursesError = null,
                    providersError = null
                )
            }

            val providersDeferred = async { getProvidersUseCase() }
            val publicDeferred = async { getPublicCoursesUseCase() }
            val hasSession = authRepository.hasStoredSession()
            val enrolledDeferred = if (hasSession) async { getEnrolledCoursesUseCase() } else null
            val continueWatchingDeferred = if (hasSession) async { playbackRepository.fetchContinueWatching() } else null

            val providersResult = providersDeferred.await()
            val publicResult = publicDeferred.await()
            val enrolledResult = enrolledDeferred?.await()
            val continueWatchingResult = continueWatchingDeferred?.await()

            if (continueWatchingResult is AppResult.Success) {
                remoteContinueWatching.value = continueWatchingResult.data
            } else if (!hasSession) {
                remoteContinueWatching.value = emptyList()
            }

            val enrolledList = when (enrolledResult) {
                is AppResult.Success -> enrolledResult.data
                else -> emptyList()
            }

            val (providersList, providersError) = when (providersResult) {
                is AppResult.Success -> providersResult.data to null
                is AppResult.Error -> _uiState.value.providers to providersResult.message
            }

            when (publicResult) {
                is AppResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingProviders = false,
                            isRefreshing = false,
                            providers = providersList,
                            providersError = providersError,
                            featuredCourses = publicResult.data,
                            enrolledCourses = enrolledList,
                            coursesError = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingProviders = false,
                            isRefreshing = false,
                            providers = providersList,
                            providersError = providersError,
                            enrolledCourses = enrolledList,
                            coursesError = publicResult.message,
                            coursesErrorKind = publicResult.kind
                        )
                    }
                }
            }
        }
    }
}

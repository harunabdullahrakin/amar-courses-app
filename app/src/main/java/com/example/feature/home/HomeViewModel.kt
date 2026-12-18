package com.example.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Course
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.ProviderCategory
import com.example.domain.model.User
import com.example.domain.model.WatchProgress
import com.example.domain.model.groupCoursesByArchiveYear
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.PlaybackRepository
import com.example.domain.usecase.DiscoverCatalogUseCase
import com.example.domain.usecase.GetCatalogStructureUseCase
import com.example.domain.usecase.GetEnrolledCoursesUseCase
import com.example.feature.widget.StudyWidgetSyncController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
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
    val unassignedCourses: List<Course> = emptyList(),
    val enrolledCourses: List<EnrolledCourse> = emptyList(),
    val isLoadingProviders: Boolean = true,
    val providers: List<ProviderCategory> = emptyList(),
    val isOfflineCatalog: Boolean = false,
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

    val activeFeaturedCourses: List<Course>
        get() = filteredFeaturedCourses.filter { !it.isArchived }

    val archivedFeaturedCoursesByYear: List<Pair<String, List<Course>>>
        get() = groupCoursesByArchiveYear(filteredFeaturedCourses.filter { it.isArchived })
}

@HiltViewModel
class HomeViewModel private constructor(
    private val authRepository: AuthRepository,
    private val fetchCatalog: suspend () -> AppResult<CatalogStructure>,
    private val fetchCachedCatalog: suspend () -> CatalogStructure?,
    private val getEnrolledCoursesUseCase: GetEnrolledCoursesUseCase,
    private val playbackRepository: PlaybackRepository,
    private val bookmarkRepository: BookmarkRepository,
    private val studyWidgetSync: StudyWidgetSyncController? = null
) : ViewModel() {

    @Inject
    constructor(
        authRepository: AuthRepository,
        discoverCatalogUseCase: DiscoverCatalogUseCase,
        getEnrolledCoursesUseCase: GetEnrolledCoursesUseCase,
        playbackRepository: PlaybackRepository,
        bookmarkRepository: BookmarkRepository,
        studyWidgetSync: StudyWidgetSyncController
    ) : this(
        authRepository = authRepository,
        fetchCatalog = { discoverCatalogUseCase() },
        fetchCachedCatalog = { discoverCatalogUseCase.getCached() },
        getEnrolledCoursesUseCase = getEnrolledCoursesUseCase,
        playbackRepository = playbackRepository,
        bookmarkRepository = bookmarkRepository,
        studyWidgetSync = studyWidgetSync
    )

    constructor(
        authRepository: AuthRepository,
        getCatalogStructureUseCase: GetCatalogStructureUseCase,
        getEnrolledCoursesUseCase: GetEnrolledCoursesUseCase,
        playbackRepository: PlaybackRepository,
        bookmarkRepository: BookmarkRepository
    ) : this(
        authRepository = authRepository,
        fetchCatalog = { getCatalogStructureUseCase() },
        fetchCachedCatalog = { getCatalogStructureUseCase.getCached() },
        getEnrolledCoursesUseCase = getEnrolledCoursesUseCase,
        playbackRepository = playbackRepository,
        bookmarkRepository = bookmarkRepository,
        studyWidgetSync = null
    )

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

    private var loadJob: Job? = null
    private var hasCompletedInitialLoad = false

    init {
        loadHomeData(isRefresh = false)
    }

    fun refreshOnEntry() {
        if (!hasCompletedInitialLoad && loadJob?.isActive == true) return
        loadHomeData(isRefresh = _uiState.value.featuredCourses.isNotEmpty() || _uiState.value.providers.isNotEmpty())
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
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            var preloadedFromCache = false
            if (_uiState.value.featuredCourses.isEmpty() && _uiState.value.providers.isEmpty()) {
                val cached = fetchCachedCatalog()
                if (cached != null) {
                    preloadedFromCache = true
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingProviders = false,
                            providers = cached.providers,
                            unassignedCourses = cached.unassignedCourses,
                            featuredCourses = cached.allCourses,
                            isOfflineCatalog = true
                        )
                    }
                }
            }

            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && !preloadedFromCache && it.featuredCourses.isEmpty(),
                    isLoadingProviders = !isRefresh && !preloadedFromCache && it.providers.isEmpty(),
                    isRefreshing = isRefresh || preloadedFromCache,
                    coursesError = null,
                    providersError = null
                )
            }

            val catalogDeferred = async { fetchCatalog() }
            val hasSession = authRepository.hasStoredSession()
            val enrolledDeferred = if (hasSession) async { getEnrolledCoursesUseCase() } else null
            val continueWatchingDeferred = if (hasSession) async { playbackRepository.fetchContinueWatching() } else null

            val catalogResult = catalogDeferred.await()
            val enrolledResult = enrolledDeferred?.await()
            val continueWatchingResult = continueWatchingDeferred?.await()
            hasCompletedInitialLoad = true

            if (continueWatchingResult is AppResult.Success) {
                remoteContinueWatching.value = continueWatchingResult.data
                studyWidgetSync?.onRemoteContinueWatchingSynced(continueWatchingResult.data)
            } else if (!hasSession) {
                remoteContinueWatching.value = emptyList()
            }

            val enrolledList = when (enrolledResult) {
                is AppResult.Success -> enrolledResult.data
                else -> if (!hasSession) emptyList() else _uiState.value.enrolledCourses
            }

            when (catalogResult) {
                is AppResult.Success -> {
                    val structure: CatalogStructure = catalogResult.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingProviders = false,
                            isRefreshing = false,
                            providers = structure.providers,
                            unassignedCourses = structure.unassignedCourses,
                            featuredCourses = structure.allCourses,
                            enrolledCourses = enrolledList,
                            isOfflineCatalog = false,
                            providersError = null,
                            coursesError = null
                        )
                    }
                }
                is AppResult.Error -> {
                    val cachedFallback = if (_uiState.value.featuredCourses.isEmpty() && _uiState.value.providers.isEmpty()) {
                        fetchCachedCatalog()
                    } else {
                        null
                    }
                    val resolvedProviders = cachedFallback?.providers ?: _uiState.value.providers
                    val resolvedUnassigned = cachedFallback?.unassignedCourses ?: _uiState.value.unassignedCourses
                    val resolvedCourses = cachedFallback?.allCourses ?: _uiState.value.featuredCourses
                    val hasFallbackData = resolvedCourses.isNotEmpty() || resolvedProviders.isNotEmpty()
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isLoadingProviders = false,
                            isRefreshing = false,
                            providers = resolvedProviders,
                            unassignedCourses = resolvedUnassigned,
                            featuredCourses = resolvedCourses,
                            enrolledCourses = enrolledList,
                            isOfflineCatalog = hasFallbackData && catalogResult.kind == ErrorKind.NETWORK,
                            providersError = if (hasFallbackData) null else catalogResult.message,
                            coursesError = if (hasFallbackData) null else catalogResult.message,
                            coursesErrorKind = catalogResult.kind
                        )
                    }
                }
            }
        }
    }
}

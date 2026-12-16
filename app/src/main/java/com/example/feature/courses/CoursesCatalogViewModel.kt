package com.example.feature.courses

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Course
import com.example.domain.model.ProviderCategory
import com.example.domain.model.groupCoursesByArchiveYear
import com.example.domain.model.sortArchiveYearLabels
import com.example.domain.repository.BookmarkRepository
import com.example.domain.usecase.DiscoverCatalogUseCase
import com.example.domain.usecase.GetCatalogStructureUseCase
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
    val selectedArchiveYear: String? = null,
    val providers: List<ProviderCategory> = emptyList(),
    val selectedProviderSlug: String? = null,
    val unassignedCourses: List<Course> = emptyList(),
    val courses: List<Course> = emptyList(),
    val isOfflineCatalog: Boolean = false,
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
) {
    private fun baseFilteredCourses(savedIds: Set<Long>): List<Course> {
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

    fun availableArchiveYears(savedIds: Set<Long>): List<String> =
        sortArchiveYearLabels(
            baseFilteredCourses(savedIds).mapNotNull { it.archiveYearLabel }
        )

    fun visibleCourses(savedIds: Set<Long>): List<Course> {
        val base = baseFilteredCourses(savedIds)
        val scope = selectedArchiveYear ?: return base
        return when (scope) {
            ARCHIVE_SCOPE_ACTIVE_ONLY -> base.filter { !it.isArchived }
            else -> base.filter { it.archiveYearLabel == scope }
        }
    }

    fun activeVisibleCourses(savedIds: Set<Long>): List<Course> =
        visibleCourses(savedIds).filter { !it.isArchived }

    fun archivedVisibleCoursesByYear(savedIds: Set<Long>): List<Pair<String, List<Course>>> =
        groupCoursesByArchiveYear(visibleCourses(savedIds).filter { it.isArchived })

    companion object {
        const val ARCHIVE_SCOPE_ACTIVE_ONLY = "__active__"
    }
}

@HiltViewModel
class CoursesCatalogViewModel private constructor(
    private val fetchCatalog: suspend () -> AppResult<CatalogStructure>,
    private val fetchCachedCatalog: suspend () -> CatalogStructure?,
    private val bookmarkRepository: BookmarkRepository
) : ViewModel() {

    @Inject
    constructor(
        discoverCatalogUseCase: DiscoverCatalogUseCase,
        bookmarkRepository: BookmarkRepository
    ) : this(
        fetchCatalog = { discoverCatalogUseCase() },
        fetchCachedCatalog = { discoverCatalogUseCase.getCached() },
        bookmarkRepository = bookmarkRepository
    )

    constructor(
        getCatalogStructureUseCase: GetCatalogStructureUseCase,
        bookmarkRepository: BookmarkRepository
    ) : this(
        fetchCatalog = { getCatalogStructureUseCase() },
        fetchCachedCatalog = { getCatalogStructureUseCase.getCached() },
        bookmarkRepository = bookmarkRepository
    )

    private val _uiState = MutableStateFlow(CoursesCatalogUiState())
    val uiState: StateFlow<CoursesCatalogUiState> = _uiState.asStateFlow()

    val bookmarkedIds: StateFlow<Set<Long>> = bookmarkRepository.observeBookmarkedCourseIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    private var latestStructure: CatalogStructure? = null
    private var activeProviderSlug: String? = null
    private var hasInitialized = false
    private var loadJob: Job? = null

    fun loadForProvider(providerSlug: String?, forceRefresh: Boolean = true) {
        val providerChanged = !hasInitialized || activeProviderSlug != providerSlug
        hasInitialized = true
        activeProviderSlug = providerSlug
        if (providerChanged) {
            val existingCourses = latestStructure?.coursesForProvider(providerSlug).orEmpty()
            _uiState.update {
                it.copy(
                    selectedProviderSlug = providerSlug,
                    courses = existingCourses,
                    query = "",
                    filter = CourseFilter.ALL,
                    selectedArchiveYear = null
                )
            }
            loadCourses(isRefresh = existingCourses.isNotEmpty())
        } else if (forceRefresh) {
            loadCourses(isRefresh = _uiState.value.courses.isNotEmpty())
        }
    }

    fun selectProvider(providerSlug: String?) {
        activeProviderSlug = providerSlug
        val cachedOrLoaded = latestStructure?.coursesForProvider(providerSlug)
        if (cachedOrLoaded != null) {
            _uiState.update {
                it.copy(
                    selectedProviderSlug = providerSlug,
                    courses = cachedOrLoaded,
                    selectedArchiveYear = null
                )
            }
        } else {
            loadForProvider(providerSlug, forceRefresh = true)
        }
    }

    fun refresh() = loadCourses(isRefresh = true)

    fun onQueryChange(value: String) {
        _uiState.update { it.copy(query = value) }
    }

    fun selectFilter(filter: CourseFilter) {
        _uiState.update { it.copy(filter = filter) }
    }

    fun selectArchiveYear(yearLabel: String?) {
        _uiState.update { it.copy(selectedArchiveYear = yearLabel) }
    }

    fun resetFilters() {
        _uiState.update { it.copy(query = "", filter = CourseFilter.ALL, selectedArchiveYear = null) }
    }

    fun toggleBookmark(courseId: Long) {
        viewModelScope.launch {
            bookmarkRepository.toggleBookmark(courseId)
        }
    }

    private fun loadCourses(isRefresh: Boolean) {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            var preloadedFromCache = false
            if (latestStructure == null) {
                val cached = fetchCachedCatalog()
                if (cached != null) {
                    preloadedFromCache = true
                    latestStructure = cached
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            providers = cached.providers,
                            unassignedCourses = cached.unassignedCourses,
                            courses = cached.coursesForProvider(activeProviderSlug),
                            isOfflineCatalog = true
                        )
                    }
                }
            }

            _uiState.update {
                it.copy(
                    isLoading = !isRefresh && !preloadedFromCache && it.courses.isEmpty(),
                    isRefreshing = isRefresh || preloadedFromCache,
                    errorMessage = null
                )
            }
            val slug = activeProviderSlug
            when (val result = fetchCatalog()) {
                is AppResult.Success -> {
                    latestStructure = result.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            providers = result.data.providers,
                            unassignedCourses = result.data.unassignedCourses,
                            selectedProviderSlug = slug,
                            courses = result.data.coursesForProvider(slug),
                            isOfflineCatalog = false,
                            errorMessage = null
                        )
                    }
                }
                is AppResult.Error -> {
                    val cachedFallback = latestStructure ?: fetchCachedCatalog()?.also {
                        latestStructure = it
                    }
                    val fallbackCourses = cachedFallback?.coursesForProvider(slug).orEmpty()
                    val hasFallback = cachedFallback != null
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            providers = cachedFallback?.providers ?: it.providers,
                            unassignedCourses = cachedFallback?.unassignedCourses ?: it.unassignedCourses,
                            courses = if (hasFallback) fallbackCourses else it.courses,
                            isOfflineCatalog = hasFallback && result.kind == ErrorKind.NETWORK,
                            errorMessage = if (hasFallback) null else result.message,
                            errorKind = result.kind
                        )
                    }
                }
            }
        }
    }
}

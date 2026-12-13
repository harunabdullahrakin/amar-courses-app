package com.example.feature.coursedetails

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.common.DateFormatter
import com.example.core.common.ErrorKind
import com.example.domain.model.Chapter
import com.example.domain.model.Course
import com.example.domain.model.EnrolledCourse
import com.example.domain.model.Subject
import com.example.domain.model.VideoLesson
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.usecase.GetCatalogStructureUseCase
import com.example.domain.usecase.GetCourseDetailsUseCase
import com.example.domain.usecase.GetCourseLessonsUseCase
import com.example.domain.usecase.GetCourseStructureUseCase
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
    val isRefreshing: Boolean = false,
    val course: Course? = null,
    val isAuthenticated: Boolean = false,
    val enrollment: EnrolledCourse? = null,
    val isEnrollmentKnown: Boolean = false,
    val isAccessExpired: Boolean = false,
    val isLoadingSubjects: Boolean = false,
    val subjects: List<Subject> = emptyList(),
    val directChapters: List<Chapter> = emptyList(),
    val hasUnassignedLessons: Boolean = false,
    val unassignedLessonsCount: Int? = null,
    val allLessonsCount: Int? = null,
    val subjectsError: String? = null,
    val subjectsErrorKind: ErrorKind = ErrorKind.UNKNOWN,
    val isLoadingAllLessons: Boolean = false,
    val isLoadingMoreLessons: Boolean = false,
    val allLessonsLoadedOnce: Boolean = false,
    val unassignedOnly: Boolean = false,
    val allLessons: List<VideoLesson> = emptyList(),
    val allLessonsTotal: Int? = null,
    val allLessonsHasMore: Boolean = false,
    val allLessonsNextOffset: Int? = null,
    val allLessonsError: String? = null,
    val allLessonsErrorKind: ErrorKind = ErrorKind.UNKNOWN,
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
)

@HiltViewModel
class CourseDetailsViewModel @Inject constructor(
    private val authRepository: AuthRepository,
    private val getCourseDetailsUseCase: GetCourseDetailsUseCase,
    private val getCatalogStructureUseCase: GetCatalogStructureUseCase,
    private val getCourseStructureUseCase: GetCourseStructureUseCase,
    private val getCourseLessonsUseCase: GetCourseLessonsUseCase,
    private val getEnrolledCoursesUseCase: GetEnrolledCoursesUseCase,
    private val bookmarkRepository: BookmarkRepository,
    private val lessonBookmarkRepository: LessonBookmarkRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(CourseDetailsUiState())
    val uiState: StateFlow<CourseDetailsUiState> = _uiState.asStateFlow()

    val bookmarkedIds: StateFlow<Set<Long>> = bookmarkRepository.observeBookmarkedCourseIds()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

    val bookmarkedLessonIds: StateFlow<Set<Long>> = lessonBookmarkRepository.bookmarkedLessonIds

    private var activeCourseId: Long? = null
    private var loadJob: Job? = null
    private var lessonsJob: Job? = null

    fun loadCourse(courseId: Long, forceRefresh: Boolean = true) {
        val courseChanged = activeCourseId != courseId
        activeCourseId = courseId
        if (!forceRefresh && !courseChanged && _uiState.value.course != null) return

        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            val hasSession = authRepository.hasStoredSession()
            val hasExistingCourse = !courseChanged && _uiState.value.course != null
            if (courseChanged) {
                val cachedCourse = getCatalogStructureUseCase.getCached()?.findCourse(courseId)
                _uiState.value = CourseDetailsUiState(
                    isLoading = cachedCourse == null,
                    isRefreshing = cachedCourse != null,
                    course = cachedCourse,
                    isAuthenticated = hasSession,
                    isLoadingSubjects = hasSession
                )
            } else {
                _uiState.update {
                    it.copy(
                        isLoading = !hasExistingCourse,
                        isRefreshing = hasExistingCourse,
                        isAuthenticated = hasSession,
                        isLoadingSubjects = hasSession && it.subjects.isEmpty(),
                        errorMessage = null,
                        subjectsError = null
                    )
                }
            }

            val courseDeferred = async { getCourseDetailsUseCase(courseId) }
            val enrollmentDeferred = if (hasSession) async { getEnrolledCoursesUseCase() } else null
            val structureDeferred = if (hasSession) async { getCourseStructureUseCase(courseId) } else null

            val courseResult = courseDeferred.await()
            val structureResult = structureDeferred?.await()
            val enrollmentResult = enrollmentDeferred?.await()

            val enrollment = when (enrollmentResult) {
                is AppResult.Success -> enrollmentResult.data.firstOrNull { it.id == courseId }
                else -> if (!hasSession) null else _uiState.value.enrollment
            }
            val enrollmentExpired = enrollment != null && DateFormatter.isExpired(enrollment.expiresAt)

            val structureCourse = (structureResult as? AppResult.Success)?.data?.course
            val cachedCourseFallback = getCatalogStructureUseCase.getCached()?.findCourse(courseId)
            val resolvedCourse = when (courseResult) {
                is AppResult.Success -> courseResult.data
                is AppResult.Error -> structureCourse ?: _uiState.value.course ?: cachedCourseFallback
            }

            if (resolvedCourse == null && courseResult is AppResult.Error) {
                _uiState.update {
                    it.copy(
                        isLoading = false,
                        isRefreshing = false,
                        isAuthenticated = hasSession,
                        isLoadingSubjects = false,
                        errorMessage = courseResult.message,
                        errorKind = courseResult.kind
                    )
                }
                return@launch
            }

            val accessExpiredFromStructure = structureResult is AppResult.Error &&
                structureResult.kind == ErrorKind.FORBIDDEN

            when (structureResult) {
                is AppResult.Success -> {
                    val structure = structureResult.data
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            course = resolvedCourse,
                            isAuthenticated = hasSession,
                            enrollment = enrollment,
                            isEnrollmentKnown = enrollmentResult is AppResult.Success || it.isEnrollmentKnown,
                            isAccessExpired = enrollmentExpired && structure.subjects.isEmpty() && !structure.hasUnassignedLessons,
                            isLoadingSubjects = false,
                            subjects = structure.subjects,
                            directChapters = structure.directChapters,
                            hasUnassignedLessons = structure.hasUnassignedLessons,
                            unassignedLessonsCount = structure.unassignedLessonsCount,
                            allLessonsCount = structure.allLessonsCount,
                            subjectsError = null,
                            errorMessage = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            course = resolvedCourse,
                            isAuthenticated = hasSession,
                            enrollment = enrollment,
                            isEnrollmentKnown = enrollmentResult is AppResult.Success || it.isEnrollmentKnown,
                            isAccessExpired = accessExpiredFromStructure || enrollmentExpired,
                            isLoadingSubjects = false,
                            subjectsError = structureResult.message,
                            subjectsErrorKind = structureResult.kind,
                            errorMessage = null
                        )
                    }
                }
                null -> {
                    _uiState.update {
                        it.copy(
                            isLoading = false,
                            isRefreshing = false,
                            course = resolvedCourse,
                            isAuthenticated = false,
                            enrollment = null,
                            isEnrollmentKnown = false,
                            isAccessExpired = false,
                            isLoadingSubjects = false,
                            subjects = emptyList(),
                            directChapters = emptyList(),
                            subjectsError = null,
                            errorMessage = null
                        )
                    }
                }
            }

            if (hasSession && _uiState.value.allLessonsLoadedOnce) {
                loadAllLessons(courseId = courseId, unassignedOnly = _uiState.value.unassignedOnly, reset = true)
            }
        }
    }

    fun ensureAllLessonsLoaded(courseId: Long) {
        if (!_uiState.value.allLessonsLoadedOnce && !_uiState.value.isLoadingAllLessons) {
            loadAllLessons(courseId = courseId, unassignedOnly = _uiState.value.unassignedOnly, reset = true)
        }
    }

    fun setUnassignedFilter(courseId: Long, unassignedOnly: Boolean) {
        if (_uiState.value.unassignedOnly == unassignedOnly && _uiState.value.allLessonsLoadedOnce) return
        _uiState.update { it.copy(unassignedOnly = unassignedOnly) }
        loadAllLessons(courseId = courseId, unassignedOnly = unassignedOnly, reset = true)
    }

    fun loadAllLessons(courseId: Long, unassignedOnly: Boolean = _uiState.value.unassignedOnly, reset: Boolean = true) {
        lessonsJob?.cancel()
        lessonsJob = viewModelScope.launch {
            val hasSession = authRepository.hasStoredSession()
            if (!hasSession) {
                _uiState.update {
                    it.copy(
                        isAuthenticated = false,
                        isLoadingAllLessons = false,
                        isLoadingMoreLessons = false
                    )
                }
                return@launch
            }

            val offset = if (reset) 0 else (_uiState.value.allLessonsNextOffset ?: _uiState.value.allLessons.size)
            _uiState.update {
                it.copy(
                    unassignedOnly = unassignedOnly,
                    isLoadingAllLessons = reset,
                    isLoadingMoreLessons = !reset,
                    allLessonsError = null
                )
            }

            lessonBookmarkRepository.refreshLessonBookmarks()
            when (val result = getCourseLessonsUseCase(courseId = courseId, offset = offset, unassignedOnly = unassignedOnly)) {
                is AppResult.Success -> {
                    val page = result.data
                    _uiState.update { current ->
                        val combined = if (reset) {
                            page.lessons
                        } else {
                            (current.allLessons + page.lessons).distinctBy { it.id }
                        }
                        current.copy(
                            isLoadingAllLessons = false,
                            isLoadingMoreLessons = false,
                            allLessonsLoadedOnce = true,
                            allLessons = combined,
                            allLessonsTotal = page.total,
                            allLessonsHasMore = page.hasMore,
                            allLessonsNextOffset = page.nextOffset,
                            allLessonsError = null
                        )
                    }
                }
                is AppResult.Error -> {
                    _uiState.update { current ->
                        current.copy(
                            isLoadingAllLessons = false,
                            isLoadingMoreLessons = false,
                            allLessonsLoadedOnce = true,
                            isAccessExpired = current.isAccessExpired || result.kind == ErrorKind.FORBIDDEN,
                            allLessonsError = result.message,
                            allLessonsErrorKind = result.kind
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

    fun toggleLessonBookmark(lesson: VideoLesson, courseTitle: String) {
        viewModelScope.launch {
            lessonBookmarkRepository.toggleLessonBookmark(
                lessonId = lesson.id,
                lessonTitle = lesson.title,
                courseId = lesson.courseId,
                courseTitle = courseTitle,
                chapterId = lesson.chapterId.takeIf { it > 0L }
            )
        }
    }
}

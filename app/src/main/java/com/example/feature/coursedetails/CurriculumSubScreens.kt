package com.example.feature.coursedetails

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.AddToHomeScreen
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.PlayCircleFilled
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.EmptyStateView
import com.example.core.designsystem.components.ErrorStateView
import com.example.core.designsystem.components.LessonRowSkeleton
import com.example.core.designsystem.components.PreviewBanner
import com.example.core.designsystem.components.SectionHeader
import com.example.core.offline.OfflineDownloadManager
import com.example.data.model.isValidHttpsYouTubeUrl
import com.example.domain.model.Chapter
import com.example.domain.model.DocumentType
import com.example.domain.model.LessonMaterialDocument
import com.example.domain.model.LessonMaterialsResult
import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.SheetDownloadPhase
import com.example.domain.model.SheetDownloadState
import com.example.domain.model.SubjectTreeNode
import com.example.domain.model.User
import com.example.domain.model.VideoLesson
import com.example.domain.model.buildSubjectContentTree
import com.example.domain.model.filterSubjectTree
import com.example.domain.model.lessonSheetStateKey
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.LectureSheetOpener
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.repository.LessonMaterialsRepository
import com.example.domain.usecase.GetCourseStructureUseCase
import com.example.feature.widget.PinWidgetOutcome
import com.example.feature.widget.StudyWidgetPinner
import com.example.feature.widget.StudyWidgetSyncController
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.text.font.FontWeight
import com.example.core.offline.DeviceCodecCapabilities
import com.example.domain.model.OfflineQualityPreset
import com.example.feature.downloads.OfflineQualityPickerSheet
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import javax.inject.Inject

data class ChaptersUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val subjectTitleOverride: String? = null,
    val chapters: List<Chapter> = emptyList(),
    val subjectTree: List<SubjectTreeNode> = emptyList(),
    val folderStack: List<SubjectTreeNode.Folder> = emptyList(),
    val collapsedFolderKeys: Set<String> = emptySet(),
    val expandedChapterIds: Set<Long> = emptySet(),
    val chapterLessons: Map<Long, List<VideoLesson>> = emptyMap(),
    val loadingChapterIds: Set<Long> = emptySet(),
    val chapterErrors: Map<Long, String> = emptyMap(),
    val isAccessExpired: Boolean = false,
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
) {
    val visibleNodes: List<SubjectTreeNode>
        get() = folderStack.lastOrNull()?.children ?: subjectTree

    val currentFolderTitle: String?
        get() = folderStack.lastOrNull()?.name
}

data class LessonsUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val lessons: List<VideoLesson> = emptyList(),
    val isAccessExpired: Boolean = false,
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
)

data class LessonDetailUiState(
    val isLoading: Boolean = true,
    val isRefreshing: Boolean = false,
    val lesson: VideoLesson? = null,
    val isAccessExpired: Boolean = false,
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
)

@HiltViewModel
class CurriculumBrowserViewModel @Inject constructor(
    private val curriculumRepository: CurriculumRepository,
    private val getCourseStructureUseCase: GetCourseStructureUseCase,
    private val lessonBookmarkRepository: LessonBookmarkRepository,
    private val offlineDownloadManager: OfflineDownloadManager,
    private val lessonMaterialsRepository: LessonMaterialsRepository,
    private val lectureSheetOpener: LectureSheetOpener,
    private val authRepository: AuthRepository,
    private val studyWidgetSync: StudyWidgetSyncController? = null
) : ViewModel() {

    internal constructor(
        curriculumRepository: CurriculumRepository,
        getCourseStructureUseCase: GetCourseStructureUseCase,
        lessonBookmarkRepository: LessonBookmarkRepository,
        offlineDownloadManager: OfflineDownloadManager,
        lessonMaterialsRepository: LessonMaterialsRepository,
        lectureSheetOpener: LectureSheetOpener,
        authRepository: AuthRepository
    ) : this(
        curriculumRepository = curriculumRepository,
        getCourseStructureUseCase = getCourseStructureUseCase,
        lessonBookmarkRepository = lessonBookmarkRepository,
        offlineDownloadManager = offlineDownloadManager,
        lessonMaterialsRepository = lessonMaterialsRepository,
        lectureSheetOpener = lectureSheetOpener,
        authRepository = authRepository,
        studyWidgetSync = null
    )

    private val _chaptersState = MutableStateFlow(ChaptersUiState())
    val chaptersState: StateFlow<ChaptersUiState> = _chaptersState.asStateFlow()

    private val _lessonsState = MutableStateFlow(LessonsUiState())
    val lessonsState: StateFlow<LessonsUiState> = _lessonsState.asStateFlow()

    private val _lessonDetailState = MutableStateFlow(LessonDetailUiState())
    val lessonDetailState: StateFlow<LessonDetailUiState> = _lessonDetailState.asStateFlow()

    private val _lessonMaterialsState = MutableStateFlow(LessonMaterialsUiState())
    val lessonMaterialsState: StateFlow<LessonMaterialsUiState> = _lessonMaterialsState.asStateFlow()

    private val _offlineEligibility = MutableStateFlow<Map<Long, OfflineEligibility>>(emptyMap())
    val offlineEligibility: StateFlow<Map<Long, OfflineEligibility>> = _offlineEligibility.asStateFlow()

    val offlineDownloadsByLesson: StateFlow<Map<Long, OfflineDownloadItem>> =
        offlineDownloadManager.downloads
            .map { list -> list.associateBy { it.lessonId } }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyMap())

    val sheetDownloads: StateFlow<Map<String, SheetDownloadState>> =
        lessonMaterialsRepository.sheetDownloads

    val bookmarkedLessonIds: StateFlow<Set<Long>> = lessonBookmarkRepository.bookmarkedLessonIds

    private val latestUser = MutableStateFlow<User?>(null)
    private var initializedAccountTracking = false
    private var trackedAccountId: String? = null
    private var materialsFetchJob: Job? = null
    private var sheetDownloadJob: Job? = null
    private var activeWidgetSubjectId: Long = 0L
    private var activeWidgetSubjectTitle: String = ""
    private var activeWidgetCourseId: Long = 0L
    private var activeWidgetCourseTitle: String = ""

    init {
        viewModelScope.launch {
            authRepository.currentUser.collect { user ->
                latestUser.value = user
                val nextAccountId = user?.id?.trim()?.takeIf { it.isNotEmpty() }
                val isAdminNow = user?.isAdmin == true
                if (!initializedAccountTracking) {
                    initializedAccountTracking = true
                    trackedAccountId = nextAccountId
                    lessonMaterialsRepository.setActiveAccount(nextAccountId)
                    _lessonMaterialsState.update {
                        it.copy(
                            isAdmin = isAdminNow,
                            youtubeLinks = if (isAdminNow) it.youtubeLinks else emptyList()
                        )
                    }
                } else if (trackedAccountId != nextAccountId) {
                    trackedAccountId = nextAccountId
                    materialsFetchJob?.cancel()
                    sheetDownloadJob?.cancel()
                    lessonMaterialsRepository.setActiveAccount(nextAccountId)
                    _lessonMaterialsState.value = LessonMaterialsUiState(isAdmin = isAdminNow)
                } else {
                    _lessonMaterialsState.update {
                        it.copy(
                            isAdmin = isAdminNow,
                            youtubeLinks = if (isAdminNow) it.youtubeLinks else emptyList()
                        )
                    }
                }
            }
        }
    }

    fun loadChapters(
        courseId: Long,
        subjectId: Long,
        isRefresh: Boolean = false,
        subjectTitle: String = "",
        courseTitle: String = ""
    ) {
        if (subjectId > 0L) {
            activeWidgetSubjectId = subjectId
            if (subjectTitle.isNotBlank()) activeWidgetSubjectTitle = subjectTitle
            if (courseId > 0L) activeWidgetCourseId = courseId
            if (courseTitle.isNotBlank()) activeWidgetCourseTitle = courseTitle
        }
        viewModelScope.launch {
            val hasTree = _chaptersState.value.subjectTree.isNotEmpty() || _chaptersState.value.chapters.isNotEmpty()
            _chaptersState.update {
                it.copy(
                    isLoading = !isRefresh && !hasTree,
                    isRefreshing = isRefresh || hasTree,
                    errorMessage = null
                )
            }
            if (courseId > 0L) {
                when (val result = getCourseStructureUseCase(courseId)) {
                    is AppResult.Success -> {
                        val matchedSubject = result.data.subjects.firstOrNull { it.id == subjectId }
                        if (matchedSubject?.title?.isNotBlank() == true) {
                            activeWidgetSubjectTitle = matchedSubject.title
                        }
                        if (result.data.course?.title?.isNotBlank() == true) {
                            activeWidgetCourseTitle = result.data.course.title
                        }
                        var resolvedChapters = when {
                            matchedSubject != null -> matchedSubject.chapters
                            subjectId <= 0L -> result.data.directChapters
                            else -> emptyList()
                        }
                        var tree: List<SubjectTreeNode> = when {
                            matchedSubject != null && matchedSubject.hasOutline -> {
                                // Authoritative outline (including explicit empty []).
                                matchedSubject.resolvedContentTree(includeUnpublished = false)
                            }
                            matchedSubject != null && matchedSubject.chapters.isNotEmpty() -> {
                                matchedSubject.resolvedContentTree(includeUnpublished = false)
                            }
                            matchedSubject != null || subjectId > 0L -> {
                                when (val separateResult = curriculumRepository.getSubjectOutline(subjectId)) {
                                    is AppResult.Success -> {
                                        resolvedChapters = separateResult.data.chapters
                                        filterSubjectTree(separateResult.data.tree, includeUnpublished = false)
                                    }
                                    is AppResult.Error -> emptyList()
                                }
                            }
                            else -> {
                                val rawDirect = if (result.data.hasDirectOutline) {
                                    result.data.directOutline
                                } else {
                                    buildSubjectContentTree(result.data.directChapters)
                                }
                                filterSubjectTree(rawDirect, includeUnpublished = false)
                            }
                        }

                        val reconciledStack = reconcileFolderStack(
                            newTree = tree,
                            previousStack = _chaptersState.value.folderStack
                        )
                        _chaptersState.update { prev ->
                            prev.copy(
                                isLoading = false,
                                isRefreshing = false,
                                subjectTitleOverride = matchedSubject?.title ?: prev.subjectTitleOverride,
                                chapters = resolvedChapters,
                                subjectTree = tree,
                                folderStack = reconciledStack,
                                chapterLessons = if (isRefresh) emptyMap() else prev.chapterLessons,
                                isAccessExpired = false,
                                errorMessage = null
                            )
                        }
                    }
                    is AppResult.Error -> {
                        _chaptersState.update { prev ->
                            prev.copy(
                                isLoading = false,
                                isRefreshing = false,
                                isAccessExpired = result.kind == ErrorKind.FORBIDDEN,
                                errorMessage = result.message,
                                errorKind = result.kind
                            )
                        }
                    }
                }
            } else {
                when (val result = curriculumRepository.getSubjectOutline(subjectId)) {
                    is AppResult.Success -> {
                        val tree = filterSubjectTree(result.data.tree, includeUnpublished = false)
                        val reconciledStack = reconcileFolderStack(
                            newTree = tree,
                            previousStack = _chaptersState.value.folderStack
                        )
                        _chaptersState.update { prev ->
                            prev.copy(
                                isLoading = false,
                                isRefreshing = false,
                                chapters = result.data.chapters,
                                subjectTree = tree,
                                folderStack = reconciledStack,
                                errorMessage = null
                            )
                        }
                    }
                    is AppResult.Error -> {
                        _chaptersState.update { prev ->
                            prev.copy(
                                isLoading = false,
                                isRefreshing = false,
                                isAccessExpired = result.kind == ErrorKind.FORBIDDEN,
                                errorMessage = result.message,
                                errorKind = result.kind
                            )
                        }
                    }
                }
            }
        }
    }

    private fun reconcileFolderStack(
        newTree: List<SubjectTreeNode>,
        previousStack: List<SubjectTreeNode.Folder>
    ): List<SubjectTreeNode.Folder> {
        if (previousStack.isEmpty()) return emptyList()
        val reconciled = mutableListOf<SubjectTreeNode.Folder>()
        var currentNodes = newTree
        for (prevFolder in previousStack) {
            val match = currentNodes.filterIsInstance<SubjectTreeNode.Folder>()
                .firstOrNull { it.pathKey == prevFolder.pathKey || it.name == prevFolder.name }
                ?: break
            reconciled += match
            currentNodes = match.children
        }
        return reconciled
    }

    fun openFolder(folder: SubjectTreeNode.Folder) {
        _chaptersState.update { prev ->
            prev.copy(folderStack = prev.folderStack + folder)
        }
    }

    fun popFolder() {
        _chaptersState.update { prev ->
            if (prev.folderStack.isEmpty()) prev
            else prev.copy(folderStack = prev.folderStack.dropLast(1))
        }
    }

    fun navigateToFolderLevel(levelCount: Int) {
        _chaptersState.update { prev ->
            prev.copy(folderStack = prev.folderStack.take(levelCount.coerceAtLeast(0)))
        }
    }

    fun toggleFolderExpanded(pathKey: String) {
        _chaptersState.update { prev ->
            val nextCollapsed = if (pathKey in prev.collapsedFolderKeys) {
                prev.collapsedFolderKeys - pathKey
            } else {
                prev.collapsedFolderKeys + pathKey
            }
            prev.copy(collapsedFolderKeys = nextCollapsed)
        }
    }

    fun toggleChapterExpanded(chapterId: Long, courseId: Long) {
        val current = _chaptersState.value
        if (chapterId in current.expandedChapterIds) {
            _chaptersState.update { it.copy(expandedChapterIds = it.expandedChapterIds - chapterId) }
        } else {
            _chaptersState.update { it.copy(expandedChapterIds = it.expandedChapterIds + chapterId) }
            if (chapterId !in current.chapterLessons && chapterId !in current.loadingChapterIds) {
                fetchLessonsForChapter(chapterId, courseId, forceRefresh = false)
            }
        }
    }

    fun retryChapterLessons(chapterId: Long, courseId: Long) {
        fetchLessonsForChapter(chapterId, courseId, forceRefresh = true)
    }

    private fun fetchLessonsForChapter(chapterId: Long, courseId: Long, forceRefresh: Boolean) {
        val current = _chaptersState.value
        if (!forceRefresh && chapterId in current.chapterLessons) return
        viewModelScope.launch {
            _chaptersState.update { prev ->
                prev.copy(
                    loadingChapterIds = prev.loadingChapterIds + chapterId,
                    chapterErrors = prev.chapterErrors - chapterId
                )
            }
            lessonBookmarkRepository.refreshLessonBookmarks()
            when (val result = curriculumRepository.getChapterLessons(chapterId, courseId)) {
                is AppResult.Success -> {
                    _chaptersState.update { prev ->
                        prev.copy(
                            loadingChapterIds = prev.loadingChapterIds - chapterId,
                            chapterLessons = prev.chapterLessons + (chapterId to result.data),
                            chapterErrors = prev.chapterErrors - chapterId
                        )
                    }
                    if (activeWidgetSubjectId > 0L && result.data.isNotEmpty()) {
                        studyWidgetSync?.onSubjectLessonsLoaded(
                            subjectId = activeWidgetSubjectId,
                            subjectTitle = activeWidgetSubjectTitle.ifBlank { "Subject" },
                            courseId = courseId.takeIf { it > 0L } ?: activeWidgetCourseId,
                            courseTitle = activeWidgetCourseTitle,
                            lessons = result.data,
                            replaceAll = false
                        )
                    }
                }
                is AppResult.Error -> {
                    _chaptersState.update { prev ->
                        prev.copy(
                            loadingChapterIds = prev.loadingChapterIds - chapterId,
                            chapterErrors = prev.chapterErrors + (chapterId to result.message)
                        )
                    }
                }
            }
        }
    }

    fun loadLessons(chapterId: Long, courseId: Long, isRefresh: Boolean = false) {
        viewModelScope.launch {
            val hasLessons = _lessonsState.value.lessons.isNotEmpty()
            _lessonsState.update {
                it.copy(
                    isLoading = !isRefresh && !hasLessons,
                    isRefreshing = isRefresh || hasLessons,
                    errorMessage = null
                )
            }
            lessonBookmarkRepository.refreshLessonBookmarks()
            when (val result = curriculumRepository.getChapterLessons(chapterId, courseId)) {
                is AppResult.Success -> {
                    _lessonsState.value = LessonsUiState(
                        isLoading = false,
                        isRefreshing = false,
                        lessons = result.data
                    )
                    if (activeWidgetSubjectId > 0L && result.data.isNotEmpty()) {
                        studyWidgetSync?.onSubjectLessonsLoaded(
                            subjectId = activeWidgetSubjectId,
                            subjectTitle = activeWidgetSubjectTitle.ifBlank { "Subject" },
                            courseId = courseId.takeIf { it > 0L } ?: activeWidgetCourseId,
                            courseTitle = activeWidgetCourseTitle,
                            lessons = result.data,
                            replaceAll = false
                        )
                    }
                }
                is AppResult.Error -> {
                    _lessonsState.value = LessonsUiState(
                        isLoading = false,
                        isRefreshing = false,
                        isAccessExpired = result.kind == ErrorKind.FORBIDDEN,
                        errorMessage = result.message,
                        errorKind = result.kind
                    )
                }
            }
        }
    }

    suspend fun prepareSubjectWidgetCache(
        courseId: Long,
        subjectId: Long,
        subjectTitle: String,
        courseTitle: String
    ) {
        if (subjectId <= 0L) return
        val sync = studyWidgetSync ?: return
        val existing = sync.store.loadPayload().subjectCaches[subjectId]
        if (existing != null && existing.orderedLessons.isNotEmpty()) return

        val chapters = flattenChaptersForWidget(_chaptersState.value.subjectTree)
            .ifEmpty { _chaptersState.value.chapters.filter { it.published } }
            .take(2)
        if (chapters.isEmpty()) return

        val collected = mutableListOf<VideoLesson>()
        for (chapter in chapters) {
            val cached = _chaptersState.value.chapterLessons[chapter.id]
            if (!cached.isNullOrEmpty()) {
                collected += cached
            } else {
                when (val res = curriculumRepository.getChapterLessons(chapter.id, courseId)) {
                    is AppResult.Success -> collected += res.data
                    is AppResult.Error -> Unit
                }
            }
        }
        if (collected.isNotEmpty()) {
            sync.onSubjectLessonsLoaded(
                subjectId = subjectId,
                subjectTitle = subjectTitle,
                courseId = courseId,
                courseTitle = courseTitle,
                lessons = collected,
                replaceAll = true
            )
        }
    }

    private fun flattenChaptersForWidget(nodes: List<SubjectTreeNode>): List<Chapter> = nodes.flatMap { node ->
        when (node) {
            is SubjectTreeNode.ChapterItem -> if (node.published && node.chapter.published) listOf(node.chapter) else emptyList()
            is SubjectTreeNode.Folder -> if (node.published) flattenChaptersForWidget(node.children) else emptyList()
        }
    }

    fun loadLessonDetail(lessonId: Long, courseId: Long, chapterId: Long, isRefresh: Boolean = false) {
        loadLessonMaterials(lessonId)
        viewModelScope.launch {
            val hasLesson = _lessonDetailState.value.lesson?.id == lessonId
            _lessonDetailState.update {
                it.copy(
                    isLoading = !isRefresh && !hasLesson,
                    isRefreshing = isRefresh || hasLesson,
                    errorMessage = null
                )
            }
            lessonBookmarkRepository.refreshLessonBookmarks()
            when (
                val result = curriculumRepository.getLessonDetail(
                    lessonId = lessonId,
                    fallbackCourseId = courseId,
                    fallbackChapterId = chapterId
                )
            ) {
                is AppResult.Success -> {
                    _lessonDetailState.value = LessonDetailUiState(
                        isLoading = false,
                        isRefreshing = false,
                        lesson = result.data
                    )
                    if (result.data.isPlayableVideo) {
                        val eligibility = offlineDownloadManager.checkLessonOfflineEligibility(result.data.id)
                        _offlineEligibility.update { it + (result.data.id to eligibility) }
                    }
                }
                is AppResult.Error -> {
                    val message = if (result.kind == ErrorKind.NOT_FOUND) {
                        "This lesson was not found or is currently unavailable."
                    } else {
                        result.message
                    }
                    _lessonDetailState.value = LessonDetailUiState(
                        isLoading = false,
                        isRefreshing = false,
                        isAccessExpired = result.kind == ErrorKind.FORBIDDEN,
                        errorMessage = message,
                        errorKind = result.kind
                    )
                }
            }
        }
    }

    fun loadLessonMaterials(lessonId: Long) {
        materialsFetchJob?.cancel()
        materialsFetchJob = viewModelScope.launch {
            val activeUser = authRepository.currentUser.firstOrNull()
            val isAdmin = activeUser?.isAdmin == true
            val requestAccountId = activeUser?.id?.trim()?.takeIf { it.isNotEmpty() }
            lessonMaterialsRepository.setActiveAccount(requestAccountId)
            _lessonMaterialsState.value = LessonMaterialsUiState(
                lessonId = lessonId,
                isLoading = true,
                isAdmin = isAdmin
            )
            val result = lessonMaterialsRepository.getLessonMaterials(
                lessonId = lessonId,
                isAdminUser = isAdmin
            )
            // Guard against stale response after sign-out or account change.
            val currentUserAfter = authRepository.currentUser.firstOrNull()
            val currentAccountIdAfter = currentUserAfter?.id?.trim()?.takeIf { it.isNotEmpty() }
            if (currentAccountIdAfter != requestAccountId) {
                _lessonMaterialsState.value = LessonMaterialsUiState(
                    isAdmin = currentUserAfter?.isAdmin == true
                )
                return@launch
            }
            val adminNow = currentUserAfter?.isAdmin == true
            _lessonMaterialsState.value = when (result) {
                is LessonMaterialsResult.Success -> LessonMaterialsUiState(
                    lessonId = lessonId,
                    isLoading = false,
                    documents = result.materials.documents,
                    driveLinks = result.materials.driveLinks,
                    drivePreviews = result.materials.drivePreviews,
                    youtubeAvailable = result.materials.youtubeAvailable,
                    errorMessage = if (result.materials.documentsTemporarilyUnavailable) {
                        "Lecture materials are temporarily unavailable."
                    } else null,
                    youtubeLinks = if (adminNow) result.materials.youtubeLinks else emptyList(),
                    isAdmin = adminNow
                )
                is LessonMaterialsResult.MaterialsUnavailable -> LessonMaterialsUiState(
                    lessonId = lessonId,
                    isLoading = false,
                    isAdmin = adminNow,
                    errorMessage = result.message,
                    errorCode = result.code
                )
                is LessonMaterialsResult.SessionExpired -> LessonMaterialsUiState(
                    lessonId = lessonId,
                    isLoading = false,
                    isAdmin = false
                )
                is LessonMaterialsResult.Hidden -> LessonMaterialsUiState(
                    lessonId = lessonId,
                    isLoading = false,
                    isAdmin = adminNow
                )
            }
        }
    }

    suspend fun downloadSheetForPlayer(document: LessonMaterialDocument) =
        lessonMaterialsRepository.downloadLectureSheet(document)

    fun openOrDownloadLectureSheet(
        document: LessonMaterialDocument,
        onFallbackOpenViewer: (lessonId: Long, title: String, type: String, summary: String) -> Unit
    ) {
        sheetDownloadJob?.cancel()
        sheetDownloadJob = viewModelScope.launch {
            val startAccountId = (authRepository.currentUser.firstOrNull() ?: latestUser.value)
                ?.id?.trim()?.takeIf { it.isNotEmpty() }
            _lessonMaterialsState.update { it.copy(openErrorMessage = null) }
            val stateKey = lessonSheetStateKey(document.lessonId, document.id)
            val existing = sheetDownloads.value[stateKey]
            val existingPath = existing?.localFilePath
            if (existing?.phase == SheetDownloadPhase.READY && !existingPath.isNullOrBlank()) {
                val localFile = File(existingPath)
                if (localFile.exists()) {
                    val opened = lectureSheetOpener.openDownloadedSheet(
                        file = localFile,
                        mimeType = existing.resolvedMimeType ?: document.mimeType
                    )
                    if (!opened) {
                        openFallbackViewer(document, localFile, existing.resolvedMimeType, onFallbackOpenViewer)
                    }
                    return@launch
                }
            }

            lessonMaterialsRepository.downloadLectureSheet(document)
                .onSuccess { downloaded ->
                    val currentAccountId = (authRepository.currentUser.firstOrNull() ?: latestUser.value)
                        ?.id?.trim()?.takeIf { it.isNotEmpty() }
                    if (currentAccountId != startAccountId) return@onSuccess
                    val localFile = File(downloaded.filePath)
                    val opened = lectureSheetOpener.openDownloadedSheet(
                        file = localFile,
                        mimeType = downloaded.mimeType
                    )
                    if (!opened) {
                        openFallbackViewer(document, localFile, downloaded.mimeType, onFallbackOpenViewer)
                    }
                }
        }
    }

    private fun openFallbackViewer(
        document: LessonMaterialDocument,
        localFile: File,
        mimeType: String?,
        onFallbackOpenViewer: (lessonId: Long, title: String, type: String, summary: String) -> Unit
    ) {
        val docType = if ((mimeType ?: document.mimeType).orEmpty().contains("pdf", ignoreCase = true) ||
            localFile.extension.equals("pdf", ignoreCase = true)
        ) {
            DocumentType.PDF_DOCUMENT.name
        } else {
            DocumentType.LECTURE_SHEET.name
        }
        val readablePreview = if ((mimeType ?: "").startsWith("text/") ||
            localFile.extension.lowercase() in setOf("txt", "md", "csv")
        ) {
            runCatching { localFile.readText().take(8000) }.getOrNull().orEmpty()
        } else {
            ""
        }
        val summary = readablePreview.ifBlank {
            "Saved to device cache as ${localFile.name} (${OfflineDownloadManager.formatBytes(localFile.length())}). Install or enable a compatible viewer app to open this file externally."
        }
        onFallbackOpenViewer(document.lessonId, document.title, docType, summary)
    }

    fun openYouTubeLink(url: String) {
        if (!_lessonMaterialsState.value.isAdmin || !isValidHttpsYouTubeUrl(url)) return
        val opened = lectureSheetOpener.openYouTubeUrl(url)
        if (!opened) {
            _lessonMaterialsState.update {
                it.copy(openErrorMessage = "Unable to open YouTube or a web browser on this device.")
            }
        }
    }

    suspend fun getLinkedVideoId(lessonId: Long): String? = lessonMaterialsRepository.getYouTubeVideoId(lessonId)

    fun dismissMaterialsOpenError() {
        _lessonMaterialsState.update { it.copy(openErrorMessage = null) }
    }

    val defaultDownloadQuality: StateFlow<OfflineQualityPreset> = offlineDownloadManager.defaultQuality
    val rememberQualityChoice: StateFlow<Boolean> = offlineDownloadManager.rememberQualityChoice

    fun setDefaultDownloadQuality(preset: OfflineQualityPreset, rememberChoice: Boolean) {
        offlineDownloadManager.setDefaultQuality(preset, rememberChoice)
    }

    fun startOfflineDownload(
        lesson: VideoLesson,
        courseTitle: String,
        preferredQuality: String? = null,
        forceRedownload: Boolean = false
    ) {
        val result = offlineDownloadManager.enqueueDownload(
            lessonId = lesson.id,
            courseId = lesson.courseId,
            courseTitle = courseTitle,
            lessonTitle = lesson.title,
            preferredQuality = preferredQuality,
            forceRedownload = forceRedownload
        )
        if (result is AppResult.Error) {
            _bookmarkError.value = result.message
        }
    }

    fun pauseOfflineDownload(lessonId: Long) = offlineDownloadManager.pauseDownload(lessonId)
    fun resumeOfflineDownload(lessonId: Long) = offlineDownloadManager.resumeDownload(lessonId)
    fun retryOfflineDownload(lessonId: Long) = offlineDownloadManager.retryDownload(lessonId)

    private val _bookmarkError = MutableStateFlow<String?>(null)
    val bookmarkError: StateFlow<String?> = _bookmarkError.asStateFlow()

    fun dismissBookmarkError() {
        _bookmarkError.value = null
    }

    fun toggleLessonBookmark(lesson: VideoLesson, courseTitle: String) {
        viewModelScope.launch {
            _bookmarkError.value = null
            when (
                val result = lessonBookmarkRepository.toggleLessonBookmark(
                    lessonId = lesson.id,
                    lessonTitle = lesson.title,
                    courseId = lesson.courseId,
                    courseTitle = courseTitle,
                    chapterId = lesson.chapterId
                )
            ) {
                is AppResult.Success -> Unit
                is AppResult.Error -> _bookmarkError.value = result.message
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SubjectDetailsScreen(
    courseId: Long,
    subjectId: Long,
    subjectTitle: String,
    courseTitle: String,
    onNavigateBack: () -> Unit,
    onChapterClick: (courseId: Long, subjectId: Long, chapterId: Long, chapterTitle: String, courseTitle: String) -> Unit,
    onLessonClick: (lessonId: Long, courseId: Long, chapterId: Long, courseTitle: String) -> Unit = { _, _, _, _ -> },
    onPlayLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) -> Unit = { _, _, _, _ -> },
    viewModel: CurriculumBrowserViewModel = hiltViewModel()
) {
    val state by viewModel.chaptersState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val resolvedSubjectTitle = state.subjectTitleOverride ?: subjectTitle.ifBlank { "Subject" }

    LaunchedEffect(courseId, subjectId) {
        viewModel.loadChapters(
            courseId = courseId,
            subjectId = subjectId,
            subjectTitle = subjectTitle,
            courseTitle = courseTitle
        )
    }

    BackHandler(enabled = state.folderStack.isNotEmpty()) {
        viewModel.popFolder()
    }

    val handleTopBarBack: () -> Unit = {
        if (state.folderStack.isNotEmpty()) {
            viewModel.popFolder()
        } else {
            onNavigateBack()
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.currentFolderTitle ?: resolvedSubjectTitle,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = handleTopBarBack, modifier = Modifier.testTag("subject_back_button")) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = if (state.folderStack.isNotEmpty()) {
                                "Navigate back"
                            } else {
                                "Back to all subjects"
                            }
                        )
                    }
                },
                actions = {
                    if (subjectId > 0L) {
                        IconButton(
                            onClick = {
                                scope.launch {
                                    viewModel.prepareSubjectWidgetCache(
                                        courseId = courseId,
                                        subjectId = subjectId,
                                        subjectTitle = resolvedSubjectTitle,
                                        courseTitle = courseTitle
                                    )
                                    val outcome = StudyWidgetPinner.pinSubjectWidget(
                                        context = context,
                                        courseId = courseId,
                                        subjectId = subjectId,
                                        subjectTitle = resolvedSubjectTitle,
                                        courseTitle = courseTitle
                                    )
                                    if (outcome == PinWidgetOutcome.UNSUPPORTED) {
                                        snackbarHostState.showSnackbar(
                                            "Add the AmarStudy widget from your home screen and pick $resolvedSubjectTitle."
                                        )
                                    }
                                }
                            },
                            modifier = Modifier.testTag("subject_pin_widget_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.AddToHomeScreen,
                                contentDescription = "Pin $resolvedSubjectTitle widget"
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            viewModel.loadChapters(
                                courseId = courseId,
                                subjectId = subjectId,
                                isRefresh = true,
                                subjectTitle = resolvedSubjectTitle,
                                courseTitle = courseTitle
                            )
                        },
                        modifier = Modifier.testTag("subject_refresh_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshLabel)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { viewModel.loadChapters(courseId = courseId, subjectId = subjectId, isRefresh = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                state.isLoading -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }
                state.errorMessage != null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        ErrorStateView(
                            message = state.errorMessage.orEmpty(),
                            errorKind = state.errorKind,
                            onRetry = { viewModel.loadChapters(courseId = courseId, subjectId = subjectId, isRefresh = true) }
                        )
                    }
                }
                state.visibleNodes.isEmpty() -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        SubjectBreadcrumbRow(
                            subjectTitle = resolvedSubjectTitle,
                            folderStack = state.folderStack,
                            onAllSubjectsClick = onNavigateBack,
                            onSubjectRootClick = { viewModel.navigateToFolderLevel(0) },
                            onFolderLevelClick = { level -> viewModel.navigateToFolderLevel(level) },
                            onBackOneLevel = handleTopBarBack
                        )
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            EmptyStateView(
                                icon = Icons.Rounded.FolderOpen,
                                title = "No topics or groups published yet",
                                subtitle = "Chapters and class groups will appear here once published.",
                                actionLabel = strings.refreshLabel,
                                onActionClick = { viewModel.loadChapters(courseId = courseId, subjectId = subjectId, isRefresh = true) }
                            )
                        }
                    }
                }
                else -> {
                    val nodes = state.visibleNodes
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "breadcrumb_nav_row") {
                            SubjectBreadcrumbRow(
                                subjectTitle = resolvedSubjectTitle,
                                folderStack = state.folderStack,
                                onAllSubjectsClick = onNavigateBack,
                                onSubjectRootClick = { viewModel.navigateToFolderLevel(0) },
                                onFolderLevelClick = { level -> viewModel.navigateToFolderLevel(level) },
                                onBackOneLevel = handleTopBarBack
                            )
                        }

                        items(
                            items = nodes,
                            key = { node ->
                                when (node) {
                                    is SubjectTreeNode.Folder -> "folder_${node.pathKey}"
                                    is SubjectTreeNode.ChapterItem -> "chapter_${node.chapter.id}"
                                }
                            }
                        ) { node ->
                            when (node) {
                                is SubjectTreeNode.Folder -> {
                                    OutlineFolderCard(
                                        folder = node,
                                        onClick = { viewModel.openFolder(node) }
                                    )
                                }
                                is SubjectTreeNode.ChapterItem -> {
                                    val chapter = node.chapter
                                    OutlineChapterGroupCard(
                                        chapter = chapter,
                                        onClick = {
                                            onChapterClick(courseId, subjectId, chapter.id, chapter.title, courseTitle)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SubjectBreadcrumbRow(
    subjectTitle: String,
    folderStack: List<SubjectTreeNode.Folder>,
    onAllSubjectsClick: () -> Unit,
    onSubjectRootClick: () -> Unit,
    onFolderLevelClick: (Int) -> Unit,
    onBackOneLevel: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            OutlinedButton(
                onClick = onAllSubjectsClick,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("back_to_all_subjects_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text("All Subjects")
            }

            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (folderStack.isEmpty()) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant
                },
                modifier = Modifier
                    .height(48.dp)
                    .clickable(onClick = onSubjectRootClick)
                    .testTag("breadcrumb_subject_root")
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = subjectTitle,
                        style = MaterialTheme.typography.labelLarge,
                        color = if (folderStack.isEmpty()) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            folderStack.forEachIndexed { idx, folder ->
                val isLast = idx == folderStack.lastIndex
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = if (isLast) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceVariant
                    },
                    modifier = Modifier
                        .height(48.dp)
                        .clickable(enabled = !isLast) { onFolderLevelClick(idx + 1) }
                        .testTag("breadcrumb_folder_$idx")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = folder.name,
                            style = MaterialTheme.typography.labelLarge,
                            color = if (isLast) {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        if (folderStack.isNotEmpty()) {
            val parentName = if (folderStack.size == 1) {
                subjectTitle
            } else {
                folderStack[folderStack.size - 2].name
            }
            OutlinedButton(
                onClick = onBackOneLevel,
                modifier = Modifier
                    .height(48.dp)
                    .testTag("back_to_parent_folder_button")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = "Back to $parentName",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun OutlineFolderCard(
    folder: SubjectTreeNode.Folder,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("folder_card_${folder.pathKey}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = folder.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                val meta = buildList {
                    if (folder.children.isNotEmpty()) {
                        val hasNestedFolders = folder.children.any { it is SubjectTreeNode.Folder }
                        val itemUnit = if (hasNestedFolders) {
                            if (folder.children.size == 1) "item" else "items"
                        } else {
                            if (folder.children.size == 1) "group" else "groups"
                        }
                        add("${folder.children.size} $itemUnit")
                    }
                    folder.totalLessonCount?.let { count ->
                        add("$count ${if (count == 1) "lesson" else "lessons"}")
                    }
                }.joinToString(" • ")
                if (meta.isNotBlank()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Open ${folder.name}",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun OutlineChapterGroupCard(
    chapter: Chapter,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("chapter_card_${chapter.id}")
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                modifier = Modifier.size(44.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.VideoLibrary,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Text(
                    text = chapter.title,
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (chapter.description.isNotBlank()) {
                    Text(
                        text = chapter.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                chapter.lessonCount?.let { count ->
                    Text(
                        text = "$count ${if (count == 1) "lesson" else "lessons"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = "Open ${chapter.title} lessons",
                tint = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChapterDetailsScreen(
    courseId: Long,
    chapterId: Long,
    chapterTitle: String,
    courseTitle: String,
    onNavigateBack: () -> Unit,
    onLessonClick: (lessonId: Long, courseId: Long, chapterId: Long, courseTitle: String) -> Unit,
    onPlayLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) -> Unit,
    viewModel: CurriculumBrowserViewModel = hiltViewModel()
) {
    val state by viewModel.lessonsState.collectAsStateWithLifecycle()
    val bookmarkedLessonIds by viewModel.bookmarkedLessonIds.collectAsStateWithLifecycle()
    val bookmarkError by viewModel.bookmarkError.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current

    LaunchedEffect(chapterId, courseId) {
        viewModel.loadLessons(chapterId, courseId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = chapterTitle.ifBlank { "Chapter" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("chapter_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Navigate back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadLessons(chapterId, courseId, isRefresh = true) },
                        modifier = Modifier.testTag("chapter_refresh_button")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = strings.refreshLabel)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        PullToRefreshBox(
            isRefreshing = state.isRefreshing,
            onRefresh = { viewModel.loadLessons(chapterId, courseId, isRefresh = true) },
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            when {
                state.isLoading -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        items(5) { LessonRowSkeleton() }
                    }
                }
                state.errorMessage != null -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        ErrorStateView(
                            message = state.errorMessage.orEmpty(),
                            errorKind = state.errorKind,
                            onRetry = { viewModel.loadLessons(chapterId, courseId, isRefresh = true) }
                        )
                    }
                }
                state.lessons.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateView(
                            icon = Icons.Rounded.VideoLibrary,
                            title = "No lessons available",
                            subtitle = "Lessons in this chapter will appear here when published and accessible.",
                            actionLabel = strings.refreshLabel,
                            onActionClick = { viewModel.loadLessons(chapterId, courseId, isRefresh = true) }
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        item(key = "lessons_header") {
                            SectionHeader(
                                title = "Classes (${state.lessons.size})",
                                modifier = Modifier.testTag("lessons_step_header")
                            )
                        }
                        if (bookmarkError != null) {
                            item(key = "bookmark_error_banner") {
                                Surface(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { viewModel.dismissBookmarkError() },
                                    shape = RoundedCornerShape(12.dp),
                                    color = MaterialTheme.colorScheme.errorContainer
                                ) {
                                    Text(
                                        text = bookmarkError.orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                                    )
                                }
                            }
                        }
                        items(state.lessons, key = { it.id }) { lesson ->
                            VideoLessonRow(
                                lesson = lesson,
                                isBookmarked = lesson.id in bookmarkedLessonIds,
                                onClick = { onLessonClick(lesson.id, courseId, chapterId, courseTitle) },
                                onPlayClick = { onPlayLesson(lesson.id, courseId, lesson.title, courseTitle) },
                                onBookmarkToggle = { viewModel.toggleLessonBookmark(lesson, courseTitle) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun VideoLessonRow(
    lesson: VideoLesson,
    isBookmarked: Boolean,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    onBookmarkToggle: () -> Unit
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lesson_row_${lesson.id}")
            .clickable(onClick = if (lesson.isPlayableVideo) onPlayClick else onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            androidx.compose.material3.FilledTonalIconButton(
                onClick = if (lesson.isPlayableVideo) onPlayClick else onClick,
                modifier = Modifier
                    .size(48.dp)
                    .testTag("lesson_row_play_button_${lesson.id}"),
                colors = androidx.compose.material3.IconButtonDefaults.filledTonalIconButtonColors(
                    containerColor = if (lesson.isPlayableVideo) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    contentColor = if (lesson.isPlayableVideo) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondary
                    }
                )
            ) {
                com.example.core.designsystem.components.LessonThumbnail(
                    lesson.id.takeIf { lesson.isPlayableVideo },
                    Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = if (lesson.isPlayableVideo) Icons.Rounded.PlayArrow else Icons.Rounded.Description,
                        contentDescription = if (lesson.isPlayableVideo) "Play lesson" else "Open lesson details"
                    )
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                Text(
                    text = lesson.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildList {
                    if (lesson.durationLabel.isNotBlank()) add(lesson.durationLabel)
                    if (lesson.documents.isNotEmpty()) {
                        add("${lesson.documents.size} doc${if (lesson.documents.size == 1) "" else "s"}")
                    }
                }.joinToString(" • ").ifBlank { "Lesson #${lesson.id}" }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onClick,
                modifier = Modifier.testTag("lesson_materials_button_${lesson.id}")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Description,
                    contentDescription = "Lecture sheets and details",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = onBookmarkToggle,
                modifier = Modifier.testTag("lesson_bookmark_button_${lesson.id}")
            ) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                    contentDescription = if (isBookmarked) "Remove lesson bookmark" else "Bookmark lesson",
                    tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LessonDetailsScreen(
    lessonId: Long,
    courseId: Long,
    chapterId: Long,
    courseTitle: String,
    onNavigateBack: () -> Unit,
    onPlayLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) -> Unit,
    onDocumentClick: (lessonId: Long, title: String, type: String, summary: String) -> Unit,
    viewModel: CurriculumBrowserViewModel = hiltViewModel()
) {
    val state by viewModel.lessonDetailState.collectAsStateWithLifecycle()
    val materialsState by viewModel.lessonMaterialsState.collectAsStateWithLifecycle()
    val sheetDownloads by viewModel.sheetDownloads.collectAsStateWithLifecycle()
    val bookmarkedIds by viewModel.bookmarkedLessonIds.collectAsStateWithLifecycle()
    val eligibilityMap by viewModel.offlineEligibility.collectAsStateWithLifecycle()
    val downloadsMap by viewModel.offlineDownloadsByLesson.collectAsStateWithLifecycle()
    val defaultQuality by viewModel.defaultDownloadQuality.collectAsStateWithLifecycle()
    val rememberQualityChoice by viewModel.rememberQualityChoice.collectAsStateWithLifecycle()
    var showQualityPickerForLesson by remember(lessonId) { mutableStateOf(false) }
    val hevcSupported = remember { DeviceCodecCapabilities.supportsHevc() }
    val isBookmarked = lessonId in bookmarkedIds

    LaunchedEffect(lessonId) {
        viewModel.loadLessonDetail(lessonId, courseId, chapterId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.lesson?.title ?: "Lesson",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("lesson_detail_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Navigate back")
                    }
                },
                actions = {
                    state.lesson?.let { lesson ->
                        IconButton(
                            onClick = { viewModel.toggleLessonBookmark(lesson, courseTitle) },
                            modifier = Modifier.testTag("lesson_detail_bookmark_button")
                        ) {
                            Icon(
                                imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Outlined.BookmarkBorder,
                                contentDescription = "Toggle synced lesson bookmark",
                                tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        when {
            state.isLoading -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    CircularProgressIndicator()
                }
            }
            state.errorMessage != null || state.lesson == null -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding),
                    contentAlignment = Alignment.Center
                ) {
                    ErrorStateView(
                        message = state.errorMessage ?: "Lesson unavailable.",
                        errorKind = state.errorKind,
                        onRetry = { viewModel.loadLessonDetail(lessonId, courseId, chapterId) }
                    )
                }
            }
            else -> {
                val lesson = state.lesson!!
                LessonDetailsContent(
                    lesson = lesson,
                    courseId = courseId,
                    courseTitle = courseTitle,
                    eligibility = eligibilityMap[lesson.id],
                    downloadItem = downloadsMap[lesson.id],
                    materialsState = materialsState,
                    sheetDownloads = sheetDownloads,
                    onPlayLesson = onPlayLesson,
                    onStartOfflineDownload = {
                        if (rememberQualityChoice) {
                            viewModel.startOfflineDownload(lesson, courseTitle, defaultQuality.key)
                        } else {
                            showQualityPickerForLesson = true
                        }
                    },
                    onPauseOfflineDownload = { viewModel.pauseOfflineDownload(lesson.id) },
                    onResumeOfflineDownload = { viewModel.resumeOfflineDownload(lesson.id) },
                    onRetryOfflineDownload = { viewModel.retryOfflineDownload(lesson.id) },
                    preferredQualityLabel = defaultQuality.shortLabel,
                    onChangeQualityClick = { showQualityPickerForLesson = true },
                    onDocumentActionClick = { doc ->
                        viewModel.openOrDownloadLectureSheet(doc, onDocumentClick)
                    },
                    onRetryMaterials = { viewModel.loadLessonMaterials(lesson.id) },
                    onOpenYouTubeUrl = { url -> viewModel.openYouTubeLink(url) },
                    fetchLinkedVideo = { viewModel.getLinkedVideoId(lesson.id) },
                    onDismissOpenError = { viewModel.dismissMaterialsOpenError() },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )

                if (showQualityPickerForLesson) {
                    OfflineQualityPickerSheet(
                        lessonTitle = lesson.title,
                        eligibility = eligibilityMap[lesson.id],
                        existingDownload = downloadsMap[lesson.id],
                        initialQuality = defaultQuality,
                        initialRememberChoice = rememberQualityChoice,
                        hevcSupported = hevcSupported,
                        onConfirmDownload = { preset, rememberSelection ->
                            showQualityPickerForLesson = false
                            viewModel.setDefaultDownloadQuality(preset, rememberSelection)
                            val existingReady = downloadsMap[lesson.id]?.status == OfflineDownloadStatus.READY
                            viewModel.startOfflineDownload(
                                lesson = lesson,
                                courseTitle = courseTitle,
                                preferredQuality = preset.key,
                                forceRedownload = existingReady
                            )
                        },
                        onDismiss = { showQualityPickerForLesson = false },
                        onPlayExisting = if (downloadsMap[lesson.id]?.status == OfflineDownloadStatus.READY) {
                            {
                                showQualityPickerForLesson = false
                                onPlayLesson(
                                    lesson.id,
                                    lesson.courseId.takeIf { it > 0L } ?: courseId,
                                    lesson.title,
                                    courseTitle
                                )
                            }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
internal fun LessonDetailsContent(
    lesson: VideoLesson,
    courseId: Long,
    courseTitle: String,
    eligibility: OfflineEligibility?,
    downloadItem: OfflineDownloadItem?,
    materialsState: LessonMaterialsUiState,
    sheetDownloads: Map<String, SheetDownloadState>,
    onPlayLesson: (lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) -> Unit,
    onStartOfflineDownload: () -> Unit,
    onPauseOfflineDownload: () -> Unit,
    onResumeOfflineDownload: () -> Unit,
    onRetryOfflineDownload: () -> Unit,
    onDocumentActionClick: (LessonMaterialDocument) -> Unit,
    onRetryMaterials: () -> Unit,
    onOpenYouTubeUrl: (String) -> Unit,
    onDismissOpenError: () -> Unit,
    modifier: Modifier = Modifier,
    preferredQualityLabel: String = OfflineQualityPreset.DEFAULT.shortLabel,
    onChangeQualityClick: (() -> Unit)? = null,
    fetchLinkedVideo: suspend () -> String? = { null }
) {
    LazyColumn(
        modifier = modifier.testTag("lesson_details_list"),
        contentPadding = PaddingValues(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item(key = "lesson_header_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = lesson.title,
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (lesson.durationLabel.isNotBlank()) {
                        Text(
                            text = "Duration: ${lesson.durationLabel}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                    if (lesson.description.isNotBlank()) {
                        Text(
                            text = lesson.description,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (lesson.isPlayableVideo) {
                        Button(
                            onClick = {
                                onPlayLesson(
                                    lesson.id,
                                    lesson.courseId.takeIf { it > 0L } ?: courseId,
                                    lesson.title,
                                    courseTitle
                                )
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(50.dp)
                                .testTag("lesson_detail_play_button")
                        ) {
                            Icon(Icons.Rounded.PlayCircleFilled, contentDescription = null)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(text = "Play Lesson")
                        }

                        // Show Download ONLY when backend authorizes this lesson for offline use
                        // or an active/completed offline item already exists for the account.
                        LessonOfflineDownloadSection(
                            lesson = lesson,
                            eligibility = eligibility,
                            downloadItem = downloadItem,
                            onDownloadClick = onStartOfflineDownload,
                            onPauseClick = onPauseOfflineDownload,
                            onResumeClick = onResumeOfflineDownload,
                            onRetryClick = onRetryOfflineDownload,
                            preferredQualityLabel = preferredQualityLabel,
                            onChangeQualityClick = onChangeQualityClick
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer
                        ) {
                            Text(
                                text = "Lesson type: ${lesson.lessonType?.uppercase() ?: "MATERIAL"}",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        }

        lessonLectureSheetsItems(
            lessonId = lesson.id,
            materialsState = materialsState,
            sheetDownloads = sheetDownloads,
            onDocumentActionClick = onDocumentActionClick,
            onRetryMaterials = onRetryMaterials,
            onDismissOpenError = onDismissOpenError
        )

        lessonDriveResourceItems(materialsState)

        if (lesson.lessonType == "link" && materialsState.lessonId == lesson.id && materialsState.youtubeAvailable) {
            item(key = "linked_video") { LinkedVideoResource(fetchLinkedVideo) }
        }

        lessonAdminYouTubeItems(
            materialsState = materialsState,
            onOpenYouTubeUrl = onOpenYouTubeUrl
        )

    }
}

@Composable
internal fun LessonOfflineDownloadSection(
    lesson: VideoLesson,
    eligibility: OfflineEligibility?,
    downloadItem: OfflineDownloadItem?,
    onDownloadClick: () -> Unit,
    onPauseClick: () -> Unit,
    onResumeClick: () -> Unit,
    onRetryClick: () -> Unit,
    preferredQualityLabel: String = OfflineQualityPreset.DEFAULT.shortLabel,
    onChangeQualityClick: (() -> Unit)? = null
) {
    if (!lesson.isPlayableVideo) return
    val isAllowed = eligibility?.isAllowed == true
    val denialReason = eligibility?.reason?.takeIf { !isAllowed && it.isNotBlank() }
    if (!isAllowed && downloadItem == null) {
        if (denialReason != null) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("lesson_offline_denied_${lesson.id}"),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Text(
                    text = denialReason,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
        return
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("lesson_offline_section_${lesson.id}"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        when (downloadItem?.status) {
            null -> {
                OutlinedButton(
                    onClick = onDownloadClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("lesson_download_button_${lesson.id}")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Download for Offline")
                }
                if (onChangeQualityClick != null) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = if (preferredQualityLabel == OfflineQualityPreset.RECOMMENDED.shortLabel) {
                                "Quality: $preferredQualityLabel (Recommended)"
                            } else {
                                "Quality: $preferredQualityLabel"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        TextButton(
                            onClick = onChangeQualityClick,
                            modifier = Modifier
                                .height(48.dp)
                                .testTag("lesson_change_quality_${lesson.id}")
                        ) {
                            Text("Change")
                        }
                    }
                }
            }
            OfflineDownloadStatus.READY -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lesson_downloaded_badge_${lesson.id}"),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.DownloadDone,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            val qualityInfo = downloadItem.qualityBadgeText.takeIf { it.isNotBlank() }
                                ?.let { "$it • " }.orEmpty()
                            Text(
                                text = "Saved offline ($qualityInfo${OfflineDownloadManager.formatBytes(downloadItem.downloadedBytes)})",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.weight(1f)
                            )
                            if (onChangeQualityClick != null) {
                                TextButton(
                                    onClick = onChangeQualityClick,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("lesson_change_quality_${lesson.id}")
                                ) {
                                    Text("Quality")
                                }
                            }
                        }
                        if (downloadItem.reusedCachedBytes > 0L) {
                            Text(
                                text = "Reused ${OfflineDownloadManager.formatBytes(downloadItem.reusedCachedBytes)} from encrypted stream cache",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                            )
                        }
                    }
                }
            }
            OfflineDownloadStatus.DOWNLOADING,
            OfflineDownloadStatus.QUEUED,
            OfflineDownloadStatus.WAITING_FOR_WIFI,
            OfflineDownloadStatus.VERIFYING -> {
                val prepFraction = downloadItem.preparingProgressPercent?.let { (it / 100f).coerceIn(0f, 1f) }
                val fraction = if (!downloadItem.preparingPhase.isNullOrBlank()) prepFraction else downloadItem.progressFraction
                if (fraction != null && downloadItem.status == OfflineDownloadStatus.DOWNLOADING) {
                    LinearProgressIndicator(
                        progress = { fraction },
                        modifier = Modifier.fillMaxWidth().height(6.dp)
                    )
                } else {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(6.dp))
                }
                val speedText = downloadItem.downloadSpeedBytesPerSec
                    .takeIf { it > 0L && downloadItem.status == OfflineDownloadStatus.DOWNLOADING }
                    ?.let { OfflineDownloadManager.formatSpeed(it) }
                val etaText = downloadItem.etaSeconds
                    ?.takeIf { it > 0L && downloadItem.status == OfflineDownloadStatus.DOWNLOADING }
                    ?.let { OfflineDownloadManager.formatEta(it) }
                val qualityPrefix = downloadItem.qualityBadgeText.takeIf { it.isNotBlank() }

                val progressDetail = when {
                    !downloadItem.preparingPhase.isNullOrBlank() -> {
                        val pct = downloadItem.preparingProgressPercent
                        if (pct != null && !downloadItem.preparingPhase.contains("%")) {
                            "${downloadItem.preparingPhase} ($pct%)"
                        } else {
                            downloadItem.preparingPhase
                        }
                    }
                    downloadItem.totalBytes != null && downloadItem.totalBytes > 0L -> {
                        val pct = downloadItem.progressPercent ?: 0
                        val sizePart = "${OfflineDownloadManager.formatBytes(downloadItem.downloadedBytes)} / ${OfflineDownloadManager.formatBytes(downloadItem.totalBytes)} ($pct%)"
                        listOfNotNull(qualityPrefix, sizePart, speedText, etaText).joinToString(" • ")
                    }
                    downloadItem.downloadedBytes > 0L -> {
                        val sizePart = "${OfflineDownloadManager.formatBytes(downloadItem.downloadedBytes)} downloaded"
                        listOfNotNull(qualityPrefix, sizePart, speedText, etaText).joinToString(" • ")
                    }
                    else -> qualityPrefix
                }
                if (progressDetail != null) {
                    Text(
                        text = progressDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (downloadItem.reusedCachedBytes > 0L) {
                    Text(
                        text = "Reused ${OfflineDownloadManager.formatBytes(downloadItem.reusedCachedBytes)} from stream cache",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                OutlinedButton(
                    onClick = onPauseClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("lesson_download_pause_${lesson.id}")
                ) {
                    Icon(Icons.Rounded.Pause, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        when (downloadItem.status) {
                            OfflineDownloadStatus.WAITING_FOR_WIFI -> "Waiting for Wi-Fi • Pause"
                            OfflineDownloadStatus.VERIFYING -> "Verifying encrypted file..."
                            else -> "Pause Download"
                        }
                    )
                }
            }
            OfflineDownloadStatus.PAUSED -> {
                OutlinedButton(
                    onClick = onResumeClick,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("lesson_download_resume_${lesson.id}")
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Resume Download")
                }
            }
            OfflineDownloadStatus.EXPIRED,
            OfflineDownloadStatus.FAILED -> {
                if (!downloadItem.errorMessage.isNullOrBlank()) {
                    Text(
                        text = downloadItem.errorMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
                if (!downloadItem.accessRevoked) {
                    OutlinedButton(
                        onClick = onRetryClick,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("lesson_download_retry_${lesson.id}")
                    ) {
                        Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            when {
                                downloadItem.needsRedownload -> "Download Updated Video"
                                downloadItem.status == OfflineDownloadStatus.EXPIRED -> "Renew Offline Copy"
                                else -> "Retry Download"
                            }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DocumentViewerScreen(
    lessonId: Long,
    documentTitle: String,
    documentType: String,
    summary: String,
    onNavigateBack: () -> Unit
) {
    val strings = LocalAppStrings.current
    val isPdf = documentType == DocumentType.PDF_DOCUMENT.name

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = documentTitle.ifBlank { strings.documentsTab },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("document_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Navigate back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.background)
            )
        }
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentPadding = PaddingValues(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Surface(
                                modifier = Modifier.size(52.dp),
                                shape = RoundedCornerShape(14.dp),
                                color = if (isPdf) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.secondaryContainer
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = if (isPdf) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                                        contentDescription = null,
                                        tint = if (isPdf) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.secondary
                                    )
                                }
                            }
                            Text(
                                text = if (isPdf) strings.pdfDocument else strings.lectureSheet,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                        Text(
                            text = documentTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = summary.ifBlank {
                                "Saved locally for Lesson #$lessonId."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

package com.example.feature.coursedetails

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.outlined.BookmarkBorder
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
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
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import com.example.domain.model.User
import com.example.domain.model.VideoLesson
import com.example.domain.model.lessonSheetStateKey
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.LectureSheetOpener
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.repository.LessonMaterialsRepository
import com.example.domain.usecase.GetCourseStructureUseCase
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
    val isAccessExpired: Boolean = false,
    val errorMessage: String? = null,
    val errorKind: ErrorKind = ErrorKind.UNKNOWN
)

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
    private val authRepository: AuthRepository
) : ViewModel() {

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

    fun loadChapters(courseId: Long, subjectId: Long, isRefresh: Boolean = false) {
        viewModelScope.launch {
            val hasChapters = _chaptersState.value.chapters.isNotEmpty()
            _chaptersState.update {
                it.copy(
                    isLoading = !isRefresh && !hasChapters,
                    isRefreshing = isRefresh || hasChapters,
                    errorMessage = null
                )
            }
            if (courseId > 0L) {
                when (val result = getCourseStructureUseCase(courseId)) {
                    is AppResult.Success -> {
                        val matchedSubject = result.data.subjects.firstOrNull { it.id == subjectId }
                        val resolvedChapters = when {
                            matchedSubject != null -> matchedSubject.chapters
                            subjectId <= 0L -> result.data.directChapters
                            else -> emptyList()
                        }
                        _chaptersState.value = ChaptersUiState(
                            isLoading = false,
                            isRefreshing = false,
                            subjectTitleOverride = matchedSubject?.title,
                            chapters = resolvedChapters,
                            isAccessExpired = false
                        )
                    }
                    is AppResult.Error -> {
                        _chaptersState.value = ChaptersUiState(
                            isLoading = false,
                            isRefreshing = false,
                            isAccessExpired = result.kind == ErrorKind.FORBIDDEN,
                            errorMessage = result.message,
                            errorKind = result.kind
                        )
                    }
                }
            } else {
                when (val result = curriculumRepository.getSubjectChapters(subjectId)) {
                    is AppResult.Success -> {
                        _chaptersState.value = ChaptersUiState(
                            isLoading = false,
                            isRefreshing = false,
                            chapters = result.data
                        )
                    }
                    is AppResult.Error -> {
                        _chaptersState.value = ChaptersUiState(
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
            val activeUser = latestUser.value ?: authRepository.currentUser.firstOrNull()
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
            val currentUserAfter = latestUser.value ?: authRepository.currentUser.firstOrNull()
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

    fun openOrDownloadLectureSheet(
        document: LessonMaterialDocument,
        onFallbackOpenViewer: (lessonId: Long, title: String, type: String, summary: String) -> Unit
    ) {
        viewModelScope.launch {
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

    fun dismissMaterialsOpenError() {
        _lessonMaterialsState.update { it.copy(openErrorMessage = null) }
    }

    fun startOfflineDownload(lesson: VideoLesson, courseTitle: String) {
        val result = offlineDownloadManager.enqueueDownload(
            lessonId = lesson.id,
            courseId = lesson.courseId,
            courseTitle = courseTitle,
            lessonTitle = lesson.title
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
    viewModel: CurriculumBrowserViewModel = hiltViewModel()
) {
    val state by viewModel.chaptersState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current

    LaunchedEffect(courseId, subjectId) {
        viewModel.loadChapters(courseId = courseId, subjectId = subjectId)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = state.subjectTitleOverride ?: subjectTitle.ifBlank { "Subject" },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack, modifier = Modifier.testTag("subject_back_button")) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Navigate back")
                    }
                },
                actions = {
                    IconButton(
                        onClick = { viewModel.loadChapters(courseId = courseId, subjectId = subjectId, isRefresh = true) },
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
                state.chapters.isEmpty() -> {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        EmptyStateView(
                            icon = Icons.Rounded.FolderOpen,
                            title = "No chapters available",
                            subtitle = "Chapters will appear here once published and accessible for your enrollment.",
                            actionLabel = strings.refreshLabel,
                            onActionClick = { viewModel.loadChapters(courseId = courseId, subjectId = subjectId, isRefresh = true) }
                        )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item(key = "chapters_step_header") {
                            SectionHeader(
                                title = "Step 2 • Select a Chapter",
                                modifier = Modifier.testTag("chapters_step_header")
                            )
                        }
                        items(state.chapters, key = { it.id }) { chapter ->
                            ChapterCard(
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

@Composable
private fun ChapterCard(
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
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Surface(
                modifier = Modifier.size(46.dp),
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Rounded.FolderOpen,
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
                        text = "$count lesson${if (count == 1) "" else "s"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                contentDescription = null,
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
                                title = "Step 3 • Classes (${state.lessons.size})",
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
            .clickable(onClick = onClick),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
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
                Icon(
                    imageVector = if (lesson.isPlayableVideo) {
                        Icons.Rounded.PlayArrow
                    } else {
                        Icons.Rounded.Description
                    },
                    contentDescription = if (lesson.isPlayableVideo) "Play lesson" else "Open lesson details"
                )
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
                    onStartOfflineDownload = { viewModel.startOfflineDownload(lesson, courseTitle) },
                    onPauseOfflineDownload = { viewModel.pauseOfflineDownload(lesson.id) },
                    onResumeOfflineDownload = { viewModel.resumeOfflineDownload(lesson.id) },
                    onRetryOfflineDownload = { viewModel.retryOfflineDownload(lesson.id) },
                    onDocumentActionClick = { doc ->
                        viewModel.openOrDownloadLectureSheet(doc, onDocumentClick)
                    },
                    onRetryMaterials = { viewModel.loadLessonMaterials(lesson.id) },
                    onOpenYouTubeUrl = { url -> viewModel.openYouTubeLink(url) },
                    onDismissOpenError = { viewModel.dismissMaterialsOpenError() },
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(innerPadding)
                )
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
    modifier: Modifier = Modifier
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
                            onRetryClick = onRetryOfflineDownload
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

        lessonAdminYouTubeItems(
            materialsState = materialsState,
            onOpenYouTubeUrl = onOpenYouTubeUrl
        )

        lessonLectureSheetsItems(
            lessonId = lesson.id,
            materialsState = materialsState,
            sheetDownloads = sheetDownloads,
            onDocumentActionClick = onDocumentActionClick,
            onRetryMaterials = onRetryMaterials,
            onDismissOpenError = onDismissOpenError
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
    onRetryClick: () -> Unit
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
            }
            OfflineDownloadStatus.READY -> {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("lesson_downloaded_badge_${lesson.id}"),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DownloadDone,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Saved offline (${OfflineDownloadManager.formatBytes(downloadItem.downloadedBytes)})",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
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
                        "${OfflineDownloadManager.formatBytes(downloadItem.downloadedBytes)} / ${OfflineDownloadManager.formatBytes(downloadItem.totalBytes)} ($pct%)"
                    }
                    downloadItem.downloadedBytes > 0L -> {
                        "${OfflineDownloadManager.formatBytes(downloadItem.downloadedBytes)} downloaded"
                    }
                    else -> null
                }
                if (progressDetail != null) {
                    Text(
                        text = progressDetail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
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

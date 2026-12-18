package com.example.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.common.AppResult
import com.example.core.network.MediaAuthHeaderStore
import com.example.core.network.MediaOkHttpClient
import com.example.core.offline.EncryptedChunkDataSource
import com.example.core.offline.OfflineDownloadManager
import com.example.core.offline.StreamCacheContext
import com.example.data.model.parseYouTubeEmbedVideo
import com.example.domain.model.LessonMaterialsResult
import com.example.domain.model.NextLessonRef
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.User
import com.example.domain.model.WatchProgress
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.LessonMaterialsRepository
import com.example.domain.repository.PlaybackRepository
import com.example.feature.widget.StudyWidgetSyncController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.firstOrNull
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import java.time.Instant
import javax.inject.Inject
import kotlin.math.abs

enum class PlaybackErrorCategory {
    NONE,
    PREPARING_TIMEOUT,
    FAILED,
    MEDIA_NOT_LINKED,
    PENDING_INTEGRATION,
    MEDIA_SOURCE_UNAVAILABLE,
    UNAVAILABLE,
    ACCESS_DENIED,
    SESSION_EXPIRED,
    RENEWAL_EXHAUSTED,
    NETWORK_OR_STREAM
}

enum class BackgroundTransferStage {
    NONE,
    DOWNLOADING,
    UPLOADING,
    VERIFYING,
    COMPLETE
}

enum class TelegramCopyStatus {
    IDLE,
    PREPARING,
    STREAMABLE,
    READY,
    FAILED
}

data class VideoPlayerUiState(
    val isLoadingMedia: Boolean = true,
    val isPreparing: Boolean = false,
    val preparingMessage: String? = null,
    val preparingProgressPercent: Int? = null,
    val showCloudBackupBadge: Boolean = false,
    val backgroundTransferStage: BackgroundTransferStage = BackgroundTransferStage.NONE,
    val backgroundDownloadProgressPercent: Int? = null,
    val cloudBackupProgressPercent: Int? = null,
    val isCloudBackupComplete: Boolean = false,
    val isRenewingAuth: Boolean = false,
    val media: PlaybackMedia? = null,
    val lessonTitle: String = "",
    val courseTitle: String = "",
    val nextLesson: NextLessonRef? = null,
    val playlist: List<NextLessonRef> = emptyList(),
    val playingLessonId: Long? = null,
    val resumePositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isBuffering: Boolean = true,
    val isPlaying: Boolean = false,
    val playWhenReady: Boolean = false,
    val hasEnded: Boolean = false,
    val currentPositionMs: Long = 0L,
    val bufferedPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isFullscreen: Boolean = false,
    val isAdmin: Boolean = false,
    val isOfflinePlayback: Boolean = false,
    val isCheckingPlaybackServers: Boolean = false,
    val youtubeAvailable: Boolean = false,
    val udvashOriginAvailable: Boolean = false,
    val usingUdvashOrigin: Boolean = false,
    val youtubeEmbedVideoId: String? = null,
    val isUsingYouTubeEmbed: Boolean = false,
    val youtubeEmbedFailed: Boolean = false,
    val telegramCopyStatus: TelegramCopyStatus = TelegramCopyStatus.IDLE,
    val telegramCopyMessage: String? = null,
    val telegramCopyProgressPercent: Int? = null,
    val playbackError: String? = null,
    val errorCategory: PlaybackErrorCategory = PlaybackErrorCategory.NONE
) {
    /**
     * Drives the Play/Pause button icon from desired playback state (`playWhenReady`) rather than
     * waiting for ExoPlayer's `isPlaying` transition through buffering, eliminating lag and stuck icons.
     */
    val showPauseIcon: Boolean
        get() = (playWhenReady || isPlaying) && !hasEnded
}

@HiltViewModel
class VideoPlayerViewModel internal constructor(
    private val playbackRepository: PlaybackRepository,
    val mediaAuthHeaderStore: MediaAuthHeaderStore,
    val mediaOkHttpClient: OkHttpClient,
    private val delayProvider: suspend (Long) -> Unit,
    private val clockMs: () -> Long,
    private val proactiveRefreshDelayProvider: suspend (Long) -> Unit = { millis -> delay(millis) },
    private val uploadStatusDelayProvider: suspend (Long) -> Unit = { millis -> delay(millis) },
    private val authRepository: AuthRepository? = null,
    val offlineDownloadManager: OfflineDownloadManager? = null,
    private val lessonMaterialsRepository: LessonMaterialsRepository? = null,
    private val curriculumRepository: CurriculumRepository? = null,
    private val studyWidgetSync: StudyWidgetSyncController? = null
) : ViewModel() {

    @Inject
    constructor(
        playbackRepository: PlaybackRepository,
        mediaAuthHeaderStore: MediaAuthHeaderStore,
        @MediaOkHttpClient mediaOkHttpClient: OkHttpClient,
        authRepository: AuthRepository,
        offlineDownloadManager: OfflineDownloadManager,
        lessonMaterialsRepository: LessonMaterialsRepository,
        curriculumRepository: CurriculumRepository,
        studyWidgetSync: StudyWidgetSyncController
    ) : this(
        playbackRepository = playbackRepository,
        mediaAuthHeaderStore = mediaAuthHeaderStore,
        mediaOkHttpClient = mediaOkHttpClient,
        delayProvider = { millis -> delay(millis) },
        clockMs = { System.currentTimeMillis() },
        proactiveRefreshDelayProvider = { millis -> delay(millis) },
        uploadStatusDelayProvider = { millis -> delay(millis) },
        authRepository = authRepository,
        offlineDownloadManager = offlineDownloadManager,
        lessonMaterialsRepository = lessonMaterialsRepository,
        curriculumRepository = curriculumRepository,
        studyWidgetSync = studyWidgetSync
    )

    private val _uiState = MutableStateFlow(VideoPlayerUiState())
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    private var latestUser: User? = null
    private var trackedAccountId: String? = null
    private var initializedAccountTracking: Boolean = false

    init {
        authRepository?.let { repo ->
            viewModelScope.launch {
                repo.currentUser.collect { user ->
                    val nextAccountId = user?.id?.trim()?.takeIf { it.isNotEmpty() }
                    val wasAdmin = latestUser?.isAdmin == true
                    val isAdminNow = user?.isAdmin == true
                    latestUser = user

                    if (!initializedAccountTracking) {
                        initializedAccountTracking = true
                        trackedAccountId = nextAccountId
                        _uiState.update { it.copy(isAdmin = isAdminNow) }
                    } else if (user == null || trackedAccountId != nextAccountId || (wasAdmin && !isAdminNow)) {
                        trackedAccountId = nextAccountId
                        clearAdminYouTubeAndResetOnAccountChange(isAdminNow = isAdminNow, signedOut = user == null)
                    } else {
                        _uiState.update { it.copy(isAdmin = isAdminNow) }
                    }
                }
            }
        }
    }

    private var activeLessonId: Long? = null
    private var activePreviewKey: String? = null
    private var activeOfflineOnly: Boolean = false
    private var activeCourseId: Long = 0L
    private var activeLessonTitle: String = ""
    private var activeCourseTitle: String = ""

    private var authorizationJob: Job? = null
    private var materialsJob: Job? = null
    private var lessonDetailJob: Job? = null
    private var proactiveRefreshJob: Job? = null
    private var uploadStatusJob: Job? = null
    private var authorizationGeneration: Int = 0
    private var media401RenewalAttempts: Int = 0
    private var manuallySelectedAmarStudy: Boolean = false
    private var manuallySelectedYouTube = false
    private var youtubeEmbedFailedForLesson: Boolean = false
    private var pendingAmarStudyError: String? = null
    private var pendingAmarStudyErrorCategory: PlaybackErrorCategory = PlaybackErrorCategory.NONE

    // Progress sync throttling state
    private var lastLocalSavedSeconds: Long = -1L
    private var lastLocalSaveWallClockMs: Long = 0L
    private var lastSyncedSeconds: Long = -1L
    private var lastSyncWallClockMs: Long = 0L
    private var lastSyncedCompleted: Boolean = false

    fun loadDownloadedMedia(lessonId: Long, courseId: Long, lessonTitle: String, courseTitle: String) {
        viewModelScope.launch {
            authRepository?.hasStoredSession()
            loadMedia(lessonId, courseId, lessonTitle, courseTitle, offlineOnly = true)
        }
    }

    @androidx.annotation.OptIn(markerClass = [androidx.media3.common.util.UnstableApi::class])
    fun loadMedia(
        lessonId: Long,
        courseId: Long,
        lessonTitle: String,
        courseTitle: String,
        previewKey: String? = null,
        offlineOnly: Boolean = false
    ) {
        val resolvedLessonId = lessonId.takeIf { it > 0L }
        val resolvedPreviewKey = if (resolvedLessonId == null) previewKey else null

        if (activeLessonId == resolvedLessonId &&
            activePreviewKey == resolvedPreviewKey && activeOfflineOnly == offlineOnly &&
            (_uiState.value.media != null || _uiState.value.isPreparing || _uiState.value.isUsingYouTubeEmbed)
        ) {
            return
        }

        stopPolling()
        activeLessonId = resolvedLessonId
        activePreviewKey = resolvedPreviewKey
        activeOfflineOnly = offlineOnly
        activeCourseId = courseId
        activeLessonTitle = lessonTitle
        activeCourseTitle = courseTitle
        media401RenewalAttempts = 0
        manuallySelectedAmarStudy = false
        manuallySelectedYouTube = false
        youtubeEmbedFailedForLesson = false
        pendingAmarStudyError = null
        pendingAmarStudyErrorCategory = PlaybackErrorCategory.NONE
        lastLocalSavedSeconds = -1L
        lastLocalSaveWallClockMs = 0L
        lastSyncedSeconds = -1L
        lastSyncWallClockMs = 0L
        lastSyncedCompleted = false

        _uiState.update {
            it.copy(
                lessonTitle = lessonTitle,
                courseTitle = courseTitle,
                nextLesson = null,
                playlist = emptyList(),
                playingLessonId = resolvedLessonId,
                udvashOriginAvailable = false,
                usingUdvashOrigin = false,
                hasEnded = false,
                youtubeAvailable = false,
                youtubeEmbedVideoId = null,
                isUsingYouTubeEmbed = false,
                youtubeEmbedFailed = false,
                telegramCopyStatus = TelegramCopyStatus.IDLE,
                telegramCopyMessage = null,
                telegramCopyProgressPercent = null,
                media = null,
                isOfflinePlayback = false
            )
        }

        if (resolvedPreviewKey != null) {
            // Explicitly labeled sample preview stream — never used for real lessons.
            viewModelScope.launch {
                val savedPos = playbackRepository.getSavedPositionMs(lessonId = null, previewKey = resolvedPreviewKey)
                val sample = playbackRepository.resolveSamplePreviewMedia(
                    previewKey = resolvedPreviewKey,
                    lessonTitle = lessonTitle,
                    courseTitle = courseTitle
                )
                _uiState.update {
                    it.copy(
                        isLoadingMedia = false,
                        isPreparing = false,
                        preparingMessage = null,
                        media = sample,
                        resumePositionMs = savedPos,
                        currentPositionMs = savedPos,
                        playbackError = null,
                        errorCategory = PlaybackErrorCategory.NONE
                    )
                }
            }
            return
        }

        if (resolvedLessonId == null) {
            _uiState.update {
                it.copy(
                    isLoadingMedia = false,
                    isPreparing = false,
                    playbackError = "Lesson is unavailable.",
                    errorCategory = PlaybackErrorCategory.UNAVAILABLE
                )
            }
            return
        }

        if (offlineDownloadManager?.hasValidOfflineCopy(resolvedLessonId) == true) {
            viewModelScope.launch {
                val savedPos = playbackRepository.getSavedPositionMs(lessonId = resolvedLessonId, previewKey = null)
                val nextGen = ++authorizationGeneration
                val offlineMedia = PlaybackMedia(
                    lessonId = resolvedLessonId,
                    title = lessonTitle,
                    subtitle = courseTitle,
                    streamUrl = EncryptedChunkDataSource.buildLessonUri(resolvedLessonId),
                    headers = emptyMap(),
                    expiresAt = null,
                    isHls = false,
                    isSamplePreview = false,
                    playbackStatus = "ready",
                    deliverySource = null,
                    authorizationGeneration = nextGen,
                    mimeType = offlineDownloadManager?.getOfflinePlaybackMimeType(resolvedLessonId)
                )
                _uiState.update {
                    it.copy(
                        isLoadingMedia = false,
                        isPreparing = false,
                        preparingMessage = null,
                        isOfflinePlayback = true,
                        media = offlineMedia,
                        resumePositionMs = savedPos,
                        currentPositionMs = savedPos,
                        bufferedPositionMs = 0L,
                        isBuffering = false,
                        playbackError = null,
                        errorCategory = PlaybackErrorCategory.NONE
                    )
                }
            }
            if (!offlineOnly) {
                fetchLessonDetailAlongsidePlay(lessonId = resolvedLessonId, courseId = courseId)
            }
            return
        }

        if (offlineOnly) {
            _uiState.update {
                it.copy(isLoadingMedia = false, isPreparing = false, media = null,
                    playbackError = "This download is missing or its offline access has expired.",
                    errorCategory = PlaybackErrorCategory.UNAVAILABLE)
            }
            return
        }

        // Launch POST /api/lessons/{lessonId}/play immediately, and fetch materials & lesson detail
        // concurrently so next_lesson resolution never delays video preparation.
        authorizeRealLesson(
            lessonId = resolvedLessonId,
            preservePositionMs = null,
            isRenewal = false
        )
        fetchMaterialsAlongsidePlay(lessonId = resolvedLessonId)
        fetchLessonDetailAlongsidePlay(lessonId = resolvedLessonId, courseId = courseId)
    }

    fun currentStreamCacheContext(): StreamCacheContext? {
        val state = _uiState.value
        val activeMedia = state.media ?: return null
        if (state.isOfflinePlayback || activeMedia.isSamplePreview || activeMedia.isHls) return null
        val lessonId = activeLessonId ?: activeMedia.lessonId ?: return null
        val accountId = offlineDownloadManager?.getActiveAccountId()?.takeIf { it.isNotBlank() } ?: return null
        return StreamCacheContext(accountId = accountId, lessonId = lessonId)
    }

    val streamCacheScope: kotlinx.coroutines.CoroutineScope
        get() = viewModelScope

    private fun fetchLessonDetailAlongsidePlay(lessonId: Long, courseId: Long) {
        val repo = curriculumRepository ?: return
        lessonDetailJob?.cancel()
        lessonDetailJob = viewModelScope.launch {
            val result = repo.getLessonDetail(
                lessonId = lessonId,
                fallbackCourseId = courseId
            )
            if (activeLessonId != lessonId) return@launch
            if (result is AppResult.Success) {
                val fetchedTitle = result.data.title.trim()
                val next = result.data.nextLesson?.takeIf { it.id > 0L && it.id != lessonId }
                if (fetchedTitle.isNotEmpty()) {
                    activeLessonTitle = fetchedTitle
                }
                _uiState.update { state ->
                    state.copy(
                        lessonTitle = fetchedTitle.ifEmpty { state.lessonTitle },
                        nextLesson = next,
                        playlist = result.data.playlist
                    )
                }
                studyWidgetSync?.onLessonDetailLoaded(
                    lesson = result.data,
                    courseTitleFallback = activeCourseTitle
                )
            }
        }
    }

    fun openNextLesson() {
        val state = _uiState.value
        val next = state.nextLesson?.takeIf { it.id > 0L } ?: return
        openPlaylistLesson(next)
    }

    fun openPlaylistLesson(next: NextLessonRef) {
        if (next.id == activeLessonId || next.id <= 0L) return
        val state = _uiState.value
        val positionToSave = resolvePreservedPositionMs()
        if (positionToSave > 0L || state.hasEnded) {
            recordWatchProgress(
                positionMs = if (state.hasEnded && state.durationMs > 0L) state.durationMs else positionToSave,
                durationMs = state.durationMs,
                forceSync = true,
                completedOverride = state.hasEnded
            )
        }
        loadMedia(
            lessonId = next.id,
            courseId = next.courseId ?: activeCourseId,
            lessonTitle = next.title?.trim()?.takeIf { it.isNotEmpty() } ?: "Next class",
            courseTitle = activeCourseTitle,
            offlineOnly = false
        )
    }

    /**
     * Fetches lesson materials alongside POST /api/lessons/{lessonId}/play.
     * The Worker authorizes the official embed independently from AmarStudy playback.
     */
    private fun fetchMaterialsAlongsidePlay(lessonId: Long, manual: Boolean = false) {
        val repo = lessonMaterialsRepository ?: return
        materialsJob?.cancel()
        if (!manual) _uiState.update { it.copy(isCheckingPlaybackServers = true) }
        materialsJob = viewModelScope.launch {
            try {
                val user = latestUser ?: authRepository?.currentUser?.firstOrNull()
                val isAdminNow = user?.isAdmin == true
                val accountId = user?.id?.trim()?.takeIf { it.isNotEmpty() }
                repo.setActiveAccount(accountId)

                val result = repo.getLessonMaterials(
                    lessonId = lessonId,
                    isAdminUser = isAdminNow
                )

                val userAfter = latestUser ?: authRepository?.currentUser?.firstOrNull()
                val sameAccount = accountId != null && userAfter?.id?.trim() == accountId

                if (activeLessonId != lessonId || activeOfflineOnly || !sameAccount ||
                    (!manual && (manuallySelectedAmarStudy || youtubeEmbedFailedForLesson))
                ) {
                    return@launch
                }

                if (result is LessonMaterialsResult.SessionExpired) {
                    clearAdminYouTubeAndResetOnAccountChange(isAdminNow = false, signedOut = true)
                    return@launch
                }

                if (result !is LessonMaterialsResult.Success) {
                    if (manual) _uiState.update { it.copy(youtubeEmbedFailed = true) }
                    return@launch
                }

                if (result.materials.udvashOriginAvailable && !manual) {
                    _uiState.update { it.copy(udvashOriginAvailable = true) }
                    switchUdvashServer(origin = true)
                    return@launch
                }
                val serverAvailable = result.materials.youtubeAvailable
                val videoId = if (serverAvailable) repo.getYouTubeVideoId(lessonId) else if (isAdminNow) {
                    result.materials.youtubeLinks.firstNotNullOfOrNull { parseYouTubeEmbedVideo(it)?.videoId }
                } else null
                if (activeLessonId != lessonId || activeOfflineOnly) return@launch
                if (videoId == null) {
                    _uiState.update { it.copy(youtubeAvailable = serverAvailable || manual, youtubeEmbedFailed = manual) }
                    return@launch
                }

                _uiState.update { state ->
                    if (state.errorCategory == PlaybackErrorCategory.ACCESS_DENIED ||
                        state.errorCategory == PlaybackErrorCategory.SESSION_EXPIRED
                    ) {
                        state
                    } else {
                        state.copy(
                            isLoadingMedia = false,
                            isBuffering = false,
                            youtubeAvailable = true,
                            youtubeEmbedVideoId = videoId,
                            resumePositionMs = state.currentPositionMs.takeIf { it > 0L } ?: state.resumePositionMs,
                            isUsingYouTubeEmbed = true,
                            youtubeEmbedFailed = false,
                            playbackError = null,
                            errorCategory = PlaybackErrorCategory.NONE
                        )
                    }
                }
            } finally {
                if (!manual && activeLessonId == lessonId) _uiState.update { it.copy(isCheckingPlaybackServers = false) }
            }
        }
    }

    /**
     * Requests authorization via POST /api/lessons/{lessonId}/play with bounded 202 polling.
     * Cancels cleanly when stopPolling() is invoked or ViewModel clears.
     */
    private fun authorizeRealLesson(
        lessonId: Long,
        preservePositionMs: Long?,
        isRenewal: Boolean
    ) {
        authorizationJob?.cancel()
        proactiveRefreshJob?.cancel()
        proactiveRefreshJob = null
        uploadStatusJob?.cancel()
        uploadStatusJob = null
        authorizationJob = viewModelScope.launch {
            val savedPosition = preservePositionMs
                ?: playbackRepository.getSavedPositionMs(lessonId = lessonId, previewKey = null)

            _uiState.update {
                it.copy(
                    isLoadingMedia = !isRenewal,
                    isRenewingAuth = isRenewal,
                    isPreparing = false,
                    preparingMessage = null,
                    preparingProgressPercent = null,
                    showCloudBackupBadge = if (isRenewal) it.showCloudBackupBadge else false,
                    backgroundTransferStage = if (isRenewal) it.backgroundTransferStage else BackgroundTransferStage.NONE,
                    backgroundDownloadProgressPercent = if (isRenewal) it.backgroundDownloadProgressPercent else null,
                    cloudBackupProgressPercent = if (isRenewal) it.cloudBackupProgressPercent else null,
                    isCloudBackupComplete = if (isRenewal) it.isCloudBackupComplete else false,
                    resumePositionMs = savedPosition,
                    currentPositionMs = savedPosition,
                    playbackError = null,
                    errorCategory = PlaybackErrorCategory.NONE
                )
            }

            var pollCount = 0
            while (true) {
                val nextGen = ++authorizationGeneration
                when (
                    val result = playbackRepository.requestServerPlayback(
                        lessonId = lessonId,
                        lessonTitle = activeLessonTitle,
                        courseTitle = activeCourseTitle,
                        generation = nextGen,
                        mode = requestedPlaybackMode()
                    )
                ) {
                    is PlaybackAuthorizationResult.Ready -> {
                        val isStreamable = result.media.playbackStatus == "streamable"
                        val workerMediaId = result.media.mediaId?.takeIf { it.isNotBlank() }
                        val initialStage = resolveInitialTransferStage(
                            isStreamable = isStreamable,
                            workerMediaId = workerMediaId,
                            media = result.media
                        )
                        val shouldShowTransferBadge = isStreamable &&
                            (workerMediaId != null || initialStage != BackgroundTransferStage.NONE)
                        pendingAmarStudyError = null
                        pendingAmarStudyErrorCategory = PlaybackErrorCategory.NONE
                        _uiState.update {
                            val usingYouTube = it.isUsingYouTubeEmbed
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                preparingMessage = null,
                                preparingProgressPercent = null,
                                showCloudBackupBadge = shouldShowTransferBadge,
                                backgroundTransferStage = initialStage,
                                backgroundDownloadProgressPercent = result.media.downloadProgressPercent,
                                cloudBackupProgressPercent = result.media.uploadProgressPercent,
                                isCloudBackupComplete = !isStreamable,
                                isRenewingAuth = false,
                                isOfflinePlayback = false,
                                media = result.media,
                                resumePositionMs = if (usingYouTube || manuallySelectedAmarStudy) it.resumePositionMs else savedPosition,
                                currentPositionMs = if (usingYouTube || manuallySelectedAmarStudy) it.currentPositionMs else savedPosition,
                                bufferedPositionMs = 0L,
                                isBuffering = !usingYouTube,
                                telegramCopyStatus = if (isStreamable) TelegramCopyStatus.STREAMABLE else TelegramCopyStatus.READY,
                                telegramCopyMessage = null,
                                telegramCopyProgressPercent = if (isStreamable) result.media.uploadProgressPercent else 100,
                                playbackError = null,
                                errorCategory = PlaybackErrorCategory.NONE
                            )
                        }
                        scheduleProactiveRefresh(lessonId = lessonId, initialMedia = result.media)
                        if (isStreamable && workerMediaId != null) {
                            scheduleUploadStatusPolling(
                                lessonId = lessonId,
                                mediaId = workerMediaId
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.Preparing -> {
                        pollCount++
                        if (pollCount > MAX_PREPARE_POLLS) {
                            val timeoutMessage = "Video preparation is taking longer than expected. Tap Retry to check again."
                            pendingAmarStudyError = timeoutMessage
                            pendingAmarStudyErrorCategory = PlaybackErrorCategory.PREPARING_TIMEOUT
                            _uiState.update {
                                val usingYouTube = it.isUsingYouTubeEmbed
                                it.copy(
                                    isLoadingMedia = false,
                                    isPreparing = false,
                                    isRenewingAuth = false,
                                    preparingMessage = null,
                                    preparingProgressPercent = null,
                                    telegramCopyStatus = TelegramCopyStatus.FAILED,
                                    telegramCopyMessage = timeoutMessage,
                                    playbackError = if (usingYouTube) null else timeoutMessage,
                                    errorCategory = if (usingYouTube) PlaybackErrorCategory.NONE else PlaybackErrorCategory.PREPARING_TIMEOUT
                                )
                            }
                            return@launch
                        }
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = true,
                                isRenewingAuth = false,
                                preparingMessage = result.message,
                                preparingProgressPercent = result.progressPercent,
                                telegramCopyStatus = TelegramCopyStatus.PREPARING,
                                telegramCopyMessage = result.message,
                                telegramCopyProgressPercent = result.progressPercent,
                                playbackError = null,
                                errorCategory = PlaybackErrorCategory.NONE
                            )
                        }
                        try {
                            delayProvider(result.retryAfterSeconds * 1000L)
                        } catch (e: CancellationException) {
                            throw e
                        }
                    }

                    is PlaybackAuthorizationResult.Failed -> {
                        updateAmarStudyAuthorizationFailure(
                            message = result.message,
                            category = PlaybackErrorCategory.FAILED
                        )
                        return@launch
                    }

                    is PlaybackAuthorizationResult.MediaNotLinked -> {
                        updateAmarStudyAuthorizationFailure(
                            message = result.message,
                            category = PlaybackErrorCategory.MEDIA_NOT_LINKED
                        )
                        return@launch
                    }

                    is PlaybackAuthorizationResult.PendingIntegration -> {
                        // Never silently substitute a sample stream for a real lesson!
                        updateAmarStudyAuthorizationFailure(
                            message = result.message,
                            category = PlaybackErrorCategory.PENDING_INTEGRATION
                        )
                        return@launch
                    }

                    is PlaybackAuthorizationResult.MediaSourceUnavailable -> {
                        updateAmarStudyAuthorizationFailure(
                            message = result.message,
                            category = PlaybackErrorCategory.MEDIA_SOURCE_UNAVAILABLE
                        )
                        return@launch
                    }

                    is PlaybackAuthorizationResult.Unavailable -> {
                        updateAmarStudyAuthorizationFailure(
                            message = result.message,
                            category = PlaybackErrorCategory.UNAVAILABLE
                        )
                        return@launch
                    }

                    is PlaybackAuthorizationResult.AccessDenied -> {
                        // Immediately revoke YouTube embed and stop polling on 403 loss of access.
                        stopPolling()
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                isRenewingAuth = false,
                                youtubeAvailable = false,
                                youtubeEmbedVideoId = null,
                                isUsingYouTubeEmbed = false,
                                telegramCopyStatus = TelegramCopyStatus.FAILED,
                                playbackError = result.message,
                                errorCategory = PlaybackErrorCategory.ACCESS_DENIED
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.SessionExpired -> {
                        // Immediately revoke YouTube embed and stop polling on 401 session expiration.
                        stopPolling()
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                isRenewingAuth = false,
                                youtubeAvailable = false,
                                youtubeEmbedVideoId = null,
                                isUsingYouTubeEmbed = false,
                                telegramCopyStatus = TelegramCopyStatus.FAILED,
                                playbackError = result.message,
                                errorCategory = PlaybackErrorCategory.SESSION_EXPIRED
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.NetworkError -> {
                        updateAmarStudyAuthorizationFailure(
                            message = result.message,
                            category = PlaybackErrorCategory.NETWORK_OR_STREAM
                        )
                        return@launch
                    }
                }
            }
        }
    }

    private fun updateAmarStudyAuthorizationFailure(
        message: String,
        category: PlaybackErrorCategory
    ) {
        pendingAmarStudyError = message
        pendingAmarStudyErrorCategory = category
        _uiState.update { state ->
            val usingYouTube = state.isUsingYouTubeEmbed
            state.copy(
                isLoadingMedia = false,
                isPreparing = false,
                isRenewingAuth = false,
                media = null,
                telegramCopyStatus = TelegramCopyStatus.FAILED,
                telegramCopyMessage = message,
                playbackError = if (usingYouTube) null else message,
                errorCategory = if (usingYouTube) PlaybackErrorCategory.NONE else category
            )
        }
    }

    private fun requestedPlaybackMode(): String? = when {
        _uiState.value.usingUdvashOrigin -> "origin"
        _uiState.value.udvashOriginAvailable -> "managed"
        else -> null
    }

    fun switchUdvashServer(origin: Boolean) {
        val lessonId = activeLessonId ?: return
        val state = _uiState.value
        if (!state.udvashOriginAvailable || origin == state.usingUdvashOrigin) return
        _uiState.update { it.copy(usingUdvashOrigin = origin, media = null, isBuffering = false) }
        authorizeRealLesson(lessonId, state.currentPositionMs, isRenewal = false)
    }

    fun switchToYouTubePlayer(positionMs: Long) {
        val lessonId = activeLessonId ?: return
        if (!_uiState.value.youtubeAvailable || activeOfflineOnly) return
        manuallySelectedAmarStudy = false
        manuallySelectedYouTube = true
        youtubeEmbedFailedForLesson = false
        _uiState.update { it.copy(currentPositionMs = positionMs.coerceAtLeast(0L), isUsingYouTubeEmbed = true,
            youtubeEmbedFailed = false, youtubeEmbedVideoId = null) }
        fetchMaterialsAlongsidePlay(lessonId, manual = true)
    }

    fun retryYouTube() {
        val id = activeLessonId ?: return
        _uiState.update { it.copy(youtubeEmbedFailed = false, youtubeEmbedVideoId = null) }
        fetchMaterialsAlongsidePlay(id, manual = true)
    }

    fun onYouTubePosition(positionMs: Long, durationMs: Long, ended: Boolean) {
        if (!_uiState.value.isUsingYouTubeEmbed) return
        _uiState.update { it.copy(currentPositionMs = positionMs, durationMs = durationMs, hasEnded = ended) }
        recordWatchProgress(positionMs, durationMs, forceSync = ended, completedOverride = ended)
    }

    fun switchToAmarStudyPlayer() {
        manuallySelectedAmarStudy = true
        manuallySelectedYouTube = false
        val lessonId = activeLessonId
        _uiState.update { state ->
            val fallbackError = if (state.media == null && !state.isPreparing) pendingAmarStudyError else null
            val fallbackCategory = if (fallbackError != null) pendingAmarStudyErrorCategory else PlaybackErrorCategory.NONE
            state.copy(
                resumePositionMs = state.currentPositionMs.takeIf { it > 0L } ?: state.resumePositionMs,
                youtubeEmbedVideoId = null,
                isUsingYouTubeEmbed = false,
                isLoadingMedia = state.media == null && !state.isPreparing && fallbackError == null,
                isBuffering = state.media != null,
                playbackError = fallbackError,
                errorCategory = fallbackCategory
            )
        }
        val current = _uiState.value
        if (lessonId != null && current.media == null && !current.isPreparing && current.playbackError == null && authorizationJob?.isActive != true) {
            authorizeRealLesson(lessonId = lessonId, preservePositionMs = current.resumePositionMs, isRenewal = false)
        }
    }

    fun onYouTubeEmbedError(@Suppress("UNUSED_PARAMETER") reason: String? = null) {
        if (!_uiState.value.isUsingYouTubeEmbed && _uiState.value.youtubeEmbedVideoId == null) return
        if (manuallySelectedYouTube) {
            _uiState.update { it.copy(youtubeEmbedVideoId = null, youtubeEmbedFailed = true) }
            return
        }
        manuallySelectedAmarStudy = true
        youtubeEmbedFailedForLesson = true
        val lessonId = activeLessonId
        _uiState.update { state ->
            val fallbackError = if (state.media == null && !state.isPreparing) pendingAmarStudyError else null
            val fallbackCategory = if (fallbackError != null) pendingAmarStudyErrorCategory else PlaybackErrorCategory.NONE
            state.copy(
                resumePositionMs = state.currentPositionMs.takeIf { it > 0L } ?: state.resumePositionMs,
                youtubeEmbedVideoId = null,
                isUsingYouTubeEmbed = false,
                youtubeEmbedFailed = true,
                isLoadingMedia = state.media == null && !state.isPreparing && fallbackError == null,
                isBuffering = state.media != null,
                playbackError = fallbackError,
                errorCategory = fallbackCategory
            )
        }
        val current = _uiState.value
        if (lessonId != null && current.media == null && !current.isPreparing && authorizationJob?.isActive != true) {
            authorizeRealLesson(lessonId = lessonId, preservePositionMs = current.resumePositionMs, isRenewal = false)
        }
    }

    private fun clearAdminYouTubeAndResetOnAccountChange(isAdminNow: Boolean, signedOut: Boolean) {
        stopPolling()
        manuallySelectedAmarStudy = false
        manuallySelectedYouTube = false
        youtubeEmbedFailedForLesson = false
        pendingAmarStudyError = null
        pendingAmarStudyErrorCategory = PlaybackErrorCategory.NONE
        _uiState.update { state ->
            if (signedOut) {
                VideoPlayerUiState(
                    isLoadingMedia = false,
                    isAdmin = false,
                    playbackSpeed = state.playbackSpeed,
                    playbackError = "Signed out. Please sign in to watch this lesson.",
                    errorCategory = PlaybackErrorCategory.SESSION_EXPIRED
                )
            } else {
                state.copy(
                    isAdmin = isAdminNow,
                    youtubeAvailable = false,
                    youtubeEmbedVideoId = null,
                    isUsingYouTubeEmbed = false,
                    youtubeEmbedFailed = false
                )
            }
        }
    }

    /**
     * Handles errors emitted by Media3 ExoPlayer during streaming.
     * - Media host 401: bounded renewal via POST /api/lessons/{lessonId}/play preserving seek position,
     *   updating headers even when the stream URL stays identical.
     * - Media host 403: shows playback access error while keeping the Worker app session intact.
     */
    fun onMediaPlaybackError(
        httpStatusCode: Int?,
        fallbackMessage: String,
        currentPositionMs: Long
    ) {
        val preservedPos = resolvePreservedPositionMs(currentPositionMs)
        val lessonId = activeLessonId

        if (lessonId != null && httpStatusCode == 401) {
            if (media401RenewalAttempts < MAX_MEDIA_401_RENEWALS) {
                media401RenewalAttempts++
                authorizeRealLesson(
                    lessonId = lessonId,
                    preservePositionMs = preservedPos,
                    isRenewal = true
                )
                return
            } else {
                _uiState.update {
                    it.copy(
                        isBuffering = false,
                        isPlaying = false,
                        isRenewingAuth = false,
                        resumePositionMs = preservedPos,
                        currentPositionMs = preservedPos,
                        playbackError = "Playback authorization could not be renewed. Tap Retry to re-authorize.",
                        errorCategory = PlaybackErrorCategory.RENEWAL_EXHAUSTED
                    )
                }
                return
            }
        }

        if (httpStatusCode == 403) {
            // Keep app session intact — do NOT clear app session on media host 403.
            _uiState.update {
                it.copy(
                    isBuffering = false,
                    isPlaying = false,
                    isRenewingAuth = false,
                    resumePositionMs = preservedPos,
                    currentPositionMs = preservedPos,
                    playbackError = "Playback access denied by media server (HTTP 403). Your account session remains active.",
                    errorCategory = PlaybackErrorCategory.ACCESS_DENIED
                )
            }
            return
        }

        _uiState.update {
            it.copy(
                isBuffering = false,
                isPlaying = false,
                isRenewingAuth = false,
                resumePositionMs = preservedPos,
                currentPositionMs = preservedPos,
                playbackError = fallbackMessage,
                errorCategory = PlaybackErrorCategory.NETWORK_OR_STREAM
            )
        }
    }

    fun retryManual() {
        val lessonId = activeLessonId
        if (activeOfflineOnly && lessonId != null) {
            _uiState.update { it.copy(media = null, isLoadingMedia = true, isPreparing = false, playbackError = null) }
            loadDownloadedMedia(lessonId, activeCourseId, activeLessonTitle, activeCourseTitle)
            return
        }
        val preservedPos = resolvePreservedPositionMs()
        if (lessonId != null) {
            media401RenewalAttempts = 0
            authorizeRealLesson(
                lessonId = lessonId,
                preservePositionMs = preservedPos,
                isRenewal = _uiState.value.media != null
            )
        } else {
            _uiState.update {
                it.copy(
                    playbackError = null,
                    errorCategory = PlaybackErrorCategory.NONE,
                    isBuffering = true
                )
            }
        }
    }

    fun onPlaybackStartedCleanly() {
        media401RenewalAttempts = 0
    }

    /**
     * Proactively refreshes playback JWT at expires_at minus 60s.
     * Updates MediaAuthHeaderStore in place; if the stream URL is unchanged, keeps
     * authorizationGeneration identical so ExoPlayer is NOT re-prepared. If the URL changed,
     * bumps authorizationGeneration and preserves position so ExoPlayer switches cleanly.
     */
    private fun scheduleProactiveRefresh(lessonId: Long, initialMedia: PlaybackMedia) {
        proactiveRefreshJob?.cancel()
        proactiveRefreshJob = viewModelScope.launch {
            var currentMedia = initialMedia
            var lastExpiryMs: Long? = null

            while (true) {
                val expiryRaw = currentMedia.expiresAt?.trim()
                if (expiryRaw.isNullOrEmpty()) return@launch
                val expiryMs = runCatching { Instant.parse(expiryRaw).toEpochMilli() }.getOrNull()
                    ?: return@launch
                if (lastExpiryMs != null && expiryMs <= lastExpiryMs) return@launch
                lastExpiryMs = expiryMs

                val remainingMs = expiryMs - clockMs()
                if (remainingMs <= 0L) return@launch
                val waitMs = if (remainingMs > PROACTIVE_REFRESH_LEAD_MS) {
                    remainingMs - PROACTIVE_REFRESH_LEAD_MS
                } else {
                    (remainingMs / 2L).coerceAtLeast(MIN_PROACTIVE_REFRESH_DELAY_MS)
                }

                try {
                    proactiveRefreshDelayProvider(waitMs)
                } catch (e: CancellationException) {
                    throw e
                }

                if (activeLessonId != lessonId) return@launch
                val activeMedia = _uiState.value.media ?: return@launch

                val result = playbackRepository.requestServerPlayback(
                    lessonId = lessonId,
                    lessonTitle = activeLessonTitle,
                    courseTitle = activeCourseTitle,
                    generation = activeMedia.authorizationGeneration,
                    mode = requestedPlaybackMode()
                )

                when (result) {
                    is PlaybackAuthorizationResult.Ready -> {
                        val urlChanged = result.media.streamUrl != activeMedia.streamUrl
                        val updatedMedia = if (urlChanged) {
                            val nextGen = ++authorizationGeneration
                            result.media.copy(authorizationGeneration = nextGen)
                        } else {
                            // URL unchanged: keep authorizationGeneration identical so ExoPlayer does not re-prepare.
                            result.media.copy(authorizationGeneration = activeMedia.authorizationGeneration)
                        }
                        val preservedPos = resolvePreservedPositionMs()
                        val becameReady = updatedMedia.playbackStatus == "ready"
                        if (becameReady) {
                            uploadStatusJob?.cancel()
                            uploadStatusJob = null
                        }
                        _uiState.update { state ->
                            state.copy(
                                media = updatedMedia,
                                resumePositionMs = if (urlChanged) preservedPos else state.resumePositionMs,
                                backgroundTransferStage = if (becameReady && state.showCloudBackupBadge) {
                                    BackgroundTransferStage.COMPLETE
                                } else {
                                    state.backgroundTransferStage
                                },
                                backgroundDownloadProgressPercent = if (becameReady && state.showCloudBackupBadge) {
                                    100
                                } else {
                                    updatedMedia.downloadProgressPercent ?: state.backgroundDownloadProgressPercent
                                },
                                isCloudBackupComplete = if (becameReady && state.showCloudBackupBadge) true else state.isCloudBackupComplete,
                                cloudBackupProgressPercent = if (becameReady && state.showCloudBackupBadge) 100 else state.cloudBackupProgressPercent
                            )
                        }
                        currentMedia = updatedMedia
                    }
                    else -> {
                        // Do not interrupt active playback on transient proactive refresh failure;
                        // reactive 401 handler will renew if the active token later expires.
                        return@launch
                    }
                }
            }
        }
    }

    /**
     * Optional non-blocking background poll of GET https://scholar.zone.id/api/v1/media/{media_id}/status
     * while a streamable lesson is downloading or uploading in the background. Updates the separate
     * transfer status indicator and flips the display badge to "ready" / "telegram" without ever
     * bumping authorizationGeneration or interrupting Media3 playback.
     */
    private fun scheduleUploadStatusPolling(lessonId: Long, mediaId: String) {
        uploadStatusJob?.cancel()
        uploadStatusJob = viewModelScope.launch {
            var consecutiveFailures = 0
            while (true) {
                if (activeLessonId != lessonId || _uiState.value.media == null) return@launch

                val status = playbackRepository.fetchMediaUploadStatus(mediaId)
                if (activeLessonId != lessonId) return@launch

                if (status == null) {
                    consecutiveFailures++
                    if (consecutiveFailures >= MAX_UPLOAD_STATUS_FAILURES) {
                        _uiState.update { state ->
                            if (state.cloudBackupProgressPercent == null &&
                                state.backgroundDownloadProgressPercent == null &&
                                !state.isCloudBackupComplete
                            ) {
                                state.copy(
                                    showCloudBackupBadge = false,
                                    backgroundTransferStage = BackgroundTransferStage.NONE
                                )
                            } else {
                                state
                            }
                        }
                        return@launch
                    }
                } else {
                    consecutiveFailures = 0
                    if (status.status == "ready") {
                        _uiState.update { state ->
                            val current = state.media
                            val updatedMedia = if (current != null && current.lessonId == lessonId) {
                                // Keep streamUrl and authorizationGeneration identical so Media3 is NOT re-prepared.
                                current.copy(
                                    playbackStatus = "ready",
                                    deliverySource = "telegram"
                                )
                            } else {
                                current
                            }
                            state.copy(
                                media = updatedMedia,
                                showCloudBackupBadge = true,
                                backgroundTransferStage = BackgroundTransferStage.COMPLETE,
                                backgroundDownloadProgressPercent = 100,
                                cloudBackupProgressPercent = 100,
                                isCloudBackupComplete = true,
                                telegramCopyStatus = TelegramCopyStatus.READY,
                                telegramCopyMessage = null,
                                telegramCopyProgressPercent = 100
                            )
                        }
                        return@launch
                    } else {
                        val stage = when {
                            status.status == "downloading" -> BackgroundTransferStage.DOWNLOADING
                            status.status == "verifying" -> BackgroundTransferStage.VERIFYING
                            status.status == "uploading" -> BackgroundTransferStage.UPLOADING
                            status.downloadProgressPercent != null &&
                                status.downloadProgressPercent < 100 &&
                                status.uploadProgressPercent == null -> BackgroundTransferStage.DOWNLOADING
                            else -> BackgroundTransferStage.UPLOADING
                        }
                        _uiState.update { state ->
                            state.copy(
                                showCloudBackupBadge = true,
                                backgroundTransferStage = stage,
                                backgroundDownloadProgressPercent = status.downloadProgressPercent,
                                cloudBackupProgressPercent = status.uploadProgressPercent,
                                isCloudBackupComplete = false
                            )
                        }
                    }
                }

                try {
                    uploadStatusDelayProvider(UPLOAD_STATUS_POLL_INTERVAL_MS)
                } catch (e: CancellationException) {
                    throw e
                }
            }
        }
    }

    private fun resolveInitialTransferStage(
        isStreamable: Boolean,
        workerMediaId: String?,
        media: PlaybackMedia
    ): BackgroundTransferStage {
        if (!isStreamable) return BackgroundTransferStage.NONE
        return when {
            media.phase == "downloading" ||
                (media.downloadProgressPercent != null && media.downloadProgressPercent < 100) ->
                BackgroundTransferStage.DOWNLOADING
            media.phase == "verifying" -> BackgroundTransferStage.VERIFYING
            workerMediaId != null || media.uploadProgressPercent != null || media.phase == "uploading" ->
                BackgroundTransferStage.UPLOADING
            else -> BackgroundTransferStage.NONE
        }
    }

    private fun resolvePreservedPositionMs(reportedPositionMs: Long? = null): Long {
        val state = _uiState.value
        return when {
            reportedPositionMs != null && reportedPositionMs > 0L -> reportedPositionMs
            state.currentPositionMs > 0L -> state.currentPositionMs
            else -> state.resumePositionMs.coerceAtLeast(0L)
        }
    }

    fun stopPolling() {
        authorizationJob?.cancel()
        authorizationJob = null
        materialsJob?.cancel()
        materialsJob = null
        lessonDetailJob?.cancel()
        lessonDetailJob = null
        proactiveRefreshJob?.cancel()
        proactiveRefreshJob = null
        uploadStatusJob?.cancel()
        uploadStatusJob = null
        _uiState.update { state ->
            if (state.youtubeEmbedVideoId != null || state.isUsingYouTubeEmbed) {
                state.copy(
                    youtubeEmbedVideoId = null,
                    isUsingYouTubeEmbed = false
                )
            } else {
                state
            }
        }
    }

    fun onUserSeek(targetPositionMs: Long, durationMs: Long) {
        val safeDur = durationMs.coerceAtLeast(_uiState.value.durationMs).coerceAtLeast(0L)
        val safeTarget = if (safeDur > 0L) {
            targetPositionMs.coerceIn(0L, safeDur)
        } else {
            targetPositionMs.coerceAtLeast(0L)
        }
        _uiState.update { state ->
            state.copy(
                currentPositionMs = safeTarget,
                resumePositionMs = safeTarget,
                durationMs = if (safeDur > 0L) safeDur else state.durationMs
            )
        }
        recordWatchProgress(
            positionMs = safeTarget,
            durationMs = safeDur,
            forceSync = true
        )
    }

    fun setPlayWhenReady(desiredPlaying: Boolean) {
        _uiState.update { state ->
            state.copy(
                playWhenReady = desiredPlaying,
                isPlaying = if (!desiredPlaying) false else state.isPlaying,
                hasEnded = if (desiredPlaying) false else state.hasEnded
            )
        }
    }

    fun updatePlaybackSnapshot(
        isPlaying: Boolean,
        isBuffering: Boolean,
        positionMs: Long,
        durationMs: Long,
        bufferedPositionMs: Long = _uiState.value.bufferedPositionMs,
        playWhenReady: Boolean = _uiState.value.playWhenReady,
        hasEnded: Boolean = _uiState.value.hasEnded
    ) {
        if (_uiState.value.isUsingYouTubeEmbed) return
        val safePos = positionMs.coerceAtLeast(0L)
        val safeDur = durationMs.coerceAtLeast(0L)
        val safeBuffered = bufferedPositionMs.coerceAtLeast(0L)
            .let { if (safeDur > 0L) it.coerceAtMost(safeDur) else it }
        _uiState.update { state ->
            val preservePendingResume = safePos == 0L && state.resumePositionMs > 0L && !isPlaying && isBuffering
            val resolvedPos = if (preservePendingResume) state.currentPositionMs else safePos
            val resolvedDur = if (safeDur > 0L) safeDur else state.durationMs
            val resolvedResume = if (resolvedPos > 0L) resolvedPos else state.resumePositionMs
            val resolvedPlayWhenReady = if (isPlaying) true else playWhenReady
            if (state.isPlaying == isPlaying &&
                state.playWhenReady == resolvedPlayWhenReady &&
                state.hasEnded == hasEnded &&
                state.isBuffering == isBuffering &&
                state.currentPositionMs == resolvedPos &&
                state.resumePositionMs == resolvedResume &&
                state.durationMs == resolvedDur &&
                state.bufferedPositionMs == safeBuffered
            ) {
                state
            } else {
                state.copy(
                    isPlaying = isPlaying,
                    playWhenReady = resolvedPlayWhenReady,
                    hasEnded = hasEnded,
                    isBuffering = isBuffering,
                    currentPositionMs = resolvedPos,
                    resumePositionMs = resolvedResume,
                    durationMs = resolvedDur,
                    bufferedPositionMs = safeBuffered
                )
            }
        }
    }

    fun setPlaybackSpeed(speed: Float) {
        _uiState.update { it.copy(playbackSpeed = speed) }
    }

    fun toggleFullscreen() {
        _uiState.update { it.copy(isFullscreen = !it.isFullscreen) }
    }

    fun setFullscreen(fullscreen: Boolean) {
        _uiState.update { it.copy(isFullscreen = fullscreen) }
    }

    /**
     * Persists local resume progress and syncs whole seconds + Boolean completed to POST /api/progress
     * periodically (throttled) and on meaningful playback events (pause, seek, ended, error, exit).
     */
    fun recordWatchProgress(
        positionMs: Long,
        durationMs: Long,
        forceSync: Boolean,
        completedOverride: Boolean = false
    ) {
        val lessonId = activeLessonId
        val previewKey = activePreviewKey
        if (lessonId == null && previewKey == null) return
        if (positionMs <= 0L && !completedOverride) return

        val safePosMs = positionMs.coerceAtLeast(0L)
        val safeDurMs = durationMs.coerceAtLeast(0L)
        val positionSeconds = safePosMs / 1000L
        val completed = completedOverride || (safeDurMs > 0L && safePosMs >= (safeDurMs * 92L) / 100L)

        val now = clockMs()
        val localElapsed = now - lastLocalSaveWallClockMs
        val localMovedEnough = lastLocalSavedSeconds < 0L ||
            abs(positionSeconds - lastLocalSavedSeconds) >= MIN_PROGRESS_DELTA_SECONDS
        val shouldSaveLocal = forceSync ||
            (completed && !lastSyncedCompleted) ||
            (localElapsed >= LOCAL_PROGRESS_SAVE_INTERVAL_MS && localMovedEnough)

        val remoteElapsed = now - lastSyncWallClockMs
        val remoteMovedEnough = lastSyncedSeconds < 0L ||
            abs(positionSeconds - lastSyncedSeconds) >= MIN_PROGRESS_DELTA_SECONDS
        val shouldSyncRemote = lessonId != null && (
            forceSync ||
                (completed && !lastSyncedCompleted) ||
                (remoteElapsed >= PERIODIC_PROGRESS_SYNC_MS && remoteMovedEnough)
            )

        if (!shouldSaveLocal && !shouldSyncRemote) return

        if (shouldSaveLocal) {
            lastLocalSavedSeconds = positionSeconds
            lastLocalSaveWallClockMs = now
        }
        if (shouldSyncRemote) {
            lastSyncedSeconds = positionSeconds
            lastSyncWallClockMs = now
            lastSyncedCompleted = completed
        }

        viewModelScope.launch {
            if (shouldSaveLocal) {
                playbackRepository.saveLocalWatchProgress(
                    WatchProgress(
                        lessonId = lessonId,
                        previewKey = previewKey,
                        courseId = activeCourseId,
                        lessonTitle = activeLessonTitle,
                        courseTitle = activeCourseTitle,
                        positionMs = safePosMs,
                        durationMs = safeDurMs,
                        completed = completed,
                        updatedAtMs = now,
                        isSyncedFromServer = false
                    )
                )
                if (lessonId != null) {
                    studyWidgetSync?.onWatchProgressSaved(
                        lessonId = lessonId,
                        lessonTitle = activeLessonTitle,
                        courseId = activeCourseId,
                        courseTitle = activeCourseTitle,
                        positionMs = safePosMs,
                        durationMs = safeDurMs,
                        completed = completed,
                        updatedAtMs = now
                    )
                }
            }

            // Only sync real numeric lesson IDs to POST /api/progress
            if (shouldSyncRemote && lessonId != null) {
                playbackRepository.syncWatchProgress(
                    lessonId = lessonId,
                    positionSeconds = positionSeconds,
                    completed = completed
                )
            }
        }
    }

    override fun onCleared() {
        stopPolling()
        super.onCleared()
    }

    companion object {
        const val MAX_MEDIA_401_RENEWALS = 2
        const val MAX_PREPARE_POLLS = 120
        const val LOCAL_PROGRESS_SAVE_INTERVAL_MS = 5_000L
        const val PERIODIC_PROGRESS_SYNC_MS = 15_000L
        const val MIN_PROGRESS_DELTA_SECONDS = 5L
        const val PROACTIVE_REFRESH_LEAD_MS = 60_000L
        const val UPLOAD_STATUS_POLL_INTERVAL_MS = 20_000L
        private const val MIN_PROACTIVE_REFRESH_DELAY_MS = 1_000L
        private const val MAX_UPLOAD_STATUS_FAILURES = 5
    }
}

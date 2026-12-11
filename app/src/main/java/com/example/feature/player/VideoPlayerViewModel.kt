package com.example.feature.player

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.network.MediaAuthHeaderStore
import com.example.core.network.MediaOkHttpClient
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.WatchProgress
import com.example.domain.repository.PlaybackRepository
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import okhttp3.OkHttpClient
import javax.inject.Inject
import kotlin.math.abs

enum class PlaybackErrorCategory {
    NONE,
    PREPARING_TIMEOUT,
    PENDING_INTEGRATION,
    UNAVAILABLE,
    ACCESS_DENIED,
    SESSION_EXPIRED,
    RENEWAL_EXHAUSTED,
    NETWORK_OR_STREAM
}

data class VideoPlayerUiState(
    val isLoadingMedia: Boolean = true,
    val isPreparing: Boolean = false,
    val preparingMessage: String? = null,
    val preparingRetryAfterSeconds: Long? = null,
    val isRenewingAuth: Boolean = false,
    val media: PlaybackMedia? = null,
    val resumePositionMs: Long = 0L,
    val playbackSpeed: Float = 1.0f,
    val isBuffering: Boolean = true,
    val isPlaying: Boolean = false,
    val currentPositionMs: Long = 0L,
    val durationMs: Long = 0L,
    val isFullscreen: Boolean = false,
    val playbackError: String? = null,
    val errorCategory: PlaybackErrorCategory = PlaybackErrorCategory.NONE
)

@HiltViewModel
class VideoPlayerViewModel internal constructor(
    private val playbackRepository: PlaybackRepository,
    val mediaAuthHeaderStore: MediaAuthHeaderStore,
    val mediaOkHttpClient: OkHttpClient,
    private val delayProvider: suspend (Long) -> Unit,
    private val clockMs: () -> Long
) : ViewModel() {

    @Inject
    constructor(
        playbackRepository: PlaybackRepository,
        mediaAuthHeaderStore: MediaAuthHeaderStore,
        @MediaOkHttpClient mediaOkHttpClient: OkHttpClient
    ) : this(
        playbackRepository = playbackRepository,
        mediaAuthHeaderStore = mediaAuthHeaderStore,
        mediaOkHttpClient = mediaOkHttpClient,
        delayProvider = { millis -> delay(millis) },
        clockMs = { System.currentTimeMillis() }
    )

    private val _uiState = MutableStateFlow(VideoPlayerUiState())
    val uiState: StateFlow<VideoPlayerUiState> = _uiState.asStateFlow()

    private var activeLessonId: Long? = null
    private var activePreviewKey: String? = null
    private var activeCourseId: Long = 0L
    private var activeLessonTitle: String = ""
    private var activeCourseTitle: String = ""

    private var authorizationJob: Job? = null
    private var authorizationGeneration: Int = 0
    private var media401RenewalAttempts: Int = 0

    // Progress sync throttling state
    private var lastSyncedSeconds: Long = -1L
    private var lastSyncWallClockMs: Long = 0L
    private var lastSyncedCompleted: Boolean = false

    fun loadMedia(
        lessonId: Long,
        courseId: Long,
        lessonTitle: String,
        courseTitle: String,
        previewKey: String? = null
    ) {
        val resolvedLessonId = lessonId.takeIf { it > 0L }
        val resolvedPreviewKey = if (resolvedLessonId == null) previewKey else null

        if (activeLessonId == resolvedLessonId &&
            activePreviewKey == resolvedPreviewKey &&
            (_uiState.value.media != null || _uiState.value.isPreparing)
        ) {
            return
        }

        stopPolling()
        activeLessonId = resolvedLessonId
        activePreviewKey = resolvedPreviewKey
        activeCourseId = courseId
        activeLessonTitle = lessonTitle
        activeCourseTitle = courseTitle
        media401RenewalAttempts = 0
        lastSyncedSeconds = -1L
        lastSyncWallClockMs = 0L
        lastSyncedCompleted = false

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

        authorizeRealLesson(
            lessonId = resolvedLessonId,
            preservePositionMs = null,
            isRenewal = false
        )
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
        authorizationJob = viewModelScope.launch {
            val savedPosition = preservePositionMs
                ?: playbackRepository.getSavedPositionMs(lessonId = lessonId, previewKey = null)

            _uiState.update {
                it.copy(
                    isLoadingMedia = !isRenewal,
                    isRenewingAuth = isRenewal,
                    isPreparing = false,
                    preparingMessage = null,
                    preparingRetryAfterSeconds = null,
                    resumePositionMs = savedPosition,
                    playbackError = null,
                    errorCategory = PlaybackErrorCategory.NONE
                )
            }

            var pollCount = 0
            while (true) {
                val nextGen = ++authorizationGeneration
                when (
                    val result = playbackRepository.requestAuthorizedPlayback(
                        lessonId = lessonId,
                        lessonTitle = activeLessonTitle,
                        courseTitle = activeCourseTitle,
                        generation = nextGen
                    )
                ) {
                    is PlaybackAuthorizationResult.Ready -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                preparingMessage = null,
                                preparingRetryAfterSeconds = null,
                                isRenewingAuth = false,
                                media = result.media,
                                resumePositionMs = savedPosition,
                                currentPositionMs = savedPosition,
                                isBuffering = true,
                                playbackError = null,
                                errorCategory = PlaybackErrorCategory.NONE
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.Preparing -> {
                        pollCount++
                        if (pollCount > MAX_PREPARE_POLLS) {
                            _uiState.update {
                                it.copy(
                                    isLoadingMedia = false,
                                    isPreparing = false,
                                    isRenewingAuth = false,
                                    preparingMessage = null,
                                    preparingRetryAfterSeconds = null,
                                    playbackError = "Video preparation is taking longer than expected. Tap Retry to check again.",
                                    errorCategory = PlaybackErrorCategory.PREPARING_TIMEOUT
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
                                preparingRetryAfterSeconds = result.retryAfterSeconds,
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

                    is PlaybackAuthorizationResult.PendingIntegration -> {
                        // Never silently substitute a sample stream for a real lesson!
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                isRenewingAuth = false,
                                media = null,
                                playbackError = result.message,
                                errorCategory = PlaybackErrorCategory.PENDING_INTEGRATION
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.Unavailable -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                isRenewingAuth = false,
                                media = null,
                                playbackError = result.message,
                                errorCategory = PlaybackErrorCategory.UNAVAILABLE
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.AccessDenied -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                isRenewingAuth = false,
                                playbackError = result.message,
                                errorCategory = PlaybackErrorCategory.ACCESS_DENIED
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.SessionExpired -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                isRenewingAuth = false,
                                playbackError = result.message,
                                errorCategory = PlaybackErrorCategory.SESSION_EXPIRED
                            )
                        }
                        return@launch
                    }

                    is PlaybackAuthorizationResult.NetworkError -> {
                        _uiState.update {
                            it.copy(
                                isLoadingMedia = false,
                                isPreparing = false,
                                isRenewingAuth = false,
                                playbackError = result.message,
                                errorCategory = PlaybackErrorCategory.NETWORK_OR_STREAM
                            )
                        }
                        return@launch
                    }
                }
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
        val preservedPos = currentPositionMs.coerceAtLeast(_uiState.value.currentPositionMs)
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
                playbackError = fallbackMessage,
                errorCategory = PlaybackErrorCategory.NETWORK_OR_STREAM
            )
        }
    }

    fun retryManual() {
        val lessonId = activeLessonId
        val preservedPos = _uiState.value.currentPositionMs.coerceAtLeast(_uiState.value.resumePositionMs)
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

    fun stopPolling() {
        authorizationJob?.cancel()
        authorizationJob = null
    }

    fun updatePlaybackSnapshot(
        isPlaying: Boolean,
        isBuffering: Boolean,
        positionMs: Long,
        durationMs: Long
    ) {
        _uiState.update {
            it.copy(
                isPlaying = isPlaying,
                isBuffering = isBuffering,
                currentPositionMs = positionMs.coerceAtLeast(0L),
                durationMs = durationMs.coerceAtLeast(0L)
            )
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

        viewModelScope.launch {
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
                    updatedAtMs = clockMs(),
                    isSyncedFromServer = false
                )
            )

            // Only sync real numeric lesson IDs to POST /api/progress
            if (lessonId != null) {
                val now = clockMs()
                val elapsed = now - lastSyncWallClockMs
                val movedEnough = lastSyncedSeconds < 0L || abs(positionSeconds - lastSyncedSeconds) >= MIN_PROGRESS_DELTA_SECONDS
                val shouldSync = forceSync ||
                    (completed && !lastSyncedCompleted) ||
                    (elapsed >= PERIODIC_PROGRESS_SYNC_MS && movedEnough)

                if (shouldSync) {
                    lastSyncedSeconds = positionSeconds
                    lastSyncWallClockMs = now
                    lastSyncedCompleted = completed
                    playbackRepository.syncWatchProgress(
                        lessonId = lessonId,
                        positionSeconds = positionSeconds,
                        completed = completed
                    )
                }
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
        const val PERIODIC_PROGRESS_SYNC_MS = 15_000L
        const val MIN_PROGRESS_DELTA_SECONDS = 5L
    }
}

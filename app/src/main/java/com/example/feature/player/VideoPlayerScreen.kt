package com.example.feature.player

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.OndemandVideo
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.example.core.common.LocalAppStrings
import com.example.R
import com.example.core.designsystem.components.PreviewBanner
import com.example.core.offline.CachingOnlineMediaDataSource
import com.example.core.offline.EncryptedChunkDataSource
import com.example.core.offline.HybridMediaDataSource
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.NextLessonRef
import com.example.feature.aitutor.AskGeminiScreen
import kotlinx.coroutines.delay
import kotlin.random.Random

@OptIn(UnstableApi::class)
@Composable
fun VideoPlayerScreen(
    lessonId: Long,
    courseId: Long,
    lessonTitle: String,
    courseTitle: String,
    previewKey: String? = null,
    onNavigateBack: () -> Unit,
    offlineOnly: Boolean = false,
    viewModel: VideoPlayerViewModel = hiltViewModel(),
    onOpenDocument: (Long, String, String, String) -> Unit = { _, _, _, _ -> }
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    var controlsVisible by remember { mutableStateOf(true) }
    var speedMenuOpen by remember { mutableStateOf(false) }
    var isScrubbing by remember { mutableStateOf(false) }
    var userPaused by remember { mutableStateOf(false) }
    var interactionNonce by remember { mutableIntStateOf(0) }
    var showTutor by remember(lessonId) { mutableStateOf(false) }
    var captionsEnabled by remember { mutableStateOf(true) }
    var playerVolume by remember { mutableFloatStateOf(1f) }
    var availableTracks by remember { mutableStateOf(Tracks.EMPTY) }
    var qualityHeight by remember(lessonId) { mutableStateOf<Int?>(null) }

    LaunchedEffect(lessonId, previewKey, offlineOnly) {
        userPaused = false
        if (offlineOnly) {
            viewModel.loadDownloadedMedia(lessonId, courseId, lessonTitle, courseTitle)
            return@LaunchedEffect
        }
        viewModel.loadMedia(
            lessonId = lessonId,
            courseId = courseId,
            lessonTitle = lessonTitle,
            courseTitle = courseTitle,
            previewKey = previewKey
        )
    }

    // Apply FLAG_SECURE while video playback is active and stop background polling on exit.
    DisposableEffect(activity) {
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            viewModel.stopPolling()
            activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            activity?.let { setImmersiveSystemBars(it, hidden = false) }
        }
    }

    // Sync landscape orientation & immersive system bars when toggling fullscreen.
    LaunchedEffect(uiState.isFullscreen, activity) {
        activity?.let { act ->
            act.requestedOrientation = if (uiState.isFullscreen) {
                ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            } else {
                ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
            setImmersiveSystemBars(act, hidden = uiState.isFullscreen)
        }
    }

    // Auto-hide playback controls while actively playing without user scrubbing or open menus.
    LaunchedEffect(
        controlsVisible,
        uiState.playWhenReady,
        uiState.hasEnded,
        uiState.isBuffering,
        isScrubbing,
        speedMenuOpen,
        interactionNonce
    ) {
        if (controlsVisible && uiState.playWhenReady && !uiState.hasEnded && !uiState.isBuffering && !isScrubbing && !speedMenuOpen) {
            delay(CONTROLS_AUTO_HIDE_MS)
            controlsVisible = false
        }
    }

    BackHandler(enabled = uiState.isFullscreen) {
        viewModel.setFullscreen(false)
    }

    val media = uiState.media
    val displayLessonTitle = uiState.lessonTitle.ifBlank { lessonTitle }
    val displayCourseTitle = uiState.courseTitle.ifBlank { courseTitle }

    LaunchedEffect(media?.lessonId) {
        if (media?.lessonId != null) {
            userPaused = false
        }
    }

    // Build ExoPlayer with HybridMediaDataSource.Factory:
    // - `amar-offline://` URIs decrypt authenticated AES-256-GCM chunks on demand via EncryptedChunkDataSource.
    // - Online HTTPS streams continue using the dedicated @MediaOkHttpClient unchanged.
    val exoPlayer = remember(context, viewModel.mediaOkHttpClient, viewModel.offlineDownloadManager) {
        val baseOnlineFactory = OkHttpDataSource.Factory(viewModel.mediaOkHttpClient)
        val offlineManager = viewModel.offlineDownloadManager
        val streamCache = offlineManager?.getStreamCache()
        val onlineFactory = if (streamCache != null) {
            CachingOnlineMediaDataSource.Factory(
                upstreamFactory = baseOnlineFactory,
                streamCache = streamCache,
                contextProvider = { viewModel.currentStreamCacheContext() },
                ioScope = viewModel.streamCacheScope
            )
        } else {
            baseOnlineFactory
        }
        val dataSourceFactory = if (offlineManager != null) {
            HybridMediaDataSource.Factory(
                offlineFactory = EncryptedChunkDataSource.Factory(offlineManager),
                onlineFactory = onlineFactory
            )
        } else {
            onlineFactory
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(
                15_000,
                50_000,
                1_500,
                2_500
            )
            .build()
        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, true)
            .setHandleAudioBecomingNoisy(true)
            .build()
    }

    // Throttle background offline downloads while video playback is active so playback is never starved.
    DisposableEffect(viewModel.offlineDownloadManager) {
        viewModel.offlineDownloadManager?.setPlaybackActive(true)
        onDispose {
            viewModel.offlineDownloadManager?.setPlaybackActive(false)
        }
    }

    // Keyed on streamUrl, authorizationGeneration, AND isUsingYouTubeEmbed so:
    // - While the YouTube embed is active, Media3 does not play in the background.
    // - Proactive token refresh / same-URL source switch (unchanged generation) NEVER interrupts ExoPlayer.
    // - Switching to AmarStudy or reactive 401 token renewal prepares cleanly at preserved position.
    LaunchedEffect(exoPlayer, media?.streamUrl, media?.authorizationGeneration, uiState.isUsingYouTubeEmbed, uiState.isCheckingPlaybackServers) {
        if (uiState.isUsingYouTubeEmbed || uiState.isCheckingPlaybackServers) {
            exoPlayer.playWhenReady = false
            exoPlayer.pause()
            if (uiState.isUsingYouTubeEmbed) exoPlayer.clearMediaItems()
        } else if (media != null) {
            val targetStartPos = uiState.resumePositionMs.coerceAtLeast(0L)
            val shouldPlay = !userPaused
            viewModel.setPlayWhenReady(shouldPlay)
            val itemBuilder = MediaItem.Builder().setUri(media.streamUrl)
            media.mimeType?.takeIf { it.isNotBlank() }?.let { itemBuilder.setMimeType(it) }
            exoPlayer.setMediaItem(itemBuilder.build(), targetStartPos)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = shouldPlay
        }
    }

    LaunchedEffect(exoPlayer, uiState.playbackSpeed) {
        exoPlayer.setPlaybackSpeed(uiState.playbackSpeed)
    }

    DisposableEffect(exoPlayer) {
        fun pushPlayerSnapshot(playbackState: Int = exoPlayer.playbackState) {
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            val buffered = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            viewModel.updatePlaybackSnapshot(
                isPlaying = exoPlayer.isPlaying,
                isBuffering = playbackState == Player.STATE_BUFFERING,
                positionMs = pos,
                durationMs = dur,
                bufferedPositionMs = buffered,
                playWhenReady = exoPlayer.playWhenReady,
                hasEnded = playbackState == Player.STATE_ENDED
            )
        }

        val listener = object : Player.Listener {
            override fun onTracksChanged(tracks: Tracks) {
                availableTracks = tracks
            }
            override fun onPlaybackStateChanged(playbackState: Int) {
                pushPlayerSnapshot(playbackState)
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                if (playbackState == Player.STATE_READY) {
                    viewModel.onPlaybackStartedCleanly()
                    if (!exoPlayer.playWhenReady && !exoPlayer.isPlaying) {
                        // Manual Play fallback if platform/audio focus blocked autoplay.
                        controlsVisible = true
                    }
                } else if (playbackState == Player.STATE_ENDED) {
                    controlsVisible = true
                    viewModel.recordWatchProgress(
                        positionMs = if (dur > 0L) dur else pos,
                        durationMs = dur,
                        forceSync = true,
                        completedOverride = true
                    )
                }
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                pushPlayerSnapshot()
                if (!playWhenReady && !viewModel.uiState.value.isUsingYouTubeEmbed) {
                    controlsVisible = true
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    viewModel.recordWatchProgress(
                        positionMs = pos,
                        durationMs = dur,
                        forceSync = true
                    )
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                pushPlayerSnapshot()
                if (!isPlaying && !exoPlayer.playWhenReady && !viewModel.uiState.value.isUsingYouTubeEmbed) {
                    val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                    val dur = exoPlayer.duration.coerceAtLeast(0L)
                    viewModel.recordWatchProgress(
                        positionMs = pos,
                        durationMs = dur,
                        forceSync = true
                    )
                }
            }

            override fun onPositionDiscontinuity(
                oldPosition: Player.PositionInfo,
                newPosition: Player.PositionInfo,
                reason: Int
            ) {
                pushPlayerSnapshot()
            }

            override fun onPlayerError(error: PlaybackException) {
                if (viewModel.uiState.value.isUsingYouTubeEmbed) return
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                viewModel.recordWatchProgress(
                    positionMs = pos,
                    durationMs = dur,
                    forceSync = true
                )
                val httpCode = extractHttpStatusCode(error)
                viewModel.onMediaPlaybackError(
                    httpStatusCode = httpCode,
                    fallbackMessage = error.localizedMessage ?: "Network or stream error (${error.errorCodeName}).",
                    currentPositionMs = pos
                )
            }
        }
        exoPlayer.addListener(listener)
        onDispose {
            val state = viewModel.uiState.value
            viewModel.recordWatchProgress(
                positionMs = if (state.isUsingYouTubeEmbed) state.currentPositionMs else exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = if (state.isUsingYouTubeEmbed) state.durationMs else exoPlayer.duration.coerceAtLeast(0L),
                forceSync = true
            )
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Smoothly poll Media3 playback position and actual buffered position for the seek bar.
    LaunchedEffect(exoPlayer) {
        while (true) {
            val playing = exoPlayer.isPlaying
            val state = exoPlayer.playbackState
            delay(if (playing || state == Player.STATE_BUFFERING) 250L else 500L)
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            val buffered = exoPlayer.bufferedPosition.coerceAtLeast(0L)
            val nowPlaying = exoPlayer.isPlaying
            val nowState = exoPlayer.playbackState
            viewModel.updatePlaybackSnapshot(
                isPlaying = nowPlaying,
                isBuffering = nowState == Player.STATE_BUFFERING,
                positionMs = pos,
                durationMs = dur,
                bufferedPositionMs = buffered,
                playWhenReady = exoPlayer.playWhenReady,
                hasEnded = nowState == Player.STATE_ENDED
            )
            if (nowPlaying && pos > 0L && !viewModel.uiState.value.isUsingYouTubeEmbed) {
                viewModel.recordWatchProgress(
                    positionMs = pos,
                    durationMs = dur,
                    forceSync = false
                )
            }
        }
    }

    val retryPlayback: () -> Unit = remember(exoPlayer, lessonId, viewModel) {
        {
            userPaused = false
            speedMenuOpen = false
            viewModel.setPlayWhenReady(true)
            val currentLessonId = viewModel.uiState.value.media?.lessonId ?: lessonId
            if (currentLessonId > 0L) {
                viewModel.retryManual()
            } else {
                val state = viewModel.uiState.value
                val lastPosition = state.currentPositionMs.coerceAtLeast(state.resumePositionMs)
                viewModel.retryManual()
                exoPlayer.seekTo(lastPosition)
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }
        }
    }

    val playNextClass: () -> Unit = remember(viewModel) {
        {
            userPaused = false
            speedMenuOpen = false
            controlsVisible = true
            viewModel.openNextLesson()
        }
    }

    val seekAndSync: (Long) -> Unit = remember(exoPlayer, viewModel) {
        { targetMs ->
            val dur = exoPlayer.duration.coerceAtLeast(viewModel.uiState.value.durationMs).coerceAtLeast(0L)
            val safeTarget = if (dur > 0L) targetMs.coerceIn(0L, dur) else targetMs.coerceAtLeast(0L)
            exoPlayer.seekTo(safeTarget)
            viewModel.onUserSeek(
                targetPositionMs = safeTarget,
                durationMs = dur
            )
        }
    }

    val togglePlayPause: () -> Unit = remember(exoPlayer, viewModel) {
        {
            val state = exoPlayer.playbackState
            val currentlyWantsToPlay = (exoPlayer.playWhenReady || exoPlayer.isPlaying) &&
                state != Player.STATE_ENDED
            if (currentlyWantsToPlay) {
                userPaused = true
                controlsVisible = true
                viewModel.setPlayWhenReady(false)
                exoPlayer.pause()
            } else {
                userPaused = false
                viewModel.setPlayWhenReady(true)
                if (state == Player.STATE_ENDED) {
                    exoPlayer.seekTo(0L)
                } else if (state == Player.STATE_IDLE && exoPlayer.mediaItemCount > 0) {
                    exoPlayer.prepare()
                }
                exoPlayer.play()
            }
        }
    }

    val handleBack: () -> Unit = remember(viewModel, onNavigateBack) {
        {
            if (viewModel.uiState.value.isFullscreen) {
                viewModel.setFullscreen(false)
            } else {
                onNavigateBack()
            }
        }
    }

    // Keep a single PlayerView surface instance across portrait <-> fullscreen transitions so
    // video never flickers, stalls, or drops frames when toggling orientation/fullscreen.
    val sharedPlayerSurface = remember(exoPlayer) {
        movableContentOf { keepScreenOn: Boolean ->
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = exoPlayer
                        useController = false
                        this.keepScreenOn = keepScreenOn
                        layoutParams = FrameLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.MATCH_PARENT
                        )
                    }
                },
                update = { view ->
                    if (view.player !== exoPlayer) {
                        view.player = exoPlayer
                    }
                    if (view.keepScreenOn != keepScreenOn) {
                        view.keepScreenOn = keepScreenOn
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }

    val paletteSeed = remember { Random.nextInt() }
    val activeLessonId = uiState.playingLessonId ?: lessonId
    val paletteIds = (uiState.playlist.map { it.id } + activeLessonId).distinct()
    val hues = remember(paletteIds, paletteSeed) { pulseHues(paletteIds, paletteSeed) }
    PulsePlayerTheme(hues.getValue(activeLessonId)) {
    if (showTutor) PlayerTutorSheet(activeLessonId, displayLessonTitle, uiState.currentPositionMs) { showTutor = false }
    LaunchedEffect(exoPlayer, captionsEnabled) {
        exoPlayer.trackSelectionParameters = exoPlayer.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !captionsEnabled).build()
    }
    LaunchedEffect(exoPlayer, availableTracks, qualityHeight) {
        val parameters = exoPlayer.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        qualityHeight?.let { height ->
            availableTracks.groups.firstNotNullOfOrNull { group ->
                if (group.type != C.TRACK_TYPE_VIDEO) return@firstNotNullOfOrNull null
                val matches = (0 until group.length).filter {
                    group.isTrackSupported(it) && group.getTrackFormat(it).height == height
                }
                if (matches.isEmpty()) null else TrackSelectionOverride(group.mediaTrackGroup, matches)
            }?.let { parameters.addOverride(it) }
        }
        exoPlayer.trackSelectionParameters = parameters.build()
    }
    if (speedMenuOpen && !uiState.isUsingYouTubeEmbed) PulsePlaybackSettings(
        speed = uiState.playbackSpeed,
        captionsEnabled = captionsEnabled,
        onSpeed = viewModel::setPlaybackSpeed,
        onCaptions = { captionsEnabled = it },
        availableQualities = availableTracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
            (0 until group.length).filter(group::isTrackSupported).map { group.getTrackFormat(it).height }
        }.filter { it > 0 }.distinct().sortedDescending(),
        qualityHeight = qualityHeight,
        onQuality = { qualityHeight = it },
        onDismiss = { speedMenuOpen = false }
    )
    BoxWithConstraints(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        val isCompactLandscape = maxWidth > maxHeight && maxHeight < 520.dp
        val useFullViewport = (uiState.isFullscreen || isCompactLandscape) && !uiState.isUsingYouTubeEmbed
        val activeYouTubeVideoId = uiState.youtubeEmbedVideoId

        if (uiState.isUsingYouTubeEmbed) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // Dedicated AmarStudy navigation header outside the 16:9 YouTube embed so official YouTube
                // controls, branding, and attribution remain completely visible and unobstructed.
                Surface(
                    color = Color.Black,
                    modifier = Modifier
                        .fillMaxWidth()
                        .statusBarsPadding()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = handleBack,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("player_back_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Navigate back",
                                tint = Color.White
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = displayLessonTitle,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                maxLines = 1
                            )
                            Text(
                                text = displayCourseTitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White.copy(alpha = 0.72f),
                                maxLines = 1
                            )
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color.Black)
                ) {
                    if (activeYouTubeVideoId != null) YouTubeEmbedSurface(
                        startPositionMs = uiState.resumePositionMs,
                        onPosition = viewModel::onYouTubePosition,
                        videoId = activeYouTubeVideoId,
                        onEmbedError = viewModel::onYouTubeEmbedError,
                        modifier = Modifier.fillMaxSize()
                    ) else if (uiState.youtubeEmbedFailed) {
                        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                            Text("Server 1 could not play this lesson.", color = Color.White)
                            TextButton(onClick = viewModel::retryYouTube) { Text("Retry") }
                        }
                    }
                }

                PulseAmbilight()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        PlayerLectureTitle(displayLessonTitle)
                        PlaybackServerChoices(
                            youtubeSelected = true,
                            isAdmin = uiState.isAdmin,
                            onAmarStudy = viewModel::switchToAmarStudyPlayer,
                            onYouTube = {}
                        )
                        if (previewKey == null) {
                            PulseLessonTools(activeLessonId, courseId, displayLessonTitle, displayCourseTitle,
                                onAsk = { showTutor = true }, onOpenDocument = onOpenDocument)
                            viewModel.offlineDownloadManager?.let { manager ->
                                PlayerOfflineActions(manager, activeLessonId, courseId, displayLessonTitle, displayCourseTitle,
                                    serverOneAvailable = true)
                            }
                        }
                        LessonPlaylist(uiState, hues, activeLessonId, viewModel::openPlaylistLesson)
                    }
                }
            }
        } else if (useFullViewport) {
            PulseFullscreenGestures(
                enabled = isCompactLandscape,
                volume = playerVolume,
                onVolume = { playerVolume = it; exoPlayer.volume = it },
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black)
                    .testTag("video_player_fullscreen_container")
            ) {
                VideoSurfaceWithOverlay(
                    playerSurface = sharedPlayerSurface,
                    lessonTitle = displayLessonTitle,
                    courseTitle = displayCourseTitle,
                    uiState = uiState,
                    isFullViewport = true,
                    controlsVisible = controlsVisible,
                    speedMenuOpen = false,
                    onNavigateBack = handleBack,
                    onToggleControls = {
                        controlsVisible = !controlsVisible
                        if (!controlsVisible) speedMenuOpen = false
                        interactionNonce++
                    },
                    onUserInteraction = { interactionNonce++ },
                    onTogglePlayPause = togglePlayPause,
                    onSeekBy = { deltaMs -> seekAndSync(exoPlayer.currentPosition + deltaMs) },
                    onSeekTo = seekAndSync,
                    onScrubbingChanged = { scrubbing -> isScrubbing = scrubbing },
                    onToggleSpeedMenu = { speedMenuOpen = !speedMenuOpen },
                    onSelectSpeed = { speed ->
                        viewModel.setPlaybackSpeed(speed)
                        speedMenuOpen = false
                    },
                    onToggleFullscreen = viewModel::toggleFullscreen,
                    onNextClass = playNextClass,
                    onRetry = retryPlayback,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .background(MaterialTheme.colorScheme.background)
            ) {
                // Video-first theater container anchored flush at top with obsidian status bar framing.
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.Black)
                        .statusBarsPadding()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .background(Color.Black)
                            .testTag("video_player_surface")
                    ) {
                        VideoSurfaceWithOverlay(
                            playerSurface = sharedPlayerSurface,
                            lessonTitle = displayLessonTitle,
                            courseTitle = displayCourseTitle,
                            uiState = uiState,
                            isFullViewport = false,
                            controlsVisible = controlsVisible,
                            speedMenuOpen = false,
                            onNavigateBack = handleBack,
                            onToggleControls = {
                                controlsVisible = !controlsVisible
                                if (!controlsVisible) speedMenuOpen = false
                                interactionNonce++
                            },
                            onUserInteraction = { interactionNonce++ },
                            onTogglePlayPause = togglePlayPause,
                            onSeekBy = { deltaMs -> seekAndSync(exoPlayer.currentPosition + deltaMs) },
                            onSeekTo = seekAndSync,
                            onScrubbingChanged = { scrubbing -> isScrubbing = scrubbing },
                            onToggleSpeedMenu = { speedMenuOpen = !speedMenuOpen },
                            onSelectSpeed = { speed ->
                                viewModel.setPlaybackSpeed(speed)
                                speedMenuOpen = false
                            },
                            onToggleFullscreen = viewModel::toggleFullscreen,
                            onNextClass = playNextClass,
                            onRetry = retryPlayback,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                PulseAmbilight()
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .navigationBarsPadding(),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Column(
                        modifier = Modifier
                            .widthIn(max = 680.dp)
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 18.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        PlayerLectureTitle(displayLessonTitle)

                        if (!uiState.isOfflinePlayback) {
                            PlaybackServerChoices(
                                youtubeSelected = uiState.usingUdvashOrigin,
                                isAdmin = uiState.isAdmin,
                                primarySource = when {
                                    uiState.youtubeAvailable -> "YouTube"
                                    uiState.udvashOriginAvailable -> "Udvash"
                                    else -> null
                                },
                                onAmarStudy = { viewModel.switchUdvashServer(origin = false) },
                                onYouTube = {
                                    if (uiState.udvashOriginAvailable) viewModel.switchUdvashServer(origin = true)
                                    else viewModel.switchToYouTubePlayer(exoPlayer.currentPosition)
                                }
                            )
                        }

                        if (!uiState.isOfflinePlayback && previewKey == null) {
                            PulseLessonTools(activeLessonId, courseId, displayLessonTitle, displayCourseTitle,
                                onAsk = { showTutor = true }, onOpenDocument = onOpenDocument)
                            viewModel.offlineDownloadManager?.let { manager ->
                                PlayerOfflineActions(manager, activeLessonId, courseId, displayLessonTitle, displayCourseTitle,
                                    serverOneAvailable = uiState.youtubeAvailable)
                            }
                        }
                        LessonPlaylist(uiState, hues, activeLessonId, viewModel::openPlaylistLesson)

                        TextButton(onClick = { speedMenuOpen = true }) { Text("Playback settings") }

                        if (media?.isSamplePreview == true) {
                            PreviewBanner(text = strings.playerSampleBanner)
                        }
                    }
                }
            }
        }
    }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlayerTutorSheet(lessonId: Long, title: String, positionMs: Long, onClose: () -> Unit) {
    val openingPosition = remember(lessonId) { positionMs }
    ModalBottomSheet(onDismissRequest = onClose, containerColor = MaterialTheme.colorScheme.surface) {
        Box(Modifier.fillMaxWidth().heightIn(max = 640.dp)) {
            AskGeminiScreen(
                courseContext = "$title at ${formatPlaybackTime(openingPosition)}",
                showBackButton = true,
                onBack = onClose,
                viewModel = hiltViewModel(key = "player-tutor-$lessonId")
            )
        }
    }
}

@Composable
private fun PlayerLectureTitle(title: String) {
    Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
}

@Composable
private fun NextClassActionCard(
    nextTitle: String?,
    onNextClass: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "Up next",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
                if (!nextTitle.isNullOrBlank()) {
                    Text(
                        text = nextTitle,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Button(
                onClick = onNextClass,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .testTag("next_class_button")
            ) {
                Text("Next class")
                Spacer(modifier = Modifier.width(6.dp))
                Icon(
                    imageVector = Icons.Rounded.SkipNext,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

internal fun deliverySourceDisplayLabel(deliverySource: String?, isAdmin: Boolean): String? {
    if (!isAdmin) return null
    val normalized = deliverySource?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: return null
    return when (normalized) {
        "origin" -> "Source: Origin"
        "local" -> "Source: Local"
        "telegram" -> "Source: Telegram"
        "direct" -> "Source: Direct"
        else -> "Source: ${normalized.replaceFirstChar { it.uppercase() }}"
    }
}

@androidx.annotation.OptIn(markerClass = [UnstableApi::class])
@Composable
internal fun VideoPlayerMetadataBadges(
    media: PlaybackMedia?,
    isPreparing: Boolean,
    isAdmin: Boolean,
    screenCaptureProtectedLabel: String,
    modifier: Modifier = Modifier,
    isUsingYouTubeEmbed: Boolean = false,
    youtubeAdminLabel: String = "YouTube (Admin)"
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (isUsingYouTubeEmbed) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.testTag("player_youtube_admin_badge")
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.OndemandVideo,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp),
                        tint = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                    Text(
                        text = youtubeAdminLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = when {
                    isUsingYouTubeEmbed -> "Server 1"
                    EncryptedChunkDataSource.isOfflineUri(media?.streamUrl) -> "Offline Encrypted"
                    media?.isSamplePreview == true -> "Sample Preview"
                    media?.isHls == true -> "HLS Adaptive"
                    media != null -> "Authorized Stream"
                    isPreparing -> "Getting Video Ready"
                    else -> "Protected Lesson"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }

        val deliverySourceLabel = deliverySourceDisplayLabel(media?.deliverySource, isAdmin)
        if (deliverySourceLabel != null) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.testTag("player_delivery_source_badge")
            ) {
                Text(
                    text = deliverySourceLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(5.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Security,
                    contentDescription = null,
                    modifier = Modifier.size(14.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = screenCaptureProtectedLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PlaybackServerChoices(
    youtubeSelected: Boolean,
    isAdmin: Boolean,
    primarySource: String? = "YouTube",
    onAmarStudy: () -> Unit,
    onYouTube: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            for ((index, source) in listOf(primarySource, "AmarStudy media").withIndex()) {
                val selected = youtubeSelected == (index == 0)
                val chip: @Composable () -> Unit = {
                    FilterChip(
                        selected = selected,
                        enabled = source != null,
                        onClick = if (index == 0) onYouTube else onAmarStudy,
                        label = { Text("Server ${index + 1}") },
                        leadingIcon = {
                            Icon(painterResource(R.drawable.ic_player_drop), null,
                                Modifier.size(16.dp), tint = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant)
                        },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                            selectedLabelColor = Color.White
                        ),
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                Box(Modifier.weight(1f)) {
                    if (isAdmin && source != null) TooltipBox(
                        positionProvider = TooltipDefaults.rememberPlainTooltipPositionProvider(),
                        tooltip = { PlainTooltip { Text(source) } },
                        state = rememberTooltipState(),
                        content = chip
                    ) else chip()
                }
            }
        }
    }
}

@Composable
private fun LessonPlaylist(
    uiState: VideoPlayerUiState,
    hues: Map<Long, Float>,
    activeLessonId: Long,
    onSelect: (NextLessonRef) -> Unit
) {
    if (uiState.playlist.size < 2) return
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("UP NEXT", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
        Text("${uiState.playlist.size} lectures", style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 520.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(uiState.playlist, key = { it.id }) { item ->
            val active = item.id == activeLessonId
            val hue = hues[item.id] ?: 0f
            val accent = Color.hsl(hue, .84f, .58f)
            Surface(
                onClick = { onSelect(item) },
                enabled = !active,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = if (active) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, if (active) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.width(96.dp).height(56.dp).background(
                        Brush.radialGradient(listOf(accent.copy(alpha = .65f), Color.hsl(hue, .72f, .15f))),
                        RoundedCornerShape(10.dp)
                    ), contentAlignment = Alignment.Center) {
                        Box(Modifier.align(Alignment.TopStart).padding(7.dp).size(6.dp)
                            .background(accent, RoundedCornerShape(50)))
                        Icon(painterResource(R.drawable.ic_player_drop), null, Modifier.size(19.dp), tint = Color.White)
                    }
                    Text(item.title.orEmpty(), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
private fun VideoSurfaceWithOverlay(
    playerSurface: @Composable (Boolean) -> Unit,
    lessonTitle: String,
    courseTitle: String,
    uiState: VideoPlayerUiState,
    isFullViewport: Boolean,
    controlsVisible: Boolean,
    speedMenuOpen: Boolean,
    onNavigateBack: () -> Unit,
    onToggleControls: () -> Unit,
    onUserInteraction: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onToggleSpeedMenu: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleFullscreen: () -> Unit,
    onNextClass: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier) {
        playerSurface(uiState.playWhenReady || uiState.isPlaying || uiState.isBuffering || uiState.isPreparing)

        PlayerOverlayHost(
            lessonTitle = lessonTitle,
            courseTitle = courseTitle,
            uiState = uiState,
            isFullViewport = isFullViewport,
            controlsVisible = controlsVisible,
            speedMenuOpen = speedMenuOpen,
            onNavigateBack = onNavigateBack,
            onToggleControls = onToggleControls,
            onUserInteraction = onUserInteraction,
            onTogglePlayPause = onTogglePlayPause,
            onSeekBy = onSeekBy,
            onSeekTo = onSeekTo,
            onScrubbingChanged = onScrubbingChanged,
            onToggleSpeedMenu = onToggleSpeedMenu,
            onSelectSpeed = onSelectSpeed,
            onToggleFullscreen = onToggleFullscreen,
            onNextClass = onNextClass,
            onRetry = onRetry,
            modifier = Modifier.fillMaxSize()
        )
        if (!uiState.isOfflinePlayback) {
            Surface(
                modifier = Modifier.align(Alignment.TopStart).padding(start = 10.dp, top = 48.dp),
                color = Color(0xA009090B),
                shape = RoundedCornerShape(50),
                border = BorderStroke(1.dp, Color.White.copy(alpha = .12f))
            ) {
                Text(if (uiState.usingUdvashOrigin) "SRV-1" else "SRV-2",
                    Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    style = MaterialTheme.typography.labelSmall, color = Color.White)
            }
        }
    }
}

private const val CONTROLS_AUTO_HIDE_MS = 3_200L

@OptIn(UnstableApi::class)
private fun extractHttpStatusCode(error: Throwable): Int? {
    var current: Throwable? = error
    while (current != null) {
        if (current is HttpDataSource.InvalidResponseCodeException) {
            return current.responseCode
        }
        current = current.cause
    }
    return null
}

internal tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

internal fun setImmersiveSystemBars(activity: Activity, hidden: Boolean) {
    val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (hidden) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.datasource.okhttp.OkHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.example.core.common.LocalAppStrings
import com.example.core.designsystem.components.PreviewBanner
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(UnstableApi::class)
@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoPlayerScreen(
    lessonId: Long,
    courseId: Long,
    lessonTitle: String,
    courseTitle: String,
    previewKey: String? = null,
    onNavigateBack: () -> Unit,
    viewModel: VideoPlayerViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val strings = LocalAppStrings.current
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }
    var controlsVisible by remember { mutableStateOf(true) }

    LaunchedEffect(lessonId, previewKey) {
        viewModel.loadMedia(
            lessonId = lessonId,
            courseId = courseId,
            lessonTitle = lessonTitle,
            courseTitle = courseTitle,
            previewKey = previewKey
        )
    }

    // Apply FLAG_SECURE while video playback is active and stop 202 polling on exit.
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

    BackHandler(enabled = uiState.isFullscreen) {
        viewModel.setFullscreen(false)
    }

    val media = uiState.media

    // Build ExoPlayer with dedicated @MediaOkHttpClient whose MediaHostAuthInterceptor
    // dynamically attaches short-lived playback Authorization headers ONLY to the approved HTTPS media host
    // (including GET, HEAD, and Range requests) and immediately reflects renewed tokens even for the same URL.
    val exoPlayer = remember(context, viewModel.mediaOkHttpClient) {
        val dataSourceFactory = OkHttpDataSource.Factory(viewModel.mediaOkHttpClient)
        val mediaSourceFactory = DefaultMediaSourceFactory(dataSourceFactory)
        ExoPlayer.Builder(context)
            .setMediaSourceFactory(mediaSourceFactory)
            .build()
    }

    // Keyed on both streamUrl AND authorizationGeneration so a 401 token renewal for the SAME URL
    // immediately seeks back to the preserved position and re-prepares with the fresh playback headers.
    LaunchedEffect(exoPlayer, media?.streamUrl, media?.authorizationGeneration) {
        if (media != null) {
            exoPlayer.setMediaItem(MediaItem.fromUri(media.streamUrl))
            if (uiState.resumePositionMs > 0L) {
                exoPlayer.seekTo(uiState.resumePositionMs)
            }
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    LaunchedEffect(exoPlayer, uiState.playbackSpeed) {
        exoPlayer.setPlaybackSpeed(uiState.playbackSpeed)
    }

    DisposableEffect(exoPlayer) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                viewModel.updatePlaybackSnapshot(
                    isPlaying = exoPlayer.isPlaying,
                    isBuffering = playbackState == Player.STATE_BUFFERING,
                    positionMs = pos,
                    durationMs = dur
                )
                if (playbackState == Player.STATE_READY) {
                    viewModel.onPlaybackStartedCleanly()
                } else if (playbackState == Player.STATE_ENDED) {
                    viewModel.recordWatchProgress(
                        positionMs = if (dur > 0L) dur else pos,
                        durationMs = dur,
                        forceSync = true,
                        completedOverride = true
                    )
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
                val dur = exoPlayer.duration.coerceAtLeast(0L)
                viewModel.updatePlaybackSnapshot(
                    isPlaying = isPlaying,
                    isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                    positionMs = pos,
                    durationMs = dur
                )
                if (!isPlaying) {
                    viewModel.recordWatchProgress(
                        positionMs = pos,
                        durationMs = dur,
                        forceSync = true
                    )
                }
            }

            override fun onPlayerError(error: PlaybackException) {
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
            viewModel.recordWatchProgress(
                positionMs = exoPlayer.currentPosition.coerceAtLeast(0L),
                durationMs = exoPlayer.duration.coerceAtLeast(0L),
                forceSync = true
            )
            exoPlayer.removeListener(listener)
            exoPlayer.release()
        }
    }

    // Update UI scrub bar every 500ms; remote POST /api/progress syncing is throttled inside ViewModel.
    LaunchedEffect(exoPlayer) {
        while (true) {
            delay(500L)
            val pos = exoPlayer.currentPosition.coerceAtLeast(0L)
            val dur = exoPlayer.duration.coerceAtLeast(0L)
            val playing = exoPlayer.isPlaying
            viewModel.updatePlaybackSnapshot(
                isPlaying = playing,
                isBuffering = exoPlayer.playbackState == Player.STATE_BUFFERING,
                positionMs = pos,
                durationMs = dur
            )
            if (playing && pos > 0L) {
                viewModel.recordWatchProgress(
                    positionMs = pos,
                    durationMs = dur,
                    forceSync = false
                )
            }
        }
    }

    val retryPlayback: () -> Unit = {
        if (lessonId > 0L) {
            viewModel.retryManual()
        } else {
            val lastPosition = uiState.currentPositionMs
            viewModel.retryManual()
            exoPlayer.seekTo(lastPosition)
            exoPlayer.prepare()
            exoPlayer.playWhenReady = true
        }
    }

    val seekAndSync: (Long) -> Unit = { targetMs ->
        val safeTarget = targetMs.coerceAtLeast(0L)
        exoPlayer.seekTo(safeTarget)
        viewModel.recordWatchProgress(
            positionMs = safeTarget,
            durationMs = exoPlayer.duration.coerceAtLeast(0L),
            forceSync = true
        )
    }

    if (uiState.isFullscreen) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .testTag("video_player_fullscreen_container")
        ) {
            PlayerViewport(
                exoPlayer = exoPlayer,
                uiState = uiState,
                controlsVisible = controlsVisible,
                onToggleControls = { controlsVisible = !controlsVisible },
                onTogglePlayPause = {
                    if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                },
                onSeekBy = { deltaMs -> seekAndSync(exoPlayer.currentPosition + deltaMs) },
                onSeekTo = seekAndSync,
                onToggleFullscreen = viewModel::toggleFullscreen,
                onRetry = retryPlayback,
                modifier = Modifier.fillMaxSize()
            )
        }
    } else {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Text(
                            text = lessonTitle,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    navigationIcon = {
                        IconButton(
                            onClick = onNavigateBack,
                            modifier = Modifier.testTag("player_back_button")
                        ) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Navigate back")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background
                    )
                )
            }
        ) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .background(Color.Black)
                        .testTag("video_player_surface")
                ) {
                    PlayerViewport(
                        exoPlayer = exoPlayer,
                        uiState = uiState,
                        controlsVisible = controlsVisible,
                        onToggleControls = { controlsVisible = !controlsVisible },
                        onTogglePlayPause = {
                            if (exoPlayer.isPlaying) exoPlayer.pause() else exoPlayer.play()
                        },
                        onSeekBy = { deltaMs -> seekAndSync(exoPlayer.currentPosition + deltaMs) },
                        onSeekTo = seekAndSync,
                        onToggleFullscreen = viewModel::toggleFullscreen,
                        onRetry = retryPlayback,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = lessonTitle,
                            style = MaterialTheme.typography.titleLarge,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = courseTitle,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    // Stream format & screen capture security badges
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Text(
                                text = when {
                                    media?.isSamplePreview == true -> "Sample Preview"
                                    media?.isHls == true -> "HLS Adaptive"
                                    media != null -> "Authorized Stream"
                                    uiState.isPreparing -> "Preparing Stream"
                                    else -> "Protected Lesson"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        val deliverySourceLabel = when (media?.deliverySource) {
                            "origin" -> "Source: Origin"
                            "telegram" -> "Source: Telegram"
                            else -> null
                        }
                        if (deliverySourceLabel != null) {
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                modifier = Modifier.testTag("player_delivery_source_badge")
                            ) {
                                Text(
                                    text = deliverySourceLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                )
                            }
                        }
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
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
                                    text = strings.screenCaptureProtected,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Playback speed selector
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = strings.playbackSpeed,
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val speeds = listOf(0.75f, 1.0f, 1.25f, 1.5f, 2.0f)
                            speeds.forEach { speed ->
                                FilterChip(
                                    selected = uiState.playbackSpeed == speed,
                                    onClick = { viewModel.setPlaybackSpeed(speed) },
                                    label = { Text("${speed}x") },
                                    modifier = Modifier.testTag("speed_chip_$speed")
                                )
                            }
                        }
                    }

                    if (media?.isSamplePreview == true) {
                        PreviewBanner(text = strings.playerSampleBanner)
                    }
                }
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun PlayerViewport(
    exoPlayer: ExoPlayer,
    uiState: VideoPlayerUiState,
    controlsVisible: Boolean,
    onToggleControls: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onToggleFullscreen: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current

    Box(
        modifier = modifier.clickable(onClick = onToggleControls)
    ) {
        AndroidView(
            factory = { ctx ->
                PlayerView(ctx).apply {
                    player = exoPlayer
                    useController = false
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
            },
            modifier = Modifier.fillMaxSize()
        )

        when {
            uiState.isPreparing -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.82f))
                        .padding(20.dp)
                        .testTag("player_preparing_overlay"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    val progress = uiState.preparingProgressPercent
                    if (progress == null) {
                        CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                    } else {
                        CircularProgressIndicator(progress = { progress / 100f }, color = Color.White, strokeWidth = 3.dp)
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = uiState.preparingMessage ?: "Preparing media stream...",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = progress?.let { "$it%" } ?: "Checking automatically",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.78f)
                    )
                }
            }

            uiState.isLoadingMedia || uiState.isRenewingAuth -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.7f)),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp)
                    if (uiState.isRenewingAuth) {
                        Spacer(modifier = Modifier.height(10.dp))
                        Text(
                            text = "Renewing playback authorization...",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color.White
                        )
                    }
                }
            }

            uiState.playbackError != null -> {
                val (icon, title) = when (uiState.errorCategory) {
                    PlaybackErrorCategory.FAILED ->
                        Icons.Rounded.WifiOff to "Video Preparation Failed"
                    PlaybackErrorCategory.MEDIA_NOT_LINKED ->
                        Icons.Rounded.HourglassTop to "Video Not Available Yet"
                    PlaybackErrorCategory.PENDING_INTEGRATION ->
                        Icons.Rounded.HourglassTop to "Playback Integration Pending"
                    PlaybackErrorCategory.MEDIA_SOURCE_UNAVAILABLE ->
                        Icons.Rounded.WifiOff to "Video Source Unavailable"
                    PlaybackErrorCategory.ACCESS_DENIED ->
                        Icons.Rounded.Lock to "Playback Access Denied"
                    PlaybackErrorCategory.UNAVAILABLE ->
                        Icons.Rounded.WifiOff to "Lesson Media Unavailable"
                    else ->
                        Icons.Rounded.WifiOff to strings.videoErrorTitle
                }

                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.82f))
                        .padding(20.dp)
                        .testTag("player_error_overlay"),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(34.dp)
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        color = Color.White,
                        textAlign = TextAlign.Center
                    )
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = uiState.playbackError,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.84f),
                        textAlign = TextAlign.Center,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (uiState.errorCategory != PlaybackErrorCategory.SESSION_EXPIRED) {
                        Spacer(modifier = Modifier.height(12.dp))
                        Button(
                            onClick = onRetry,
                            modifier = Modifier.testTag("player_retry_button")
                        ) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(strings.retry)
                        }
                    }
                }
            }

            else -> {
                if (uiState.isBuffering) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 3.dp,
                        modifier = Modifier.align(Alignment.Center)
                    )
                }

                if (uiState.showCloudBackupBadge) {
                    val backupLabel = when {
                        uiState.isCloudBackupComplete -> "Backed up"
                        uiState.cloudBackupProgressPercent != null -> "Backup ${uiState.cloudBackupProgressPercent}%"
                        else -> "Backing up..."
                    }
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = Color.Black.copy(alpha = 0.62f),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .then(if (uiState.isFullscreen) Modifier.safeDrawingPadding() else Modifier)
                            .padding(10.dp)
                            .testTag("player_cloud_backup_badge")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(5.dp)
                        ) {
                            Icon(
                                imageVector = if (uiState.isCloudBackupComplete) {
                                    Icons.Rounded.CloudDone
                                } else {
                                    Icons.Rounded.CloudUpload
                                },
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(14.dp)
                            )
                            Text(
                                text = backupLabel,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White
                            )
                        }
                    }
                }

                if (controlsVisible) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.36f))
                            .then(if (uiState.isFullscreen) Modifier.safeDrawingPadding() else Modifier)
                            .padding(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.align(Alignment.Center),
                            horizontalArrangement = Arrangement.spacedBy(24.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = { onSeekBy(-10_000L) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("player_rewind_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Replay10,
                                    contentDescription = "Rewind 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = MaterialTheme.colorScheme.primary
                            ) {
                                IconButton(
                                    onClick = onTogglePlayPause,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .testTag("player_play_pause_button")
                                ) {
                                    Icon(
                                        imageVector = if (uiState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                        contentDescription = if (uiState.isPlaying) "Pause" else "Play",
                                        tint = Color.White,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onSeekBy(10_000L) },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("player_forward_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Forward10,
                                    contentDescription = "Forward 10 seconds",
                                    tint = Color.White,
                                    modifier = Modifier.size(30.dp)
                                )
                            }
                        }

                        Column(
                            modifier = Modifier
                                .align(Alignment.BottomCenter)
                                .fillMaxWidth()
                        ) {
                            val duration = uiState.durationMs.coerceAtLeast(1L)
                            val progress = (uiState.currentPositionMs.toFloat() / duration.toFloat()).coerceIn(0f, 1f)
                            Slider(
                                value = progress,
                                onValueChange = { fraction ->
                                    onSeekTo((fraction * duration).toLong())
                                },
                                colors = SliderDefaults.colors(
                                    thumbColor = Color.White,
                                    activeTrackColor = MaterialTheme.colorScheme.primary,
                                    inactiveTrackColor = Color.White.copy(alpha = 0.35f)
                                ),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Text(
                                    text = "${formatMillis(uiState.currentPositionMs)} / ${formatMillis(uiState.durationMs)}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White
                                )
                                IconButton(
                                    onClick = onToggleFullscreen,
                                    modifier = Modifier.testTag("player_fullscreen_button")
                                ) {
                                    Icon(
                                        imageVector = if (uiState.isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                                        contentDescription = "Toggle fullscreen",
                                        tint = Color.White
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

private fun formatMillis(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val minutes = totalSec / 60
    val seconds = totalSec % 60
    return String.format(Locale.US, "%02d:%02d", minutes, seconds)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun setImmersiveSystemBars(activity: Activity, hidden: Boolean) {
    val controller = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
    controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    if (hidden) {
        controller.hide(WindowInsetsCompat.Type.systemBars())
    } else {
        controller.show(WindowInsetsCompat.Type.systemBars())
    }
}

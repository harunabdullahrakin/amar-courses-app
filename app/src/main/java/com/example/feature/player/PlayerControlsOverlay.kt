package com.example.feature.player

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Forward10
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Replay10
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.common.LocalAppStrings
import java.util.Locale

internal val PLAYER_SPEED_OPTIONS = listOf(0.75f, 1.0f, 1.25f, 1.5f, 1.75f, 2.0f)

@Composable
internal fun PlayerOverlayHost(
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
    onNextClass: () -> Unit = {},
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val safeInsetModifier = if (isFullViewport) Modifier.safeDrawingPadding() else Modifier
    val currentOnToggleControls by rememberUpdatedState(onToggleControls)
    val currentOnSeekBy by rememberUpdatedState(onSeekBy)
    val canSeek = uiState.durationMs > 0L

    Box(modifier = modifier) {
        when {
            uiState.isPreparing -> {
                PreparingVideoOverlay(
                    uiState = uiState,
                    onNavigateBack = onNavigateBack,
                    safeInsetModifier = safeInsetModifier
                )
            }

            uiState.isLoadingMedia || uiState.isRenewingAuth -> {
                LoadingOrRenewingOverlay(
                    isRenewingAuth = uiState.isRenewingAuth,
                    onNavigateBack = onNavigateBack,
                    safeInsetModifier = safeInsetModifier
                )
            }

            uiState.playbackError != null -> {
                PlaybackErrorOverlay(
                    uiState = uiState,
                    fallbackErrorTitle = strings.videoErrorTitle,
                    retryLabel = strings.retry,
                    onNavigateBack = onNavigateBack,
                    onRetry = onRetry,
                    safeInsetModifier = safeInsetModifier
                )
            }

            else -> {
                // Dedicated background tap scrim sits *behind* the transport buttons so tapping
                // Play/Pause, Seek, or Fullscreen never competes with toggling controls visibility.
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(canSeek) {
                            detectTapGestures(
                                onTap = { currentOnToggleControls() },
                                onDoubleTap = if (canSeek) { point ->
                                    currentOnSeekBy(if (point.x < size.width / 2f) -10_000L else 10_000L)
                                } else null
                            )
                        }
                        .semantics {
                            onClick(label = "Show or hide player controls") {
                                currentOnToggleControls()
                                true
                            }
                        }
                        .testTag("player_surface_tap_target")
                )

                // Separate small background download/upload status indicator — never coupled to seek bar.
                if (uiState.showCloudBackupBadge && !controlsVisible) {
                    BackgroundTransferStatusPill(
                        uiState = uiState,
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .then(safeInsetModifier)
                            .padding(10.dp)
                    )
                }

                // Unobtrusive inline buffering indicator when controls are hidden during playback or remote seek.
                if (uiState.isBuffering && !controlsVisible) {
                    InlineBufferingPill(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .testTag("player_buffering_indicator")
                    )
                }

                AnimatedVisibility(
                    visible = controlsVisible,
                    enter = fadeIn(animationSpec = tween(150)),
                    exit = fadeOut(animationSpec = tween(180)),
                    modifier = Modifier.fillMaxSize()
                ) {
                    ActivePlaybackControlsOverlay(
                        lessonTitle = lessonTitle,
                        courseTitle = courseTitle,
                        uiState = uiState,
                        isFullViewport = isFullViewport,
                        speedMenuOpen = speedMenuOpen,
                        safeInsetModifier = safeInsetModifier,
                        onNavigateBack = onNavigateBack,
                        onUserInteraction = onUserInteraction,
                        onTogglePlayPause = onTogglePlayPause,
                        onSeekBy = onSeekBy,
                        onSeekTo = onSeekTo,
                        onScrubbingChanged = onScrubbingChanged,
                        onToggleSpeedMenu = onToggleSpeedMenu,
                        onSelectSpeed = onSelectSpeed,
                        onToggleFullscreen = onToggleFullscreen,
                        onNextClass = onNextClass
                    )
                }
            }
        }
    }
}

private enum class PlayPauseButtonState {
    PLAY,
    PAUSE,
    REPLAY
}

@Composable
private fun PlayerTransportPlayPauseButton(
    showPauseIcon: Boolean,
    hasEnded: Boolean,
    isBuffering: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isPressed) 0.91f else 1f,
        animationSpec = tween(durationMillis = 90),
        label = "playPausePressScale"
    )

    val buttonState = when {
        hasEnded -> PlayPauseButtonState.REPLAY
        showPauseIcon -> PlayPauseButtonState.PAUSE
        else -> PlayPauseButtonState.PLAY
    }
    val contentDesc = when (buttonState) {
        PlayPauseButtonState.PAUSE -> "Pause"
        PlayPauseButtonState.REPLAY -> "Replay"
        PlayPauseButtonState.PLAY -> "Play"
    }

    Box(
        modifier = modifier.size(82.dp),
        contentAlignment = Alignment.Center
    ) {
        if (isBuffering) {
            CircularProgressIndicator(
                color = Color.White,
                trackColor = Color.White.copy(alpha = 0.22f),
                strokeWidth = 3.dp,
                modifier = Modifier.size(58.dp)
            )
        } else {
            Surface(
                shape = CircleShape,
                color = Color.White.copy(alpha = 0.14f),
                modifier = Modifier.size(54.dp)
            ) {}
        }

        FilledIconButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onClick()
            },
            interactionSource = interactionSource,
            shape = CircleShape,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = MaterialTheme.colorScheme.primary,
                contentColor = MaterialTheme.colorScheme.onPrimary
            ),
            modifier = Modifier
                .size(66.dp)
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                }
                .testTag("player_play_pause_button")
        ) {
            AnimatedContent(
                targetState = buttonState,
                transitionSpec = {
                    (fadeIn(tween(110)) + scaleIn(initialScale = 0.82f, animationSpec = tween(110)))
                        .togetherWith(fadeOut(tween(90)) + scaleOut(targetScale = 0.82f, animationSpec = tween(90)))
                },
                label = "playPauseIconTransition"
            ) { state ->
                val icon = when (state) {
                    PlayPauseButtonState.PAUSE -> Icons.Rounded.Pause
                    PlayPauseButtonState.REPLAY -> Icons.Rounded.Replay
                    PlayPauseButtonState.PLAY -> Icons.Rounded.PlayArrow
                }
                Icon(
                    imageVector = icon,
                    contentDescription = contentDesc,
                    modifier = Modifier.size(27.dp)
                )
            }
        }
    }
}

@Composable
private fun PreparingVideoOverlay(
    uiState: VideoPlayerUiState,
    onNavigateBack: () -> Unit,
    safeInsetModifier: Modifier
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .then(safeInsetModifier)
            .padding(12.dp)
            .testTag("player_preparing_overlay")
    ) {
        OverlayBackButton(
            onClick = onNavigateBack,
            modifier = Modifier.align(Alignment.TopStart)
        )

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = Color.White.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 320.dp)
                .padding(horizontal = 16.dp)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                val progress = uiState.preparingProgressPercent
                if (progress == null) {
                    CircularProgressIndicator(
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                } else {
                    CircularProgressIndicator(
                        progress = { progress / 100f },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.2f),
                        strokeWidth = 3.dp,
                        modifier = Modifier.size(34.dp)
                    )
                }

                Text(
                    text = "Getting video ready",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    textAlign = TextAlign.Center
                )

                val detailText = uiState.preparingMessage
                    ?.takeIf { !it.equals("Getting video ready", ignoreCase = true) }
                if (detailText != null) {
                    Text(
                        text = detailText,
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.82f),
                        textAlign = TextAlign.Center,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (progress != null) {
                    LinearProgressIndicator(
                        progress = { progress / 100f },
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = Color.White.copy(alpha = 0.18f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(5.dp)
                            .clip(RoundedCornerShape(999.dp))
                    )
                }

                Text(
                    text = progress?.let { "$it% prepared" } ?: "Checking automatically…",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.78f),
                    modifier = Modifier.testTag("player_preparing_progress_label")
                )
            }
        }
    }
}

@Composable
private fun LoadingOrRenewingOverlay(
    isRenewingAuth: Boolean,
    onNavigateBack: () -> Unit,
    safeInsetModifier: Modifier
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.78f))
            .then(safeInsetModifier)
            .padding(12.dp)
            .testTag(if (isRenewingAuth) "player_renewing_overlay" else "player_loading_overlay")
    ) {
        OverlayBackButton(
            onClick = onNavigateBack,
            modifier = Modifier.align(Alignment.TopStart)
        )

        Column(
            modifier = Modifier.align(Alignment.Center),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.White.copy(alpha = 0.22f),
                strokeWidth = 3.dp,
                modifier = Modifier.size(34.dp)
            )
            Text(
                text = if (isRenewingAuth) {
                    "Renewing playback authorization…"
                } else {
                    "Connecting to stream…"
                },
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.9f),
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun PlaybackErrorOverlay(
    uiState: VideoPlayerUiState,
    fallbackErrorTitle: String,
    retryLabel: String,
    onNavigateBack: () -> Unit,
    onRetry: () -> Unit,
    safeInsetModifier: Modifier
) {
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
            Icons.Rounded.WifiOff to fallbackErrorTitle
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.86f))
            .then(safeInsetModifier)
            .padding(12.dp)
            .testTag("player_error_overlay")
    ) {
        OverlayBackButton(
            onClick = onNavigateBack,
            modifier = Modifier.align(Alignment.TopStart)
        )

        Column(
            modifier = Modifier
                .align(Alignment.Center)
                .widthIn(max = 360.dp)
                .padding(horizontal = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.error.copy(alpha = 0.2f),
                modifier = Modifier.size(50.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = Color.White,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = Color.White,
                textAlign = TextAlign.Center
            )
            Text(
                text = uiState.playbackError.orEmpty(),
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.84f),
                textAlign = TextAlign.Center,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis
            )
            if (uiState.errorCategory != PlaybackErrorCategory.SESSION_EXPIRED) {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onRetry,
                    modifier = Modifier
                        .minimumInteractiveComponentSize()
                        .testTag("player_retry_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(retryLabel)
                }
            }
        }
    }
}

@Composable
private fun ActivePlaybackControlsOverlay(
    lessonTitle: String,
    courseTitle: String,
    uiState: VideoPlayerUiState,
    isFullViewport: Boolean,
    speedMenuOpen: Boolean,
    safeInsetModifier: Modifier,
    onNavigateBack: () -> Unit,
    onUserInteraction: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekBy: (Long) -> Unit,
    onSeekTo: (Long) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    onToggleSpeedMenu: () -> Unit,
    onSelectSpeed: (Float) -> Unit,
    onToggleFullscreen: () -> Unit,
    onNextClass: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colorStops = arrayOf(
                        0.0f to Color.Black.copy(alpha = 0.78f),
                        0.28f to Color.Black.copy(alpha = 0.24f),
                        0.68f to Color.Black.copy(alpha = 0.26f),
                        1.0f to Color.Black.copy(alpha = 0.88f)
                    )
                )
            )
            .then(safeInsetModifier)
            .padding(horizontal = if (isFullViewport) 16.dp else 8.dp, vertical = 6.dp)
    ) {
        // Top bar: back button, concise title, and optional separate background transfer pill.
        Row(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OverlayBackButton(onClick = onNavigateBack)

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(1.dp)
            ) {
                Text(
                    text = lessonTitle,
                    style = if (isFullViewport) {
                        MaterialTheme.typography.titleMedium
                    } else {
                        MaterialTheme.typography.titleSmall
                    },
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (isFullViewport && courseTitle.isNotBlank()) {
                    Text(
                        text = courseTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.76f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (uiState.showCloudBackupBadge) {
                BackgroundTransferStatusPill(uiState = uiState)
            }
        }

        // Center transport cluster: -10s, Play/Pause (with inline buffering ring), +10s.
        Row(
            modifier = Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(if (isFullViewport) 36.dp else 22.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.46f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
            ) {
                IconButton(
                    onClick = {
                        onUserInteraction()
                        onSeekBy(-10_000L)
                    },
                    modifier = Modifier
                        .size(50.dp)
                        .testTag("player_rewind_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Replay10,
                        contentDescription = "Rewind 10 seconds",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }

            PlayerTransportPlayPauseButton(
                showPauseIcon = uiState.showPauseIcon,
                hasEnded = uiState.hasEnded,
                isBuffering = uiState.isBuffering,
                onClick = {
                    onUserInteraction()
                    onTogglePlayPause()
                }
            )

            Surface(
                shape = CircleShape,
                color = Color.Black.copy(alpha = 0.46f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f))
            ) {
                IconButton(
                    onClick = {
                        onUserInteraction()
                        onSeekBy(10_000L)
                    },
                    modifier = Modifier
                        .size(50.dp)
                        .testTag("player_forward_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Forward10,
                        contentDescription = "Forward 10 seconds",
                        tint = Color.White,
                        modifier = Modifier.size(28.dp)
                    )
                }
            }
        }

        // Bottom control stack: inline buffering chip, optional speed selector, Media3 buffered seek bar, time + actions.
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (uiState.isBuffering) {
                InlineBufferingPill(
                    modifier = Modifier
                        .padding(start = 8.dp, bottom = 2.dp)
                        .testTag("player_buffering_indicator")
                )
            }

            AnimatedVisibility(
                visible = speedMenuOpen,
                enter = fadeIn(animationSpec = tween(150)),
                exit = fadeOut(animationSpec = tween(150))
            ) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color.Black.copy(alpha = 0.84f),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 4.dp)
                        .testTag("player_overlay_speed_picker")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 8.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PLAYER_SPEED_OPTIONS.forEach { speed ->
                            val selected = uiState.playbackSpeed == speed
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    Color.White.copy(alpha = 0.12f)
                                },
                                modifier = Modifier
                                    .minimumInteractiveComponentSize()
                                    .clip(RoundedCornerShape(10.dp))
                                    .clickable(role = Role.RadioButton) {
                                        onUserInteraction()
                                        onSelectSpeed(speed)
                                    }
                                    .testTag("overlay_speed_option_$speed")
                            ) {
                                Box(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = formatPlaybackSpeed(speed),
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        color = if (selected) {
                                            MaterialTheme.colorScheme.onPrimary
                                        } else {
                                            Color.White
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            BufferedSeekBar(
                positionMs = uiState.currentPositionMs,
                bufferedPositionMs = uiState.bufferedPositionMs,
                durationMs = uiState.durationMs,
                onSeekTo = { targetMs ->
                    onUserInteraction()
                    onSeekTo(targetMs)
                },
                onScrubbingChanged = { scrubbing ->
                    onUserInteraction()
                    onScrubbingChanged(scrubbing)
                },
                modifier = Modifier.fillMaxWidth()
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "${formatPlaybackTime(uiState.currentPositionMs)} / ${formatPlaybackTime(uiState.durationMs)}",
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = Color.White,
                    modifier = Modifier.testTag("player_time_label")
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    if (uiState.nextLesson != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(
                                    role = Role.Button,
                                    onClick = {
                                        onUserInteraction()
                                        onNextClass()
                                    }
                                )
                                .semantics {
                                    contentDescription = "Next class"
                                }
                                .testTag("player_overlay_next_class_button")
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                Text(
                                    text = "Next class",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onPrimary,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = if (speedMenuOpen) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.White.copy(alpha = 0.16f)
                        },
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(
                                role = Role.Button,
                                onClick = {
                                    onUserInteraction()
                                    onToggleSpeedMenu()
                                }
                            )
                            .semantics {
                                contentDescription = "Playback speed ${formatPlaybackSpeed(uiState.playbackSpeed)}"
                            }
                            .testTag("player_overlay_speed_button")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Speed,
                                contentDescription = null,
                                tint = if (speedMenuOpen) MaterialTheme.colorScheme.onPrimary else Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = formatPlaybackSpeed(uiState.playbackSpeed),
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (speedMenuOpen) MaterialTheme.colorScheme.onPrimary else Color.White
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            onUserInteraction()
                            onToggleFullscreen()
                        },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("player_fullscreen_button")
                    ) {
                        Icon(
                            imageVector = if (uiState.isFullscreen) {
                                Icons.Rounded.FullscreenExit
                            } else {
                                Icons.Rounded.Fullscreen
                            },
                            contentDescription = if (uiState.isFullscreen) "Exit fullscreen" else "Enter fullscreen",
                            tint = Color.White,
                            modifier = Modifier.size(26.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun BufferedSeekBar(
    positionMs: Long,
    bufferedPositionMs: Long,
    durationMs: Long,
    onSeekTo: (Long) -> Unit,
    onScrubbingChanged: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val safeDuration = durationMs.coerceAtLeast(0L)
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }
    var barWidthPx by remember { mutableFloatStateOf(1f) }

    val playedFraction = if (safeDuration > 0L) {
        (positionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }
    val bufferedFraction = if (safeDuration > 0L) {
        (bufferedPositionMs.toFloat() / safeDuration.toFloat()).coerceIn(0f, 1f)
    } else {
        0f
    }

    val displayedFraction = if (isDragging) dragFraction else playedFraction
    val displayedPosMs = if (isDragging && safeDuration > 0L) {
        (dragFraction * safeDuration).toLong()
    } else {
        positionMs
    }

    val activeTrackColor = MaterialTheme.colorScheme.primary
    val activeTrackLight = MaterialTheme.colorScheme.secondary
    val trackHeight by animateDpAsState(
        targetValue = if (isDragging) 6.dp else 4.dp,
        label = "seekBarTrackHeight"
    )
    val thumbRadius by animateDpAsState(
        targetValue = if (isDragging) 9.dp else 7.dp,
        label = "seekBarThumbRadius"
    )

    Column(modifier = modifier) {
        if (isDragging && safeDuration > 0L) {
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = Color.Black.copy(alpha = 0.82f),
                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.2f)),
                modifier = Modifier
                    .align(Alignment.CenterHorizontally)
                    .padding(bottom = 2.dp)
            ) {
                Text(
                    text = formatPlaybackTime(displayedPosMs),
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .onSizeChanged { size ->
                    barWidthPx = size.width.toFloat().coerceAtLeast(1f)
                }
                .pointerInput(safeDuration) {
                    detectTapGestures { offset ->
                        if (safeDuration > 0L) {
                            val horizontalPadPx = 12.dp.toPx()
                            val usableWidth = (barWidthPx - horizontalPadPx * 2f).coerceAtLeast(1f)
                            val fraction = ((offset.x - horizontalPadPx) / usableWidth).coerceIn(0f, 1f)
                            onSeekTo((fraction * safeDuration).toLong())
                        }
                    }
                }
                .pointerInput(safeDuration) {
                    detectHorizontalDragGestures(
                        onDragStart = { offset ->
                            if (safeDuration > 0L) {
                                val horizontalPadPx = 12.dp.toPx()
                                val usableWidth = (barWidthPx - horizontalPadPx * 2f).coerceAtLeast(1f)
                                dragFraction = ((offset.x - horizontalPadPx) / usableWidth).coerceIn(0f, 1f)
                                isDragging = true
                                onScrubbingChanged(true)
                            }
                        },
                        onHorizontalDrag = { change, _ ->
                            if (safeDuration > 0L) {
                                change.consume()
                                val horizontalPadPx = 12.dp.toPx()
                                val usableWidth = (barWidthPx - horizontalPadPx * 2f).coerceAtLeast(1f)
                                dragFraction = ((change.position.x - horizontalPadPx) / usableWidth).coerceIn(0f, 1f)
                            }
                        },
                        onDragEnd = {
                            if (isDragging && safeDuration > 0L) {
                                onSeekTo((dragFraction * safeDuration).toLong())
                            }
                            isDragging = false
                            onScrubbingChanged(false)
                        },
                        onDragCancel = {
                            isDragging = false
                            onScrubbingChanged(false)
                        }
                    )
                }
                .semantics {
                    contentDescription = "Video seek bar"
                    stateDescription = "${formatPlaybackTime(displayedPosMs)} of ${formatPlaybackTime(safeDuration)}, buffered ${formatPlaybackTime(bufferedPositionMs)}"
                    progressBarRangeInfo = ProgressBarRangeInfo(
                        current = displayedFraction,
                        range = 0f..1f
                    )
                    setProgress { targetFraction ->
                        if (safeDuration > 0L) {
                            onSeekTo((targetFraction.coerceIn(0f, 1f) * safeDuration).toLong())
                            true
                        } else {
                            false
                        }
                    }
                }
                .testTag("player_seek_bar"),
            contentAlignment = Alignment.Center
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(24.dp)
            ) {
                val horizontalPad = 12.dp.toPx()
                val trackWidth = (size.width - horizontalPad * 2f).coerceAtLeast(1f)
                val trackHeightPx = trackHeight.toPx()
                val centerY = size.height / 2f
                val topY = centerY - trackHeightPx / 2f
                val corner = CornerRadius(trackHeightPx / 2f, trackHeightPx / 2f)

                // 1. Unbuffered base track
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.24f),
                    topLeft = Offset(horizontalPad, topY),
                    size = Size(trackWidth, trackHeightPx),
                    cornerRadius = corner
                )

                // 2. Media3 actual buffered track (never driven by backend download/upload progress)
                if (bufferedFraction > 0f) {
                    drawRoundRect(
                        color = Color.White.copy(alpha = 0.56f),
                        topLeft = Offset(horizontalPad, topY),
                        size = Size(trackWidth * bufferedFraction, trackHeightPx),
                        cornerRadius = corner
                    )
                }

                // 3. Played / scrubbed progress track
                val playedWidth = trackWidth * displayedFraction
                if (playedWidth > 0f) {
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(activeTrackColor, activeTrackLight),
                            startX = horizontalPad,
                            endX = horizontalPad + playedWidth
                        ),
                        topLeft = Offset(horizontalPad, topY),
                        size = Size(playedWidth, trackHeightPx),
                        cornerRadius = corner
                    )
                }

                for (fraction in listOf(.25f, .58f, .82f)) {
                    drawCircle(
                        color = if (fraction <= displayedFraction) activeTrackLight else Color.White.copy(alpha = .55f),
                        radius = 2.dp.toPx(),
                        center = Offset(horizontalPad + trackWidth * fraction, centerY)
                    )
                }
                // 4. Scrubber thumb with contrast halo
                val thumbX = horizontalPad + playedWidth
                drawCircle(
                    color = activeTrackColor.copy(alpha = .48f),
                    radius = thumbRadius.toPx() + 2.dp.toPx(),
                    center = Offset(thumbX, centerY)
                )
                drawCircle(
                    color = Color.White,
                    radius = thumbRadius.toPx(),
                    center = Offset(thumbX, centerY)
                )
            }
        }
    }
}

@Composable
private fun OverlayBackButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = CircleShape,
        color = Color.Black.copy(alpha = 0.44f),
        modifier = modifier
    ) {
        IconButton(
            onClick = onClick,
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
    }
}

@Composable
internal fun InlineBufferingPill(
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.72f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            CircularProgressIndicator(
                color = MaterialTheme.colorScheme.primary,
                trackColor = Color.White.copy(alpha = 0.24f),
                strokeWidth = 2.dp,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = "Buffering…",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Medium,
                color = Color.White
            )
        }
    }
}

@Composable
internal fun BackgroundTransferStatusPill(
    uiState: VideoPlayerUiState,
    modifier: Modifier = Modifier
) {
    val label = backgroundTransferStatusLabel(uiState)
    val icon = when {
        uiState.isCloudBackupComplete || uiState.backgroundTransferStage == BackgroundTransferStage.COMPLETE ->
            Icons.Rounded.CloudDone
        uiState.backgroundTransferStage == BackgroundTransferStage.DOWNLOADING ->
            Icons.Rounded.CloudDownload
        else ->
            Icons.Rounded.CloudUpload
    }

    Surface(
        shape = RoundedCornerShape(999.dp),
        color = Color.Black.copy(alpha = 0.64f),
        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.16f)),
        modifier = modifier.testTag("player_cloud_backup_badge")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(14.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White
            )
        }
    }
}

internal fun backgroundTransferStatusLabel(uiState: VideoPlayerUiState): String = when {
    uiState.isCloudBackupComplete || uiState.backgroundTransferStage == BackgroundTransferStage.COMPLETE ->
        "Backed up"
    uiState.backgroundTransferStage == BackgroundTransferStage.DOWNLOADING ->
        uiState.backgroundDownloadProgressPercent?.let { "Caching $it%" } ?: "Caching…"
    uiState.backgroundTransferStage == BackgroundTransferStage.VERIFYING ->
        "Verifying…"
    uiState.cloudBackupProgressPercent != null ->
        "Backup ${uiState.cloudBackupProgressPercent}%"
    else ->
        "Backing up…"
}

internal fun formatPlaybackTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0L) {
        String.format(Locale.US, "%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format(Locale.US, "%02d:%02d", minutes, seconds)
    }
}

internal fun formatPlaybackSpeed(speed: Float): String {
    val whole = speed.toInt()
    return if (speed == whole.toFloat()) {
        "${whole}x"
    } else {
        "${speed}x"
    }
}

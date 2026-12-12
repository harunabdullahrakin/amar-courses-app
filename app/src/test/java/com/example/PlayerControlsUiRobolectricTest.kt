package com.example

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.assertWidthIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.User
import com.example.feature.player.BackgroundTransferStage
import com.example.feature.player.PlaybackErrorCategory
import com.example.feature.player.PlayerOverlayHost
import com.example.feature.player.VideoPlayerMetadataBadges
import com.example.feature.player.VideoPlayerUiState
import com.example.feature.player.backgroundTransferStatusLabel
import com.example.feature.player.deliverySourceDisplayLabel
import com.example.feature.player.formatPlaybackTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PlayerControlsUiRobolectricTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    @Test
    fun preparing202_showsGettingVideoReady_withKnownAndUnknownProgress() {
        var state by mutableStateOf(
            VideoPlayerUiState(
                isLoadingMedia = false,
                isPreparing = true,
                preparingMessage = "Downloading the video",
                preparingProgressPercent = 35
            )
        )

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 240.dp)) {
                    PlayerOverlayHost(
                        lessonTitle = "ACS Physics Lecture 1",
                        courseTitle = "ACS Physics Cycle 1",
                        uiState = state,
                        isFullViewport = false,
                        controlsVisible = true,
                        speedMenuOpen = false,
                        onNavigateBack = {},
                        onToggleControls = {},
                        onUserInteraction = {},
                        onTogglePlayPause = {},
                        onSeekBy = {},
                        onSeekTo = {},
                        onScrubbingChanged = {},
                        onToggleSpeedMenu = {},
                        onSelectSpeed = {},
                        onToggleFullscreen = {},
                        onRetry = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_preparing_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithText("Getting video ready").assertIsDisplayed()
        composeTestRule.onNodeWithText("Downloading the video").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_preparing_progress_label")
            .assertTextContains("35%", substring = true)

        // Switch to unknown (null) progress
        state = state.copy(preparingMessage = "Resolving video source", preparingProgressPercent = null)
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Getting video ready").assertIsDisplayed()
        composeTestRule.onNodeWithText("Resolving video source").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_preparing_progress_label")
            .assertTextContains("Checking automatically", substring = true)
    }

    @Test
    fun activePlaybackOverlay_rendersBufferedSeekBar_accessibleTargets_inlineBuffering_separateDownloadPill_andSpeedPicker() {
        var seekDeltaMs = 0L
        var playPauseToggled = false
        var fullscreenToggled = false
        var selectedSpeed by mutableFloatStateOf(1.0f)
        var speedMenuOpen by mutableStateOf(false)

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 800.dp, height = 420.dp)) {
                    PlayerOverlayHost(
                        lessonTitle = "Archive class #12737",
                        courseTitle = "Udvash Science Course",
                        uiState = VideoPlayerUiState(
                            isLoadingMedia = false,
                            isPreparing = false,
                            media = PlaybackMedia(
                                lessonId = 92463L,
                                title = "Archive class #12737",
                                subtitle = "Udvash Science Course",
                                streamUrl = "https://scholar.zone.id/api/v1/stream/udvash_123",
                                isHls = false,
                                playbackStatus = "streamable",
                                deliverySource = "telegram"
                            ),
                            isPlaying = true,
                            isBuffering = true,
                            currentPositionMs = 125_000L,
                            bufferedPositionMs = 210_000L,
                            durationMs = 3_725_000L,
                            playbackSpeed = selectedSpeed,
                            showCloudBackupBadge = true,
                            backgroundTransferStage = BackgroundTransferStage.DOWNLOADING,
                            backgroundDownloadProgressPercent = 1
                        ),
                        isFullViewport = true,
                        controlsVisible = true,
                        speedMenuOpen = speedMenuOpen,
                        onNavigateBack = {},
                        onToggleControls = {},
                        onUserInteraction = {},
                        onTogglePlayPause = { playPauseToggled = true },
                        onSeekBy = { seekDeltaMs = it },
                        onSeekTo = {},
                        onScrubbingChanged = {},
                        onToggleSpeedMenu = { speedMenuOpen = !speedMenuOpen },
                        onSelectSpeed = {
                            selectedSpeed = it
                            speedMenuOpen = false
                        },
                        onToggleFullscreen = { fullscreenToggled = true },
                        onRetry = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // Accessible >= 48dp touch targets across controls
        composeTestRule.onNodeWithTag("player_back_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("player_rewind_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("player_play_pause_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("player_forward_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("player_seek_bar")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
        composeTestRule.onNodeWithTag("player_fullscreen_button")
            .assertIsDisplayed()
            .assertWidthIsAtLeast(48.dp)
            .assertHeightIsAtLeast(48.dp)

        // Elapsed/total time formatting (includes hours for >1h lessons)
        composeTestRule.onNodeWithTag("player_time_label")
            .assertTextContains("02:05 / 1:02:05")

        // Inline buffering indicator & separate 1% caching indicator both visible
        composeTestRule.onNodeWithTag("player_buffering_indicator").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_cloud_backup_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("Caching 1%").assertIsDisplayed()

        // Interactive actions: ±10s, play/pause, speed picker, fullscreen
        composeTestRule.onNodeWithTag("player_forward_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(10_000L, seekDeltaMs)

        composeTestRule.onNodeWithTag("player_rewind_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(-10_000L, seekDeltaMs)

        composeTestRule.onNodeWithTag("player_play_pause_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(playPauseToggled)

        composeTestRule.onNodeWithTag("player_overlay_speed_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_overlay_speed_picker").assertIsDisplayed()
        composeTestRule.onNodeWithTag("overlay_speed_option_1.5").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1.5f, selectedSpeed, 0.001f)

        composeTestRule.onNodeWithTag("player_fullscreen_button").performClick()
        composeTestRule.waitForIdle()
        assertTrue(fullscreenToggled)
    }

    @Test
    fun errorOverlay_showsClearRetryAction_andHelperFormattersWork() {
        var retried = false

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 240.dp)) {
                    PlayerOverlayHost(
                        lessonTitle = "ACS Lesson 90003",
                        courseTitle = "ACS Physics Cycle 1",
                        uiState = VideoPlayerUiState(
                            isLoadingMedia = false,
                            isPreparing = false,
                            playbackError = "Connection reset while fetching stream.",
                            errorCategory = PlaybackErrorCategory.NETWORK_OR_STREAM
                        ),
                        isFullViewport = false,
                        controlsVisible = true,
                        speedMenuOpen = false,
                        onNavigateBack = {},
                        onToggleControls = {},
                        onUserInteraction = {},
                        onTogglePlayPause = {},
                        onSeekBy = {},
                        onSeekTo = {},
                        onScrubbingChanged = {},
                        onToggleSpeedMenu = {},
                        onSelectSpeed = {},
                        onToggleFullscreen = {},
                        onRetry = { retried = true }
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_error_overlay").assertIsDisplayed()
        composeTestRule.onNodeWithTag("player_retry_button")
            .assertIsDisplayed()
            .assertHeightIsAtLeast(48.dp)
            .performClick()
        composeTestRule.waitForIdle()
        assertTrue(retried)

        // Verify helper formatting for time and separate background transfer labels
        assertEquals("00:00", formatPlaybackTime(0L))
        assertEquals("09:42", formatPlaybackTime(582_000L))
        assertEquals("1:05:09", formatPlaybackTime(3_909_000L))
        assertEquals(
            "Caching…",
            backgroundTransferStatusLabel(
                VideoPlayerUiState(
                    backgroundTransferStage = BackgroundTransferStage.DOWNLOADING,
                    backgroundDownloadProgressPercent = null
                )
            )
        )
        assertEquals(
            "Backup 45%",
            backgroundTransferStatusLabel(
                VideoPlayerUiState(
                    backgroundTransferStage = BackgroundTransferStage.UPLOADING,
                    cloudBackupProgressPercent = 45
                )
            )
        )
        assertEquals(
            "Backed up",
            backgroundTransferStatusLabel(
                VideoPlayerUiState(
                    backgroundTransferStage = BackgroundTransferStage.COMPLETE,
                    isCloudBackupComplete = true
                )
            )
        )
    }

    @Test
    fun deliverySourceBadge_isVisibleOnlyForAdmins_andHiddenForRegularUsers() {
        assertFalse(User(id = "1", name = "Student", email = "s@example.com", role = "student").isAdmin)
        assertFalse(User(id = "2", name = "Guest", email = "g@example.com", role = "").isAdmin)
        assertTrue(User(id = "3", name = "Admin", email = "a@example.com", role = "admin").isAdmin)
        assertTrue(User(id = "4", name = "SuperAdmin", email = "sa@example.com", role = "SUPER_ADMIN").isAdmin)

        assertNull(deliverySourceDisplayLabel("telegram", isAdmin = false))
        assertNull(deliverySourceDisplayLabel("direct", isAdmin = false))
        assertNull(deliverySourceDisplayLabel("origin", isAdmin = false))
        assertEquals("Source: Telegram", deliverySourceDisplayLabel("telegram", isAdmin = true))
        assertEquals("Source: Direct", deliverySourceDisplayLabel("direct", isAdmin = true))
        assertEquals("Source: Origin", deliverySourceDisplayLabel("origin", isAdmin = true))

        var isAdmin by mutableStateOf(false)
        var source by mutableStateOf("telegram")

        composeTestRule.setContent {
            AmarCoursesTheme {
                VideoPlayerMetadataBadges(
                    media = PlaybackMedia(
                        lessonId = 90003L,
                        title = "ACS Physics",
                        subtitle = "ACS",
                        streamUrl = "https://scholar.zone.id/api/v1/stream/test",
                        isHls = false,
                        deliverySource = source
                    ),
                    isPreparing = false,
                    isAdmin = isAdmin,
                    screenCaptureProtectedLabel = "Screen capture protected"
                )
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_delivery_source_badge").assertDoesNotExist()

        // Admin sees Telegram source
        isAdmin = true
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_delivery_source_badge").assertIsDisplayed()
        composeTestRule.onNodeWithText("Source: Telegram").assertIsDisplayed()

        // Admin sees Direct source
        source = "direct"
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Source: Direct").assertIsDisplayed()

        // Switching back to non-admin hides it immediately
        isAdmin = false
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("player_delivery_source_badge").assertDoesNotExist()
    }

    @Test
    fun playPauseButton_tracksPlayWhenReadyDuringBuffering_showsReplayAtEnd_andDoesNotTriggerBackdropTap() {
        var toggleCount = 0
        var backdropTapCount = 0
        var state by mutableStateOf(
            VideoPlayerUiState(
                isLoadingMedia = false,
                isPreparing = false,
                isPlaying = false,
                playWhenReady = true,
                isBuffering = true,
                hasEnded = false,
                currentPositionMs = 15_000L,
                durationMs = 120_000L
            )
        )

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 240.dp)) {
                    PlayerOverlayHost(
                        lessonTitle = "Lesson 1",
                        courseTitle = "Physics",
                        uiState = state,
                        isFullViewport = false,
                        controlsVisible = true,
                        speedMenuOpen = false,
                        onNavigateBack = {},
                        onToggleControls = { backdropTapCount++ },
                        onUserInteraction = {},
                        onTogglePlayPause = {
                            toggleCount++
                            state = if (state.showPauseIcon) {
                                state.copy(playWhenReady = false, isPlaying = false)
                            } else {
                                state.copy(playWhenReady = true, hasEnded = false)
                            }
                        },
                        onSeekBy = {},
                        onSeekTo = {},
                        onScrubbingChanged = {},
                        onToggleSpeedMenu = {},
                        onSelectSpeed = {},
                        onToggleFullscreen = {},
                        onRetry = {}
                    )
                }
            }
        }

        composeTestRule.waitForIdle()

        // While buffering with playWhenReady=true, button must immediately show Pause (not stuck on Play)
        assertTrue(state.showPauseIcon)
        composeTestRule.onNodeWithTag("player_play_pause_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(1, toggleCount)
        assertEquals(0, backdropTapCount)
        assertFalse(state.showPauseIcon)

        // Clicking again immediately flips back to Pause intent without waiting for buffering to finish
        composeTestRule.onNodeWithTag("player_play_pause_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(2, toggleCount)
        assertEquals(0, backdropTapCount)
        assertTrue(state.showPauseIcon)

        // When ended, showPauseIcon is false and clicking resumes playback cleanly
        state = state.copy(hasEnded = true, isPlaying = false, playWhenReady = true)
        composeTestRule.waitForIdle()
        assertFalse(state.showPauseIcon)
        composeTestRule.onNodeWithTag("player_play_pause_button").performClick()
        composeTestRule.waitForIdle()
        assertEquals(3, toggleCount)
        assertFalse(state.hasEnded)
        assertTrue(state.showPauseIcon)
    }
}


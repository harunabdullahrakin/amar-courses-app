package com.example.feature.aitutor

import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.School
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.core.designsystem.components.AmarStudyLogoBadge
import kotlinx.coroutines.delay

internal data class StarterPrompt(
    val title: String,
    val prompt: String,
    val mode: TutorPromptMode,
    val icon: ImageVector
)

private val STARTER_PROMPTS = listOf(
    StarterPrompt(
        title = "Plot y = x² - 4x + 3",
        prompt = "Plot y = x² - 4x + 3 from x = -1 to 5, show vertex & roots with interactive steps",
        mode = TutorPromptMode.GRAPH,
        icon = Icons.Rounded.AutoGraph
    ),
    StarterPrompt(
        title = "Projectile Trajectory Graph",
        prompt = "Graph a projectile launched at 20 m/s at 45 degrees (height vs distance) and quiz me",
        mode = TutorPromptMode.GRAPH,
        icon = Icons.Rounded.AutoGraph
    ),
    StarterPrompt(
        title = "নিউটনের সূত্র ধাপে ধাপে বোঝাও",
        prompt = "নিউটনের দ্বিতীয় সূত্র (F = ma) গ্রাফ ও ধাপে ধাপে ব্যাখ্যাসহ সহজ করে বোঝাও",
        mode = TutorPromptMode.STEP_BY_STEP,
        icon = Icons.Rounded.FormatListNumbered
    ),
    StarterPrompt(
        title = "HSC Organic Chemistry Quiz",
        prompt = "Compare boiling points of Methane, Ethane, Propane, Butane, Pentane as a bar chart and quiz me",
        mode = TutorPromptMode.QUIZ_ME,
        icon = Icons.Rounded.Quiz
    )
)

@Composable
fun AskGeminiScreen(
    courseContext: String? = null,
    showBackButton: Boolean = false,
    onBack: () -> Unit = {},
    viewModel: AskGeminiViewModel = hiltViewModel()
) {
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val showLive = remember { mutableStateOf(false) }
    if (showLive.value) TutorLiveDialog(viewModel::liveTicket) { showLive.value = false }

    LaunchedEffect(courseContext) {
        viewModel.setCourseContext(courseContext)
    }

    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            viewModel.attachMediaFromUri(context, uri)
        }
    }

    AmarAiScreenContent(
        uiState = uiState,
        showBackButton = showBackButton,
        onBack = onBack,
        onClearChat = viewModel::clearChat,
        onOpenLive = { showLive.value = true },
        onPickStarter = { starter -> viewModel.sendSuggestedPrompt(starter.prompt, starter.mode) },
        onFollowUpClick = { prompt -> viewModel.sendSuggestedPrompt(prompt, TutorPromptMode.AUTO) },
        onRetryLastFailed = viewModel::retryLastFailed,
        onRemoveImage = viewModel::clearAttachedImage,
        onSelectMode = viewModel::selectMode,
        onAttachImageClick = {
            photoPickerLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
            )
        },
        onInputChange = viewModel::onInputChange,
        onSendMessage = { viewModel.sendMessage() }
    )
}

@Composable
internal fun AmarAiScreenContent(
    uiState: AskGeminiUiState,
    showBackButton: Boolean = false,
    onBack: () -> Unit = {},
    onClearChat: () -> Unit = {},
    onOpenLive: () -> Unit = {},
    onPickStarter: (StarterPrompt) -> Unit = {},
    onFollowUpClick: (String) -> Unit = {},
    onRetryLastFailed: () -> Unit = {},
    onRemoveImage: () -> Unit = {},
    onSelectMode: (TutorPromptMode) -> Unit = {},
    onAttachImageClick: () -> Unit = {},
    onInputChange: (String) -> Unit = {},
    onSendMessage: () -> Unit = {}
) {
    val listState = rememberLazyListState()

    LaunchedEffect(uiState.messages.size, uiState.isLoading) {
        if (uiState.messages.isNotEmpty() || uiState.isLoading) {
            val totalItems = uiState.messages.size + (if (uiState.isLoading) 1 else 0)
            val targetIndex = (totalItems - 1).coerceAtLeast(0)
            listState.animateScrollToItem(targetIndex)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
            .testTag("ask_gemini_screen")
    ) {
        // Minimal Chorcha-inspired header using AmarStudy theme tokens
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (showBackButton) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ask_gemini_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                        contentDescription = "Back",
                        tint = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.size(28.dp)
                    )
                }
            } else {
                AmarStudyLogoBadge(
                    size = 38.dp,
                    cornerRadius = 19.dp,
                    innerPadding = 4.dp,
                    shadowElevation = 1.dp,
                    contentDescription = "Amar AI",
                    modifier = Modifier.padding(start = 4.dp)
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Amar AI",
                    style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!uiState.courseContext.isNullOrBlank()) {
                    Text(
                        text = uiState.courseContext,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (uiState.messages.isNotEmpty()) {
                IconButton(
                    onClick = onClearChat,
                    enabled = !uiState.isLoading,
                    modifier = Modifier
                        .size(48.dp)
                        .testTag("ask_gemini_clear_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DeleteOutline,
                        contentDescription = "New chat",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // Chat viewport
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
            if (uiState.messages.isEmpty() && !uiState.isLoading) {
                AmarAiEmptyState(
                    courseContext = uiState.courseContext,
                    onPickPrompt = onPickStarter
                )
            } else {
                LazyColumn(
                    state = listState,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("ask_gemini_message_list"),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    items(uiState.messages, key = { it.id }) { message ->
                        if (message.author == ChatAuthor.USER) {
                            AmarAiUserPromptBubble(message = message)
                        } else {
                            AmarAiInteractiveResponseCard(
                                message = message,
                                followUpEnabled = !uiState.isLoading,
                                onFollowUpClick = onFollowUpClick
                            )
                        }
                    }

                    if (uiState.isLoading) {
                        item(key = "gemini_loading_card") {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("ask_gemini_thinking_indicator")
                            ) {
                                AmarAiWorkedStepsTimeline(
                                    isExpanded = true,
                                    onToggleExpanded = {},
                                    isLiveGenerating = true,
                                    liveStageText = uiState.streamingStage.ifBlank { "Thinking..." }
                                )
                            }
                        }
                    }
                }
            }
        }

        // Error banner with Retry
        AnimatedVisibility(
            visible = uiState.errorMessage != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp)
                    .testTag("ask_gemini_error_banner"),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.errorContainer,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = uiState.errorMessage.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        modifier = Modifier.weight(1f)
                    )
                    if (uiState.lastFailedPrompt != null) {
                        Button(
                            onClick = onRetryLastFailed,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.error,
                                contentColor = MaterialTheme.colorScheme.onError
                            ),
                            modifier = Modifier.testTag("ask_gemini_retry_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Refresh,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(text = "Retry", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
            }
        }

        // Attached image preview
        AnimatedVisibility(
            visible = uiState.attachedImage != null,
            enter = expandVertically() + fadeIn(),
            exit = shrinkVertically() + fadeOut()
        ) {
            uiState.attachedImage?.let { bitmap ->
                AttachedImagePreviewBar(
                    bitmap = bitmap,
                    onRemove = onRemoveImage
                )
            }
        }

        // Bottom floating composer card (matching screenshot layout with AmarStudy theme colors)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            if (uiState.attachedVideo != null) {
                TextButton(onClick = onRemoveImage) { Text("Remove attached video") }
            }
            TextButton(onClick = onOpenLive) { Text("Open live conversation") }
            ModeSelectorRow(
                selectedMode = uiState.selectedMode,
                onSelectMode = onSelectMode
            )

            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(26.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 4.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Circular '+' attach photo button
                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            .clickable(enabled = !uiState.isLoading, onClick = onAttachImageClick)
                            .testTag("ask_gemini_attach_image_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = "Attach image or video",
                            tint = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.size(22.dp)
                        )
                    }

                    // Clean borderless input field
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 44.dp),
                        contentAlignment = Alignment.CenterStart
                    ) {
                        if (uiState.inputText.isEmpty()) {
                            Text(
                                text = when (uiState.selectedMode) {
                                    TutorPromptMode.GRAPH -> "Plot a graph or curve…"
                                    TutorPromptMode.STEP_BY_STEP -> "Ask for step-by-step help…"
                                    TutorPromptMode.QUIZ_ME -> "Topic to quiz yourself…"
                                    TutorPromptMode.AUTO -> "Write Your Question"
                                },
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = uiState.inputText,
                            onValueChange = onInputChange,
                            enabled = !uiState.isLoading,
                            textStyle = MaterialTheme.typography.bodyLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            maxLines = 4,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { onSendMessage() }),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("ask_gemini_input")
                        )
                    }

                    val canSend = !uiState.isLoading &&
                        (uiState.inputText.isNotBlank() || uiState.attachedImage != null || uiState.attachedVideo != null)

                    val sendBg by animateColorAsState(
                        targetValue = when {
                            uiState.isLoading -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            canSend -> MaterialTheme.colorScheme.primary
                            else -> MaterialTheme.colorScheme.surfaceContainerLow
                        },
                        animationSpec = tween(200),
                        label = "sendBg"
                    )
                    val sendScale by animateFloatAsState(
                        targetValue = if (canSend) 1.0f else 0.95f,
                        animationSpec = spring(stiffness = Spring.StiffnessMedium),
                        label = "sendScale"
                    )

                    Box(
                        modifier = Modifier
                            .size(48.dp)
                            .scale(sendScale)
                            .clip(CircleShape)
                            .background(sendBg)
                            .then(
                                if (!canSend && !uiState.isLoading) {
                                    Modifier.border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                                } else {
                                    Modifier
                                }
                            )
                            .clickable(enabled = canSend, onClick = onSendMessage)
                            .testTag("ask_gemini_send_button"),
                        contentAlignment = Alignment.Center
                    ) {
                        AnimatedContent(
                            targetState = uiState.isLoading,
                            transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                            label = "sendButtonContent"
                        ) { loading ->
                            if (loading) {
                                AnimatedArcSendSpinner(color = MaterialTheme.colorScheme.primary)
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = "Send question",
                                    tint = if (canSend) {
                                        MaterialTheme.colorScheme.onPrimary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                    modifier = Modifier.size(22.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ModeSelectorRow(
    selectedMode: TutorPromptMode,
    onSelectMode: (TutorPromptMode) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        TutorPromptMode.entries.forEach { mode ->
            val selected = mode == selectedMode
            val icon = when (mode) {
                TutorPromptMode.AUTO -> Icons.Rounded.AutoAwesome
                TutorPromptMode.GRAPH -> Icons.Rounded.AutoGraph
                TutorPromptMode.STEP_BY_STEP -> Icons.Rounded.FormatListNumbered
                TutorPromptMode.QUIZ_ME -> Icons.Rounded.Quiz
            }
            val bgColor by animateColorAsState(
                targetValue = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.surface
                },
                animationSpec = tween(180),
                label = "modeBg_${mode.name}"
            )
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { onSelectMode(mode) }
                    .testTag("tutor_mode_${mode.name.lowercase()}"),
                shape = RoundedCornerShape(18.dp),
                color = bgColor,
                border = if (selected) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = icon,
                        contentDescription = null,
                        tint = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                        modifier = Modifier.size(15.dp)
                    )
                    Text(
                        text = mode.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = if (selected) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun AmarAiEmptyState(
    courseContext: String?,
    onPickPrompt: (StarterPrompt) -> Unit
) {
    val pulse = rememberInfiniteTransition(label = "emptyHeroPulse")
    val glowScale by pulse.animateFloat(
        initialValue = 1f,
        targetValue = 1.07f,
        animationSpec = infiniteRepeatable(
            animation = tween(1600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "glowScale"
    )

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item(key = "hero") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(52.dp)
                                .scale(glowScale)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f))
                                .border(
                                    width = 2.dp,
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f),
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            AmarStudyLogoBadge(
                                size = 40.dp,
                                cornerRadius = 20.dp,
                                innerPadding = 4.dp,
                                shadowElevation = 0.dp
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Learn Step by Step with Amar AI",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Clear numbered explanations, graphs, formulas & quick quizzes.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        CapabilityPill(icon = Icons.Rounded.FormatListNumbered, label = "Steps", modifier = Modifier.weight(1f))
                        CapabilityPill(icon = Icons.Rounded.AutoGraph, label = "Graphs", modifier = Modifier.weight(1f))
                        CapabilityPill(icon = Icons.Rounded.Quiz, label = "Quizzes", modifier = Modifier.weight(1f))
                    }

                    if (!courseContext.isNullOrBlank()) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.School,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Text(
                                    text = "Studying: $courseContext",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }

        item(key = "try_label") {
            Text(
                text = "Try asking Amar AI",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 2.dp, top = 4.dp)
            )
        }

        items(STARTER_PROMPTS.size, key = { "starter_$it" }) { idx ->
            val starter = STARTER_PROMPTS[idx]
            var appeared by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                delay(idx * 55L)
                appeared = true
            }
            AnimatedVisibility(
                visible = appeared,
                enter = fadeIn(tween(220)) + slideInVertically(
                    animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                    initialOffsetY = { it / 4 }
                )
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .clickable { onPickPrompt(starter) }
                        .testTag("ask_gemini_starter_$idx"),
                    shape = RoundedCornerShape(18.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(12.dp),
                            color = MaterialTheme.colorScheme.primaryContainer
                        ) {
                            Icon(
                                imageVector = starter.icon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(9.dp).size(18.dp)
                            )
                        }
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = starter.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = starter.prompt,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CapabilityPill(
    icon: ImageVector,
    label: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(15.dp)
            )
            Spacer(modifier = Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}

@Composable
private fun AttachedImagePreviewBar(
    bitmap: Bitmap,
    onRemove: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box {
            Image(
                bitmap = bitmap.asImageBitmap(),
                contentDescription = "Selected question photo",
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(58.dp)
                    .clip(RoundedCornerShape(12.dp))
            )
            IconButton(
                onClick = onRemove,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.scrim.copy(alpha = 0.72f))
                    .testTag("ask_gemini_remove_image_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Remove attached photo",
                    tint = Color.White,
                    modifier = Modifier.size(14.dp)
                )
            }
        }
        Text(
            text = "Photo attached · add a question or tap Send",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
    }
}

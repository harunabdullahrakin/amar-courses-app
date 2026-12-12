package com.example.feature.aitutor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.core.designsystem.components.AmarStudyLogoBadge
import com.example.core.designsystem.theme.Amber500
import kotlinx.coroutines.delay

private data class AiThinkingStepMeta(
    val label: String,
    val icon: ImageVector
)

private val AI_WORKED_STEPS = listOf(
    AiThinkingStepMeta("Building Context", Icons.Rounded.Layers),
    AiThinkingStepMeta("Analyzing Query", Icons.Rounded.Search),
    AiThinkingStepMeta("Gathering Information", Icons.Rounded.Language),
    AiThinkingStepMeta("Composing Answer", Icons.Rounded.Edit)
)

@Composable
fun AmarAiUserPromptBubble(
    message: TutorChatMessage,
    modifier: Modifier = Modifier
) {
    var visible by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(message.id) { visible = true }

    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(220)) + slideInVertically(
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessMediumLow
            ),
            initialOffsetY = { it / 3 }
        ),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End
        ) {
            Surface(
                modifier = Modifier.widthIn(max = 310.dp),
                shape = RoundedCornerShape(
                    topStart = 20.dp,
                    topEnd = 20.dp,
                    bottomStart = 20.dp,
                    bottomEnd = 8.dp
                ),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    message.attachedBitmap?.let { bmp ->
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Attached study photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(150.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                    }
                    Text(
                        text = message.text,
                        style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 22.sp),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }
        }
    }
}

@Composable
fun AmarAiWorkedStepsTimeline(
    isExpanded: Boolean,
    onToggleExpanded: () -> Unit,
    isLiveGenerating: Boolean,
    liveStageText: String = "",
    modifier: Modifier = Modifier
) {
    val chevronRotation by animateFloatAsState(
        targetValue = if (isExpanded) 180f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "detailsChevron"
    )

    // Smooth progressive step index during generation
    var activeStepIndex by remember(isLiveGenerating) {
        mutableIntStateOf(if (isLiveGenerating) 0 else AI_WORKED_STEPS.lastIndex)
    }
    LaunchedEffect(isLiveGenerating, liveStageText) {
        if (isLiveGenerating) {
            activeStepIndex = resolveStageIndex(liveStageText)
            while (activeStepIndex < AI_WORKED_STEPS.lastIndex) {
                delay(950L)
                activeStepIndex = (activeStepIndex + 1).coerceAtMost(AI_WORKED_STEPS.lastIndex)
            }
        } else {
            activeStepIndex = AI_WORKED_STEPS.lastIndex
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "aiBadgePulse")
    val ringScale by pulseTransition.animateFloat(
        initialValue = 1f,
        targetValue = if (isLiveGenerating) 1.09f else 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(900, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "ringScale"
    )

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(24.dp))
                .clickable(onClick = onToggleExpanded)
                .padding(vertical = 4.dp, horizontal = 2.dp)
                .testTag("amar_ai_show_details_toggle"),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .scale(ringScale)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                    .border(
                        width = 2.dp,
                        color = MaterialTheme.colorScheme.primary.copy(
                            alpha = if (isLiveGenerating) 0.85f else 0.35f
                        ),
                        shape = CircleShape
                    ),
                contentAlignment = Alignment.Center
            ) {
                AmarStudyLogoBadge(
                    size = 34.dp,
                    cornerRadius = 17.dp,
                    innerPadding = 4.dp,
                    shadowElevation = 0.dp
                )
            }

            Text(
                text = if (isLiveGenerating) {
                    liveStageText.ifBlank { "Thinking..." }
                } else {
                    "Show Details"
                },
                style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Medium),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Icon(
                imageVector = Icons.Rounded.ExpandMore,
                contentDescription = if (isExpanded) "Hide details" else "Show details",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(20.dp)
                    .rotate(chevronRotation)
            )
        }

        AnimatedVisibility(
            visible = isExpanded,
            enter = expandVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioNoBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ) + fadeIn(tween(200)),
            exit = shrinkVertically(tween(180)) + fadeOut(tween(150))
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 6.dp, bottom = 4.dp)
                    .testTag("amar_ai_worked_steps_card"),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(bottom = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = if (isLiveGenerating) {
                            "Working through 4 steps"
                        } else {
                            "Worked through 4 steps"
                        },
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                AI_WORKED_STEPS.forEachIndexed { index, step ->
                    val isDoneOrActive = !isLiveGenerating || index <= activeStepIndex
                    val isCurrentlyRunning = isLiveGenerating && index == activeStepIndex
                    val stepAlpha by animateFloatAsState(
                        targetValue = if (isDoneOrActive) 1f else 0.35f,
                        animationSpec = tween(280),
                        label = "stepAlpha_$index"
                    )
                    val iconTint by animateColorAsState(
                        targetValue = when {
                            isCurrentlyRunning -> MaterialTheme.colorScheme.primary
                            isDoneOrActive -> MaterialTheme.colorScheme.onSurfaceVariant
                            else -> MaterialTheme.colorScheme.outline
                        },
                        animationSpec = tween(250),
                        label = "stepTint_$index"
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(IntrinsicSize.Min)
                            .alpha(stepAlpha),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier.width(24.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(22.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isCurrentlyRunning) {
                                            MaterialTheme.colorScheme.primaryContainer
                                        } else {
                                            MaterialTheme.colorScheme.surfaceContainerLow
                                        }
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = step.icon,
                                    contentDescription = null,
                                    tint = iconTint,
                                    modifier = Modifier.size(13.dp)
                                )
                            }
                            if (index < AI_WORKED_STEPS.lastIndex) {
                                Box(
                                    modifier = Modifier
                                        .width(1.5.dp)
                                        .weight(1f)
                                        .height(14.dp)
                                        .background(
                                            if (index < activeStepIndex || !isLiveGenerating) {
                                                MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)
                                            } else {
                                                MaterialTheme.colorScheme.outlineVariant
                                            }
                                        )
                                )
                            }
                        }

                        Text(
                            text = step.label,
                            style = MaterialTheme.typography.bodyMedium.copy(
                                fontWeight = if (isCurrentlyRunning) FontWeight.SemiBold else FontWeight.Normal
                            ),
                            color = if (isCurrentlyRunning) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            modifier = Modifier.padding(top = 1.dp, bottom = 10.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun resolveStageIndex(stageText: String): Int {
    val lower = stageText.lowercase()
    return when {
        "compos" in lower || "format" in lower || "visual" in lower -> 3
        "gather" in lower || "connect" in lower || "generat" in lower -> 2
        "analyz" in lower -> 1
        else -> 0
    }
}

@Composable
fun AmarAiInteractiveResponseCard(
    message: TutorChatMessage,
    followUpEnabled: Boolean,
    onFollowUpClick: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val structured = message.structured
    var detailsExpanded by remember(message.id) { mutableStateOf(false) }
    var cardVisible by remember(message.id) { mutableStateOf(false) }
    LaunchedEffect(message.id) { cardVisible = true }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("gemini_interactive_reply"),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        AmarAiWorkedStepsTimeline(
            isExpanded = detailsExpanded,
            onToggleExpanded = { detailsExpanded = !detailsExpanded },
            isLiveGenerating = false
        )

        AnimatedVisibility(
            visible = cardVisible,
            enter = fadeIn(tween(260)) + slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioLowBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                initialOffsetY = { it / 6 }
            )
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(22.dp),
                color = MaterialTheme.colorScheme.surface,
                shadowElevation = 2.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
            ) {
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    val steps = structured?.steps.orEmpty()
                    val summaryText = structured?.summary?.ifBlank { message.text } ?: message.text

                    // Section 1: Summary / Definition in the numbered timeline style
                    TimelineStepSection(
                        number = 1,
                        title = if (steps.isNotEmpty()) "Overview" else "Answer",
                        body = summaryText,
                        takeaway = "",
                        showBottomLine = steps.isNotEmpty()
                    )

                    // Subsequent numbered steps with vertical timeline spine
                    steps.forEachIndexed { idx, step ->
                        var stepShown by remember(message.id, idx) { mutableStateOf(false) }
                        LaunchedEffect(message.id, idx) {
                            delay((idx + 1) * 70L)
                            stepShown = true
                        }
                        AnimatedVisibility(
                            visible = stepShown,
                            enter = fadeIn(tween(220)) + slideInVertically(
                                animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
                                initialOffsetY = { it / 4 }
                            )
                        ) {
                            TimelineStepSection(
                                number = idx + 2,
                                title = step.title,
                                body = step.detail,
                                takeaway = step.takeaway,
                                showBottomLine = idx < steps.lastIndex,
                                modifier = Modifier.testTag("amar_ai_timeline_step_$idx")
                            )
                        }
                    }

                    // Key formulas strip
                    if (structured != null && structured.formulas.isNotEmpty()) {
                        FormulaStrip(formulas = structured.formulas)
                    }

                    // Interactive Canvas graph
                    structured?.graph?.let { graphData ->
                        InteractiveGraphCard(graph = graphData)
                    }

                    // Interactive Quick Quiz
                    if (structured != null && structured.quiz.isNotEmpty()) {
                        InteractiveMiniQuizCard(questions = structured.quiz)
                    }

                    // 1-tap follow-up chips
                    if (structured != null && structured.followUps.isNotEmpty()) {
                        FollowUpChipsRow(
                            followUps = structured.followUps,
                            enabled = followUpEnabled,
                            onSelect = onFollowUpClick
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineStepSection(
    number: Int,
    title: String,
    body: String,
    takeaway: String,
    showBottomLine: Boolean,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Numbered Emerald circle + vertical spine
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .width(28.dp)
                .fillMaxHeight()
        ) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = number.toString(),
                    style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold),
                    color = MaterialTheme.colorScheme.onPrimary
                )
            }
            if (showBottomLine || body.length > 60) {
                Spacer(modifier = Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .width(1.25.dp)
                        .weight(1f)
                        .background(MaterialTheme.colorScheme.outlineVariant)
                )
            }
        }

        Column(
            modifier = Modifier
                .weight(1f)
                .padding(bottom = if (showBottomLine) 4.dp else 0.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = FontWeight.Bold,
                    lineHeight = 22.sp
                ),
                color = MaterialTheme.colorScheme.onSurface
            )
            if (body.isNotBlank()) {
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyLarge.copy(lineHeight = 24.sp),
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
            if (takeaway.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                    modifier = Modifier.padding(top = 4.dp)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Lightbulb,
                            contentDescription = null,
                            tint = Amber500,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            text = takeaway,
                            style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Medium),
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun AnimatedArcSendSpinner(
    color: Color,
    modifier: Modifier = Modifier
) {
    val transition = rememberInfiniteTransition(label = "sendArcSpinner")
    val angle by transition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 850, easing = LinearEasing)
        ),
        label = "arcRotation"
    )
    Canvas(modifier = modifier.size(22.dp)) {
        drawArc(
            color = color.copy(alpha = 0.2f),
            startAngle = 0f,
            sweepAngle = 360f,
            useCenter = false,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        )
        drawArc(
            color = color,
            startAngle = angle,
            sweepAngle = 250f,
            useCenter = false,
            style = Stroke(width = 2.4.dp.toPx(), cap = StrokeCap.Round)
        )
    }
}

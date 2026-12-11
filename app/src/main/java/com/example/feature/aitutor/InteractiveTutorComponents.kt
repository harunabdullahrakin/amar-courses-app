package com.example.feature.aitutor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoGraph
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Functions
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Quiz
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.core.designsystem.theme.Amber500
import com.example.core.designsystem.theme.Emerald600
import com.example.core.designsystem.theme.Rose600
import com.example.core.designsystem.theme.Teal500
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
fun InteractiveGraphCard(
    graph: InteractiveGraphData,
    modifier: Modifier = Modifier
) {
    val points = graph.points
    if (points.size < 2) return

    var selectedIndex by remember(graph) {
        mutableIntStateOf(points.size / 2)
    }
    val safeIndex = selectedIndex.coerceIn(0, points.lastIndex)
    val selectedPoint = points[safeIndex]

    val minYRaw = remember(points) { points.minOf { it.y } }
    val maxYRaw = remember(points) { points.maxOf { it.y } }
    val minY = remember(graph.chartType, minYRaw, maxYRaw) {
        if (graph.chartType == GraphChartType.BAR && minYRaw > 0.0) 0.0
        else if (abs(maxYRaw - minYRaw) < 1e-6) minYRaw - 1.0
        else minYRaw - (maxYRaw - minYRaw) * 0.08
    }
    val maxY = remember(minYRaw, maxYRaw) {
        if (abs(maxYRaw - minYRaw) < 1e-6) maxYRaw + 1.0
        else maxYRaw + (maxYRaw - minYRaw) * 0.1
    }
    val midY = (minY + maxY) / 2.0

    val primaryColor = MaterialTheme.colorScheme.primary
    val accentColor = Amber500
    val gridColor = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
    val surfaceColor = MaterialTheme.colorScheme.surface

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("interactive_graph_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Icon(
                        imageVector = if (graph.chartType == GraphChartType.BAR) {
                            Icons.Rounded.BarChart
                        } else {
                            Icons.Rounded.AutoGraph
                        },
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(7.dp).size(18.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = graph.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.TouchApp,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(12.dp)
                        )
                        Text(
                            text = if (graph.chartType == GraphChartType.BAR) {
                                "Tap any bar to inspect"
                            } else {
                                "Drag or tap curve to inspect"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }

            // Live interactive coordinate readout pill
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.28f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = graph.xLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = selectedPoint.label,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = "${graph.yLabel}: ${formatCompactNumber(selectedPoint.y)}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Canvas + Y-axis labels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(196.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(
                    modifier = Modifier
                        .height(186.dp)
                        .padding(end = 6.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                    horizontalAlignment = Alignment.End
                ) {
                    Text(
                        text = formatCompactNumber(maxY),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatCompactNumber(midY),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = formatCompactNumber(minY),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Canvas(
                    modifier = Modifier
                        .weight(1f)
                        .height(186.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(surfaceColor)
                        .testTag("interactive_graph_canvas")
                        .pointerInput(points, graph.chartType) {
                            detectTapGestures { offset ->
                                selectedIndex = resolveSelectedIndex(
                                    touchX = offset.x,
                                    width = size.width.toFloat(),
                                    count = points.size,
                                    isBar = graph.chartType == GraphChartType.BAR
                                )
                            }
                        }
                        .pointerInput(points, graph.chartType) {
                            detectHorizontalDragGestures { change, _ ->
                                change.consume()
                                selectedIndex = resolveSelectedIndex(
                                    touchX = change.position.x,
                                    width = size.width.toFloat(),
                                    count = points.size,
                                    isBar = graph.chartType == GraphChartType.BAR
                                )
                            }
                        }
                ) {
                    val padH = 14.dp.toPx()
                    val padV = 14.dp.toPx()
                    val chartW = (size.width - padH * 2).coerceAtLeast(1f)
                    val chartH = (size.height - padV * 2).coerceAtLeast(1f)
                    val yRange = (maxY - minY).coerceAtLeast(1e-6)

                    // Horizontal dashed gridlines
                    val dashEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f), 0f)
                    for (i in 0..2) {
                        val yPos = padV + chartH * (i / 2f)
                        drawLine(
                            color = gridColor,
                            start = Offset(padH, yPos),
                            end = Offset(size.width - padH, yPos),
                            strokeWidth = 1.dp.toPx(),
                            pathEffect = if (i == 2) null else dashEffect
                        )
                    }

                    // Zero axis line if 0 lies strictly within [minY, maxY]
                    if (minY < 0.0 && maxY > 0.0) {
                        val zeroY = padV + chartH * (1f - ((0.0 - minY) / yRange).toFloat())
                        drawLine(
                            color = gridColor.copy(alpha = 0.95f),
                            start = Offset(padH, zeroY),
                            end = Offset(size.width - padH, zeroY),
                            strokeWidth = 1.4.dp.toPx()
                        )
                    }

                    if (graph.chartType == GraphChartType.BAR) {
                        val slotW = chartW / points.size
                        val barW = (slotW * 0.6f).coerceIn(10.dp.toPx(), 42.dp.toPx())
                        val baselineVal = if (minY <= 0.0 && maxY >= 0.0) 0.0 else minY
                        val baselineY = padV + chartH * (1f - ((baselineVal - minY) / yRange).toFloat())

                        points.forEachIndexed { idx, pt ->
                            val centerX = padH + slotW * idx + slotW / 2f
                            val yNorm = ((pt.y - minY) / yRange).toFloat().coerceIn(0f, 1f)
                            val ptY = padV + chartH * (1f - yNorm)
                            val topY = minOf(ptY, baselineY)
                            val barH = abs(baselineY - ptY).coerceAtLeast(3.dp.toPx())
                            val isSelected = idx == safeIndex

                            val barBrush = if (isSelected) {
                                Brush.verticalGradient(listOf(accentColor, accentColor.copy(alpha = 0.72f)))
                            } else {
                                Brush.verticalGradient(
                                    listOf(primaryColor.copy(alpha = 0.9f), primaryColor.copy(alpha = 0.45f))
                                )
                            }

                            drawRoundRect(
                                brush = barBrush,
                                topLeft = Offset(centerX - barW / 2f, topY),
                                size = Size(barW, barH),
                                cornerRadius = CornerRadius(7.dp.toPx(), 7.dp.toPx())
                            )
                        }
                    } else {
                        val xMin = points.first().x
                        val xMax = points.last().x
                        val xRange = (xMax - xMin).takeIf { abs(it) > 1e-6 } ?: (points.size - 1).toDouble()

                        val coords = points.mapIndexed { idx, pt ->
                            val xNorm = if (abs(xMax - xMin) > 1e-6) {
                                ((pt.x - xMin) / xRange).toFloat()
                            } else {
                                idx.toFloat() / (points.size - 1).coerceAtLeast(1)
                            }
                            val yNorm = ((pt.y - minY) / yRange).toFloat().coerceIn(0f, 1f)
                            Offset(
                                x = padH + chartW * xNorm,
                                y = padV + chartH * (1f - yNorm)
                            )
                        }

                        // Smooth curve path
                        val linePath = Path().apply {
                            moveTo(coords.first().x, coords.first().y)
                            for (i in 0 until coords.lastIndex) {
                                val p0 = coords[i]
                                val p1 = coords[i + 1]
                                val ctrlX = (p0.x + p1.x) / 2f
                                cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
                            }
                        }

                        // Translucent gradient area fill beneath curve
                        val fillPath = Path().apply {
                            addPath(linePath)
                            lineTo(coords.last().x, padV + chartH)
                            lineTo(coords.first().x, padV + chartH)
                            close()
                        }
                        drawPath(
                            path = fillPath,
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    Teal500.copy(alpha = 0.28f),
                                    Teal500.copy(alpha = 0.02f)
                                ),
                                startY = padV,
                                endY = padV + chartH
                            )
                        )

                        // Curve stroke
                        drawPath(
                            path = linePath,
                            color = primaryColor,
                            style = Stroke(
                                width = 2.8.dp.toPx(),
                                cap = StrokeCap.Round,
                                join = StrokeJoin.Round
                            )
                        )

                        // Interactive crosshair & highlight marker
                        val active = coords[safeIndex]
                        drawLine(
                            color = accentColor.copy(alpha = 0.7f),
                            start = Offset(active.x, padV),
                            end = Offset(active.x, padV + chartH),
                            strokeWidth = 1.4.dp.toPx(),
                            pathEffect = dashEffect
                        )
                        drawCircle(
                            color = accentColor.copy(alpha = 0.24f),
                            radius = 12.dp.toPx(),
                            center = active
                        )
                        drawCircle(
                            color = surfaceColor,
                            radius = 6.dp.toPx(),
                            center = active
                        )
                        drawCircle(
                            color = accentColor,
                            radius = 4.2.dp.toPx(),
                            center = active
                        )
                    }
                }
            }

            // X-axis tick labels
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 36.dp),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                val labelIndices = remember(points, graph.chartType) {
                    if (graph.chartType == GraphChartType.BAR && points.size <= 5) {
                        points.indices.toList()
                    } else {
                        listOf(0, points.size / 2, points.lastIndex).distinct()
                    }
                }
                labelIndices.forEach { idx ->
                    val isCurrent = idx == safeIndex
                    Text(
                        text = points[idx].label,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                        color = if (isCurrent) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            if (graph.caption.isNotBlank()) {
                Text(
                    text = graph.caption,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

private fun resolveSelectedIndex(
    touchX: Float,
    width: Float,
    count: Int,
    isBar: Boolean
): Int {
    if (count <= 1 || width <= 0f) return 0
    val fraction = (touchX / width).coerceIn(0f, 1f)
    return if (isBar) {
        (fraction * count).toInt().coerceIn(0, count - 1)
    } else {
        (fraction * (count - 1)).roundToInt().coerceIn(0, count - 1)
    }
}

@Composable
fun FormulaStrip(
    formulas: List<String>,
    modifier: Modifier = Modifier
) {
    if (formulas.isEmpty()) return
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.Rounded.Functions,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = "Key Formulas",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
        }
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            formulas.forEach { formula ->
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.25f))
                ) {
                    Text(
                        text = formula,
                        style = MaterialTheme.typography.bodyMedium.copy(
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.SemiBold
                        ),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                    )
                }
            }
        }
    }
}

@Composable
fun InteractiveStepsSection(
    steps: List<InteractiveStep>,
    modifier: Modifier = Modifier
) {
    if (steps.isEmpty()) return

    val expandedMap = remember(steps) {
        mutableStateMapOf<Int, Boolean>().apply {
            put(0, true)
        }
    }
    val masteredMap = remember(steps) { mutableStateMapOf<Int, Boolean>() }
    val masteredCount = masteredMap.values.count { it }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("interactive_steps_section"),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Interactive Steps",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Surface(
                shape = RoundedCornerShape(20.dp),
                color = if (masteredCount == steps.size) {
                    Emerald600.copy(alpha = 0.16f)
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
            ) {
                Text(
                    text = "$masteredCount/${steps.size} got it",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (masteredCount == steps.size) {
                        Emerald600
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                )
            }
        }

        steps.forEachIndexed { index, step ->
            val isExpanded = expandedMap[index] == true
            val isMastered = masteredMap[index] == true
            val borderColor by animateColorAsState(
                targetValue = if (isMastered) {
                    Emerald600.copy(alpha = 0.55f)
                } else if (isExpanded) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                label = "step_border"
            )

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { expandedMap[index] = !isExpanded }
                    .testTag("interactive_step_$index"),
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, borderColor)
            ) {
                Column(modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 44.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        IconButton(
                            onClick = { masteredMap[index] = !isMastered },
                            modifier = Modifier
                                .size(36.dp)
                                .testTag("step_check_$index")
                        ) {
                            Icon(
                                imageVector = if (isMastered) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.RadioButtonUnchecked
                                },
                                contentDescription = if (isMastered) "Mark step not understood" else "Mark step understood",
                                tint = if (isMastered) Emerald600 else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                        Text(
                            text = "${index + 1}. ${step.title}",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            imageVector = if (isExpanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore,
                            contentDescription = if (isExpanded) "Collapse step" else "Expand step",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }

                    AnimatedVisibility(
                        visible = isExpanded,
                        enter = expandVertically() + fadeIn(),
                        exit = shrinkVertically() + fadeOut()
                    ) {
                        Column(
                            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 6.dp, top = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (step.detail.isNotBlank()) {
                                Text(
                                    text = step.detail,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            if (step.takeaway.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(10.dp),
                                    color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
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
                                            text = step.takeaway,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer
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
}

@Composable
fun InteractiveMiniQuizCard(
    questions: List<QuickQuizQuestion>,
    modifier: Modifier = Modifier
) {
    if (questions.isEmpty()) return

    val selectedAnswers = remember(questions) { mutableStateMapOf<Int, Int>() }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("interactive_quiz_card"),
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Quiz,
                        contentDescription = null,
                        tint = Amber500,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = "Quick Check",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                if (selectedAnswers.isNotEmpty()) {
                    IconButton(
                        onClick = { selectedAnswers.clear() },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Reset quiz",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }

            questions.forEachIndexed { qIdx, q ->
                val picked = selectedAnswers[qIdx]
                val isAnswered = picked != null
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = if (questions.size > 1) "${qIdx + 1}. ${q.question}" else q.question,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    q.options.forEachIndexed { optIdx, optText ->
                        val isPicked = picked == optIdx
                        val isCorrect = optIdx == q.correctIndex
                        val bgColor = when {
                            !isAnswered -> MaterialTheme.colorScheme.surface
                            isCorrect -> Emerald600.copy(alpha = 0.16f)
                            isPicked -> Rose600.copy(alpha = 0.16f)
                            else -> MaterialTheme.colorScheme.surface.copy(alpha = 0.6f)
                        }
                        val strokeColor = when {
                            !isAnswered -> MaterialTheme.colorScheme.outlineVariant
                            isCorrect -> Emerald600
                            isPicked -> Rose600
                            else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f)
                        }
                        val letter = ('A' + optIdx).toString()

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(enabled = !isAnswered) {
                                    selectedAnswers[qIdx] = optIdx
                                }
                                .testTag("quiz_${qIdx}_opt_$optIdx"),
                            shape = RoundedCornerShape(12.dp),
                            color = bgColor,
                            border = BorderStroke(1.dp, strokeColor)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 46.dp)
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(
                                            when {
                                                isAnswered && isCorrect -> Emerald600
                                                isAnswered && isPicked -> Rose600
                                                else -> MaterialTheme.colorScheme.surfaceContainerHigh
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = letter,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = if (isAnswered && (isCorrect || isPicked)) {
                                            Color.White
                                        } else {
                                            MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                    )
                                }
                                Text(
                                    text = optText,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }

                    AnimatedVisibility(visible = isAnswered && q.explanation.isNotBlank()) {
                        val gotItRight = picked == q.correctIndex
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (gotItRight) {
                                Emerald600.copy(alpha = 0.12f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            }
                        ) {
                            Text(
                                text = (if (gotItRight) "Correct! " else "Explanation: ") + q.explanation,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.padding(10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FollowUpChipsRow(
    followUps: List<String>,
    enabled: Boolean,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    if (followUps.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        followUps.forEachIndexed { idx, prompt ->
            Surface(
                modifier = Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .clickable(enabled = enabled) { onSelect(prompt) }
                    .testTag("followup_chip_$idx"),
                shape = RoundedCornerShape(20.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.32f))
            ) {
                Row(
                    modifier = Modifier
                        .heightIn(min = 40.dp)
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = prompt,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(16.dp)
                    )
                }
            }
        }
    }
}

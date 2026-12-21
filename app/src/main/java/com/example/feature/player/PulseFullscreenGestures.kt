package com.example.feature.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlin.math.roundToInt

@Composable
internal fun PulseFullscreenGestures(
    enabled: Boolean,
    volume: Float,
    onVolume: (Float) -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val context = LocalContext.current
    val window = remember(context) { context.findActivity()?.window }
    val currentVolume by rememberUpdatedState(volume)
    val updateVolume by rememberUpdatedState(onVolume)
    var brightness by remember { mutableFloatStateOf(1f) }
    var dragVolume by remember { mutableFloatStateOf(0f) }
    var brightnessSide by remember { mutableStateOf<Boolean?>(null) }
    var dragging by remember { mutableStateOf(false) }
    var showHint by remember { mutableStateOf(false) }
    DisposableEffect(window) {
        val original = window?.attributes?.screenBrightness
        if (original != null && original >= 0f) brightness = original.coerceIn(.1f, 1f)
        onDispose {
            if (window != null && original != null) {
                window.attributes = window.attributes.apply { screenBrightness = original }
            }
        }
    }
    LaunchedEffect(enabled) {
        brightnessSide = null
        showHint = enabled
        if (enabled) { delay(2_500); showHint = false }
    }
    LaunchedEffect(dragging, brightnessSide) {
        if (!dragging && brightnessSide != null) { delay(900); brightnessSide = null }
    }
    val gestureModifier = if (enabled) Modifier.pointerInput(window) {
        detectVerticalDragGestures(
            onDragStart = {
                brightnessSide = it.x < size.width / 2f
                dragVolume = currentVolume
                dragging = true
            },
            onDragEnd = { dragging = false },
            onDragCancel = { dragging = false }
        ) { change, amount ->
            change.consume()
            val delta = -amount / size.height.coerceAtLeast(1)
            if (brightnessSide == true) {
                brightness = (brightness + delta).coerceIn(.1f, 1f)
                if (window != null) window.attributes = window.attributes.apply { screenBrightness = brightness }
            } else {
                dragVolume = (dragVolume + delta).coerceIn(0f, 1f)
                updateVolume(dragVolume)
            }
        }
    } else Modifier
    Box(modifier.then(gestureModifier)) {
        content()
        if (showHint) {
            Surface(Modifier.align(Alignment.TopCenter).padding(top = 18.dp),
                color = Color(0xE6111115), shape = RoundedCornerShape(50)) {
                Text("Left: brightness   Right: volume", Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelSmall)
            }
        }
        val isBrightness = brightnessSide == true
        AnimatedVisibility(enabled && brightnessSide != null,
            Modifier.align(if (isBrightness) Alignment.CenterStart else Alignment.CenterEnd)
                .padding(horizontal = 20.dp)) {
            val value = if (isBrightness) brightness else dragVolume
            Surface(color = Color(0xE6111115), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("${(value * 100).roundToInt()}%", style = MaterialTheme.typography.labelSmall)
                    Box(Modifier.width(5.dp).height(68.dp).clip(RoundedCornerShape(50))
                        .background(Color.White.copy(alpha = .14f)), contentAlignment = Alignment.BottomCenter) {
                        Box(Modifier.fillMaxWidth().fillMaxHeight(value).background(
                            Brush.verticalGradient(listOf(MaterialTheme.colorScheme.secondary, MaterialTheme.colorScheme.primary))
                        ))
                    }
                    Text(if (isBrightness) "BRIGHTNESS" else "VOLUME", style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

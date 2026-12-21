package com.example.feature.player

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import kotlin.random.Random

internal fun pulseHues(ids: List<Long>, seed: Int): Map<Long, Float> {
    val random = Random(seed)
    val offset = random.nextFloat() * 360f
    val step = 360f / ids.size.coerceAtLeast(1)
    return ids.mapIndexed { index, id ->
        id to ((offset + index * step + random.nextFloat() * step * .2f) % 360f)
    }.toMap()
}

@Composable
internal fun PulsePlayerTheme(hue: Float, content: @Composable () -> Unit) {
    val accent by animateColorAsState(Color.hsl(hue, .84f, .58f), tween(450), label = "Player accent")
    val light by animateColorAsState(Color.hsl(hue, .92f, .72f), tween(450), label = "Player light")
    val dark by animateColorAsState(Color.hsl(hue, .78f, .42f), tween(450), label = "Player dark")
    val scheme = remember(accent, light, dark) {
        darkColorScheme(
            primary = accent,
            onPrimary = Color(0xFF09090B),
            primaryContainer = accent.copy(alpha = .15f),
            onPrimaryContainer = Color.White,
            secondary = light,
            tertiary = dark,
            background = Color(0xFF09090B),
            surface = Color(0xFF111115),
            surfaceVariant = Color(0xFF18181E),
            onBackground = Color(0xFFF4F4F5),
            onSurface = Color(0xFFF4F4F5),
            onSurfaceVariant = Color(0xFFA1A1AA),
            outlineVariant = Color.White.copy(alpha = .08f)
        )
    }
    val typography = MaterialTheme.typography
    MaterialTheme(
        colorScheme = scheme,
        typography = typography.copy(labelSmall = typography.labelSmall.copy(fontFamily = FontFamily.Monospace)),
        content = content
    )
}

@Composable
internal fun PulseAmbilight() {
    Box(
        Modifier.fillMaxWidth().height(24.dp).background(
            Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primary.copy(alpha = .34f), Color.Transparent))
        )
    )
}

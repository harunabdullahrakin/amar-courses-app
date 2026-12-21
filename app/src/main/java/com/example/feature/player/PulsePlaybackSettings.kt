package com.example.feature.player

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.round

private val speedRange = .001f..20f
private val speedPresets = listOf(.001f, .25f, .5f, 1f, 2f, 5f, 10f, 20f)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PulsePlaybackSettings(
    speed: Float,
    captionsEnabled: Boolean,
    onSpeed: (Float) -> Unit,
    onCaptions: (Boolean) -> Unit,
    availableQualities: List<Int>,
    qualityHeight: Int?,
    onQuality: (Int?) -> Unit,
    onDismiss: () -> Unit
) {
    var speedInput by remember(speed) { mutableStateOf(speed.toString()) }
    val input = speedInput.toFloatOrNull()
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = MaterialTheme.colorScheme.surface) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Text("Playback settings", style = MaterialTheme.typography.titleLarge)
                TextButton(onClick = onDismiss) { Text("Close") }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = speedInput,
                    onValueChange = { speedInput = it.take(8) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    label = { Text("Speed (${formatPlaybackSpeed(speed)})") },
                    modifier = Modifier.weight(1f)
                )
                TextButton(enabled = input != null && input in speedRange, onClick = {
                    input?.let { onSpeed(round(it * 1000f) / 1000f) }
                }) { Text("Set") }
            }
            Slider(
                value = ln(speed.coerceIn(speedRange)) / ln(10f),
                onValueChange = { onSpeed((round(10f.pow(it) * 1000f) / 1000f).coerceIn(speedRange)) },
                valueRange = -3f..(ln(20f) / ln(10f))
            )
            speedPresets.chunked(4).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEach { preset ->
                        FilterChip(selected = speed == preset, onClick = { onSpeed(preset) },
                            label = { Text(formatPlaybackSpeed(preset), maxLines = 1) },
                            modifier = Modifier.weight(1f))
                    }
                }
            }
            Text("Stream quality", style = MaterialTheme.typography.titleSmall)
            when {
                availableQualities.isEmpty() -> Text("Quality options appear when the stream loads.")
                availableQualities.size == 1 -> Text("${availableQualities.first()}p · Source quality")
                else -> {
                    FilterChip(selected = qualityHeight == null || qualityHeight !in availableQualities,
                        onClick = { onQuality(null) }, label = { Text("Auto") })
                    availableQualities.chunked(3).forEach { row ->
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { height ->
                                FilterChip(selected = qualityHeight == height, onClick = { onQuality(height) },
                                    label = { Text("${height}p") }, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Closed captions", style = MaterialTheme.typography.titleSmall)
                    Text("Shown when the stream has captions", style = MaterialTheme.typography.bodySmall)
                }
                Switch(checked = captionsEnabled, onCheckedChange = onCaptions)
            }
        }
    }
}

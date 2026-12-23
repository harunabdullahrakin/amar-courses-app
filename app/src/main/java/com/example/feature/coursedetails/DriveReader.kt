package com.example.feature.coursedetails

import android.webkit.WebResourceRequest
import android.annotation.SuppressLint
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.isValidDrivePreview
import com.example.feature.player.YouTubeEmbedSurface

@Composable
@SuppressLint("SetJavaScriptEnabled")
internal fun DriveReaderButtons(previews: List<String>) {
    val links = previews.filter(::isValidDrivePreview)
    if (links.isEmpty()) return
    var selected by remember(links) { mutableStateOf<String?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Drive resources", style = MaterialTheme.typography.titleMedium)
        links.forEachIndexed { index, url ->
            OutlinedButton(onClick = { selected = url }, modifier = Modifier.fillMaxWidth()) {
                Text(if (links.size == 1) "Read resource" else "Read resource ${index + 1}")
            }
        }
    }
    selected?.let { url ->
        Dialog(onDismissRequest = { selected = null }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            Surface(
                modifier = Modifier.fillMaxWidth(.96f).fillMaxHeight(.88f),
                shape = MaterialTheme.shapes.large
            ) {
                Column(Modifier.padding(12.dp)) {
                    TextButton(onClick = { selected = null }) { Text("Close preview") }
                    AndroidView(
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                        request.isForMainFrame && !isValidDrivePreview(request.url.toString())
                                }
                                loadUrl(url)
                            }
                        },
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        onReset = null,
                        onRelease = { view -> view.stopLoading(); view.destroy() }
                    )
                }
            }
        }
    }
}

@Composable
internal fun LinkedVideoResource(fetchVideoId: suspend () -> String?) {
    var requested by remember { mutableStateOf(false) }
    var videoId by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(requested) {
        if (requested) {
            videoId = fetchVideoId()
            failed = videoId == null
        }
    }
    OutlinedButton(onClick = {
        if (requested) { videoId = null; failed = false }
        requested = !requested
    }) { Text(if (requested) "Close linked video" else "Play linked video") }
    if (failed) Text("Could not play the linked video.", color = MaterialTheme.colorScheme.error)
    if (requested && !failed) videoId?.let {
        YouTubeEmbedSurface(
            videoId = it,
            onEmbedError = { failed = true },
            startPositionMs = 0,
            onPosition = { _, _, _ -> },
            modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
        )
    }
}

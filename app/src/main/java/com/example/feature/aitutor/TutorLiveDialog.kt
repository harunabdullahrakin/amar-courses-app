package com.example.feature.aitutor

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import android.webkit.PermissionRequest
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException

private const val liveUrl = "https://app.scholar.zone.id/tutor/live"
private const val liveHost = "app.scholar.zone.id"

@Composable
internal fun TutorLiveDialog(ticketProvider: suspend () -> String, close: () -> Unit) {
    var ticket by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<ValueCallback<Array<Uri>>?>(null) }
    val permissions = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {}
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        selected?.onReceiveValue(uri?.let { arrayOf(it) })
        selected = null
    }

    LaunchedEffect(Unit) {
        try {
            ticket = ticketProvider().also { check(Regex("[0-9a-f]{64}").matches(it)) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            error = "Could not open Live. Close this window and try again."
        }
    }

    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(modifier = Modifier.fillMaxSize()) {
            Column {
                Row {
                    TextButton(onClick = close) { Text("Close Live") }
                    TextButton(onClick = { permissions.launch(arrayOf(Manifest.permission.RECORD_AUDIO, Manifest.permission.CAMERA)) }) {
                        Text("Allow mic and camera")
                    }
                }
                val token = ticket
                when {
                    error != null -> Text(error.orEmpty())
                    token == null -> CircularProgressIndicator()
                    else -> AndroidView(
                        modifier = Modifier.weight(1f),
                        factory = { context ->
                            WebView(context).apply {
                                settings.javaScriptEnabled = true
                                settings.allowFileAccess = false
                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean =
                                        request.isForMainFrame && request.url.toString() != liveUrl
                                }
                                webChromeClient = object : WebChromeClient() {
                                    override fun onPermissionRequest(request: PermissionRequest) {
                                        if (request.origin.scheme != "https" || request.origin.host != liveHost) {
                                            request.deny()
                                            return
                                        }
                                        val allowed = request.resources.filter { resource ->
                                            val permission = when (resource) {
                                                PermissionRequest.RESOURCE_AUDIO_CAPTURE -> Manifest.permission.RECORD_AUDIO
                                                PermissionRequest.RESOURCE_VIDEO_CAPTURE -> Manifest.permission.CAMERA
                                                else -> return@filter false
                                            }
                                            ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED
                                        }
                                        if (allowed.isEmpty()) request.deny() else request.grant(allowed.toTypedArray())
                                    }

                                    override fun onShowFileChooser(view: WebView, callback: ValueCallback<Array<Uri>>, params: FileChooserParams): Boolean {
                                        if (view.url != liveUrl) return false
                                        selected?.onReceiveValue(null)
                                        selected = callback
                                        picker.launch("image/*")
                                        return true
                                    }
                                }
                                postUrl(liveUrl, "ticket=$token".encodeToByteArray())
                            }
                        },
                        onRelease = { view ->
                            selected?.onReceiveValue(null)
                            selected = null
                            view.destroy()
                        },
                    )
                }
            }
        }
    }
}

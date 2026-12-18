package com.example.feature.player

import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.ActivityInfo
import android.graphics.Color as AndroidColor
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.core.common.LocalAppStrings
import com.example.core.network.ApiConstants
import com.example.data.model.isValidHttpsYouTubeUrl
import com.example.data.model.isValidYouTubeVideoId

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun YouTubeEmbedSurface(
    videoId: String,
    onEmbedError: (String?) -> Unit,
    startPositionMs: Long,
    onPosition: (Long, Long, Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val activity = context.findActivity()
    val currentOnEmbedError by rememberUpdatedState(onEmbedError)
    val currentOnPosition by rememberUpdatedState(onPosition)
    val mainHandler = remember { Handler(Looper.getMainLooper()) }

    if (!isValidYouTubeVideoId(videoId)) {
        LaunchedEffect(videoId) {
            currentOnEmbedError("Invalid YouTube video ID")
        }
        return
    }

    val webView = remember(context) {
        WebView(context).apply {
            setBackgroundColor(AndroidColor.BLACK)
            keepScreenOn = true
            layoutParams = FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
            settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                mediaPlaybackRequiresUserGesture = false
                allowFileAccess = false
                allowContentAccess = false
                @Suppress("DEPRECATION")
                allowFileAccessFromFileURLs = false
                @Suppress("DEPRECATION")
                allowUniversalAccessFromFileURLs = false
                setSupportMultipleWindows(false)
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
            }
        }
    }

    var fullscreen by remember(webView) { mutableStateOf(false) }
    BackHandler(enabled = fullscreen) { webView.webChromeClient?.onHideCustomView() }

    DisposableEffect(webView) {
        val readinessTimeout = Runnable { currentOnEmbedError("YouTube player did not load.") }
        mainHandler.postDelayed(readinessTimeout, 15_000L)
        val jsBridge = object {
            @JavascriptInterface
            fun onReady() {
                mainHandler.removeCallbacks(readinessTimeout)
            }

            @JavascriptInterface
            fun onPosition(seconds: Double, duration: Double, ended: Boolean) {
                if (!seconds.isFinite() || !duration.isFinite() || seconds < 0 || duration <= 0) return
                mainHandler.post {
                    currentOnPosition((seconds.coerceAtMost(duration) * 1000).toLong(), (duration * 1000).toLong(), ended)
                }
            }

            @JavascriptInterface
            fun onPlayerError(code: Int) {
                mainHandler.post {
                    currentOnEmbedError("YouTube embed error ($code)")
                }
            }
        }
        webView.addJavascriptInterface(jsBridge, JS_BRIDGE_NAME)
        webView.webChromeClient = object : WebChromeClient() {
            private var customView: View? = null
            private var customCallback: CustomViewCallback? = null
            private var previousOrientation: Int? = null

            override fun getDefaultVideoPoster(): android.graphics.Bitmap? = null

            override fun onShowCustomView(view: View, callback: CustomViewCallback) {
                val owner = activity
                val host = owner?.window?.decorView as? FrameLayout
                if (owner == null || host == null || customView != null) {
                    callback.onCustomViewHidden()
                    return
                }
                customView = view
                customCallback = callback
                previousOrientation = owner.requestedOrientation
                view.setBackgroundColor(AndroidColor.BLACK)
                host.addView(view, FrameLayout.LayoutParams(-1, -1))
                fullscreen = true
                owner.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                setImmersiveSystemBars(owner, hidden = true)
            }

            override fun onHideCustomView() {
                val view = customView ?: return
                (view.parent as? ViewGroup)?.removeView(view)
                customView = null
                val callback = customCallback
                customCallback = null
                fullscreen = false
                activity?.let { owner ->
                    previousOrientation?.let { owner.requestedOrientation = it }
                    setImmersiveSystemBars(owner, hidden = false)
                }
                callback?.onCustomViewHidden()
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                val uri = request?.url ?: return true
                val rawUrl = uri.toString()
                if (!isValidHttpsYouTubeUrl(rawUrl)) {
                    return true
                }
                val path = uri.encodedPath.orEmpty()
                if (path.startsWith("/embed/", ignoreCase = true)) {
                    return false
                }
                // Let external taps (e.g., official "Watch on YouTube" attribution) open outside the embed cleanly.
                runCatching {
                    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                }
                return true
            }

            override fun onReceivedError(
                view: WebView?,
                request: WebResourceRequest?,
                error: WebResourceError?
            ) {
                val isMain = request?.isForMainFrame == true
                val isYouTubeHost = request?.url?.host?.contains("youtube", ignoreCase = true) == true
                if (isMain || isYouTubeHost) {
                    currentOnEmbedError("Unable to load official YouTube player.")
                }
            }

            override fun onReceivedHttpError(
                view: WebView?,
                request: WebResourceRequest?,
                errorResponse: WebResourceResponse?
            ) {
                val statusCode = errorResponse?.statusCode ?: return
                val isMain = request?.isForMainFrame == true
                val isYouTubeHost = request?.url?.host?.contains("youtube", ignoreCase = true) == true
                if ((isMain || isYouTubeHost) && statusCode >= 400) {
                    currentOnEmbedError("YouTube embed unavailable (HTTP $statusCode).")
                }
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                currentOnEmbedError("YouTube embed renderer stopped.")
                return true
            }
        }

        onDispose {
            webView.webChromeClient?.onHideCustomView()
            mainHandler.removeCallbacks(readinessTimeout)
            mainHandler.removeCallbacksAndMessages(null)
            runCatching {
                webView.stopLoading()
                webView.removeJavascriptInterface(JS_BRIDGE_NAME)
                webView.loadUrl("about:blank")
                webView.clearHistory()
                webView.removeAllViews()
                webView.visibility = View.GONE
                webView.destroy()
            }
        }
    }

    LaunchedEffect(webView, videoId) {
        val originBaseUrl = "https://${ApiConstants.WORKER_HOST}/"
        webView.loadDataWithBaseURL(
            originBaseUrl,
            buildOfficialYouTubeEmbedHtml(videoId, "https://${ApiConstants.WORKER_HOST}", startPositionMs),
            "text/html",
            "utf-8",
            null
        )
    }

    Box(modifier = modifier.testTag("youtube_embed_container")) {
        AndroidView(
            factory = { webView },
            modifier = Modifier.fillMaxSize()
        )
    }
}

@Composable
internal fun AmarStudyCopyStatusCard(
    uiState: VideoPlayerUiState,
    onPlayInAmarStudy: () -> Unit,
    modifier: Modifier = Modifier
) {
    val strings = LocalAppStrings.current
    val copyStatus = uiState.telegramCopyStatus

    val statusText = when (copyStatus) {
        TelegramCopyStatus.PREPARING, TelegramCopyStatus.IDLE -> {
            val pct = uiState.telegramCopyProgressPercent
            if (pct != null) "${strings.amarStudyCopyPreparing} ($pct%)" else strings.amarStudyCopyPreparing
        }
        TelegramCopyStatus.STREAMABLE -> strings.amarStudyCopyStreamable
        TelegramCopyStatus.READY -> strings.amarStudyCopyReady
        TelegramCopyStatus.FAILED -> uiState.telegramCopyMessage ?: strings.amarStudyCopyUnavailable
    }

    val containerColor = when (copyStatus) {
        TelegramCopyStatus.READY -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        TelegramCopyStatus.FAILED -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
    }

    val contentColor = when (copyStatus) {
        TelegramCopyStatus.READY -> MaterialTheme.colorScheme.onPrimaryContainer
        TelegramCopyStatus.FAILED -> MaterialTheme.colorScheme.onErrorContainer
        else -> MaterialTheme.colorScheme.onSecondaryContainer
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("amarstudy_copy_status_banner"),
        shape = RoundedCornerShape(16.dp),
        color = containerColor,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                when (copyStatus) {
                    TelegramCopyStatus.READY, TelegramCopyStatus.STREAMABLE -> {
                        Icon(
                            imageVector = Icons.Rounded.CheckCircle,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    TelegramCopyStatus.FAILED -> {
                        Icon(
                            imageVector = Icons.Rounded.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    else -> {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = contentColor,
                    modifier = Modifier.weight(1f)
                )
            }

            Button(
                onClick = onPlayInAmarStudy,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("play_in_amarstudy_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Server 2",
                    fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

private fun buildOfficialYouTubeEmbedHtml(videoId: String, origin: String, startPositionMs: Long): String {
    val start = startPositionMs.coerceAtLeast(0L) / 1000L
    val safeVideoId = videoId.trim()
    val safeOrigin = Uri.encode(origin)
    // Official YouTube IFrame embed keeping official YouTube controls, branding, and attribution visible.
    return """
        <!DOCTYPE html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no">
          <style>
            html, body {
              margin: 0;
              padding: 0;
              width: 100%;
              height: 100%;
              background-color: #000000;
              overflow: hidden;
            }
            #yt-player {
              width: 100%;
              height: 100%;
              border: 0;
            }
          </style>
        </head>
        <body>
          <iframe
            id="yt-player"
            src="https://www.youtube-nocookie.com/embed/$safeVideoId?playsinline=1&rel=0&enablejsapi=1&origin=$safeOrigin&start=$start"
            allow="accelerometer; autoplay; clipboard-write; encrypted-media; gyroscope; picture-in-picture; fullscreen"
            allowfullscreen
            referrerpolicy="strict-origin-when-cross-origin">
          </iframe>
          <script src="https://www.youtube.com/iframe_api"></script>
          <script>
            function reportPosition(player, ended) {
              if (window.$JS_BRIDGE_NAME) {
                window.$JS_BRIDGE_NAME.onPosition(player.getCurrentTime(), player.getDuration(), ended);
              }
            }
            function onYouTubeIframeAPIReady() {
              try {
                new YT.Player('yt-player', {
                  events: {
                    onReady: function(event) {
                      window.$JS_BRIDGE_NAME?.onReady();
                      const observer = new IntersectionObserver(function(entries) {
                        if (entries[0].intersectionRatio > 0.5) {
                          observer.disconnect();
                          event.target.playVideo();
                        }
                      }, { threshold: [0.51] });
                      observer.observe(document.getElementById('yt-player'));
                      setInterval(function() {
                        if (event.target.getPlayerState() === 1) reportPosition(event.target, false);
                      }, 1000);
                    },
                    onStateChange: function(event) {
                      if (event.data === 0 || event.data === 2) reportPosition(event.target, event.data === 0);
                    },
                    onError: function(event) {
                      if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onPlayerError) {
                        window.$JS_BRIDGE_NAME.onPlayerError(event && typeof event.data === 'number' ? event.data : -1);
                      }
                    }
                  }
                });
              } catch (e) {
                if (window.$JS_BRIDGE_NAME && window.$JS_BRIDGE_NAME.onPlayerError) {
                  window.$JS_BRIDGE_NAME.onPlayerError(-1);
                }
              }
            }
          </script>
        </body>
        </html>
    """.trimIndent()
}

private const val JS_BRIDGE_NAME = "AmarYouTubeBridge"

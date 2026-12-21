package com.example.core.offline

import android.content.Context
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.util.UUID

internal suspend fun resolveOfflineServerOne(context: Context, videoId: String): String? {
    if (!Regex("[A-Za-z0-9_-]{11}").matches(videoId)) return null
    try {
        val processId = UUID.randomUUID().toString()
        val resolved = runInterruptible(Dispatchers.IO) {
            try {
                YoutubeDL.init(context)
                val request = YoutubeDLRequest("https://www.youtube.com/watch?v=$videoId")
                    .addOption("--ignore-config")
                    .addOption("--no-playlist")
                    .addOption("--no-cache-dir")
                    .addOption("--socket-timeout", 12)
                    .addOption("--retries", 0)
                    .addOption("--format", "best[ext=mp4][protocol=https][vcodec!=none][acodec!=none]")
                    .addOption("--get-url")
                YoutubeDL.execute(request, processId).out.trim()
            } finally {
                YoutubeDL.destroyProcessById(processId)
            }
        }
        val url = resolved.toHttpUrlOrNull() ?: return null
        return url.toString().takeIf {
            url.isHttps && url.port == 443 && url.username.isEmpty() && url.password.isEmpty() &&
                url.host.endsWith(".googlevideo.com") && url.encodedPath == "/videoplayback"
        }
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        return null
    }
}

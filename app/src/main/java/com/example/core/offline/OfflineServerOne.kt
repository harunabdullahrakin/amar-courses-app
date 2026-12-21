package com.example.core.offline

import android.content.Context
import android.util.AtomicFile
import android.util.Log
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID

private val extractorLock = Any()
private var initialized = false

private fun initializeOfflineExtractor(context: Context) = synchronized(extractorLock) {
    if (initialized) return@synchronized
    val replacement = try {
        context.assets.open("server_one_extractor.pyz")
    } catch (_: FileNotFoundException) {
        null
    }
    if (replacement != null) {
        val target = File(context.noBackupFilesDir, "youtubedl-android/yt-dlp/yt-dlp")
        val install = AtomicFile(target)
        replacement.use { source ->
            val destination = install.startWrite()
            try {
                source.copyTo(destination)
                install.finishWrite(destination)
            } catch (error: Exception) {
                install.failWrite(destination)
                throw error
            }
        }
    }
    YoutubeDL.init(context)
    initialized = true
}

internal suspend fun resolveOfflineServerOne(context: Context, videoId: String): String? {
    if (!Regex("[A-Za-z0-9_-]{11}").matches(videoId)) return null
    try {
        val processId = UUID.randomUUID().toString()
        val resolved = runInterruptible(Dispatchers.IO) {
            try {
                initializeOfflineExtractor(context)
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
        val url = resolved.toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.port == 443 && it.username.isEmpty() && it.password.isEmpty() &&
                it.host.endsWith(".googlevideo.com") && it.encodedPath == "/videoplayback"
        }
        if (url == null) Log.w("AmarOffline", "Server 1 did not return a supported media URL")
        return url?.toString()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (error: Exception) {
        val reason = error.message.orEmpty()
        val category = when {
            reason.contains("Requested format is not available", ignoreCase = true) -> "no compatible video format"
            reason.contains("HTTP Error", ignoreCase = true) -> "upstream HTTP error"
            reason.contains("timed out", ignoreCase = true) -> "connection timed out"
            else -> error.javaClass.simpleName
        }
        Log.w("AmarOffline", "Server 1 extraction failed: $category")
        return null
    }
}

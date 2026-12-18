package com.example.core.designsystem.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import com.example.core.security.SessionManager
import com.example.data.remote.AmarCoursesApiService
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException
import java.io.IOException

@Singleton
class LessonThumbnailLoader @Inject constructor(
    private val api: AmarCoursesApiService,
    private val sessions: SessionManager
) {
    private data class Cached(val bitmap: Bitmap, val savedAt: Long)
    private val cache = object : LruCache<Pair<String, Long>, Cached>(4 * 1024 * 1024) {
        override fun sizeOf(key: Pair<String, Long>, value: Cached): Int = value.bitmap.allocationByteCount
    }

    suspend fun image(id: Long): Bitmap? = withContext(Dispatchers.IO) {
        val account = sessions.loadSession()?.user?.id ?: return@withContext null
        val key = account to id
        cache.get(key)?.takeIf { SystemClock.elapsedRealtime() - it.savedAt < 60_000 }?.let { return@withContext it.bitmap }
        try {
            api.lessonThumbnail(id).use { body ->
                if (body.contentLength() !in 1L..524288L) return@use null
                val data = body.bytes()
                BitmapFactory.decodeByteArray(data, 0, data.size)?.also { cache.put(key, Cached(it, SystemClock.elapsedRealtime())) }
            }
        } catch (_: IOException) {
            null
        } catch (_: HttpException) {
            null
        }
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LessonThumbnailEntryPoint {
    fun lessonThumbnailLoader(): LessonThumbnailLoader
}

@Composable
fun LessonThumbnail(lessonId: Long?, modifier: Modifier = Modifier, placeholder: @Composable () -> Unit = {}) {
    val context = LocalContext.current.applicationContext
    val loader = remember(context) {
        runCatching {
            EntryPointAccessors.fromApplication(context, LessonThumbnailEntryPoint::class.java).lessonThumbnailLoader()
        }.getOrNull()
    }
    val bitmap by produceState<Bitmap?>(null, lessonId, loader) {
        value = null
        if (lessonId != null && lessonId > 0) value = loader?.image(lessonId)
    }
    val preview = bitmap
    if (preview == null) placeholder() else Image(preview.asImageBitmap(), null, modifier, contentScale = ContentScale.Crop)
}

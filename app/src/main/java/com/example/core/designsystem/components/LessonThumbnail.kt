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
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import retrofit2.HttpException

private const val MAX_THUMBNAIL_BYTES = 4 * 1024 * 1024 // 4 MB
private const val THUMBNAIL_TARGET_WIDTH = 720
private const val THUMBNAIL_TARGET_HEIGHT = 405
private const val THUMBNAIL_CACHE_TTL_MS = 180_000L

@Singleton
class LessonThumbnailLoader internal constructor(
    private val api: AmarCoursesApiService,
    private val accountIdProvider: suspend () -> String?
) {
    @Inject
    constructor(
        api: AmarCoursesApiService,
        sessions: SessionManager
    ) : this(
        api = api,
        accountIdProvider = { sessions.loadSession()?.user?.id }
    )

    private data class Cached(val bitmap: Bitmap, val savedAt: Long)
    private val cache = object : LruCache<Pair<String, Long>, Cached>(4 * 1024 * 1024) {
        override fun sizeOf(key: Pair<String, Long>, value: Cached): Int = value.bitmap.allocationByteCount
    }

    suspend fun image(id: Long): Bitmap? = withContext(Dispatchers.IO) {
        val account = accountIdProvider() ?: return@withContext null
        val key = account to id
        cache.get(key)?.takeIf {
            SystemClock.elapsedRealtime() - it.savedAt < THUMBNAIL_CACHE_TTL_MS
        }?.let { return@withContext it.bitmap }

        try {
            api.lessonThumbnail(id).use { body ->
                val declaredLength = body.contentLength()
                if (declaredLength == 0L || declaredLength > MAX_THUMBNAIL_BYTES) {
                    return@use null
                }
                val contentType = body.contentType()
                if (contentType != null &&
                    (contentType.type.equals("text", ignoreCase = true) ||
                        contentType.subtype.contains("json", ignoreCase = true))
                ) {
                    return@use null
                }
                val data = readBoundedBytes(body.byteStream(), MAX_THUMBNAIL_BYTES) ?: return@use null
                decodeScaledBitmap(data, THUMBNAIL_TARGET_WIDTH, THUMBNAIL_TARGET_HEIGHT)?.also { bitmap ->
                    cache.put(key, Cached(bitmap, SystemClock.elapsedRealtime()))
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            null
        } catch (_: HttpException) {
            null
        } catch (_: IllegalStateException) {
            null
        }
    }

    private fun readBoundedBytes(input: InputStream, maxBytes: Int): ByteArray? {
        val buffer = ByteArray(8 * 1024)
        val out = ByteArrayOutputStream()
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) return null
            out.write(buffer, 0, read)
        }
        return out.toByteArray().takeIf { it.isNotEmpty() }
    }

    private fun decodeScaledBitmap(data: ByteArray, reqWidth: Int, reqHeight: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(data, 0, data.size, bounds)
        val sampleSize = calculateInSampleSize(bounds, reqWidth, reqHeight)
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize
        }
        return BitmapFactory.decodeByteArray(data, 0, data.size, options)
    }

    private fun calculateInSampleSize(
        options: BitmapFactory.Options,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        val height = options.outHeight
        val width = options.outWidth
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            val halfHeight = height / 2
            val halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }
}

@EntryPoint
@InstallIn(SingletonComponent::class)
interface LessonThumbnailEntryPoint {
    fun lessonThumbnailLoader(): LessonThumbnailLoader
}

@Composable
fun LessonThumbnail(
    lessonId: Long?,
    modifier: Modifier = Modifier,
    contentDescription: String? = null,
    placeholder: @Composable () -> Unit = {}
) {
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
    if (preview == null) {
        placeholder()
    } else {
        Image(
            bitmap = preview.asImageBitmap(),
            contentDescription = contentDescription,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    }
}

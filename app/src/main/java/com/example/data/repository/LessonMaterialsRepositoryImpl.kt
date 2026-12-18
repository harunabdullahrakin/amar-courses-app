package com.example.data.repository

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.core.network.ApiConstants
import com.example.core.network.ApiOkHttpClient
import com.example.data.model.LessonMaterialsResponseDto
import com.example.data.model.isValidHttpsYouTubeUrl
import com.example.data.model.toDomain
import com.example.data.model.approvedEmbedVideoId
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.DownloadedSheetFile
import com.example.domain.model.LessonMaterialDocument
import com.example.domain.model.LessonMaterialsResult
import com.example.domain.model.SheetDownloadPhase
import com.example.domain.model.SheetDownloadState
import com.example.domain.model.lessonSheetStateKey
import com.example.domain.repository.LectureSheetOpener
import com.example.domain.repository.LessonMaterialsRepository
import com.squareup.moshi.Moshi
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Fetches lesson lecture sheets and optional admin YouTube links from
 * `GET /api/lessons/{lessonId}/materials`, and downloads authenticated lecture sheets
 * strictly from the configured Worker origin into an account-scoped cache folder.
 */
@Singleton
class WorkerLessonMaterialsRepository internal constructor(
    private val apiService: AmarCoursesApiService,
    private val workerHttpClient: OkHttpClient,
    private val moshi: Moshi,
    private val cacheRootDir: File,
    private val workerBaseUrl: String,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
) : LessonMaterialsRepository {

    @Inject
    constructor(
        apiService: AmarCoursesApiService,
        @ApiOkHttpClient apiOkHttpClient: OkHttpClient,
        moshi: Moshi,
        @ApplicationContext context: Context
    ) : this(
        apiService = apiService,
        workerHttpClient = apiOkHttpClient,
        moshi = moshi,
        cacheRootDir = File(context.cacheDir, LECTURE_SHEETS_DIR),
        workerBaseUrl = ApiConstants.BASE_URL,
        ioDispatcher = Dispatchers.IO
    )

    private val materialsResponseAdapter by lazy {
        moshi.adapter(LessonMaterialsResponseDto::class.java)
    }

    private val _sheetDownloads = MutableStateFlow<Map<String, SheetDownloadState>>(emptyMap())
    override val sheetDownloads: StateFlow<Map<String, SheetDownloadState>> = _sheetDownloads.asStateFlow()

    private val accountLock = Mutex()
    private val activeDownloadJobs = ConcurrentHashMap<String, Job>()

    @Volatile
    private var activeUserId: String? = null

    private val downloadClient: OkHttpClient by lazy {
        val baseUrl = workerBaseUrl.toHttpUrlOrNull()
        if (baseUrl == null) {
            workerHttpClient
        } else {
            workerHttpClient.newBuilder()
                .addNetworkInterceptor(
                    WorkerOriginOnlyNetworkInterceptor(
                        allowedHost = baseUrl.host,
                        allowedPort = baseUrl.port,
                        requireHttps = baseUrl.isHttps
                    )
                )
                .build()
        }
    }

    override suspend fun setActiveAccount(userId: String?) {
        val normalized = userId?.trim()?.takeIf { it.isNotEmpty() }
        accountLock.withLock {
            if (activeUserId != normalized || normalized == null) {
                val previous = activeUserId
                cancelActiveDownloadsLocked()
                _sheetDownloads.value = emptyMap()
                if (previous != null) {
                    deleteAccountCacheDir(previous)
                }
                if (normalized == null) {
                    deleteAllCacheDirs()
                }
                activeUserId = normalized
            }
        }
    }

    override suspend fun clearAccountData(userId: String?) {
        accountLock.withLock {
            cancelActiveDownloadsLocked()
            _sheetDownloads.value = emptyMap()
            val normalized = userId?.trim()?.takeIf { it.isNotEmpty() }
            if (normalized != null) {
                deleteAccountCacheDir(normalized)
            }
            val current = activeUserId
            if (current != null) {
                deleteAccountCacheDir(current)
            }
            deleteAllCacheDirs()
            activeUserId = null
        }
    }

    override fun cancelActiveDownloads() {
        activeDownloadJobs.values.forEach { it.cancel() }
        activeDownloadJobs.clear()
    }

    private fun cancelActiveDownloadsLocked() {
        activeDownloadJobs.values.forEach { it.cancel() }
        activeDownloadJobs.clear()
    }

    override suspend fun getYouTubeVideoId(lessonId: Long): String? {
        if (lessonId <= 0L) return null
        return try {
            val response = apiService.getYouTubePlayback(lessonId)
            if (response.isSuccessful) approvedEmbedVideoId(response.body()?.embedUrl) else null
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            null
        }
    }

    override suspend fun getLessonMaterials(
        lessonId: Long,
        isAdminUser: Boolean
    ): LessonMaterialsResult {
        if (lessonId <= 0L) return LessonMaterialsResult.Hidden("Invalid lesson ID.")

        val response = try {
            apiService.getLessonMaterials(lessonId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return LessonMaterialsResult.MaterialsUnavailable(
                message = "Unable to load lecture sheets. Check your connection and try again."
            )
        } catch (e: Exception) {
            return LessonMaterialsResult.MaterialsUnavailable(
                message = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Unable to load lecture sheets right now."
            )
        }

        val code = response.code()
        val body = response.body() ?: parseErrorBody(response.errorBody()?.string())

        return when (code) {
            200 -> {
                if (body == null) {
                    LessonMaterialsResult.Hidden()
                } else if (body.success == false && body.code.equals(CODE_MATERIALS_UNAVAILABLE, ignoreCase = true)) {
                    LessonMaterialsResult.MaterialsUnavailable(
                        message = body.error?.takeIf { it.isNotBlank() }
                            ?: body.message?.takeIf { it.isNotBlank() }
                            ?: DEFAULT_OUTAGE_MESSAGE,
                        code = body.code
                    )
                } else if (body.success == false) {
                    LessonMaterialsResult.MaterialsUnavailable(
                        message = body.error?.takeIf { it.isNotBlank() }
                            ?: body.message?.takeIf { it.isNotBlank() }
                            ?: DEFAULT_OUTAGE_MESSAGE,
                        code = body.code
                    )
                } else {
                    LessonMaterialsResult.Success(
                        body.toDomain(
                            lessonId = lessonId,
                            includeAdminYouTubeLinks = isAdminUser
                        )
                    )
                }
            }
            401 -> LessonMaterialsResult.SessionExpired
            403, 404 -> LessonMaterialsResult.Hidden(body?.error ?: body?.message)
            503 -> LessonMaterialsResult.MaterialsUnavailable(
                message = body?.error?.takeIf { it.isNotBlank() }
                    ?: body?.message?.takeIf { it.isNotBlank() }
                    ?: DEFAULT_OUTAGE_MESSAGE,
                code = body?.code ?: CODE_MATERIALS_UNAVAILABLE
            )
            in 500..599 -> LessonMaterialsResult.MaterialsUnavailable(
                message = body?.error?.takeIf { it.isNotBlank() }
                    ?: body?.message?.takeIf { it.isNotBlank() }
                    ?: DEFAULT_OUTAGE_MESSAGE,
                code = body?.code
            )
            else -> LessonMaterialsResult.MaterialsUnavailable(
                message = body?.error?.takeIf { it.isNotBlank() }
                    ?: body?.message?.takeIf { it.isNotBlank() }
                    ?: "Unable to load lecture sheets (HTTP $code).",
                code = body?.code
            )
        }
    }

    override suspend fun downloadLectureSheet(
        document: LessonMaterialDocument
    ): Result<DownloadedSheetFile> {
        val stateKey = lessonSheetStateKey(document.lessonId, document.id)
        val currentJob = currentCoroutineContext()[Job]
        if (currentJob != null) {
            activeDownloadJobs[stateKey] = currentJob
        }

        val resolvedUrl = resolveWorkerDownloadUrl(document.downloadPath, workerBaseUrl)
        if (resolvedUrl == null) {
            val message = "Invalid or untrusted download path for this lecture sheet."
            updateDownloadState(
                SheetDownloadState(
                    key = stateKey,
                    lessonId = document.lessonId,
                    documentId = document.id,
                    phase = SheetDownloadPhase.FAILED,
                    errorMessage = message
                )
            )
            activeDownloadJobs.remove(stateKey, currentJob)
            return Result.failure(IllegalArgumentException(message))
        }

        val accountScopeSnapshot = activeUserId ?: ANONYMOUS_SCOPE

        updateDownloadState(
            SheetDownloadState(
                key = stateKey,
                lessonId = document.lessonId,
                documentId = document.id,
                phase = SheetDownloadPhase.DOWNLOADING,
                downloadedBytes = 0L,
                totalBytes = document.sizeBytes
            )
        )

        return withContext(ioDispatcher) {
            var tempPartFile: File? = null
            try {
                val request = Request.Builder().url(resolvedUrl).get().build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        val message = when (response.code) {
                            401 -> "Session expired. Sign in again to open lecture sheets."
                            403 -> "You do not have access to download this sheet."
                            503 -> DEFAULT_OUTAGE_MESSAGE
                            else -> "Download failed (HTTP ${response.code})."
                        }
                        updateDownloadStateForAccount(
                            accountScopeSnapshot,
                            SheetDownloadState(
                                key = stateKey,
                                lessonId = document.lessonId,
                                documentId = document.id,
                                phase = SheetDownloadPhase.FAILED,
                                errorMessage = message
                            )
                        )
                        return@withContext Result.failure(IOException(message))
                    }

                    val body = response.body
                        ?: run {
                            val msg = "Downloaded file was empty."
                            updateDownloadStateForAccount(
                                accountScopeSnapshot,
                                SheetDownloadState(
                                    key = stateKey,
                                    lessonId = document.lessonId,
                                    documentId = document.id,
                                    phase = SheetDownloadPhase.FAILED,
                                    errorMessage = msg
                                )
                            )
                            return@withContext Result.failure(IOException(msg))
                        }

                    val headerMime = response.header("Content-Type")
                        ?.substringBefore(';')
                        ?.trim()
                        ?.lowercase(Locale.US)
                        ?.takeIf { it.isNotEmpty() }
                    val contentDisposition = response.header("Content-Disposition")
                    val targetFileName = buildSafeSheetFileName(
                        document = document,
                        resolvedUrl = resolvedUrl,
                        contentDisposition = contentDisposition,
                        responseMimeType = headerMime
                    )
                    val resolvedMime = resolveMimeType(
                        headerMime = headerMime,
                        documentMime = document.mimeType,
                        fileName = targetFileName
                    )

                    val lessonDir = File(
                        File(cacheRootDir, accountFolderName(accountScopeSnapshot)),
                        "lesson_${document.lessonId}"
                    )
                    if (!lessonDir.exists() && !lessonDir.mkdirs() && !lessonDir.exists()) {
                        throw IOException("Unable to create local cache folder for lecture sheets.")
                    }

                    val finalFile = File(lessonDir, targetFileName)
                    val partFile = File(lessonDir, "$targetFileName.part")
                    tempPartFile = partFile
                    if (partFile.exists()) {
                        partFile.delete()
                    }

                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: document.sizeBytes
                    var downloadedBytes = 0L
                    var lastEmittedBytes = 0L

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
                            while (true) {
                                if (!currentCoroutineContext().isActive) {
                                    throw CancellationException("Download cancelled")
                                }
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                downloadedBytes += read
                                if (downloadedBytes - lastEmittedBytes >= PROGRESS_EMIT_STEP_BYTES) {
                                    lastEmittedBytes = downloadedBytes
                                    updateDownloadStateForAccount(
                                        accountScopeSnapshot,
                                        SheetDownloadState(
                                            key = stateKey,
                                            lessonId = document.lessonId,
                                            documentId = document.id,
                                            phase = SheetDownloadPhase.DOWNLOADING,
                                            downloadedBytes = downloadedBytes,
                                            totalBytes = totalBytes
                                        )
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    accountLock.withLock {
                        if (!currentCoroutineContext().isActive ||
                            !isSameAccountScope(accountScopeSnapshot)
                        ) {
                            partFile.delete()
                            throw CancellationException("Account changed during lecture sheet download.")
                        }

                        if (finalFile.exists()) {
                            finalFile.delete()
                        }
                        if (!partFile.renameTo(finalFile)) {
                            partFile.copyTo(finalFile, overwrite = true)
                            partFile.delete()
                        }

                        updateDownloadState(
                            SheetDownloadState(
                                key = stateKey,
                                lessonId = document.lessonId,
                                documentId = document.id,
                                phase = SheetDownloadPhase.READY,
                                downloadedBytes = downloadedBytes,
                                totalBytes = totalBytes ?: downloadedBytes,
                                localFilePath = finalFile.absolutePath,
                                resolvedMimeType = resolvedMime
                            )
                        )
                    }

                    Result.success(
                        DownloadedSheetFile(
                            filePath = finalFile.absolutePath,
                            fileName = finalFile.name,
                            mimeType = resolvedMime
                        )
                    )
                }
            } catch (e: CancellationException) {
                tempPartFile?.delete()
                _sheetDownloads.update { it - stateKey }
                throw e
            } catch (e: Exception) {
                tempPartFile?.delete()
                val msg = e.localizedMessage?.takeIf { it.isNotBlank() }
                    ?: "Failed to download lecture sheet. Tap Retry."
                updateDownloadStateForAccount(
                    accountScopeSnapshot,
                    SheetDownloadState(
                        key = stateKey,
                        lessonId = document.lessonId,
                        documentId = document.id,
                        phase = SheetDownloadPhase.FAILED,
                        errorMessage = msg
                    )
                )
                Result.failure(e)
            } finally {
                if (currentJob != null) {
                    activeDownloadJobs.remove(stateKey, currentJob)
                }
            }
        }
    }

    private fun isSameAccountScope(accountScopeSnapshot: String): Boolean =
        (activeUserId ?: ANONYMOUS_SCOPE) == accountScopeSnapshot

    private fun updateDownloadStateForAccount(
        accountScopeSnapshot: String,
        state: SheetDownloadState
    ) {
        if (isSameAccountScope(accountScopeSnapshot)) {
            updateDownloadState(state)
        }
    }

    private fun updateDownloadState(state: SheetDownloadState) {
        _sheetDownloads.update { current -> current + (state.key to state) }
    }

    private fun parseErrorBody(raw: String?): LessonMaterialsResponseDto? {
        if (raw.isNullOrBlank()) return null
        return runCatching { materialsResponseAdapter.fromJson(raw) }.getOrNull()
    }

    private fun deleteAccountCacheDir(userId: String) {
        val dir = File(cacheRootDir, accountFolderName(userId))
        if (dir.exists()) {
            dir.deleteRecursively()
        }
    }

    private fun deleteAllCacheDirs() {
        if (cacheRootDir.exists()) {
            cacheRootDir.deleteRecursively()
        }
    }

    companion object {
        const val LECTURE_SHEETS_DIR = "lecture_sheets"
        private const val CODE_MATERIALS_UNAVAILABLE = "MATERIALS_UNAVAILABLE"
        private const val DEFAULT_OUTAGE_MESSAGE =
            "Lecture sheets are temporarily unavailable. Tap Retry to check again."
        private const val ANONYMOUS_SCOPE = "signed_out"
        private const val PROGRESS_EMIT_STEP_BYTES = 16 * 1024L

        fun resolveWorkerDownloadUrl(
            downloadPath: String,
            workerBaseUrl: String = ApiConstants.BASE_URL
        ): HttpUrl? {
            val trimmed = downloadPath.trim()
            if (trimmed.isEmpty()) return null
            val baseHttpUrl = workerBaseUrl.toHttpUrlOrNull() ?: return null
            if (trimmed.startsWith("//")) return null

            val resolved = if (trimmed.contains("://")) {
                trimmed.toHttpUrlOrNull() ?: return null
            } else {
                baseHttpUrl.resolve(trimmed) ?: return null
            }

            if (baseHttpUrl.isHttps && !resolved.isHttps) return null
            if (!resolved.scheme.equals(baseHttpUrl.scheme, ignoreCase = true)) return null
            if (!resolved.host.equals(baseHttpUrl.host, ignoreCase = true)) return null
            if (resolved.port != baseHttpUrl.port) return null
            if (resolved.username.isNotEmpty() || resolved.password.isNotEmpty()) return null
            return resolved
        }

        fun buildSafeSheetFileName(
            document: LessonMaterialDocument,
            resolvedUrl: HttpUrl,
            contentDisposition: String?,
            responseMimeType: String?
        ): String {
            val dispositionName = extractContentDispositionFilename(contentDisposition)
            val urlFileName = resolvedUrl.pathSegments.lastOrNull()?.takeIf { it.isNotBlank() }

            val ext = listOfNotNull(
                extractValidExtension(dispositionName),
                extractValidExtension(urlFileName),
                extractValidExtension(document.title),
                extensionForMimeType(responseMimeType),
                extensionForMimeType(document.mimeType)
            ).firstOrNull()

            val rawBaseName = (dispositionName ?: document.title)
                .substringBeforeLast('.', missingDelimiterValue = dispositionName ?: document.title)
                .ifBlank { "lecture_sheet" }
            val safeTitle = sanitizeFileSegment(rawBaseName, maxLength = 48)
                .ifBlank { "lecture_sheet" }
            val safeId = sanitizeFileSegment(document.id, maxLength = 24)
                .ifBlank { "sheet" }

            return if (!ext.isNullOrBlank()) {
                "${safeTitle}_${safeId}.${ext}"
            } else {
                "${safeTitle}_${safeId}"
            }
        }

        fun extractContentDispositionFilename(header: String?): String? {
            if (header.isNullOrBlank()) return null
            val utf8Match = Regex("""filename\*\s*=\s*(?:UTF-8''|utf-8'')([^;]+)""")
                .find(header)?.groupValues?.getOrNull(1)
            val raw = utf8Match
                ?: Regex("""filename\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
                    .find(header)?.groupValues?.getOrNull(1)
                ?: Regex("""filename\s*=\s*([^;\s]+)""", RegexOption.IGNORE_CASE)
                    .find(header)?.groupValues?.getOrNull(1)
            return raw
                ?.let { runCatching { Uri.decode(it) }.getOrDefault(it) }
                ?.substringAfterLast('/')
                ?.substringAfterLast('\\')
                ?.trim()
                ?.takeIf { it.isNotEmpty() }
        }

        fun extractValidExtension(name: String?): String? {
            val clean = name?.trim()?.substringBefore('?')?.substringBefore('#') ?: return null
            val dot = clean.lastIndexOf('.')
            if (dot <= 0 || dot >= clean.length - 1) return null
            val candidate = clean.substring(dot + 1).lowercase(Locale.US)
            return candidate.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) }
        }

        fun extensionForMimeType(mimeType: String?): String? {
            val normalized = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.US)
                ?.takeIf { it.isNotEmpty() && it != "application/octet-stream" }
                ?: return null
            return MIME_TO_EXT[normalized]
                ?: runCatching { MimeTypeMap.getSingleton().getExtensionFromMimeType(normalized) }
                    .getOrNull()
                    ?.lowercase(Locale.US)
                    ?.takeIf { it.matches(Regex("[a-z0-9]{1,8}")) }
        }

        fun resolveMimeType(
            headerMime: String?,
            documentMime: String?,
            fileName: String
        ): String {
            val cleanHeader = headerMime?.substringBefore(';')?.trim()?.lowercase(Locale.US)
                ?.takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            if (cleanHeader != null) return cleanHeader

            val cleanDoc = documentMime?.substringBefore(';')?.trim()?.lowercase(Locale.US)
                ?.takeIf { it.isNotEmpty() && it != "application/octet-stream" }
            if (cleanDoc != null) return cleanDoc

            val ext = extractValidExtension(fileName)
            if (ext != null) {
                EXT_TO_MIME[ext]?.let { return it }
                runCatching { MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) }
                    .getOrNull()
                    ?.takeIf { it.isNotBlank() }
                    ?.let { return it }
            }
            return "*/*"
        }

        fun formatMimeLabel(mimeType: String?): String? {
            val clean = mimeType?.substringBefore(';')?.trim()?.lowercase(Locale.US)
                ?.takeIf { it.isNotEmpty() } ?: return null
            return when (clean) {
                "application/pdf" -> "PDF"
                "application/msword",
                "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "Word (DOCX)"
                "application/vnd.ms-powerpoint",
                "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "PowerPoint"
                "application/vnd.ms-excel",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "Excel"
                "text/plain" -> "Text"
                "text/markdown" -> "Markdown"
                "text/csv" -> "CSV"
                "image/png" -> "PNG Image"
                "image/jpeg", "image/jpg" -> "JPEG Image"
                "image/webp" -> "WebP Image"
                "application/zip" -> "ZIP Archive"
                else -> clean.substringAfter('/').uppercase(Locale.US).takeIf { it.isNotBlank() }
            }
        }

        private fun sanitizeFileSegment(raw: String, maxLength: Int): String {
            return raw.replace(Regex("[^a-zA-Z0-9_-]+"), "_")
                .trim('_')
                .take(maxLength)
        }

        private fun accountFolderName(userId: String): String {
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(userId.toByteArray(Charsets.UTF_8))
            return "acct_" + digest.take(8).joinToString("") { "%02x".format(it) }
        }

        private val MIME_TO_EXT = mapOf(
            "application/pdf" to "pdf",
            "text/plain" to "txt",
            "text/markdown" to "md",
            "text/csv" to "csv",
            "text/html" to "html",
            "application/json" to "json",
            "image/png" to "png",
            "image/jpeg" to "jpg",
            "image/jpg" to "jpg",
            "image/webp" to "webp",
            "image/gif" to "gif",
            "application/msword" to "doc",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document" to "docx",
            "application/vnd.ms-powerpoint" to "ppt",
            "application/vnd.openxmlformats-officedocument.presentationml.presentation" to "pptx",
            "application/vnd.ms-excel" to "xls",
            "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" to "xlsx",
            "application/zip" to "zip"
        )

        private val EXT_TO_MIME = MIME_TO_EXT.entries.associate { (k, v) -> v to k }
    }
}

/**
 * Network-level safeguard for sheet downloads so redirects off the Worker origin never
 * receive the Worker session Bearer token.
 */
private class WorkerOriginOnlyNetworkInterceptor(
    private val allowedHost: String,
    private val allowedPort: Int,
    private val requireHttps: Boolean
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): okhttp3.Response {
        val request = chain.request()
        val url = request.url
        val isApprovedOrigin = (!requireHttps || url.isHttps) &&
            url.host.equals(allowedHost, ignoreCase = true) &&
            url.port == allowedPort &&
            url.username.isEmpty() &&
            url.password.isEmpty()

        return if (!isApprovedOrigin && request.header(ApiConstants.HEADER_AUTHORIZATION) != null) {
            chain.proceed(
                request.newBuilder()
                    .removeHeader(ApiConstants.HEADER_AUTHORIZATION)
                    .build()
            )
        } else {
            chain.proceed(request)
        }
    }
}

@Singleton
class AndroidLectureSheetOpener @Inject constructor(
    @ApplicationContext private val context: Context
) : LectureSheetOpener {

    override fun openDownloadedSheet(file: File, mimeType: String?): Boolean {
        if (!file.exists()) return false
        return try {
            val authority = "${context.packageName}.update.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, file)
            val resolvedMime = WorkerLessonMaterialsRepository.resolveMimeType(
                headerMime = null,
                documentMime = mimeType,
                fileName = file.name
            )
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, resolvedMime)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }

    override fun openYouTubeUrl(url: String): Boolean {
        if (!isValidHttpsYouTubeUrl(url)) return false
        return try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url.trim())).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        } catch (_: ActivityNotFoundException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}

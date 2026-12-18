package com.example.data.repository

import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.network.ApiConstants
import com.example.core.network.MediaAuthHeaderStore
import com.example.core.network.MediaOkHttpClient
import com.example.core.network.safeApiCall
import com.example.data.local.BookmarksDataStore
import com.example.data.local.CatalogCacheDataStore
import com.example.data.local.InMemoryCatalogCache
import com.example.data.local.InMemoryLessonBookmarksStore
import com.example.data.local.LocalCatalogCache
import com.example.data.local.LocalLessonBookmarksStore
import com.example.data.local.LocalWatchProgressStore
import com.example.data.local.PlaybackProgressDataStore
import com.example.data.local.SyncedLessonBookmarksDataStore
import com.example.data.local.UserPreferencesDataStore
import com.example.data.model.BookmarkLessonRequestDto
import com.example.data.model.LessonPlayResponseDto
import com.example.data.model.MediaUploadStatusDto
import com.example.data.model.WatchProgressRequestDto
import com.example.data.model.toDomain
import com.example.data.model.toDomainOrNull
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.CatalogStructure
import com.example.domain.model.Chapter
import com.example.domain.model.CourseLessonsPage
import com.example.domain.model.CourseStructure
import com.example.domain.model.LessonBookmark
import com.example.domain.model.MediaUploadStatus
import com.example.domain.model.PlaybackAuthorizationResult
import com.example.domain.model.PlaybackMedia
import com.example.domain.model.ProviderCategory
import com.example.domain.model.Subject
import com.example.domain.model.SubjectOutlineResult
import com.example.domain.model.VideoLesson
import com.example.domain.model.WatchProgress
import com.example.domain.model.buildSubjectContentTree
import com.example.domain.repository.BookmarkRepository
import com.example.domain.repository.CurriculumRepository
import com.example.domain.repository.LessonBookmarkRepository
import com.example.domain.repository.PlaybackRepository
import com.example.domain.repository.UserPreferencesRepository
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

/**
 * Live Cloudflare Worker curriculum & providers repository.
 * Uses Kotlin Long IDs for all real provider, course, subject, chapter, and lesson records.
 */
@Singleton
class LiveCurriculumRepositoryImpl internal constructor(
    private val apiService: AmarCoursesApiService,
    private val localCatalogCache: LocalCatalogCache = InMemoryCatalogCache()
) : CurriculumRepository {

    @Inject
    constructor(
        apiService: AmarCoursesApiService,
        catalogCacheDataStore: CatalogCacheDataStore
    ) : this(
        apiService = apiService,
        localCatalogCache = catalogCacheDataStore as LocalCatalogCache
    )

    override suspend fun getCatalogStructure(): AppResult<CatalogStructure> {
        return when (val result = safeApiCall { apiService.getCatalogStructure() }) {
            is AppResult.Success -> {
                val structure = result.data.toDomain()
                localCatalogCache.save(structure)
                AppResult.Success(structure)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getCachedCatalogStructure(): CatalogStructure? =
        localCatalogCache.read()

    override suspend fun saveCatalogStructure(structure: CatalogStructure) {
        localCatalogCache.save(structure)
    }

    override suspend fun getCourseStructure(courseId: Long): AppResult<CourseStructure> {
        return when (val result = safeApiCall { apiService.getCourseStructure(courseId) }) {
            is AppResult.Success -> AppResult.Success(result.data.toDomain(fallbackCourseId = courseId))
            is AppResult.Error -> result
        }
    }

    override suspend fun getCourseLessons(
        courseId: Long,
        offset: Int,
        unassignedOnly: Boolean
    ): AppResult<CourseLessonsPage> {
        val unassignedQuery = if (unassignedOnly) 1 else null
        return when (
            val result = safeApiCall {
                apiService.getCourseLessons(
                    courseId = courseId,
                    offset = offset.coerceAtLeast(0),
                    unassigned = unassignedQuery
                )
            }
        ) {
            is AppResult.Success -> AppResult.Success(
                result.data.toDomain(
                    fallbackCourseId = courseId,
                    requestedOffset = offset.coerceAtLeast(0)
                )
            )
            is AppResult.Error -> result
        }
    }

    override suspend fun getProviders(): AppResult<List<ProviderCategory>> {
        return when (val result = safeApiCall { apiService.getProviders() }) {
            is AppResult.Success -> {
                val list = result.data.providers.orEmpty()
                    .mapIndexed { idx, dto -> dto.toDomain(idx) }
                AppResult.Success(list)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getCourseSubjects(courseId: Long): AppResult<List<Subject>> {
        return when (val result = safeApiCall { apiService.getCourseSubjects(courseId) }) {
            is AppResult.Success -> {
                val list = result.data.subjects.orEmpty()
                    .map { it.toDomain(fallbackCourseId = courseId) }
                AppResult.Success(list)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getSubjectChapters(subjectId: Long): AppResult<List<Chapter>> {
        return when (val result = safeApiCall { apiService.getSubjectChapters(subjectId) }) {
            is AppResult.Success -> {
                val list = result.data.chapters.orEmpty()
                    .map { it.toDomain(fallbackSubjectId = subjectId) }
                AppResult.Success(list)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getSubjectOutline(subjectId: Long): AppResult<SubjectOutlineResult> {
        return when (val result = safeApiCall { apiService.getSubjectChapters(subjectId) }) {
            is AppResult.Success -> {
                val payload = result.data
                val hasOutlineField = payload.outline != null
                val outlineTree = payload.outline.orEmpty().mapIndexedNotNull { idx, node ->
                    node.toDomain(fallbackSubjectId = subjectId, parentPathKey = "", index = idx)
                }
                val chaptersList = payload.chapters.orEmpty()
                    .map { it.toDomain(fallbackSubjectId = subjectId) }
                val resolvedTree = if (hasOutlineField) {
                    outlineTree
                } else {
                    buildSubjectContentTree(chaptersList)
                }
                AppResult.Success(
                    SubjectOutlineResult(
                        tree = resolvedTree,
                        chapters = chaptersList,
                        hasOutline = hasOutlineField
                    )
                )
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getChapterLessons(chapterId: Long, courseId: Long): AppResult<List<VideoLesson>> {
        return when (val result = safeApiCall { apiService.getChapterLessons(chapterId) }) {
            is AppResult.Success -> {
                val list = result.data.lessons.orEmpty()
                    .map { it.toDomain(fallbackCourseId = courseId, fallbackChapterId = chapterId) }
                AppResult.Success(list)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getLessonDetail(
        lessonId: Long,
        fallbackCourseId: Long,
        fallbackChapterId: Long
    ): AppResult<VideoLesson> {
        return when (val result = safeApiCall { apiService.getLessonDetail(lessonId) }) {
            is AppResult.Success -> {
                val dto = result.data.lesson
                if (dto != null) {
                    AppResult.Success(
                        dto.toDomain(
                            fallbackCourseId = fallbackCourseId,
                            fallbackChapterId = fallbackChapterId,
                            extraDocuments = result.data.documents,
                            overrideNextLesson = result.data.nextLesson
                        ).copy(playlist = result.data.playlist.orEmpty().mapNotNull { it.toDomainOrNull() })
                    )
                } else {
                    AppResult.Error(
                        message = "Lesson details were unavailable.",
                        kind = ErrorKind.NOT_FOUND,
                        httpCode = 404
                    )
                }
            }
            is AppResult.Error -> result
        }
    }
}

/**
 * Synced lesson bookmarks backed by GET/POST /api/bookmarks and DELETE /api/bookmarks/{lessonId}.
 * Strictly uses real Long lesson IDs and never accepts or uploads local course favorites.
 */
@Singleton
class SyncedLessonBookmarkRepositoryImpl internal constructor(
    private val apiService: AmarCoursesApiService,
    private val localStore: LocalLessonBookmarksStore = InMemoryLessonBookmarksStore()
) : LessonBookmarkRepository {

    @Inject
    constructor(
        apiService: AmarCoursesApiService,
        localStore: SyncedLessonBookmarksDataStore
    ) : this(
        apiService = apiService,
        localStore = localStore as LocalLessonBookmarksStore
    )

    private val _lessonBookmarks = MutableStateFlow<List<LessonBookmark>>(emptyList())
    override val lessonBookmarks: StateFlow<List<LessonBookmark>> = _lessonBookmarks.asStateFlow()

    private val _bookmarkedLessonIds = MutableStateFlow<Set<Long>>(emptySet())
    override val bookmarkedLessonIds: StateFlow<Set<Long>> = _bookmarkedLessonIds.asStateFlow()

    private var hydratedFromDisk = false

    override suspend fun hydrateLocalCache() {
        if (hydratedFromDisk) return
        val cached = localStore.read().filter { it.lessonId > 0L }.distinctBy { it.lessonId }
        hydratedFromDisk = true
        if (_lessonBookmarks.value.isEmpty() && cached.isNotEmpty()) {
            _lessonBookmarks.value = cached
            _bookmarkedLessonIds.value = cached.map { it.lessonId }.toSet()
        }
    }

    override suspend fun refreshLessonBookmarks(): AppResult<List<LessonBookmark>> {
        hydrateLocalCache()
        return when (val result = safeApiCall { apiService.getLessonBookmarks() }) {
            is AppResult.Success -> {
                val payload = result.data
                if (payload.success == false) {
                    return AppResult.Error(
                        message = payload.error?.takeIf { it.isNotBlank() }
                            ?: payload.message?.takeIf { it.isNotBlank() }
                            ?: "Unable to load lesson bookmarks.",
                        kind = ErrorKind.UNKNOWN
                    )
                }

                val rawItems = payload.resolvedBookmarks()
                val mapped = ArrayList<LessonBookmark>(rawItems.size)
                for ((index, dto) in rawItems.withIndex()) {
                    val domainItem = dto.toDomainOrNull()
                    if (domainItem == null) {
                        return AppResult.Error(
                            message = "Unable to load lesson bookmarks: bookmark item #${index + 1} is missing a valid lesson ID.",
                            kind = ErrorKind.UNKNOWN
                        )
                    }
                    mapped += domainItem
                }

                val deduped = mapped.distinctBy { it.lessonId }
                _lessonBookmarks.value = deduped
                _bookmarkedLessonIds.value = deduped.map { it.lessonId }.toSet()
                localStore.save(deduped)
                AppResult.Success(deduped)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun toggleLessonBookmark(
        lessonId: Long,
        lessonTitle: String,
        courseId: Long?,
        courseTitle: String,
        chapterId: Long?
    ): AppResult<Boolean> {
        if (lessonId <= 0L) {
            return AppResult.Error("Preview items cannot be synced to lesson bookmarks.", ErrorKind.UNKNOWN)
        }
        hydrateLocalCache()
        val alreadyBookmarked = lessonId in _bookmarkedLessonIds.value
        return if (alreadyBookmarked) {
            when (val res = removeLessonBookmark(lessonId)) {
                is AppResult.Success -> AppResult.Success(false)
                is AppResult.Error -> res
            }
        } else {
            when (
                val res = safeApiCall {
                    apiService.addLessonBookmark(BookmarkLessonRequestDto(lessonId = lessonId))
                }
            ) {
                is AppResult.Success -> {
                    if (res.data.success == false) {
                        return AppResult.Error(
                            message = res.data.error?.takeIf { it.isNotBlank() }
                                ?: res.data.message?.takeIf { it.isNotBlank() }
                                ?: "Unable to bookmark this lesson.",
                            kind = ErrorKind.UNKNOWN
                        )
                    }
                    val updatedList = buildList {
                        val existing = _lessonBookmarks.value
                        val newEntry = LessonBookmark(
                            lessonId = lessonId,
                            courseId = courseId?.takeIf { it > 0L },
                            chapterId = chapterId?.takeIf { it > 0L },
                            lessonTitle = lessonTitle.ifBlank { "Lesson #$lessonId" },
                            courseTitle = courseTitle
                        )
                        add(newEntry)
                        addAll(existing.filterNot { it.lessonId == lessonId })
                    }
                    _lessonBookmarks.value = updatedList
                    _bookmarkedLessonIds.value = updatedList.map { it.lessonId }.toSet()
                    localStore.save(updatedList)
                    AppResult.Success(true)
                }
                is AppResult.Error -> res
            }
        }
    }

    override suspend fun removeLessonBookmark(lessonId: Long): AppResult<Unit> {
        if (lessonId <= 0L) return AppResult.Success(Unit)
        hydrateLocalCache()
        return when (val res = safeApiCall { apiService.removeLessonBookmark(lessonId) }) {
            is AppResult.Success -> {
                if (res.data.success == false) {
                    return AppResult.Error(
                        message = res.data.error?.takeIf { it.isNotBlank() }
                            ?: res.data.message?.takeIf { it.isNotBlank() }
                            ?: "Unable to remove lesson bookmark.",
                        kind = ErrorKind.UNKNOWN
                    )
                }
                val updatedList = _lessonBookmarks.value.filterNot { it.lessonId == lessonId }
                _lessonBookmarks.value = updatedList
                _bookmarkedLessonIds.value = updatedList.map { it.lessonId }.toSet()
                localStore.save(updatedList)
                AppResult.Success(Unit)
            }
            is AppResult.Error -> res
        }
    }

    override suspend fun clearLocalCache() {
        hydratedFromDisk = false
        _lessonBookmarks.value = emptyList()
        _bookmarkedLessonIds.value = emptySet()
        localStore.clear()
    }
}

/**
 * Playback repository wired for authorized Worker/X96 playback (POST /api/lessons/{lessonId}/play),
 * synced watch progress (POST /api/progress & GET /api/continue-watching), and explicitly labeled
 * sample preview streams (never substituted for real lessons).
 */
@Singleton
class AuthorizedPlaybackRepositoryImpl internal constructor(
    private val apiService: AmarCoursesApiService,
    private val progressDataStore: LocalWatchProgressStore,
    private val mediaAuthHeaderStore: MediaAuthHeaderStore,
    private val mediaOkHttpClient: OkHttpClient,
    private val moshi: Moshi
) : PlaybackRepository {

    @Inject
    constructor(
        apiService: AmarCoursesApiService,
        progressDataStore: PlaybackProgressDataStore,
        mediaAuthHeaderStore: MediaAuthHeaderStore,
        @MediaOkHttpClient mediaOkHttpClient: OkHttpClient,
        moshi: Moshi
    ) : this(
        apiService = apiService,
        progressDataStore = progressDataStore as LocalWatchProgressStore,
        mediaAuthHeaderStore = mediaAuthHeaderStore,
        mediaOkHttpClient = mediaOkHttpClient,
        moshi = moshi
    )

    private val playResponseAdapter by lazy { moshi.adapter(LessonPlayResponseDto::class.java) }
    private val uploadStatusAdapter by lazy { moshi.adapter(MediaUploadStatusDto::class.java) }

    override suspend fun requestAuthorizedPlayback(
        lessonId: Long,
        lessonTitle: String,
        courseTitle: String,
        generation: Int
    ): PlaybackAuthorizationResult = requestServerPlayback(lessonId, lessonTitle, courseTitle, generation, null)

    override suspend fun requestServerPlayback(
        lessonId: Long, lessonTitle: String, courseTitle: String, generation: Int, mode: String?
    ): PlaybackAuthorizationResult {
        if (lessonId <= 0L) {
            return PlaybackAuthorizationResult.Unavailable("Invalid lesson ID.")
        }

        val response = try {
            apiService.requestLessonPlayback(lessonId, mode)
        } catch (e: CancellationException) {
            throw e
        } catch (e: IOException) {
            return PlaybackAuthorizationResult.NetworkError(
                "Network error while requesting playback authorization. Please check your connection."
            )
        } catch (e: Exception) {
            return PlaybackAuthorizationResult.NetworkError(
                e.localizedMessage ?: "Failed to authorize playback."
            )
        }

        val code = response.code()
        val body = response.body() ?: parseErrorBody(response.errorBody()?.string())

        return when (code) {
            200 -> {
                val normalizedStatus = body?.status?.trim()?.lowercase(Locale.US)
                if (normalizedStatus == "failed") {
                    mediaAuthHeaderStore.clear()
                    return PlaybackAuthorizationResult.Failed(
                        body.error?.takeIf { it.isNotBlank() }
                            ?: body.message?.takeIf { it.isNotBlank() }
                            ?: "Video preparation failed. Tap Retry to try again."
                    )
                }

                val streamUrl = body?.url?.trim().orEmpty()
                val url = streamUrl.toHttpUrlOrNull()
                val authorization = body?.headers?.entries?.firstOrNull {
                    it.key.equals(ApiConstants.HEADER_AUTHORIZATION, ignoreCase = true)
                }?.value
                if (url == null || !url.isHttps || url.host != ApiConstants.MEDIA_HOST || url.port != 443 ||
                    url.username.isNotEmpty() || url.password.isNotEmpty() ||
                    authorization == null || !authorization.startsWith(ApiConstants.BEARER_PREFIX) ||
                    authorization.length <= ApiConstants.BEARER_PREFIX.length
                ) {
                    mediaAuthHeaderStore.clear()
                    PlaybackAuthorizationResult.Unavailable(
                        body?.error ?: body?.message ?: "Invalid stream URL or playback authorization."
                    )
                } else {
                    val headers = mapOf(ApiConstants.HEADER_AUTHORIZATION to authorization)
                    val accepted = mediaAuthHeaderStore.updateFromAuthorizedStream(
                        streamUrl = streamUrl,
                        headers = headers,
                        expiresAt = body.expiresAt
                    )
                    if (!accepted) {
                        PlaybackAuthorizationResult.Unavailable(
                            "Playback stream must use an approved HTTPS media URL."
                        )
                    } else {
                        val isHls = streamUrl.lowercase(Locale.US).contains(".m3u8")
                        val playbackStatus = normalizedStatus
                            ?.takeIf { it == "streamable" || it == "ready" }
                        val deliverySource = body.deliverySource
                            ?.trim()
                            ?.lowercase(Locale.US)
                            ?.takeIf { it.isNotEmpty() }
                            ?: when (playbackStatus) {
                                "streamable" -> "origin"
                                "ready" -> "telegram"
                                else -> null
                            }
                        val workerMediaId = body.mediaId?.trim()?.takeIf { it.isNotEmpty() }
                        val normalizedPhase = body.phase?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
                        val rawDownloadProgress = body.downloadProgress
                            ?: if (normalizedPhase == "downloading") body.progressPercent else null
                        val rawUploadProgress = body.uploadProgress
                            ?: if (normalizedPhase == "uploading") body.progressPercent else null
                        PlaybackAuthorizationResult.Ready(
                            PlaybackMedia(
                                lessonId = lessonId,
                                previewKey = null,
                                title = lessonTitle,
                                subtitle = courseTitle,
                                streamUrl = streamUrl,
                                headers = headers,
                                expiresAt = body.expiresAt,
                                isHls = isHls,
                                isSamplePreview = false,
                                mediaId = workerMediaId,
                                playbackStatus = playbackStatus,
                                deliverySource = deliverySource,
                                phase = normalizedPhase,
                                downloadProgressPercent = rawDownloadProgress?.roundToInt()?.takeIf { it in 0..100 },
                                uploadProgressPercent = rawUploadProgress?.roundToInt()?.takeIf { it in 0..100 },
                                authorizationGeneration = generation
                            )
                        )
                    }
                }
            }
            202 -> {
                val rawHeaderRetry = response.headers()[ApiConstants.HEADER_RETRY_AFTER]?.trim()
                val headerRetry = rawHeaderRetry?.toLongOrNull()
                    ?: rawHeaderRetry?.toDoubleOrNull()?.roundToInt()?.toLong()
                val bodyRetry = body?.retryAfterSeconds
                val retryAfterSec = (headerRetry ?: bodyRetry ?: DEFAULT_PREPARING_RETRY_SEC)
                    .coerceIn(1L, MAX_PREPARING_RETRY_SEC)
                val normalizedPhase = body?.phase?.trim()?.lowercase(Locale.US)
                val message = when (normalizedPhase) {
                    "queued" -> "Video queued"
                    "resolving" -> "Resolving video source"
                    "downloading" -> "Downloading the video"
                    "uploading" -> "Finishing video preparation"
                    "verifying" -> "Verifying the saved video"
                    "downloaded", "ready" -> "Getting the video ready to play"
                    else -> body?.message?.takeIf { it.isNotBlank() } ?: "Getting video ready"
                }
                val resolvedProgress = (body?.progressPercent ?: body?.downloadProgress ?: body?.uploadProgress)
                    ?.roundToInt()
                    ?.takeIf { it in 0..100 }
                PlaybackAuthorizationResult.Preparing(
                    retryAfterSeconds = retryAfterSec,
                    message = message,
                    progressPercent = resolvedProgress
                )
            }
            401 -> {
                mediaAuthHeaderStore.clear()
                PlaybackAuthorizationResult.SessionExpired(
                    body?.error ?: body?.message ?: "Session expired. Please sign in again."
                )
            }
            403 -> {
                PlaybackAuthorizationResult.AccessDenied(
                    body?.error ?: body?.message ?: "You do not have access to play this lesson."
                )
            }
            404 -> {
                if (body?.code.equals("MEDIA_NOT_LINKED", ignoreCase = true)) {
                    PlaybackAuthorizationResult.MediaNotLinked(
                        "This lesson has no video yet. Check back soon."
                    )
                } else {
                    PlaybackAuthorizationResult.Unavailable(
                        body?.error?.takeIf { it.isNotBlank() }
                            ?: "This lesson is unavailable for your account. Check your course access."
                    )
                }
            }
            409 -> {
                if (body?.code.equals("MEDIA_NOT_LINKED", ignoreCase = true)) {
                    PlaybackAuthorizationResult.MediaNotLinked(
                        "This lesson has no video yet. Check back soon."
                    )
                } else {
                    PlaybackAuthorizationResult.Unavailable(
                        body?.error?.takeIf { it.isNotBlank() } ?: "The video source needs attention."
                    )
                }
            }
            503 -> {
                when {
                    body?.code.equals("MEDIA_SOURCE_UNAVAILABLE", ignoreCase = true) ->
                        PlaybackAuthorizationResult.MediaSourceUnavailable(
                            "Video source is temporarily offline. Try again in a few minutes."
                        )
                    body?.code.equals("MEDIA_UNAVAILABLE", ignoreCase = true) ->
                        PlaybackAuthorizationResult.NetworkError(
                            "The media server couldn’t prepare this video. Tap Retry to check again."
                        )
                    body?.status?.equals("failed", ignoreCase = true) == true ->
                        PlaybackAuthorizationResult.Failed(
                            body.error?.takeIf { it.isNotBlank() }
                                ?: body.message?.takeIf { it.isNotBlank() }
                                ?: "Video preparation failed. Tap Retry to try again."
                        )
                    else -> PlaybackAuthorizationResult.PendingIntegration(
                        body?.error ?: "Playback is unavailable on this server."
                    )
                }
            }
            else -> {
                when {
                    body?.code.equals("MEDIA_NOT_LINKED", ignoreCase = true) ->
                        PlaybackAuthorizationResult.MediaNotLinked(
                            "This lesson has no video yet. Check back soon."
                        )
                    body?.code.equals("MEDIA_SOURCE_UNAVAILABLE", ignoreCase = true) ->
                        PlaybackAuthorizationResult.MediaSourceUnavailable(
                            "Video source is temporarily offline. Try again in a few minutes."
                        )
                    code in 500..599 && body?.status?.equals("failed", ignoreCase = true) == true ->
                        PlaybackAuthorizationResult.Failed(
                            body.error?.takeIf { it.isNotBlank() }
                                ?: body.message?.takeIf { it.isNotBlank() }
                                ?: "Video preparation failed. Tap Retry to try again."
                        )
                    else -> PlaybackAuthorizationResult.NetworkError(
                        body?.error ?: body?.message ?: "Playback request failed (HTTP $code)."
                    )
                }
            }
        }
    }

    override fun resolveSamplePreviewMedia(
        previewKey: String,
        lessonTitle: String,
        courseTitle: String
    ): PlaybackMedia {
        // Clear any previous authorized media host headers before loading a public sample stream.
        mediaAuthHeaderStore.clear()
        val isHls = previewKey == SAMPLE_HLS_PREVIEW_KEY
        return PlaybackMedia(
            lessonId = null,
            previewKey = previewKey,
            title = lessonTitle,
            subtitle = courseTitle,
            streamUrl = if (isHls) SAMPLE_HLS_STREAM_URL else SAMPLE_MP4_STREAM_URL,
            headers = emptyMap(),
            expiresAt = null,
            isHls = isHls,
            isSamplePreview = true,
            authorizationGeneration = 1
        )
    }

    override suspend fun fetchMediaUploadStatus(mediaId: String): MediaUploadStatus? {
        val cleanMediaId = mediaId.trim().takeIf { it.isNotEmpty() } ?: return null
        val statusUrl = HttpUrl.Builder()
            .scheme("https")
            .host(ApiConstants.MEDIA_HOST)
            .addPathSegments("api/v1/media")
            .addPathSegment(cleanMediaId)
            .addPathSegment("status")
            .build()

        return withContext(Dispatchers.IO) {
            try {
                val request = Request.Builder().url(statusUrl).get().build()
                mediaOkHttpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@withContext null
                    val raw = response.body?.string() ?: return@withContext null
                    val dto = runCatching { uploadStatusAdapter.fromJson(raw) }.getOrNull()
                        ?: return@withContext null
                    val normalizedStatus = dto.status?.trim()?.lowercase(Locale.US)
                        ?.takeIf { it.isNotEmpty() } ?: return@withContext null
                    MediaUploadStatus(
                        status = normalizedStatus,
                        downloadProgressPercent = dto.downloadProgress?.roundToInt()?.coerceIn(0, 100),
                        uploadProgressPercent = dto.uploadProgress?.roundToInt()?.coerceIn(0, 100),
                        streamAvailable = dto.streamAvailable ?: true
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                // Non-blocking cosmetic status poll must never interrupt active playback.
                null
            }
        }
    }

    override fun observeWatchHistory(): Flow<List<WatchProgress>> = progressDataStore.watchHistory

    override suspend fun fetchContinueWatching(): AppResult<List<WatchProgress>> {
        return when (val result = safeApiCall { apiService.getContinueWatching() }) {
            is AppResult.Success -> {
                val items = result.data.resolvedItems()
                    .map { it.toDomain() }
                    .filter { !it.completed }
                AppResult.Success(items)
            }
            is AppResult.Error -> result
        }
    }

    override suspend fun getSavedPositionMs(lessonId: Long?, previewKey: String?): Long =
        progressDataStore.getSavedPositionMs(lessonId, previewKey)

    override suspend fun saveLocalWatchProgress(progress: WatchProgress) {
        progressDataStore.saveProgress(progress)
    }

    override suspend fun syncWatchProgress(
        lessonId: Long,
        positionSeconds: Long,
        completed: Boolean
    ): AppResult<Unit> {
        if (lessonId <= 0L) return AppResult.Success(Unit)
        return when (
            val result = safeApiCall {
                apiService.updateWatchProgress(
                    WatchProgressRequestDto(
                        lessonId = lessonId,
                        positionSeconds = positionSeconds.coerceAtLeast(0L),
                        completed = completed
                    )
                )
            }
        ) {
            is AppResult.Success -> AppResult.Success(Unit)
            is AppResult.Error -> result
        }
    }

    private fun parseErrorBody(raw: String?): LessonPlayResponseDto? {
        if (raw.isNullOrBlank()) return null
        return runCatching { playResponseAdapter.fromJson(raw) }.getOrNull()
    }

    companion object {
        const val SAMPLE_HLS_PREVIEW_KEY = "sample_hls_preview"
        const val SAMPLE_MP4_PREVIEW_KEY = "sample_mp4_preview"
        private const val DEFAULT_PREPARING_RETRY_SEC = 3L
        private const val MAX_PREPARING_RETRY_SEC = 60L

        // Explicitly labeled open-license test streams used ONLY for Sample Player Demo.
        private const val SAMPLE_HLS_STREAM_URL =
            "https://test-streams.mux.dev/x36xhzz/x36xhzz.m3u8"
        private const val SAMPLE_MP4_STREAM_URL =
            "https://storage.googleapis.com/exoplayer-test-media-0/BigBuckBunny_320x180.mp4"
    }
}

/**
 * Local course favorites (stored on-device in Preferences DataStore).
 */
@Singleton
class BookmarkRepositoryImpl @Inject constructor(
    private val bookmarksDataStore: BookmarksDataStore
) : BookmarkRepository {
    override fun observeBookmarkedCourseIds(): Flow<Set<Long>> = bookmarksDataStore.bookmarkedCourseIds
    override suspend fun toggleBookmark(courseId: Long) = bookmarksDataStore.toggleBookmark(courseId)
}

@Singleton
class UserPreferencesRepositoryImpl @Inject constructor(
    private val dataStore: UserPreferencesDataStore
) : UserPreferencesRepository {
    override val themeMode: Flow<AppThemeMode> = dataStore.themeMode
    override val accent = dataStore.accent
    override val language: Flow<AppLanguage> = dataStore.language
    override suspend fun setThemeMode(mode: AppThemeMode) = dataStore.setThemeMode(mode)
    override suspend fun setAccent(accent: com.example.domain.model.AppAccent) = dataStore.setAccent(accent)
    override suspend fun setLanguage(language: AppLanguage) = dataStore.setLanguage(language)
}

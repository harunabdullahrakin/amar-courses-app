package com.example.core.offline

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.StatFs
import com.example.core.common.AppResult
import com.example.core.network.ApiConstants
import com.example.domain.model.OfflineDownloadItem
import com.example.domain.model.OfflineDownloadStatus
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.OfflineGrant
import com.example.domain.model.OfflineQualityPreset
import com.example.domain.model.OfflineSourceType
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.io.RandomAccessFile
import java.util.Arrays
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

interface OfflineNetworkStatusProvider {
    fun isNetworkConnected(): Boolean
    fun isWifiConnected(): Boolean
}

class AndroidOfflineNetworkStatusProvider(
    private val context: Context
) : OfflineNetworkStatusProvider {
    override fun isNetworkConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    override fun isWifiConnected(): Boolean {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
            ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    }
}

fun interface FreeSpaceProvider {
    fun availableBytes(directory: File): Long
}

class AndroidFreeSpaceProvider : FreeSpaceProvider {
    override fun availableBytes(directory: File): Long {
        if (!directory.exists()) directory.mkdirs()
        return runCatching { StatFs(directory.absolutePath).availableBytes }.getOrDefault(0L)
    }
}

/**
 * Shared encrypted offline download engine for ACS, Udvash, Fahad Biology, Other Courses,
 * and future providers.
 *
 * Performance & Optimization:
 * - Quality/codec negotiation: defaults to 480p (Recommended) and advertises hardware HEVC (H.265)
 *   + H.264 compatibility so smaller variants are preferred over full-bitrate original MP4s.
 * - Adaptive concurrent HTTP Range downloads (2..4 workers) with slice retries and throttled disk
 *   checkpointing + sparse chunk bitset resume.
 * - Full HLS (`.m3u8`) and DASH (`.mpd`) manifest parsing & concurrent segment packing.
 * - Encrypted online stream chunk cache reuse (`EncryptedStreamCache`) so streamed segments skip
 *   redundant network downloads.
 *
 * Security & Architecture invariants:
 * - Zero plaintext video bytes ever touch disk; incoming bytes stream directly into
 *   authenticated AES-256-GCM chunks stored in app-private `noBackupFilesDir/offline_media`.
 * - Never registers files with MediaStore or exposes Share/Export/Open With.
 * - Keeps Worker session bearer strictly on the Worker and sends media authorization headers
 *   only to the approved media host (`https://scholar.zone.id`).
 * - Enforces account + device + lesson + contentVersion binding and local/online expiry checks.
 */
class OfflineDownloadManager(
    val storageDir: File,
    private val queueStore: OfflineQueueStore,
    private val keyWrapper: ContentKeyWrapper,
    private val deviceIdProvider: DeviceIdProvider,
    private val grantProvider: OfflineGrantProvider,
    private val mediaHttpClient: OkHttpClient,
    private val networkStatusProvider: OfflineNetworkStatusProvider,
    private val freeSpaceProvider: FreeSpaceProvider,
    private val foregroundNotifier: OfflineForegroundNotifier,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val delayProvider: suspend (Long) -> Unit = { millis -> delay(millis) },
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val chunkSize: Int = ChunkedMediaCipher.DEFAULT_CHUNK_SIZE,
    private val minFreeHeadroomBytes: Long = DEFAULT_MIN_FREE_HEADROOM_BYTES,
    private val allowLoopbackForTests: Boolean = false,
    private val autoStartDownloads: Boolean = true,
    private val streamCache: EncryptedStreamCache? = null,
    private val codecSupportProvider: CodecSupportProvider = DeviceCodecCapabilities,
    private val maxRangeConcurrency: Int = ConcurrentRangeDownloadExecutor.DEFAULT_MAX_CONCURRENCY,
    private val enableConcurrentRangeDownload: Boolean = true,
    private val resolveServerOne: suspend (String) -> String? = { null }
) : OfflineStreamResolver {

    private data class CachedEligibilityEntry(
        val fetchedAtMs: Long,
        val eligibility: OfflineEligibility
    )

    private data class LiveTelemetry(
        val speedBytesPerSec: Long = 0L,
        val etaSeconds: Long? = null,
        val activeConcurrency: Int = 1
    )

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val serverOneClient = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .readTimeout(30, java.util.concurrent.TimeUnit.SECONDS)
        .build()
    private val stateLock = Any()

    // All stored items across accounts (persisted in queue_v1.json)
    private val allItems = LinkedHashMap<String, OfflineDownloadItem>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val switchingSources = mutableSetOf<String>()
    private val activePlaybackCounter = AtomicInteger(0)
    private val eligibilityCache = ConcurrentHashMap<String, CachedEligibilityEntry>()
    private val liveTelemetryMap = ConcurrentHashMap<String, LiveTelemetry>()
    private var lastProgressPublishMs: Long? = null // Guarded by stateLock.
    private val lastDiskPersistMsMap = ConcurrentHashMap<String, Long>()

    @Volatile
    private var currentAccountId: String? = null

    private val _wifiOnly = MutableStateFlow(false)
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _defaultQuality = MutableStateFlow(OfflineQualityPreset.DEFAULT)
    val defaultQuality: StateFlow<OfflineQualityPreset> = _defaultQuality.asStateFlow()

    private val _rememberQualityChoice = MutableStateFlow(false)
    val rememberQualityChoice: StateFlow<Boolean> = _rememberQualityChoice.asStateFlow()

    private val _downloads = MutableStateFlow<List<OfflineDownloadItem>>(emptyList())
    val downloads: StateFlow<List<OfflineDownloadItem>> = _downloads.asStateFlow()

    private val _totalStorageUsedBytes = MutableStateFlow(0L)
    val totalStorageUsedBytes: StateFlow<Long> = _totalStorageUsedBytes.asStateFlow()

    val isOfflineFeatureEnabled: Boolean
        get() = grantProvider.isRealOfflineGrantSupported

    private val rangeExecutor = ConcurrentRangeDownloadExecutor(
        mediaHttpClient = mediaHttpClient,
        clockMs = clockMs,
        ioDispatcher = ioDispatcher,
        maxWorkersCap = maxRangeConcurrency
    )

    private val segmentedExecutor = SegmentedMediaDownloadExecutor(
        mediaHttpClient = mediaHttpClient,
        clockMs = clockMs,
        ioDispatcher = ioDispatcher,
        maxConcurrentSegments = maxRangeConcurrency.coerceAtMost(3)
    )

    init {
        if (!storageDir.exists()) storageDir.mkdirs()
        restorePersistedQueue()
    }

    private fun restorePersistedQueue() {
        val snapshot = queueStore.load()
        val now = clockMs()
        synchronized(stateLock) {
            _wifiOnly.value = snapshot.wifiOnly
            _defaultQuality.value = OfflineQualityPreset.fromKey(snapshot.defaultQuality)
            _rememberQualityChoice.value = snapshot.rememberQualityChoice
            allItems.clear()
            snapshot.items.forEach { loaded ->
                val normalized = when {
                    loaded.status == OfflineDownloadStatus.DOWNLOADING ||
                        loaded.status == OfflineDownloadStatus.VERIFYING -> {
                        loaded.copy(
                            status = OfflineDownloadStatus.QUEUED,
                            downloadSpeedBytesPerSec = 0L,
                            etaSeconds = null,
                            updatedAtMs = now
                        )
                    }
                    loaded.status == OfflineDownloadStatus.READY && loaded.isExpired(now) -> {
                        loaded.copy(
                            status = OfflineDownloadStatus.EXPIRED,
                            updatedAtMs = now
                        )
                    }
                    else -> loaded
                }
                allItems[itemKey(normalized.accountId, normalized.lessonId)] = normalized
            }
            persistAndPublishLocked()
        }
    }

    fun setActiveAccount(accountId: String?) {
        val normalized = accountId?.trim()?.takeIf { it.isNotEmpty() }
        val previous = currentAccountId
        if (previous == normalized) {
            enforceExpiry()
            return
        }
        if (previous != null) {
            cancelActiveJobsForAccount(previous)
        }
        currentAccountId = normalized
        eligibilityCache.clear()
        synchronized(stateLock) {
            enforceExpiryLocked(clockMs())
            publishStateLocked()
        }
        if (normalized != null) {
            scheduleQueuedDownloads()
        }
    }

    fun setDefaultQuality(preset: OfflineQualityPreset, rememberChoice: Boolean = _rememberQualityChoice.value) {
        synchronized(stateLock) {
            _defaultQuality.value = preset
            _rememberQualityChoice.value = rememberChoice
            persistAndPublishLocked()
        }
    }

    fun wipeAccountData(accountId: String?) {
        val target = accountId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        cancelActiveJobsForAccount(target)
        eligibilityCache.keys.removeIf { it.startsWith("$target:") }
        liveTelemetryMap.keys.removeIf { it.startsWith("$target:") }
        synchronized(stateLock) {
            val keysToRemove = allItems.entries
                .filter { it.value.accountId == target }
                .map { it.key }
            keysToRemove.forEach { key ->
                val removed = allItems.remove(key)
                removed?.let { deleteCiphertextFile(it.ciphertextPath) }
            }
            persistAndPublishLocked()
        }
        streamCache?.clearAccount(target)
        val accountDir = File(storageDir, sanitizeSegment(target))
        if (accountDir.exists()) {
            accountDir.deleteRecursively()
        }
        if (currentAccountId == target) {
            currentAccountId = null
            synchronized(stateLock) { publishStateLocked() }
        }
        updateForegroundNotification()
    }

    suspend fun checkLessonOfflineEligibility(
        lessonId: Long,
        forceRefresh: Boolean = false
    ): OfflineEligibility {
        grantProvider.refreshCapabilities(force = false)
        if (!grantProvider.isRealOfflineGrantSupported) {
            return OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = WorkerOfflineGrantProvider.DISABLED_REASON
            )
        }
        val cacheKey = "${currentAccountId.orEmpty()}:$lessonId"
        val now = clockMs()
        if (!forceRefresh) {
            eligibilityCache[cacheKey]?.let { cached ->
                if ((now - cached.fetchedAtMs) < ELIGIBILITY_CACHE_TTL_MS) {
                    return cached.eligibility
                }
            }
        }
        val fetched = grantProvider.checkEligibility(lessonId)
        eligibilityCache[cacheKey] = CachedEligibilityEntry(fetchedAtMs = now, eligibility = fetched)
        return fetched
    }

    fun getStreamCache(): EncryptedStreamCache? = streamCache

    fun getActiveAccountId(): String? = currentAccountId

    fun availableStorageBytes(): Long = freeSpaceProvider.availableBytes(storageDir)

    fun getOfflinePlaybackMimeType(lessonId: Long): String? {
        val accountId = currentAccountId ?: return null
        val item = synchronized(stateLock) { allItems[itemKey(accountId, lessonId)] } ?: return null
        val raw = item.mimeType?.trim()?.lowercase(Locale.US)
        return when {
            raw == "video/mp2t" || raw == "video/mp4" -> raw
            item.sourceType.equals("HLS", ignoreCase = true) && raw?.contains("mp2t") == true -> "video/mp2t"
            else -> null
        }
    }

    fun getDownloadForLesson(lessonId: Long): OfflineDownloadItem? {
        val accountId = currentAccountId ?: return null
        synchronized(stateLock) {
            val item = allItems[itemKey(accountId, lessonId)] ?: return null
            return attachTelemetry(itemKey(accountId, lessonId), item)
        }
    }

    fun hasValidOfflineCopy(lessonId: Long): Boolean {
        val accountId = currentAccountId ?: return false
        val deviceId = deviceIdProvider.getDeviceId()
        val now = clockMs()
        synchronized(stateLock) {
            val item = allItems[itemKey(accountId, lessonId)] ?: return false
            if (item.status == OfflineDownloadStatus.READY && item.isExpired(now)) {
                allItems[itemKey(accountId, lessonId)] = item.copy(
                    status = OfflineDownloadStatus.EXPIRED,
                    errorMessage = WorkerOfflineGrantProvider.EXPIRED_ACCESS_REASON,
                    updatedAtMs = now
                )
                persistAndPublishLocked()
                return false
            }
            if (!item.isPlayableOffline(accountId, deviceId, now)) return false
            if (item.licenseToken.isNotBlank()) {
                when (
                    val verified = grantProvider.verifyPersistedLicense(
                        licenseToken = item.licenseToken,
                        expectedAccountId = accountId,
                        expectedLessonId = lessonId,
                        expectedDeviceId = deviceId,
                        expectedContentVersion = item.contentVersion,
                        expectedGrantId = item.grantId.takeIf { it.isNotBlank() },
                        nowMs = now
                    )
                ) {
                    is LicenseVerificationResult.Valid -> Unit
                    is LicenseVerificationResult.Expired -> {
                        allItems[itemKey(accountId, lessonId)] = item.copy(
                            status = OfflineDownloadStatus.EXPIRED,
                            errorMessage = verified.reason,
                            updatedAtMs = now
                        )
                        persistAndPublishLocked()
                        return false
                    }
                    is LicenseVerificationResult.Invalid -> {
                        return false
                    }
                }
            }
            return isSafePrivateFile(item.ciphertextPath)
        }
    }

    fun enqueueDownload(
        lessonId: Long,
        courseId: Long,
        courseTitle: String,
        lessonTitle: String,
        preferredQuality: String? = null,
        forceRedownload: Boolean = false
    ): AppResult<OfflineDownloadItem> {
        val accountId = currentAccountId
            ?: return AppResult.Error("Sign in to download lessons for offline study.")
        if (!grantProvider.isRealOfflineGrantSupported) {
            return AppResult.Error(WorkerOfflineGrantProvider.DISABLED_REASON)
        }
        val deviceId = deviceIdProvider.getDeviceId()
        val key = itemKey(accountId, lessonId)
        val now = clockMs()
        val targetQuality = OfflineQualityPreset.fromKey(preferredQuality ?: _defaultQuality.value.key).key
        val initialStatus = if (_wifiOnly.value && !networkStatusProvider.isWifiConnected()) {
            OfflineDownloadStatus.WAITING_FOR_WIFI
        } else {
            OfflineDownloadStatus.QUEUED
        }

        var jobToCancel: Job? = null
        val item = synchronized(stateLock) {
            val existing = allItems[key]

            // Prevent duplicate downloads or unnecessary network requests when same quality is already active/ready.
            if (existing != null && !forceRedownload) {
                val sameQuality = existing.requestedQuality == targetQuality || existing.resolvedQuality == targetQuality
                if (sameQuality && existing.status == OfflineDownloadStatus.READY && !existing.isExpired(now) && !existing.needsRedownload) {
                    return AppResult.Success(attachTelemetry(key, existing))
                }
                if (sameQuality && (existing.status == OfflineDownloadStatus.QUEUED ||
                        existing.status == OfflineDownloadStatus.DOWNLOADING ||
                        existing.status == OfflineDownloadStatus.VERIFYING ||
                        existing.status == OfflineDownloadStatus.WAITING_FOR_WIFI)
                ) {
                    return AppResult.Success(attachTelemetry(key, existing))
                }
            }

            val qualityChanged = existing != null && existing.requestedQuality != targetQuality && existing.downloadedBytes > 0L
            if (qualityChanged || forceRedownload) {
                jobToCancel = activeJobs.remove(key)
                existing?.let { deleteCiphertextFile(it.ciphertextPath) }
            }

            val updated = if (existing != null && !qualityChanged && !forceRedownload) {
                existing.copy(
                    courseId = courseId,
                    courseTitle = courseTitle,
                    lessonTitle = lessonTitle,
                    status = initialStatus,
                    requestedQuality = targetQuality,
                    needsRedownload = false,
                    accessRevoked = false,
                    preparingPhase = null,
                    preparingProgressPercent = null,
                    errorMessage = null,
                    updatedAtMs = now
                )
            } else {
                OfflineDownloadItem(
                    lessonId = lessonId,
                    courseId = courseId,
                    courseTitle = courseTitle,
                    lessonTitle = lessonTitle,
                    accountId = accountId,
                    deviceId = deviceId,
                    contentVersion = "",
                    status = initialStatus,
                    chunkSize = chunkSize,
                    ciphertextPath = buildCiphertextFile(accountId, lessonId).absolutePath,
                    updatedAtMs = now,
                    requestedQuality = targetQuality,
                    resolvedQuality = targetQuality
                )
            }
            allItems[key] = updated
            persistAndPublishLocked()
            updated
        }
        jobToCancel?.cancel()
        scheduleQueuedDownloads()
        return AppResult.Success(item)
    }

    fun pauseDownload(lessonId: Long) {
        val accountId = currentAccountId ?: return
        val key = itemKey(accountId, lessonId)
        val job = activeJobs[key]
        liveTelemetryMap.remove(key)
        synchronized(stateLock) {
            val existing = allItems[key] ?: return
            if (existing.status == OfflineDownloadStatus.DOWNLOADING ||
                existing.status == OfflineDownloadStatus.QUEUED ||
                existing.status == OfflineDownloadStatus.WAITING_FOR_WIFI
            ) {
                allItems[key] = existing.copy(
                    status = OfflineDownloadStatus.PAUSED,
                    downloadSpeedBytesPerSec = 0L,
                    etaSeconds = null,
                    activeConcurrency = 1,
                    updatedAtMs = clockMs()
                )
                persistAndPublishLocked()
            }
        }
        job?.cancel()
        updateForegroundNotification()
        scheduleQueuedDownloads()
    }

    fun switchDownloadServer(lessonId: Long, preferServerOne: Boolean) {
        val account = currentAccountId ?: return
        val key = itemKey(account, lessonId)
        val previousJob = synchronized(stateLock) {
            val item = allItems[key] ?: return
            if (item.preferServerOne == preferServerOne || item.status !in setOf(
                    OfflineDownloadStatus.QUEUED, OfflineDownloadStatus.DOWNLOADING,
                    OfflineDownloadStatus.PAUSED, OfflineDownloadStatus.WAITING_FOR_WIFI
                ) || !switchingSources.add(key)
            ) return
            activeJobs[key]
        }
        previousJob?.cancel()
        scope.launch {
            try {
                previousJob?.join()
                synchronized(stateLock) {
                    val item = allItems[key] ?: return@synchronized
                    if (currentAccountId != account || item.status == OfflineDownloadStatus.READY) return@synchronized
                    deleteCiphertextFile(item.ciphertextPath)
                    liveTelemetryMap.remove(key)
                    allItems[key] = OfflineDownloadItem(
                        lessonId = item.lessonId,
                        courseId = item.courseId,
                        courseTitle = item.courseTitle,
                        lessonTitle = item.lessonTitle,
                        accountId = item.accountId,
                        deviceId = item.deviceId,
                        contentVersion = "",
                        status = if (item.status == OfflineDownloadStatus.PAUSED) OfflineDownloadStatus.PAUSED
                            else if (_wifiOnly.value && !networkStatusProvider.isWifiConnected()) OfflineDownloadStatus.WAITING_FOR_WIFI
                            else OfflineDownloadStatus.QUEUED,
                        chunkSize = item.chunkSize,
                        ciphertextPath = buildCiphertextFile(account, lessonId).absolutePath,
                        requestedQuality = item.requestedQuality,
                        resolvedQuality = item.requestedQuality,
                        preferServerOne = preferServerOne,
                        updatedAtMs = clockMs()
                    )
                    persistAndPublishLocked()
                }
            } finally {
                synchronized(stateLock) { switchingSources.remove(key) }
                updateForegroundNotification()
                scheduleQueuedDownloads()
            }
        }
    }

    fun resumeDownload(lessonId: Long) {
        val accountId = currentAccountId ?: return
        val key = itemKey(accountId, lessonId)
        synchronized(stateLock) {
            val existing = allItems[key] ?: return
            val nextStatus = if (_wifiOnly.value && !networkStatusProvider.isWifiConnected()) {
                OfflineDownloadStatus.WAITING_FOR_WIFI
            } else {
                OfflineDownloadStatus.QUEUED
            }
            allItems[key] = existing.copy(
                status = nextStatus,
                needsRedownload = false,
                accessRevoked = false,
                preparingPhase = null,
                preparingProgressPercent = null,
                errorMessage = null,
                updatedAtMs = clockMs()
            )
            persistAndPublishLocked()
        }
        scheduleQueuedDownloads()
    }

    fun retryDownload(lessonId: Long) = resumeDownload(lessonId)

    /**
     * Cancels an in-progress, queued, or paused download and cleans up all partial ciphertext
     * and wrapped key metadata. Distinct from [deleteDownload] which removes finished/expired items.
     */
    fun cancelDownload(lessonId: Long) {
        val accountId = currentAccountId ?: return
        val key = itemKey(accountId, lessonId)
        activeJobs.remove(key)?.cancel()
        liveTelemetryMap.remove(key)
        synchronized(stateLock) {
            val existing = allItems.remove(key) ?: return
            deleteCiphertextFile(existing.ciphertextPath)
            persistAndPublishLocked()
        }
        updateForegroundNotification()
        scheduleQueuedDownloads()
    }

    /**
     * Deletes a downloaded, failed, or expired offline video along with its ciphertext and wrapped key.
     */
    fun deleteDownload(lessonId: Long) {
        val accountId = currentAccountId ?: return
        val key = itemKey(accountId, lessonId)
        activeJobs.remove(key)?.cancel()
        liveTelemetryMap.remove(key)
        synchronized(stateLock) {
            val existing = allItems.remove(key) ?: return
            deleteCiphertextFile(existing.ciphertextPath)
            persistAndPublishLocked()
        }
        updateForegroundNotification()
    }

    fun setWifiOnly(enabled: Boolean) {
        synchronized(stateLock) {
            _wifiOnly.value = enabled
            if (enabled && !networkStatusProvider.isWifiConnected()) {
                val now = clockMs()
                allItems.entries.toList().forEach { (key, item) ->
                    if (item.status == OfflineDownloadStatus.DOWNLOADING ||
                        item.status == OfflineDownloadStatus.QUEUED
                    ) {
                        activeJobs.remove(key)?.cancel()
                        liveTelemetryMap.remove(key)
                        allItems[key] = item.copy(
                            status = OfflineDownloadStatus.WAITING_FOR_WIFI,
                            downloadSpeedBytesPerSec = 0L,
                            etaSeconds = null,
                            updatedAtMs = now
                        )
                    }
                }
            } else if (!enabled || networkStatusProvider.isWifiConnected()) {
                val now = clockMs()
                allItems.entries.toList().forEach { (key, item) ->
                    if (item.status == OfflineDownloadStatus.WAITING_FOR_WIFI) {
                        allItems[key] = item.copy(
                            status = OfflineDownloadStatus.QUEUED,
                            updatedAtMs = now
                        )
                    }
                }
            }
            persistAndPublishLocked()
        }
        updateForegroundNotification()
        scheduleQueuedDownloads()
    }

    fun onNetworkStateChanged() {
        if (!_wifiOnly.value || networkStatusProvider.isWifiConnected()) {
            synchronized(stateLock) {
                val now = clockMs()
                var changed = false
                allItems.entries.toList().forEach { (key, item) ->
                    if (item.status == OfflineDownloadStatus.WAITING_FOR_WIFI) {
                        allItems[key] = item.copy(
                            status = OfflineDownloadStatus.QUEUED,
                            updatedAtMs = now
                        )
                        changed = true
                    }
                }
                if (changed) persistAndPublishLocked()
            }
            scheduleQueuedDownloads()
        }
    }

    fun setPlaybackActive(isActive: Boolean) {
        if (isActive) {
            activePlaybackCounter.incrementAndGet()
        } else {
            activePlaybackCounter.updateAndGet { (it - 1).coerceAtLeast(0) }
            scheduleQueuedDownloads()
        }
    }

    fun enforceExpiry() {
        synchronized(stateLock) {
            if (enforceExpiryLocked(clockMs())) {
                persistAndPublishLocked()
            }
        }
    }

    suspend fun recheckOnlineGrants() {
        val accountId = currentAccountId ?: return
        enforceExpiry()
        if (!networkStatusProvider.isNetworkConnected()) return
        grantProvider.refreshCapabilities(force = false)
        val deviceId = deviceIdProvider.getDeviceId()
        val candidates = synchronized(stateLock) {
            allItems.values.filter {
                it.accountId == accountId &&
                    (it.status == OfflineDownloadStatus.READY ||
                        (it.status == OfflineDownloadStatus.EXPIRED && !it.needsRedownload))
            }
        }
        for (item in candidates) {
            if (item.contentVersion.isBlank()) continue
            when (
                val recheck = grantProvider.recheckOfflineGrant(
                    lessonId = item.lessonId,
                    accountId = accountId,
                    deviceId = deviceId,
                    contentVersion = item.contentVersion
                )
            ) {
                is OfflineGrantRecheckResult.Valid -> {
                    synchronized(stateLock) {
                        val key = itemKey(accountId, item.lessonId)
                        val latest = allItems[key] ?: return@synchronized
                        if (recheck.contentVersion != null && recheck.contentVersion != latest.contentVersion) {
                            deleteCiphertextFile(latest.ciphertextPath)
                            allItems[key] = latest.copy(
                                status = OfflineDownloadStatus.EXPIRED,
                                downloadedBytes = 0L,
                                verifiedChunks = 0,
                                completedChunksMaskHex = "",
                                wrappedKeyIvBase64 = "",
                                wrappedKeyCipherBase64 = "",
                                licenseToken = "",
                                needsRedownload = true,
                                errorMessage = WorkerOfflineGrantProvider.CONTENT_CHANGED_REASON,
                                updatedAtMs = clockMs()
                            )
                            persistAndPublishLocked()
                        } else if (recheck.updatedExpiresAtEpochMs != null) {
                            val newExpiry = recheck.updatedExpiresAtEpochMs
                            val hasLocalFile = latest.ciphertextPath.isNotBlank() &&
                                File(latest.ciphertextPath).exists() &&
                                latest.wrappedKeyIvBase64.isNotBlank() &&
                                latest.wrappedKeyCipherBase64.isNotBlank()
                            val newStatus = if (clockMs() < newExpiry &&
                                latest.status == OfflineDownloadStatus.EXPIRED &&
                                hasLocalFile
                            ) {
                                OfflineDownloadStatus.READY
                            } else {
                                latest.status
                            }
                            allItems[key] = latest.copy(
                                status = newStatus,
                                expiresAtEpochMs = newExpiry,
                                licenseToken = recheck.licenseToken?.takeIf { it.isNotBlank() } ?: latest.licenseToken,
                                grantId = recheck.grantId?.takeIf { it.isNotBlank() } ?: latest.grantId,
                                errorMessage = if (newStatus == OfflineDownloadStatus.READY) null else latest.errorMessage,
                                updatedAtMs = clockMs()
                            )
                            persistAndPublishLocked()
                        }
                    }
                }
                is OfflineGrantRecheckResult.ContentChanged -> {
                    synchronized(stateLock) {
                        val key = itemKey(accountId, item.lessonId)
                        allItems[key]?.let { latest ->
                            deleteCiphertextFile(latest.ciphertextPath)
                            allItems[key] = latest.copy(
                                status = OfflineDownloadStatus.EXPIRED,
                                downloadedBytes = 0L,
                                verifiedChunks = 0,
                                completedChunksMaskHex = "",
                                wrappedKeyIvBase64 = "",
                                wrappedKeyCipherBase64 = "",
                                licenseToken = "",
                                needsRedownload = true,
                                accessRevoked = false,
                                errorMessage = recheck.reason,
                                updatedAtMs = clockMs()
                            )
                            persistAndPublishLocked()
                        }
                    }
                }
                is OfflineGrantRecheckResult.Expired -> {
                    synchronized(stateLock) {
                        val key = itemKey(accountId, item.lessonId)
                        allItems[key]?.let { latest ->
                            allItems[key] = latest.copy(
                                status = OfflineDownloadStatus.EXPIRED,
                                errorMessage = recheck.reason,
                                updatedAtMs = clockMs()
                            )
                            persistAndPublishLocked()
                        }
                    }
                }
                is OfflineGrantRecheckResult.Revoked -> {
                    synchronized(stateLock) {
                        val key = itemKey(accountId, item.lessonId)
                        allItems[key]?.let { latest ->
                            deleteCiphertextFile(latest.ciphertextPath)
                            allItems[key] = latest.copy(
                                status = OfflineDownloadStatus.FAILED,
                                downloadedBytes = 0L,
                                verifiedChunks = 0,
                                completedChunksMaskHex = "",
                                wrappedKeyIvBase64 = "",
                                wrappedKeyCipherBase64 = "",
                                licenseToken = "",
                                accessRevoked = true,
                                needsRedownload = false,
                                errorMessage = recheck.reason,
                                updatedAtMs = clockMs()
                            )
                            persistAndPublishLocked()
                        }
                    }
                }
                OfflineGrantRecheckResult.OfflineOrUnreachable,
                OfflineGrantRecheckResult.BackendNotSupported -> Unit
            }
        }
    }

    /**
     * Runs a single queued lesson download synchronously (used both by background scheduler and
     * deterministic tests).
     */
    internal suspend fun executeDownloadForLesson(lessonId: Long) {
        val accountId = currentAccountId ?: return
        val deviceId = deviceIdProvider.getDeviceId()
        val key = itemKey(accountId, lessonId)

        if (_wifiOnly.value && !networkStatusProvider.isWifiConnected()) {
            updateItem(key) {
                it.copy(
                    status = OfflineDownloadStatus.WAITING_FOR_WIFI,
                    updatedAtMs = clockMs()
                )
            }
            updateForegroundNotification()
            return
        }

        val initialItem = synchronized(stateLock) { allItems[key] } ?: return
        val requestedQuality = OfflineQualityPreset.fromKey(initialItem.requestedQuality).key
        val supportedCodecs = codecSupportProvider.supportedVideoCodecs()

        updateItem(key) {
            it.copy(
                status = OfflineDownloadStatus.DOWNLOADING,
                preparingPhase = null,
                preparingProgressPercent = null,
                needsRedownload = false,
                accessRevoked = false,
                errorMessage = null,
                updatedAtMs = clockMs()
            )
        }
        updateForegroundNotification()

        var grant = awaitOfflineGrant(
            key = key,
            lessonId = lessonId,
            accountId = accountId,
            deviceId = deviceId,
            preferredQuality = requestedQuality,
            supportedCodecs = supportedCodecs,
            preferServerOne = initialItem.preferServerOne
        ) ?: return

        val serverOneUrl = grant.youtubeVideoId?.takeIf {
            grant.isOfflineAllowed && grant.accountId == accountId && grant.deviceId == deviceId &&
                grant.lessonId == lessonId && grant.expiresAtEpochMs > clockMs()
        }?.let { videoId ->
            withTimeoutOrNull(30_000L) { resolveServerOne(videoId) }
        }
        if (grant.youtubeVideoId != null && serverOneUrl == null) {
            grant = awaitOfflineGrant(
                key = key,
                lessonId = lessonId,
                accountId = accountId,
                deviceId = deviceId,
                preferredQuality = requestedQuality,
                supportedCodecs = supportedCodecs,
                preferServerOne = false
            ) ?: return
        }

        if (!grant.isOfflineAllowed) {
            markFailed(key, WorkerOfflineGrantProvider.PACKAGE_DENIED_REASON)
            return
        }
        if (grant.accountId != accountId || grant.deviceId != deviceId || grant.lessonId != lessonId) {
            markFailed(key, "Offline grant binding mismatch.")
            return
        }
        if (grant.expiresAtEpochMs <= clockMs()) {
            updateItem(key) {
                it.copy(
                    status = OfflineDownloadStatus.EXPIRED,
                    expiresAtEpochMs = grant.expiresAtEpochMs,
                    errorMessage = WorkerOfflineGrantProvider.EXPIRED_ACCESS_REASON,
                    updatedAtMs = clockMs()
                )
            }
            updateForegroundNotification()
            return
        }
        if (serverOneUrl == null && !isApprovedDownloadUrl(grant.downloadUrl)) {
            markFailed(key, "Blocked unapproved media download host.")
            return
        }

        val ciphertextFile = File(initialItem.ciphertextPath.ifBlank {
            buildCiphertextFile(accountId, lessonId).absolutePath
        })
        ciphertextFile.parentFile?.mkdirs()

        val versionChanged = initialItem.contentVersion.isNotBlank() &&
            initialItem.contentVersion != grant.contentVersion
        val hasMaskProgress = initialItem.completedChunksMaskHex.isNotBlank()
        val canAttemptResume = serverOneUrl == null && initialItem.downloadUrl.isNotBlank() && !versionChanged &&
            (initialItem.verifiedChunks > 0 || hasMaskProgress) &&
            initialItem.wrappedKeyIvBase64.isNotBlank() &&
            initialItem.wrappedKeyCipherBase64.isNotBlank() &&
            ciphertextFile.exists()

        var binding = ChunkAuthBinding(
            lessonId = lessonId,
            contentVersion = grant.contentVersion,
            accountId = accountId,
            deviceId = deviceId
        )

        var rawDek: ByteArray
        var wrappedKey: WrappedContentKey
        var startChunkIndex: Int
        var initialMaskHex: String

        if (canAttemptResume) {
            val existingWrapped = WrappedContentKey(
                ivBase64 = initialItem.wrappedKeyIvBase64,
                cipherBase64 = initialItem.wrappedKeyCipherBase64
            )
            val unwrapped = runCatching { keyWrapper.unwrapKey(existingWrapped, binding) }.getOrNull()
            if (unwrapped != null) {
                rawDek = unwrapped
                wrappedKey = existingWrapped
                startChunkIndex = initialItem.verifiedChunks
                initialMaskHex = initialItem.completedChunksMaskHex
            } else {
                deleteCiphertextFile(ciphertextFile.absolutePath)
                rawDek = keyWrapper.generateFreshContentKey()
                wrappedKey = keyWrapper.wrapKey(rawDek, binding)
                startChunkIndex = 0
                initialMaskHex = ""
            }
        } else {
            if (ciphertextFile.exists()) {
                deleteCiphertextFile(ciphertextFile.absolutePath)
            }
            rawDek = keyWrapper.generateFreshContentKey()
            wrappedKey = keyWrapper.wrapKey(rawDek, binding)
            startChunkIndex = 0
            initialMaskHex = ""
        }

        val effectiveChunkSize = initialItem.chunkSize.coerceAtLeast(1024)
        var currentVerifiedChunks = startChunkIndex
        var currentDownloadedBytes = startChunkIndex.toLong() * effectiveChunkSize.toLong()
        var currentMaskHex = initialMaskHex
        var bearerRenewalAttempts = 0

        try {
            while (true) {
                // Pre-flight storage check before network transfer.
                val sourceBytes = if (serverOneUrl == null) grant.totalBytes else null
                val knownRemaining = sourceBytes?.let { (it - currentDownloadedBytes).coerceAtLeast(0L) }
                    ?: effectiveChunkSize.toLong()
                if (!hasSufficientStorage(knownRemaining)) {
                    markFailed(key, LOW_STORAGE_ERROR)
                    return
                }

                updateItem(key) {
                    it.copy(
                        contentVersion = grant.contentVersion,
                        totalBytes = sourceBytes ?: if (serverOneUrl == null) it.totalBytes else null,
                        downloadedBytes = currentDownloadedBytes,
                        verifiedChunks = currentVerifiedChunks,
                        completedChunksMaskHex = currentMaskHex,
                        expiresAtEpochMs = grant.expiresAtEpochMs,
                        grantId = grant.grantId,
                        licenseToken = grant.licenseToken.orEmpty(),
                        downloadExpiresAtEpochMs = grant.downloadExpiresAtEpochMs,
                        preparingPhase = null,
                        preparingProgressPercent = null,
                        ciphertextPath = ciphertextFile.absolutePath,
                        wrappedKeyIvBase64 = wrappedKey.ivBase64,
                        wrappedKeyCipherBase64 = wrappedKey.cipherBase64,
                        downloadUrl = if (serverOneUrl == null) grant.downloadUrl else "",
                        mimeType = if (serverOneUrl == null) grant.mimeType else "video/mp4",
                        resolvedQuality = grant.selectedQuality,
                        videoCodec = grant.videoCodec,
                        sourceType = grant.sourceType.name,
                        updatedAtMs = clockMs()
                    )
                }

                // Route 1: HLS or DASH manifest pipeline
                if (serverOneUrl == null && (grant.sourceType == OfflineSourceType.HLS || grant.sourceType == OfflineSourceType.DASH)) {
                    val plan = segmentedExecutor.resolvePlan(
                        grant = grant,
                        preferredQuality = requestedQuality,
                        supportedCodecs = supportedCodecs,
                        isApprovedUrl = ::isApprovedDownloadUrl
                    )

                    if (plan.directRangeUrl != null) {
                        // Single-file DASH BaseURL -> route straight to concurrent HTTP Range engine!
                        grant = grant.copy(
                            downloadUrl = plan.directRangeUrl,
                            mimeType = plan.mimeType,
                            selectedQuality = plan.resolvedQuality,
                            videoCodec = plan.videoCodec,
                            totalBytes = grant.totalBytes ?: plan.estimatedTotalBytes,
                            sourceType = OfflineSourceType.MP4
                        )
                        continue
                    }

                    updateItem(key) {
                        it.copy(
                            mimeType = plan.mimeType,
                            resolvedQuality = plan.resolvedQuality,
                            videoCodec = plan.videoCodec,
                            totalBytes = plan.estimatedTotalBytes ?: it.totalBytes,
                            updatedAtMs = clockMs()
                        )
                    }

                    val segResult = segmentedExecutor.downloadSegmentsEncrypted(
                        plan = plan,
                        grant = grant,
                        ciphertextFile = ciphertextFile,
                        rawDek = rawDek,
                        chunkSize = effectiveChunkSize,
                        binding = binding,
                        isApprovedUrl = ::isApprovedDownloadUrl,
                        isActiveCheck = { isTransferStillActive(key) },
                        isWifiBlocked = { _wifiOnly.value && !networkStatusProvider.isWifiConnected() },
                        isPlaybackActive = { activePlaybackCounter.get() > 0 },
                        hasStorageForBytes = ::hasSufficientStorage
                    ) { downloadedBytes, chunksWritten, estTotal, telemetry, concurrency ->
                        liveTelemetryMap[key] = LiveTelemetry(
                            speedBytesPerSec = telemetry.speedBytesPerSec,
                            etaSeconds = telemetry.etaSeconds,
                            activeConcurrency = concurrency
                        )
                        updateProgressThrottled(
                            key = key,
                            downloadedBytes = downloadedBytes,
                            totalBytes = estTotal,
                            verifiedChunks = chunksWritten,
                            totalChunks = null,
                            maskHex = "",
                            reusedCachedBytes = 0L
                        )
                    }

                    when (segResult.status) {
                        SegmentedDownloadResult.Status.RENEW_GRANT -> {
                            if (bearerRenewalAttempts < MAX_MEDIA_BEARER_RENEWALS) {
                                bearerRenewalAttempts++
                                grant = renewGrantAfter401(
                                    key, lessonId, accountId, deviceId, requestedQuality, supportedCodecs,
                                    grant, ciphertextFile, rawDek, binding
                                ) ?: return
                                continue
                            } else {
                                markFailed(key, "Media authorization expired repeatedly.")
                                return
                            }
                        }
                        SegmentedDownloadResult.Status.WAITING_FOR_WIFI -> {
                            liveTelemetryMap.remove(key)
                            updateItem(key) {
                                it.copy(
                                    status = OfflineDownloadStatus.WAITING_FOR_WIFI,
                                    downloadedBytes = segResult.downloadedBytes,
                                    verifiedChunks = segResult.verifiedChunks,
                                    updatedAtMs = clockMs()
                                )
                            }
                            return
                        }
                        SegmentedDownloadResult.Status.FAILED -> {
                            markFailed(key, segResult.errorMessage ?: "Segmented download failed.")
                            return
                        }
                        SegmentedDownloadResult.Status.COMPLETED -> {
                            finalizeAndMarkReady(
                                key = key,
                                ciphertextFile = ciphertextFile,
                                rawDek = rawDek,
                                effectiveChunkSize = effectiveChunkSize,
                                downloadedBytes = segResult.downloadedBytes,
                                totalBytes = segResult.downloadedBytes,
                                verifiedChunks = segResult.verifiedChunks,
                                binding = binding
                            )
                            return
                        }
                    }
                }

                // Route 2: Concurrent HTTP Range + Stream Cache Reuse for MP4 >= 4 chunks
                val knownTotalBytes = grant.totalBytes
                val knownTotalChunks = knownTotalBytes?.let { ((it + effectiveChunkSize - 1L) / effectiveChunkSize.toLong()).toInt() }
                val remainingChunks = knownTotalChunks?.let { (it - currentVerifiedChunks).coerceAtLeast(0) } ?: 0
                val useConcurrentRange = serverOneUrl == null && enableConcurrentRangeDownload &&
                    knownTotalBytes != null &&
                    knownTotalChunks != null &&
                    (knownTotalChunks >= CONCURRENT_MIN_TOTAL_CHUNKS && remainingChunks >= CONCURRENT_MIN_REMAINING_CHUNKS ||
                        (streamCache != null && initialMaskHex.isNotBlank()))

                if (useConcurrentRange && knownTotalBytes != null && knownTotalChunks != null) {
                    val outcome = rangeExecutor.execute(
                        grant = grant,
                        ciphertextFile = ciphertextFile,
                        rawDek = rawDek,
                        chunkSize = effectiveChunkSize,
                        totalBytes = knownTotalBytes,
                        binding = binding,
                        initialContiguousChunks = currentVerifiedChunks,
                        initialMaskHex = currentMaskHex,
                        streamCache = streamCache,
                        accountId = accountId,
                        eTag = grant.contentVersion,
                        isActiveCheck = { isTransferStillActive(key) },
                        isWifiBlocked = { _wifiOnly.value && !networkStatusProvider.isWifiConnected() },
                        isPlaybackActive = { activePlaybackCounter.get() > 0 },
                        hasStorageForBytes = ::hasSufficientStorage
                    ) { snap, telemetry, reusedNow, concurrency ->
                        currentVerifiedChunks = snap.contiguousVerifiedChunks
                        currentDownloadedBytes = snap.downloadedBytes
                        currentMaskHex = snap.maskHex
                        liveTelemetryMap[key] = LiveTelemetry(
                            speedBytesPerSec = telemetry.speedBytesPerSec,
                            etaSeconds = telemetry.etaSeconds,
                            activeConcurrency = concurrency
                        )
                        updateProgressThrottled(
                            key = key,
                            downloadedBytes = snap.downloadedBytes,
                            totalBytes = knownTotalBytes,
                            verifiedChunks = snap.contiguousVerifiedChunks,
                            totalChunks = knownTotalChunks,
                            maskHex = snap.maskHex,
                            reusedCachedBytes = reusedNow
                        )
                    }

                    when (outcome.status) {
                        RangeDownloadOutcome.Status.COMPLETED -> {
                            finalizeAndMarkReady(
                                key = key,
                                ciphertextFile = ciphertextFile,
                                rawDek = rawDek,
                                effectiveChunkSize = effectiveChunkSize,
                                downloadedBytes = outcome.downloadedBytes,
                                totalBytes = knownTotalBytes,
                                verifiedChunks = outcome.verifiedChunks,
                                binding = binding,
                                reusedCachedBytes = outcome.reusedCachedBytes
                            )
                            return
                        }
                        RangeDownloadOutcome.Status.RENEW_GRANT -> {
                            if (bearerRenewalAttempts < MAX_MEDIA_BEARER_RENEWALS) {
                                bearerRenewalAttempts++
                                grant = renewGrantAfter401(
                                    key, lessonId, accountId, deviceId, requestedQuality, supportedCodecs,
                                    grant, ciphertextFile, rawDek, binding
                                ) ?: return
                                continue
                            } else {
                                markFailed(key, "Download authorization expired.")
                                return
                            }
                        }
                        RangeDownloadOutcome.Status.WAITING_FOR_WIFI -> {
                            liveTelemetryMap.remove(key)
                            updateItem(key) {
                                it.copy(
                                    status = OfflineDownloadStatus.WAITING_FOR_WIFI,
                                    downloadedBytes = outcome.downloadedBytes,
                                    verifiedChunks = outcome.verifiedChunks,
                                    completedChunksMaskHex = currentMaskHex,
                                    updatedAtMs = clockMs()
                                )
                            }
                            return
                        }
                        RangeDownloadOutcome.Status.FALLBACK_SINGLE_STREAM -> {
                            // Server didn't support 206 Partial Content -> fall through to sequential stream below.
                            deleteCiphertextFile(ciphertextFile.absolutePath)
                            Arrays.fill(rawDek, 0)
                            rawDek = keyWrapper.generateFreshContentKey()
                            wrappedKey = keyWrapper.wrapKey(rawDek, binding)
                            currentVerifiedChunks = 0
                            currentDownloadedBytes = 0L
                            currentMaskHex = ""
                            updateItem(key) {
                                it.copy(
                                    downloadedBytes = 0L,
                                    verifiedChunks = 0,
                                    completedChunksMaskHex = "",
                                    wrappedKeyIvBase64 = wrappedKey.ivBase64,
                                    wrappedKeyCipherBase64 = wrappedKey.cipherBase64,
                                    updatedAtMs = clockMs()
                                )
                            }
                        }
                        RangeDownloadOutcome.Status.FAILED -> {
                            markFailed(key, outcome.errorMessage ?: "Offline download failed.")
                            return
                        }
                    }
                }

                // Route 3: Sequential Range/Stream path (small files, 200-only origins, or tail resume <= 2 chunks)
                val requestBuilder = Request.Builder()
                    .url(serverOneUrl ?: grant.downloadUrl)
                    .get()

                // Attach ONLY grant-scoped media headers (never Worker session bearer or license_token).
                if (serverOneUrl == null) {
                    grant.headers.forEach { (headerName, headerValue) ->
                        requestBuilder.header(headerName, headerValue)
                    }
                }
                if (currentDownloadedBytes > 0L) {
                    requestBuilder.header("Range", "bytes=$currentDownloadedBytes-")
                }

                var shouldRenewAndRetry = false
                val transferClient = if (serverOneUrl == null) mediaHttpClient else serverOneClient
                transferClient.newCall(requestBuilder.build()).execute().use { response ->
                    if (serverOneUrl != null && (response.code != 200 ||
                            response.body?.contentType()?.let { it.type == "video" && it.subtype == "mp4" } != true)
                    ) {
                        markFailed(key, "Server 1 download failed. Tap Retry to try again.")
                        return
                    }
                    // Short-lived media bearer expired -> renew grant, verify content_version, and resume via Range.
                    if (serverOneUrl == null && response.code == 401 && bearerRenewalAttempts < MAX_MEDIA_BEARER_RENEWALS) {
                        bearerRenewalAttempts++
                        shouldRenewAndRetry = true
                        return@use
                    }

                    if (!response.isSuccessful && response.code != 206) {
                        markFailed(key, "Download failed (HTTP ${response.code}).")
                        return
                    }

                    if (currentDownloadedBytes > 0L && response.code == 200) {
                        deleteCiphertextFile(ciphertextFile.absolutePath)
                        Arrays.fill(rawDek, 0)
                        rawDek = keyWrapper.generateFreshContentKey()
                        wrappedKey = keyWrapper.wrapKey(rawDek, binding)
                        currentVerifiedChunks = 0
                        currentDownloadedBytes = 0L
                        currentMaskHex = ""
                        updateItem(key) {
                            it.copy(
                                downloadedBytes = 0L,
                                verifiedChunks = 0,
                                completedChunksMaskHex = "",
                                wrappedKeyIvBase64 = wrappedKey.ivBase64,
                                wrappedKeyCipherBase64 = wrappedKey.cipherBase64,
                                updatedAtMs = clockMs()
                            )
                        }
                    }

                    val body = response.body ?: run {
                        markFailed(key, "Empty response body from media server.")
                        return
                    }
                    val contentLength = body.contentLength().takeIf { it > 0L }
                    val resolvedTotalBytes = when {
                        response.code == 206 && contentLength != null -> currentDownloadedBytes + contentLength
                        response.code == 200 && contentLength != null -> contentLength
                        else -> sourceBytes
                    }

                    if (resolvedTotalBytes != null) {
                        val remaining = (resolvedTotalBytes - currentDownloadedBytes).coerceAtLeast(0L)
                        if (!hasSufficientStorage(remaining)) {
                            markFailed(key, LOW_STORAGE_ERROR)
                            return
                        }
                        updateItem(key) {
                            it.copy(
                                totalBytes = resolvedTotalBytes,
                                totalChunks = ((resolvedTotalBytes + effectiveChunkSize - 1) / effectiveChunkSize).toInt(),
                                updatedAtMs = clockMs()
                            )
                        }
                    }

                    val metrics = TransferMetricsTracker(clockMs = clockMs, initialBytes = currentDownloadedBytes)
                    val chunkBuffer = ByteArray(effectiveChunkSize)
                    var bufferedLen = 0
                    val dekBytes = rawDek

                    try {
                        RandomAccessFile(ciphertextFile, "rw").use { raf ->
                            val resumeFileOffset = ChunkedMediaCipher.chunkFileOffset(
                                currentVerifiedChunks,
                                effectiveChunkSize
                            )
                            if (raf.length() > resumeFileOffset) {
                                raf.setLength(resumeFileOffset)
                            }
                            raf.seek(resumeFileOffset)

                            body.byteStream().use { input ->
                                while (true) {
                                    if (!isTransferStillActive(key)) {
                                        throw CancellationException("Download paused or cancelled")
                                    }
                                    if (_wifiOnly.value && !networkStatusProvider.isWifiConnected()) {
                                        liveTelemetryMap.remove(key)
                                        updateItem(key) {
                                            it.copy(
                                                status = OfflineDownloadStatus.WAITING_FOR_WIFI,
                                                updatedAtMs = clockMs()
                                            )
                                        }
                                        return
                                    }

                                    // Proactive media bearer renewal if downloadExpiresAt is imminent during a large transfer.
                                    val dlExp = if (serverOneUrl == null) grant.downloadExpiresAtEpochMs else null
                                    if (dlExp != null &&
                                        clockMs() >= dlExp - MEDIA_BEARER_REFRESH_LEAD_MS &&
                                        bearerRenewalAttempts < MAX_MEDIA_BEARER_RENEWALS &&
                                        bufferedLen == 0 &&
                                        currentVerifiedChunks > 0
                                    ) {
                                        bearerRenewalAttempts++
                                        shouldRenewAndRetry = true
                                        break
                                    }

                                    val read = input.read(
                                        chunkBuffer,
                                        bufferedLen,
                                        effectiveChunkSize - bufferedLen
                                    )
                                    if (read == -1) break
                                    if (read == 0) continue
                                    bufferedLen += read

                                    if (bufferedLen == effectiveChunkSize) {
                                        if (!hasSufficientStorage(effectiveChunkSize.toLong())) {
                                            markFailed(key, LOW_STORAGE_ERROR)
                                            return
                                        }
                                        val encryptedFrame = ChunkedMediaCipher.encryptChunk(
                                            dek = dekBytes,
                                            plaintext = chunkBuffer,
                                            plaintextLength = bufferedLen,
                                            chunkIndex = currentVerifiedChunks,
                                            binding = binding
                                        )
                                        raf.seek(
                                            ChunkedMediaCipher.chunkFileOffset(
                                                currentVerifiedChunks,
                                                effectiveChunkSize
                                            )
                                        )
                                        raf.write(encryptedFrame)
                                        currentVerifiedChunks++
                                        currentDownloadedBytes += bufferedLen
                                        metrics.recordBytes(bufferedLen.toLong(), currentDownloadedBytes)
                                        bufferedLen = 0

                                        val telemetry = metrics.snapshot(resolvedTotalBytes)
                                        liveTelemetryMap[key] = LiveTelemetry(
                                            speedBytesPerSec = telemetry.speedBytesPerSec,
                                            etaSeconds = telemetry.etaSeconds,
                                            activeConcurrency = 1
                                        )
                                        updateProgressThrottled(
                                            key = key,
                                            downloadedBytes = currentDownloadedBytes,
                                            totalBytes = resolvedTotalBytes,
                                            verifiedChunks = currentVerifiedChunks,
                                            totalChunks = resolvedTotalBytes?.let {
                                                ((it + effectiveChunkSize - 1) / effectiveChunkSize).toInt()
                                            },
                                            maskHex = "",
                                            reusedCachedBytes = 0L
                                        )
                                    }
                                }

                                if (!shouldRenewAndRetry && bufferedLen > 0) {
                                    if (!hasSufficientStorage(bufferedLen.toLong())) {
                                        markFailed(key, LOW_STORAGE_ERROR)
                                        return
                                    }
                                    val encryptedFrame = ChunkedMediaCipher.encryptChunk(
                                        dek = dekBytes,
                                        plaintext = chunkBuffer,
                                        plaintextLength = bufferedLen,
                                        chunkIndex = currentVerifiedChunks,
                                        binding = binding
                                    )
                                    raf.seek(
                                        ChunkedMediaCipher.chunkFileOffset(
                                            currentVerifiedChunks,
                                            effectiveChunkSize
                                        )
                                    )
                                    raf.write(encryptedFrame)
                                    currentVerifiedChunks++
                                    currentDownloadedBytes += bufferedLen
                                    bufferedLen = 0
                                }
                            }
                            raf.fd.sync()
                        }
                    } finally {
                        Arrays.fill(chunkBuffer, 0)
                    }

                    if (shouldRenewAndRetry) {
                        return@use
                    }

                    if (currentDownloadedBytes <= 0L || currentVerifiedChunks <= 0) {
                        markFailed(key, "Downloaded stream contained no media bytes.")
                        return
                    }
                    if (serverOneUrl != null && resolvedTotalBytes != null &&
                        currentDownloadedBytes != resolvedTotalBytes
                    ) {
                        markFailed(key, "Server 1 download was incomplete. Tap Retry to try again.")
                        return
                    }

                    finalizeAndMarkReady(
                        key = key,
                        ciphertextFile = ciphertextFile,
                        rawDek = dekBytes,
                        effectiveChunkSize = effectiveChunkSize,
                        downloadedBytes = currentDownloadedBytes,
                        totalBytes = resolvedTotalBytes ?: currentDownloadedBytes,
                        verifiedChunks = currentVerifiedChunks,
                        binding = binding
                    )
                    return
                }

                if (shouldRenewAndRetry) {
                    val renewed = renewGrantAfter401(
                        key = key,
                        lessonId = lessonId,
                        accountId = accountId,
                        deviceId = deviceId,
                        requestedQuality = requestedQuality,
                        supportedCodecs = supportedCodecs,
                        previousGrant = grant,
                        ciphertextFile = ciphertextFile,
                        rawDek = rawDek,
                        binding = binding
                    ) ?: return
                    if (renewed.contentVersion != grant.contentVersion) {
                        deleteCiphertextFile(ciphertextFile.absolutePath)
                        Arrays.fill(rawDek, 0)
                        binding = ChunkAuthBinding(
                            lessonId = lessonId,
                            contentVersion = renewed.contentVersion,
                            accountId = accountId,
                            deviceId = deviceId
                        )
                        rawDek = keyWrapper.generateFreshContentKey()
                        wrappedKey = keyWrapper.wrapKey(rawDek, binding)
                        currentVerifiedChunks = 0
                        currentDownloadedBytes = 0L
                        currentMaskHex = ""
                    }
                    grant = renewed
                    continue
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            markFailed(key, if (serverOneUrl == null) e.localizedMessage ?: "Offline download failed."
                else "Server 1 download failed. Tap Retry to try again.")
        } finally {
            liveTelemetryMap.remove(key)
            lastDiskPersistMsMap.remove(key)
            Arrays.fill(rawDek, 0)
            updateForegroundNotification()
        }
    }

    private suspend fun renewGrantAfter401(
        key: String,
        lessonId: Long,
        accountId: String,
        deviceId: String,
        requestedQuality: String,
        supportedCodecs: List<String>,
        previousGrant: OfflineGrant,
        ciphertextFile: File,
        rawDek: ByteArray,
        binding: ChunkAuthBinding
    ): OfflineGrant? {
        val renewed = awaitOfflineGrant(
            key = key,
            lessonId = lessonId,
            accountId = accountId,
            deviceId = deviceId,
            preferredQuality = requestedQuality,
            supportedCodecs = supportedCodecs,
            preferServerOne = false
        ) ?: return null
        if (!renewed.isOfflineAllowed || !isApprovedDownloadUrl(renewed.downloadUrl)) {
            markFailed(key, "Renewed offline download grant was rejected.")
            return null
        }
        return renewed
    }

    private fun finalizeAndMarkReady(
        key: String,
        ciphertextFile: File,
        rawDek: ByteArray,
        effectiveChunkSize: Int,
        downloadedBytes: Long,
        totalBytes: Long,
        verifiedChunks: Int,
        binding: ChunkAuthBinding,
        reusedCachedBytes: Long = 0L
    ) {
        liveTelemetryMap.remove(key)
        updateItem(key) {
            it.copy(
                status = OfflineDownloadStatus.VERIFYING,
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes,
                verifiedChunks = verifiedChunks,
                totalChunks = verifiedChunks,
                completedChunksMaskHex = "",
                reusedCachedBytes = reusedCachedBytes,
                downloadSpeedBytesPerSec = 0L,
                etaSeconds = null,
                activeConcurrency = 1,
                updatedAtMs = clockMs()
            )
        }
        verifyDownloadedChunks(
            file = ciphertextFile,
            rawDek = rawDek,
            chunkSize = effectiveChunkSize,
            totalPlaintextBytes = downloadedBytes,
            chunkCount = verifiedChunks,
            binding = binding
        )

        updateItem(key) {
            it.copy(
                status = OfflineDownloadStatus.READY,
                downloadedBytes = downloadedBytes,
                totalBytes = downloadedBytes,
                verifiedChunks = verifiedChunks,
                totalChunks = verifiedChunks,
                completedChunksMaskHex = "",
                reusedCachedBytes = reusedCachedBytes,
                downloadSpeedBytesPerSec = 0L,
                etaSeconds = null,
                activeConcurrency = 1,
                preparingPhase = null,
                preparingProgressPercent = null,
                needsRedownload = false,
                accessRevoked = false,
                errorMessage = null,
                updatedAtMs = clockMs()
            )
        }
    }

    private fun isTransferStillActive(key: String): Boolean {
        if (!scope.isActive) return false
        val activeJob = activeJobs[key]
        return activeJob == null || activeJob.isActive
    }

    private fun updateProgressThrottled(
        key: String,
        downloadedBytes: Long,
        totalBytes: Long?,
        verifiedChunks: Int,
        totalChunks: Int?,
        maskHex: String,
        reusedCachedBytes: Long
    ) {
        val now = clockMs()
        val published = synchronized(stateLock) {
            val existing = allItems[key] ?: return
            val lastPersist = lastDiskPersistMsMap[key] ?: 0L
            val shouldPersistToDisk = (now - lastPersist) >= DISK_CHECKPOINT_INTERVAL_MS
            allItems[key] = existing.copy(
                downloadedBytes = downloadedBytes,
                totalBytes = totalBytes ?: existing.totalBytes,
                verifiedChunks = verifiedChunks,
                totalChunks = totalChunks ?: existing.totalChunks,
                completedChunksMaskHex = maskHex,
                reusedCachedBytes = reusedCachedBytes,
                updatedAtMs = now
            )
            val lastPublish = lastProgressPublishMs
            val shouldPublish = lastPublish == null || now - lastPublish >= PROGRESS_PUBLISH_INTERVAL_MS
            if (shouldPersistToDisk) {
                lastDiskPersistMsMap[key] = now
                persistAndPublishLocked()
            } else if (shouldPublish) {
                publishStateLocked()
            }
            if (shouldPersistToDisk || shouldPublish) lastProgressPublishMs = now
            shouldPersistToDisk || shouldPublish
        }
        if (published) updateForegroundNotification()
    }

    private suspend fun awaitOfflineGrant(
        key: String,
        lessonId: Long,
        accountId: String,
        deviceId: String,
        preferredQuality: String,
        supportedCodecs: List<String>,
        preferServerOne: Boolean = true
    ): OfflineGrant? {
        var pollCount = 0
        while (true) {
            if (!scope.isActive) throw CancellationException("Download scope cancelled")
            val activeJob = activeJobs[key]
            if (activeJob != null && !activeJob.isActive) {
                throw CancellationException("Download paused or cancelled")
            }

            when (
                val result = grantProvider.requestOfflineGrant(
                    lessonId = lessonId,
                    accountId = accountId,
                    deviceId = deviceId,
                    preferredQuality = preferredQuality,
                    supportedCodecs = supportedCodecs,
                    preferServerOne = preferServerOne
                )
            ) {
                is OfflineGrantRequestResult.Granted -> return result.grant
                is OfflineGrantRequestResult.Preparing -> {
                    pollCount++
                    if (pollCount > MAX_GRANT_PREPARE_POLLS) {
                        markFailed(
                            key,
                            "Video preparation for offline download timed out. Tap Retry to check again."
                        )
                        return null
                    }
                    updateItem(key) {
                        it.copy(
                            status = OfflineDownloadStatus.DOWNLOADING,
                            preparingPhase = result.phase ?: result.message,
                            preparingProgressPercent = result.progressPercent,
                            errorMessage = null,
                            updatedAtMs = clockMs()
                        )
                    }
                    updateForegroundNotification()
                    delayProvider(result.retryAfterSeconds * 1000L)
                }
                is OfflineGrantRequestResult.Denied -> {
                    updateItem(key) {
                        it.copy(
                            status = OfflineDownloadStatus.FAILED,
                            accessRevoked = true,
                            preparingPhase = null,
                            preparingProgressPercent = null,
                            errorMessage = result.reason,
                            updatedAtMs = clockMs()
                        )
                    }
                    updateForegroundNotification()
                    return null
                }
                is OfflineGrantRequestResult.Error -> {
                    markFailed(key, result.message)
                    return null
                }
            }
        }
    }

    private fun verifyDownloadedChunks(
        file: File,
        rawDek: ByteArray,
        chunkSize: Int,
        totalPlaintextBytes: Long,
        chunkCount: Int,
        binding: ChunkAuthBinding
    ) {
        EncryptedChunkFileReader(
            file = file,
            rawDek = rawDek.copyOf(),
            chunkSize = chunkSize,
            totalPlaintextBytes = totalPlaintextBytes,
            binding = binding
        ).use { reader ->
            val probe = ByteArray(1)
            if (reader.readAt(0L, probe, 0, 1) <= 0) {
                throw IOException("Verification failed on first chunk.")
            }
            if (chunkCount > 2) {
                val midOffset = (totalPlaintextBytes / 2L).coerceAtLeast(0L)
                if (reader.readAt(midOffset, probe, 0, 1) <= 0) {
                    throw IOException("Verification failed on middle chunk.")
                }
            }
            if (chunkCount > 1) {
                val lastOffset = (totalPlaintextBytes - 1L).coerceAtLeast(0L)
                if (reader.readAt(lastOffset, probe, 0, 1) <= 0) {
                    throw IOException("Verification failed on final chunk.")
                }
            }
        }
    }

    @Throws(IOException::class)
    override fun resolveForPlayback(lessonId: Long): ResolvedOfflineStream {
        val accountId = currentAccountId
            ?: throw IOException("Sign in required to play offline downloads.")
        val deviceId = deviceIdProvider.getDeviceId()
        val now = clockMs()

        val item = synchronized(stateLock) {
            val found = allItems[itemKey(accountId, lessonId)]
                ?: throw IOException("No offline copy found for lesson $lessonId.")
            if (found.isExpired(now)) {
                allItems[itemKey(accountId, lessonId)] = found.copy(
                    status = OfflineDownloadStatus.EXPIRED,
                    errorMessage = WorkerOfflineGrantProvider.EXPIRED_ACCESS_REASON,
                    updatedAtMs = now
                )
                persistAndPublishLocked()
                throw IOException(WorkerOfflineGrantProvider.EXPIRED_ACCESS_REASON)
            }
            found
        }

        if (!item.isPlayableOffline(accountId, deviceId, now)) {
            throw IOException("Offline download is not authorized for this account or device.")
        }
        if (item.licenseToken.isNotBlank()) {
            when (
                val verified = grantProvider.verifyPersistedLicense(
                    licenseToken = item.licenseToken,
                    expectedAccountId = accountId,
                    expectedLessonId = lessonId,
                    expectedDeviceId = deviceId,
                    expectedContentVersion = item.contentVersion,
                    expectedGrantId = item.grantId.takeIf { it.isNotBlank() },
                    nowMs = now
                )
            ) {
                is LicenseVerificationResult.Valid -> Unit
                is LicenseVerificationResult.Expired -> {
                    synchronized(stateLock) {
                        allItems[itemKey(accountId, lessonId)] = item.copy(
                            status = OfflineDownloadStatus.EXPIRED,
                            errorMessage = verified.reason,
                            updatedAtMs = now
                        )
                        persistAndPublishLocked()
                    }
                    throw IOException(verified.reason)
                }
                is LicenseVerificationResult.Invalid -> {
                    throw IOException(verified.reason)
                }
            }
        }
        val file = File(item.ciphertextPath)
        if (!isSafePrivateFile(item.ciphertextPath) || !file.exists()) {
            throw IOException("Offline encrypted media file is missing.")
        }

        val binding = ChunkAuthBinding(
            lessonId = item.lessonId,
            contentVersion = item.contentVersion,
            accountId = item.accountId,
            deviceId = item.deviceId
        )
        val rawDek = try {
            keyWrapper.unwrapKey(
                wrapped = WrappedContentKey(
                    ivBase64 = item.wrappedKeyIvBase64,
                    cipherBase64 = item.wrappedKeyCipherBase64
                ),
                binding = binding
            )
        } catch (e: Exception) {
            throw IOException("Failed to unwrap offline decryption key for this device/account.", e)
        }

        return ResolvedOfflineStream(
            lessonId = item.lessonId,
            ciphertextFile = file,
            rawDek = rawDek,
            chunkSize = item.chunkSize,
            totalPlaintextBytes = item.downloadedBytes,
            binding = binding
        )
    }

    private fun scheduleQueuedDownloads() {
        if (!autoStartDownloads) return
        val accountId = currentAccountId ?: return
        val maxConcurrent = if (activePlaybackCounter.get() > 0) 1 else MAX_CONCURRENT_DOWNLOADS

        val toLaunch = synchronized(stateLock) {
            val runningCount = activeJobs.values.count { !it.isCompleted }
            val availableSlots = (maxConcurrent - runningCount).coerceAtLeast(0)
            if (availableSlots == 0) return
            allItems.values
                .filter {
                    it.accountId == accountId &&
                        it.status == OfflineDownloadStatus.QUEUED &&
                        itemKey(it.accountId, it.lessonId) !in switchingSources &&
                        activeJobs[itemKey(it.accountId, it.lessonId)] == null
                }
                .take(availableSlots)
                .map { item ->
                    val key = itemKey(item.accountId, item.lessonId)
                    scope.launch(start = CoroutineStart.LAZY) {
                        executeDownloadForLesson(item.lessonId)
                    }.also { job ->
                        activeJobs[key] = job
                        job.invokeOnCompletion {
                            activeJobs.remove(key, job)
                            scheduleQueuedDownloads()
                        }
                    }
                }
        }
        toLaunch.forEach { it.start() }
    }

    private fun markFailed(key: String, reason: String) {
        liveTelemetryMap.remove(key)
        updateItem(key) {
            it.copy(
                status = OfflineDownloadStatus.FAILED,
                errorMessage = reason,
                downloadSpeedBytesPerSec = 0L,
                etaSeconds = null,
                activeConcurrency = 1,
                updatedAtMs = clockMs()
            )
        }
        updateForegroundNotification()
    }

    private fun updateItem(key: String, transform: (OfflineDownloadItem) -> OfflineDownloadItem) {
        synchronized(stateLock) {
            val existing = allItems[key] ?: return
            allItems[key] = transform(existing)
            persistAndPublishLocked()
        }
    }

    private fun enforceExpiryLocked(now: Long): Boolean {
        var changed = false
        allItems.entries.toList().forEach { (key, item) ->
            if (item.status == OfflineDownloadStatus.READY && item.isExpired(now)) {
                allItems[key] = item.copy(
                    status = OfflineDownloadStatus.EXPIRED,
                    updatedAtMs = now
                )
                changed = true
            }
        }
        return changed
    }

    private fun persistAndPublishLocked() {
        queueStore.save(
            OfflineQueueSnapshot(
                wifiOnly = _wifiOnly.value,
                defaultQuality = _defaultQuality.value.key,
                rememberQualityChoice = _rememberQualityChoice.value,
                items = allItems.values.toList()
            )
        )
        publishStateLocked()
    }

    private fun publishStateLocked() {
        val accountId = currentAccountId
        val visible = if (accountId == null) {
            emptyList()
        } else {
            allItems.values
                .filter { it.accountId == accountId }
                .map { attachTelemetry(itemKey(it.accountId, it.lessonId), it) }
                .sortedByDescending { it.updatedAtMs }
        }
        _downloads.value = visible
        _totalStorageUsedBytes.value = visible.sumOf { item ->
            val f = File(item.ciphertextPath)
            if (f.exists()) f.length() else item.downloadedBytes.coerceAtLeast(0L)
        }
    }

    private fun attachTelemetry(key: String, item: OfflineDownloadItem): OfflineDownloadItem {
        val telemetry = liveTelemetryMap[key] ?: return item
        return item.copy(
            downloadSpeedBytesPerSec = telemetry.speedBytesPerSec,
            etaSeconds = telemetry.etaSeconds,
            activeConcurrency = telemetry.activeConcurrency
        )
    }

    private fun updateForegroundNotification() {
        val active = synchronized(stateLock) {
            allItems.values
                .filter {
                    it.status == OfflineDownloadStatus.DOWNLOADING ||
                        it.status == OfflineDownloadStatus.VERIFYING
                }
                .map { attachTelemetry(itemKey(it.accountId, it.lessonId), it) }
        }
        if (active.isEmpty()) {
            foregroundNotifier.onAllFinished()
        } else {
            val totalKnown = active.mapNotNull { it.totalBytes }.takeIf { it.size == active.size }?.sum()
            val percent = if (totalKnown != null && totalKnown > 0L) {
                ((active.sumOf { it.downloadedBytes }.toDouble() / totalKnown.toDouble()) * 100.0)
                    .toInt()
                    .coerceIn(0, 100)
            } else {
                null
            }
            val leadItem = active.firstOrNull()
            val detail = buildList {
                if (leadItem != null && leadItem.downloadSpeedBytesPerSec > 0L) {
                    add(formatSpeed(leadItem.downloadSpeedBytesPerSec))
                }
                leadItem?.etaSeconds?.takeIf { it > 0L }?.let { add(formatEta(it)) }
            }.joinToString(" • ").takeIf { it.isNotBlank() }

            foregroundNotifier.onProgressUpdated(
                activeCount = active.size,
                progressPercent = percent,
                currentTitle = leadItem?.lessonTitle,
                transferDetail = detail
            )
        }
    }

    private fun cancelActiveJobsForAccount(accountId: String) {
        val prefix = "$accountId:"
        activeJobs.entries.toList().forEach { (key, job) ->
            if (key.startsWith(prefix)) {
                job.cancel()
                activeJobs.remove(key)
            }
        }
    }

    private fun hasSufficientStorage(requiredBytes: Long): Boolean {
        val available = freeSpaceProvider.availableBytes(storageDir)
        return available >= requiredBytes + minFreeHeadroomBytes
    }

    private fun isApprovedDownloadUrl(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        if (allowLoopbackForTests && (parsed.host == "127.0.0.1" || parsed.host == "localhost")) {
            return true
        }
        if (!parsed.isHttps || parsed.port != 443) return false
        return parsed.host.equals(ApiConstants.MEDIA_HOST, ignoreCase = true)
    }

    private fun isSafePrivateFile(path: String): Boolean {
        if (path.isBlank()) return false
        return runCatching {
            val rootCanonical = storageDir.canonicalPath
            val fileCanonical = File(path).canonicalPath
            fileCanonical.startsWith(rootCanonical + File.separator)
        }.getOrDefault(false)
    }

    private fun buildCiphertextFile(accountId: String, lessonId: Long): File {
        val accountDir = File(storageDir, sanitizeSegment(accountId))
        if (!accountDir.exists()) accountDir.mkdirs()
        return File(accountDir, "lesson_${lessonId}.encbin")
    }

    private fun deleteCiphertextFile(path: String) {
        if (path.isBlank()) return
        runCatching {
            val file = File(path)
            if (file.exists()) file.delete()
        }
    }

    private fun itemKey(accountId: String, lessonId: Long): String = "$accountId:$lessonId"

    private fun sanitizeSegment(raw: String): String =
        raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "account" }

    companion object {
        const val OFFLINE_DIR_NAME = "offline_media"
        const val MAX_CONCURRENT_DOWNLOADS = 2
        const val MAX_MEDIA_BEARER_RENEWALS = 5
        const val MAX_GRANT_PREPARE_POLLS = 120
        const val MEDIA_BEARER_REFRESH_LEAD_MS = 15_000L
        const val DEFAULT_MIN_FREE_HEADROOM_BYTES = 50L * 1024L * 1024L // 50 MiB safety margin
        const val LOW_STORAGE_ERROR = "Not enough storage space to complete this offline download."
        private const val PROGRESS_PUBLISH_INTERVAL_MS = 250L
        private const val DISK_CHECKPOINT_INTERVAL_MS = 1_500L
        private const val ELIGIBILITY_CACHE_TTL_MS = 60_000L
        private const val CONCURRENT_MIN_TOTAL_CHUNKS = 4
        private const val CONCURRENT_MIN_REMAINING_CHUNKS = 3

        fun formatBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1024L -> "$safe B"
                safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
                safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
                else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            }
        }

        fun formatSpeed(bytesPerSec: Long): String {
            val safe = bytesPerSec.coerceAtLeast(0L)
            return "${formatBytes(safe)}/s"
        }

        fun formatEta(seconds: Long): String {
            val s = seconds.coerceAtLeast(0L)
            return when {
                s < 60L -> "${s}s left"
                s < 3600L -> {
                    val m = s / 60L
                    val rem = s % 60L
                    if (rem > 0L) "${m}m ${rem}s left" else "${m}m left"
                }
                else -> {
                    val h = s / 3600L
                    val m = (s % 3600L) / 60L
                    "${h}h ${m}m left"
                }
            }
        }
    }
}

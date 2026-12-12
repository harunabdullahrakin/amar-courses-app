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
 * Security & Architecture invariants:
 * - Zero plaintext video bytes ever touch disk; incoming response bytes stream directly into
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
    private val autoStartDownloads: Boolean = true
) : OfflineStreamResolver {

    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val stateLock = Any()

    // All stored items across accounts (persisted in queue_v1.json)
    private val allItems = LinkedHashMap<String, OfflineDownloadItem>()
    private val activeJobs = ConcurrentHashMap<String, Job>()
    private val activePlaybackCounter = AtomicInteger(0)

    @Volatile
    private var currentAccountId: String? = null

    private val _wifiOnly = MutableStateFlow(false)
    val wifiOnly: StateFlow<Boolean> = _wifiOnly.asStateFlow()

    private val _downloads = MutableStateFlow<List<OfflineDownloadItem>>(emptyList())
    val downloads: StateFlow<List<OfflineDownloadItem>> = _downloads.asStateFlow()

    private val _totalStorageUsedBytes = MutableStateFlow(0L)
    val totalStorageUsedBytes: StateFlow<Long> = _totalStorageUsedBytes.asStateFlow()

    val isOfflineFeatureEnabled: Boolean
        get() = grantProvider.isRealOfflineGrantSupported

    init {
        if (!storageDir.exists()) storageDir.mkdirs()
        restorePersistedQueue()
    }

    private fun restorePersistedQueue() {
        val snapshot = queueStore.load()
        val now = clockMs()
        synchronized(stateLock) {
            _wifiOnly.value = snapshot.wifiOnly
            allItems.clear()
            snapshot.items.forEach { loaded ->
                val normalized = when {
                    loaded.status == OfflineDownloadStatus.DOWNLOADING ||
                        loaded.status == OfflineDownloadStatus.VERIFYING -> {
                        loaded.copy(
                            status = OfflineDownloadStatus.QUEUED,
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
        // Cancel any active jobs belonging to the previous account before switching context.
        if (previous != null) {
            cancelActiveJobsForAccount(previous)
        }
        currentAccountId = normalized
        synchronized(stateLock) {
            enforceExpiryLocked(clockMs())
            publishStateLocked()
        }
        if (normalized != null) {
            scheduleQueuedDownloads()
        }
    }

    fun wipeAccountData(accountId: String?) {
        val target = accountId?.trim()?.takeIf { it.isNotEmpty() } ?: return
        cancelActiveJobsForAccount(target)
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
        // Also remove any orphaned account directory if present.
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

    suspend fun checkLessonOfflineEligibility(lessonId: Long): OfflineEligibility {
        grantProvider.refreshCapabilities(force = false)
        if (!grantProvider.isRealOfflineGrantSupported) {
            return OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = WorkerOfflineGrantProvider.DISABLED_REASON
            )
        }
        return grantProvider.checkEligibility(lessonId)
    }

    fun getDownloadForLesson(lessonId: Long): OfflineDownloadItem? {
        val accountId = currentAccountId ?: return null
        synchronized(stateLock) {
            return allItems[itemKey(accountId, lessonId)]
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
        lessonTitle: String
    ): AppResult<OfflineDownloadItem> {
        val accountId = currentAccountId
            ?: return AppResult.Error("Sign in to download lessons for offline study.")
        if (!grantProvider.isRealOfflineGrantSupported) {
            return AppResult.Error(WorkerOfflineGrantProvider.DISABLED_REASON)
        }
        val deviceId = deviceIdProvider.getDeviceId()
        val key = itemKey(accountId, lessonId)
        val now = clockMs()
        val initialStatus = if (_wifiOnly.value && !networkStatusProvider.isWifiConnected()) {
            OfflineDownloadStatus.WAITING_FOR_WIFI
        } else {
            OfflineDownloadStatus.QUEUED
        }

        val item = synchronized(stateLock) {
            val existing = allItems[key]
            val updated = if (existing != null) {
                existing.copy(
                    courseId = courseId,
                    courseTitle = courseTitle,
                    lessonTitle = lessonTitle,
                    status = initialStatus,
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
                    updatedAtMs = now
                )
            }
            allItems[key] = updated
            persistAndPublishLocked()
            updated
        }
        scheduleQueuedDownloads()
        return AppResult.Success(item)
    }

    fun pauseDownload(lessonId: Long) {
        val accountId = currentAccountId ?: return
        val key = itemKey(accountId, lessonId)
        activeJobs.remove(key)?.cancel()
        synchronized(stateLock) {
            val existing = allItems[key] ?: return
            if (existing.status == OfflineDownloadStatus.DOWNLOADING ||
                existing.status == OfflineDownloadStatus.QUEUED ||
                existing.status == OfflineDownloadStatus.WAITING_FOR_WIFI
            ) {
                allItems[key] = existing.copy(
                    status = OfflineDownloadStatus.PAUSED,
                    updatedAtMs = clockMs()
                )
                persistAndPublishLocked()
            }
        }
        updateForegroundNotification()
        scheduleQueuedDownloads()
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
                        allItems[key] = item.copy(
                            status = OfflineDownloadStatus.WAITING_FOR_WIFI,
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
            deviceId = deviceId
        ) ?: return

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
        if (!isApprovedDownloadUrl(grant.downloadUrl)) {
            markFailed(key, "Blocked unapproved media download host.")
            return
        }

        val ciphertextFile = File(initialItem.ciphertextPath.ifBlank {
            buildCiphertextFile(accountId, lessonId).absolutePath
        })
        ciphertextFile.parentFile?.mkdirs()

        // Determine whether we can resume from verified chunks or must restart with a fresh DEK.
        val versionChanged = initialItem.contentVersion.isNotBlank() &&
            initialItem.contentVersion != grant.contentVersion
        val canAttemptResume = !versionChanged &&
            initialItem.verifiedChunks > 0 &&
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
            } else {
                deleteCiphertextFile(ciphertextFile.absolutePath)
                rawDek = keyWrapper.generateFreshContentKey()
                wrappedKey = keyWrapper.wrapKey(rawDek, binding)
                startChunkIndex = 0
            }
        } else {
            if (ciphertextFile.exists()) {
                deleteCiphertextFile(ciphertextFile.absolutePath)
            }
            rawDek = keyWrapper.generateFreshContentKey()
            wrappedKey = keyWrapper.wrapKey(rawDek, binding)
            startChunkIndex = 0
        }

        val effectiveChunkSize = initialItem.chunkSize.coerceAtLeast(1024)
        var currentVerifiedChunks = startChunkIndex
        var currentDownloadedBytes = startChunkIndex.toLong() * effectiveChunkSize.toLong()
        var bearerRenewalAttempts = 0

        try {
            while (true) {
                // Pre-flight storage check before network transfer.
                val knownRemaining = grant.totalBytes?.let { (it - currentDownloadedBytes).coerceAtLeast(0L) }
                    ?: effectiveChunkSize.toLong()
                if (!hasSufficientStorage(knownRemaining)) {
                    markFailed(key, LOW_STORAGE_ERROR)
                    return
                }

                updateItem(key) {
                    it.copy(
                        contentVersion = grant.contentVersion,
                        totalBytes = grant.totalBytes ?: it.totalBytes,
                        downloadedBytes = currentDownloadedBytes,
                        verifiedChunks = currentVerifiedChunks,
                        expiresAtEpochMs = grant.expiresAtEpochMs,
                        grantId = grant.grantId,
                        licenseToken = grant.licenseToken.orEmpty(),
                        downloadExpiresAtEpochMs = grant.downloadExpiresAtEpochMs,
                        preparingPhase = null,
                        preparingProgressPercent = null,
                        ciphertextPath = ciphertextFile.absolutePath,
                        wrappedKeyIvBase64 = wrappedKey.ivBase64,
                        wrappedKeyCipherBase64 = wrappedKey.cipherBase64,
                        downloadUrl = grant.downloadUrl,
                        mimeType = grant.mimeType,
                        updatedAtMs = clockMs()
                    )
                }

                val requestBuilder = Request.Builder()
                    .url(grant.downloadUrl)
                    .get()

                // Attach ONLY grant-scoped media headers (never Worker session bearer or license_token).
                grant.headers.forEach { (headerName, headerValue) ->
                    requestBuilder.header(headerName, headerValue)
                }
                if (currentDownloadedBytes > 0L) {
                    requestBuilder.header("Range", "bytes=$currentDownloadedBytes-")
                }

                var shouldRenewAndRetry = false
                mediaHttpClient.newCall(requestBuilder.build()).execute().use { response ->
                    // Short-lived media bearer expired -> renew grant, verify content_version, and resume via Range.
                    if (response.code == 401 && bearerRenewalAttempts < MAX_MEDIA_BEARER_RENEWALS) {
                        bearerRenewalAttempts++
                        shouldRenewAndRetry = true
                        return@use
                    }

                    if (!response.isSuccessful && response.code != 206) {
                        markFailed(key, "Download failed (HTTP ${response.code}).")
                        return
                    }

                    // If we requested Range resume but server responded 200 OK instead of 206 Partial Content,
                    // restart cleanly from chunk 0 with a brand-new DEK so nonces & offsets stay strictly valid.
                    if (currentDownloadedBytes > 0L && response.code == 200) {
                        deleteCiphertextFile(ciphertextFile.absolutePath)
                        Arrays.fill(rawDek, 0)
                        rawDek = keyWrapper.generateFreshContentKey()
                        wrappedKey = keyWrapper.wrapKey(rawDek, binding)
                        currentVerifiedChunks = 0
                        currentDownloadedBytes = 0L
                        updateItem(key) {
                            it.copy(
                                downloadedBytes = 0L,
                                verifiedChunks = 0,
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
                        else -> grant.totalBytes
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

                    val chunkBuffer = ByteArray(effectiveChunkSize)
                    var bufferedLen = 0
                    val dekBytes = rawDek

                    try {
                        RandomAccessFile(ciphertextFile, "rw").use { raf ->
                            // Truncate any unverified trailing partial bytes from an earlier crash.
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
                                    if (!scope.isActive) throw CancellationException("Download scope cancelled")
                                    val activeJob = activeJobs[key]
                                    if (activeJob != null && !activeJob.isActive) {
                                        throw CancellationException("Download paused or cancelled")
                                    }
                                    if (_wifiOnly.value && !networkStatusProvider.isWifiConnected()) {
                                        updateItem(key) {
                                            it.copy(
                                                status = OfflineDownloadStatus.WAITING_FOR_WIFI,
                                                updatedAtMs = clockMs()
                                            )
                                        }
                                        return
                                    }

                                    // Proactive media bearer renewal if downloadExpiresAt is imminent during a large transfer.
                                    val dlExp = grant.downloadExpiresAtEpochMs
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
                                        bufferedLen = 0

                                        updateItem(key) {
                                            it.copy(
                                                downloadedBytes = currentDownloadedBytes,
                                                verifiedChunks = currentVerifiedChunks,
                                                updatedAtMs = clockMs()
                                            )
                                        }
                                        updateForegroundNotification()
                                    }
                                }

                                // Flush final partial chunk if transfer finished naturally (not renewing).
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

                    // Transition to VERIFYING and authenticate first + last chunks before marking READY.
                    updateItem(key) {
                        it.copy(
                            status = OfflineDownloadStatus.VERIFYING,
                            downloadedBytes = currentDownloadedBytes,
                            totalBytes = resolvedTotalBytes ?: currentDownloadedBytes,
                            verifiedChunks = currentVerifiedChunks,
                            totalChunks = currentVerifiedChunks,
                            updatedAtMs = clockMs()
                        )
                    }
                    verifyDownloadedChunks(
                        file = ciphertextFile,
                        rawDek = dekBytes,
                        chunkSize = effectiveChunkSize,
                        totalPlaintextBytes = currentDownloadedBytes,
                        chunkCount = currentVerifiedChunks,
                        binding = binding
                    )

                    updateItem(key) {
                        it.copy(
                            status = OfflineDownloadStatus.READY,
                            downloadedBytes = currentDownloadedBytes,
                            totalBytes = currentDownloadedBytes,
                            verifiedChunks = currentVerifiedChunks,
                            totalChunks = currentVerifiedChunks,
                            preparingPhase = null,
                            preparingProgressPercent = null,
                            needsRedownload = false,
                            accessRevoked = false,
                            errorMessage = null,
                            updatedAtMs = clockMs()
                        )
                    }
                    return
                }

                if (shouldRenewAndRetry) {
                    val renewed = awaitOfflineGrant(
                        key = key,
                        lessonId = lessonId,
                        accountId = accountId,
                        deviceId = deviceId
                    ) ?: return
                    if (!renewed.isOfflineAllowed || !isApprovedDownloadUrl(renewed.downloadUrl)) {
                        markFailed(key, "Renewed offline download grant was rejected.")
                        return
                    }
                    if (renewed.contentVersion != grant.contentVersion) {
                        // Content version changed mid-transfer -> wipe partial ciphertext & mint fresh DEK.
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
                    }
                    grant = renewed
                    continue
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            markFailed(key, e.localizedMessage ?: "Offline download failed.")
        } finally {
            Arrays.fill(rawDek, 0)
            updateForegroundNotification()
        }
    }

    private suspend fun awaitOfflineGrant(
        key: String,
        lessonId: Long,
        accountId: String,
        deviceId: String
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
                    deviceId = deviceId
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
            val runningCount = activeJobs.values.count { it.isActive }
            val availableSlots = (maxConcurrent - runningCount).coerceAtLeast(0)
            if (availableSlots == 0) return
            allItems.values
                .filter {
                    it.accountId == accountId &&
                        it.status == OfflineDownloadStatus.QUEUED &&
                        activeJobs[itemKey(it.accountId, it.lessonId)]?.isActive != true
                }
                .take(availableSlots)
        }

        toLaunch.forEach { item ->
            val key = itemKey(item.accountId, item.lessonId)
            val job = scope.launch(start = CoroutineStart.LAZY) {
                try {
                    executeDownloadForLesson(item.lessonId)
                } finally {
                    activeJobs.remove(key)
                    scheduleQueuedDownloads()
                }
            }
            activeJobs[key] = job
            job.start()
        }
    }

    private fun markFailed(key: String, reason: String) {
        updateItem(key) {
            it.copy(
                status = OfflineDownloadStatus.FAILED,
                errorMessage = reason,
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
                .sortedByDescending { it.updatedAtMs }
        }
        _downloads.value = visible
        _totalStorageUsedBytes.value = visible.sumOf { item ->
            val f = File(item.ciphertextPath)
            if (f.exists()) f.length() else item.downloadedBytes.coerceAtLeast(0L)
        }
    }

    private fun updateForegroundNotification() {
        val active = synchronized(stateLock) {
            allItems.values.filter {
                it.status == OfflineDownloadStatus.DOWNLOADING ||
                    it.status == OfflineDownloadStatus.VERIFYING
            }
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
            foregroundNotifier.onProgressUpdated(
                activeCount = active.size,
                progressPercent = percent,
                currentTitle = active.firstOrNull()?.lessonTitle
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

        fun formatBytes(bytes: Long): String {
            val safe = bytes.coerceAtLeast(0L)
            return when {
                safe < 1024L -> "$safe B"
                safe < 1024L * 1024L -> String.format(Locale.US, "%.1f KB", safe / 1024.0)
                safe < 1024L * 1024L * 1024L -> String.format(Locale.US, "%.1f MB", safe / (1024.0 * 1024.0))
                else -> String.format(Locale.US, "%.2f GB", safe / (1024.0 * 1024.0 * 1024.0))
            }
        }
    }
}

package com.example.core.update

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.pm.PackageInfoCompat
import androidx.core.content.FileProvider
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest

interface PackageInstallPermissionChecker {
    fun canRequestPackageInstalls(): Boolean
}

fun interface BetaUpdateEligibility {
    suspend fun isEnrolled(): Boolean
}

fun interface ManagedUpdateFeed {
    suspend fun check(): ManagedUpdateDto?
}

interface ApkInstaller {
    fun installApk(apkFile: File): Boolean
    fun openUnknownAppSourcesSettings(): Boolean
    fun openReleasePage(url: String): Boolean
}

class AndroidPackageInstallPermissionChecker(
    private val context: Context
) : PackageInstallPermissionChecker {
    override fun canRequestPackageInstalls(): Boolean {
        return context.packageManager.canRequestPackageInstalls()
    }
}

class AndroidApkInstaller(
    private val context: Context
) : ApkInstaller {

    override fun installApk(apkFile: File): Boolean {
        return runCatching {
            if (!matchesInstalledApplication(apkFile)) return false
            val authority = "${context.packageName}.update.fileprovider"
            val contentUri = FileProvider.getUriForFile(context, authority, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(contentUri, APK_MIME_TYPE)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    @Suppress("DEPRECATION")
    private fun matchesInstalledApplication(file: File): Boolean {
        val packages = context.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES
            else PackageManager.GET_SIGNATURES
        val installed = packages.getPackageInfo(context.packageName, flags)
        val download = packages.getPackageArchiveInfo(file.absolutePath, flags) ?: return false
        if (download.packageName != context.packageName ||
            PackageInfoCompat.getLongVersionCode(download) <= PackageInfoCompat.getLongVersionCode(installed) ||
            (download.applicationInfo?.minSdkVersion ?: Int.MAX_VALUE) > Build.VERSION.SDK_INT) return false
        val activeSigners = if (Build.VERSION.SDK_INT >= 28) installed.signingInfo?.apkContentsSigners else installed.signatures
        val apkSigners = if (Build.VERSION.SDK_INT >= 28) download.signingInfo?.apkContentsSigners else download.signatures
        return !activeSigners.isNullOrEmpty() && activeSigners.toSet() == apkSigners?.toSet()
    }

    override fun openUnknownAppSourcesSettings(): Boolean {
        return runCatching {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    override fun openReleasePage(url: String): Boolean {
        if (!AppUpdateVersionComparator.isTrustedGitHubUrl(url)) return false
        return runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
            true
        }.getOrDefault(false)
    }

    companion object {
        private const val APK_MIME_TYPE = "application/vnd.android.package-archive"
    }
}

/**
 * Checks GitHub Releases for newer AmarStudy packages, asks for user confirmation in a
 * non-dismissible force-update dialog, downloads & SHA-256 verifies the APK into scoped
 * private cache storage, and hands it off to Android's system Package Installer.
 */
class AppUpdateManager(
    private val updatesCacheDir: File,
    private val httpClient: OkHttpClient,
    private val moshi: Moshi,
    private val permissionChecker: PackageInstallPermissionChecker,
    private val apkInstaller: ApkInstaller,
    private val githubRepo: String,
    private val currentVersionCode: Int,
    private val currentVersionName: String,
    private val isStagingBuild: Boolean,
    private val apiBaseUrl: String = GITHUB_API_BASE_URL,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val allowLoopbackForTests: Boolean = false,
    private val betaEligibility: BetaUpdateEligibility = BetaUpdateEligibility { false },
    private val updateFeed: ManagedUpdateFeed = ManagedUpdateFeed { null }
) {
    private val scope = CoroutineScope(SupervisorJob() + ioDispatcher)
    private val releasesAdapter = moshi.adapter<List<GitHubReleaseDto>>(
        Types.newParameterizedType(List::class.java, GitHubReleaseDto::class.java)
    )

    private val _state = MutableStateFlow<AppUpdateState>(AppUpdateState.Idle)
    val state: StateFlow<AppUpdateState> = _state.asStateFlow()
    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private var downloadJob: Job? = null

    fun checkForUpdates(isManualCheck: Boolean = false) {
        val current = _state.value
        if (isManualCheck) _showUpdateDialog.value = true
        if (current is AppUpdateState.Downloading ||
            current is AppUpdateState.Verifying ||
            current is AppUpdateState.NeedsInstallPermission ||
            current is AppUpdateState.ReadyToInstall
        ) {
            return
        }
        scope.launch {
            checkForUpdatesSuspend(isManualCheck)
        }
    }

    fun postponeUpdate() {
        _showUpdateDialog.value = false
    }

    internal suspend fun checkForUpdatesSuspend(isManualCheck: Boolean = false) {
        val sanitizedRepo = githubRepo.trim().trim('/')
        if (!REPO_SLUG_REGEX.matches(sanitizedRepo)) {
            if (isManualCheck) {
                _state.value = AppUpdateState.Error(
                    release = null,
                    message = "GitHub release repository is not configured.",
                    isMandatory = false
                )
            }
            return
        }

        if (isManualCheck) {
            _state.value = AppUpdateState.Checking
        }

        try {
            val managed = updateFeed.check()
            if (managed?.managed == true) {
                val release = managed.update?.toRelease(sanitizedRepo, currentVersionCode)
                if (managed.update != null && release == null) throw IOException("Invalid AmarStudy update metadata.")
                _state.value = when {
                    release != null -> AppUpdateState.UpdateRequired(release)
                    isManualCheck -> AppUpdateState.UpToDate(currentVersionName)
                    else -> AppUpdateState.Idle
                }
                return
            }
            val url = "${apiBaseUrl.trimEnd('/')}/repos/$sanitizedRepo/releases?per_page=15"
            if (!AppUpdateVersionComparator.isTrustedGitHubUrl(url, allowLoopbackForTests)) {
                throw IOException("Blocked untrusted update metadata endpoint.")
            }

            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "AmarStudy-Android/$currentVersionName")
                .get()
                .build()

            val releases = withContext(ioDispatcher) {
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("GitHub Releases returned HTTP ${response.code}.")
                    }
                    val rawJson = response.body?.string().orEmpty()
                    releasesAdapter.fromJson(rawJson).orEmpty()
                }
            }

            val newerRelease = AppUpdateVersionComparator.selectNewerRelease(
                releases = releases,
                currentVersionCode = currentVersionCode,
                currentVersionName = currentVersionName,
                isStagingBuild = isStagingBuild,
                allowLoopbackForTests = allowLoopbackForTests,
                betaOptIn = isManualCheck && betaEligibility.isEnrolled()
            )

            if (newerRelease != null) {
                _state.value = AppUpdateState.UpdateRequired(newerRelease)
            } else {
                cleanupStaleApks()
                _state.value = if (isManualCheck) {
                    AppUpdateState.UpToDate(currentVersionName)
                } else {
                    AppUpdateState.Idle
                }
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            // Keep background startup checks silent when offline so offline playback stays usable.
            if (isManualCheck) {
                _state.value = AppUpdateState.Error(
                    release = null,
                    message = e.localizedMessage ?: "Could not check GitHub Releases right now.",
                    isMandatory = false
                )
            }
        }
    }

    /**
     * Called ONLY after the user taps "Allow & Update Now".
     */
    fun allowAndDownloadUpdate() {
        val release = when (val current = _state.value) {
            is AppUpdateState.UpdateRequired -> current.release
            is AppUpdateState.Error -> current.release ?: return
            else -> return
        }
        downloadJob?.cancel()
        downloadJob = scope.launch {
            downloadAndInstallSuspend(release)
        }
    }

    internal suspend fun downloadAndInstallSuspend(release: AppReleaseInfo) {
        if (!AppUpdateVersionComparator.isTrustedGitHubUrl(release.apkDownloadUrl, allowLoopbackForTests)) {
            _state.value = AppUpdateState.Error(
                release = release,
                message = "Blocked untrusted APK download link.",
                isMandatory = true
            )
            return
        }

        if (!updatesCacheDir.exists()) updatesCacheDir.mkdirs()
        val partFile = File(updatesCacheDir, "$APK_FILENAME.part")
        val finalFile = File(updatesCacheDir, APK_FILENAME)
        if (partFile.exists()) partFile.delete()
        if (finalFile.exists()) finalFile.delete()

        _state.value = AppUpdateState.Downloading(
            release = release,
            downloadedBytes = 0L,
            totalBytes = release.apkSizeBytes
        )

        try {
            val actualSha256 = withContext(ioDispatcher) {
                val request = Request.Builder()
                    .url(release.apkDownloadUrl)
                    .header("User-Agent", "AmarStudy-Android/$currentVersionName")
                    .get()
                    .build()

                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IOException("Failed to download update package (HTTP ${response.code}).")
                    }
                    // Verify the final redirected URL is still on an approved GitHub host.
                    val finalUrl = response.request.url.toString()
                    if (!AppUpdateVersionComparator.isTrustedGitHubUrl(finalUrl, allowLoopbackForTests)) {
                        throw IOException("Blocked untrusted redirect host while downloading APK.")
                    }

                    val body = response.body ?: throw IOException("Empty APK download response.")
                    val totalBytes = body.contentLength().takeIf { it > 0L } ?: release.apkSizeBytes
                    val digest = MessageDigest.getInstance("SHA-256")
                    var downloaded = 0L
                    var lastPublishedBytes = 0L
                    val buffer = ByteArray(32 * 1024)

                    body.byteStream().use { input ->
                        FileOutputStream(partFile).use { output ->
                            while (true) {
                                if (!isActive) throw CancellationException("Update download cancelled")
                                val read = input.read(buffer)
                                if (read == -1) break
                                output.write(buffer, 0, read)
                                digest.update(buffer, 0, read)
                                downloaded += read
                                if (downloaded - lastPublishedBytes >= 64 * 1024 || downloaded == totalBytes) {
                                    lastPublishedBytes = downloaded
                                    _state.value = AppUpdateState.Downloading(
                                        release = release,
                                        downloadedBytes = downloaded,
                                        totalBytes = totalBytes
                                    )
                                }
                            }
                            output.flush()
                        }
                    }

                    if (downloaded <= 0L) {
                        throw IOException("Downloaded APK file was empty.")
                    }
                    digest.digest().joinToString("") { "%02x".format(it) }
                }
            }

            // Verify SHA-256 checksum whenever the GitHub Release provides a .sha256 asset.
            val shaUrl = release.sha256AssetUrl
            if (shaUrl != null || release.expectedSha256 != null) {
                _state.value = AppUpdateState.Verifying(release)
                val expectedSha256 = release.expectedSha256 ?: shaUrl?.let { fetchExpectedSha256(it) }
                if (expectedSha256 == null || !expectedSha256.equals(actualSha256, ignoreCase = true)) {
                    partFile.delete()
                    _state.value = AppUpdateState.Error(
                        release = release,
                        message = "Downloaded update failed SHA-256 integrity verification. Tap Retry to download again.",
                        isMandatory = true
                    )
                    return
                }
            }

            if (!partFile.renameTo(finalFile)) {
                partFile.copyTo(finalFile, overwrite = true)
                partFile.delete()
            }

            proceedToInstall(release, finalFile)
        } catch (ce: CancellationException) {
            partFile.delete()
            throw ce
        } catch (e: Exception) {
            partFile.delete()
            _state.value = AppUpdateState.Error(
                release = release,
                message = e.localizedMessage ?: "Failed to download the update package.",
                isMandatory = true
            )
        }
    }

    private suspend fun fetchExpectedSha256(shaUrl: String): String? {
        if (!AppUpdateVersionComparator.isTrustedGitHubUrl(shaUrl, allowLoopbackForTests)) {
            return null
        }
        return withContext(ioDispatcher) {
            val request = Request.Builder()
                .url(shaUrl)
                .header("User-Agent", "AmarStudy-Android/$currentVersionName")
                .get()
                .build()
            httpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                val finalUrl = response.request.url.toString()
                if (!AppUpdateVersionComparator.isTrustedGitHubUrl(finalUrl, allowLoopbackForTests)) {
                    return@use null
                }
                val text = response.body?.string().orEmpty()
                AppUpdateVersionComparator.extractSha256Hex(text)
            }
        }
    }

    private fun proceedToInstall(release: AppReleaseInfo, apkFile: File) {
        if (!apkFile.exists()) {
            _state.value = AppUpdateState.UpdateRequired(release)
            return
        }
        if (!permissionChecker.canRequestPackageInstalls()) {
            _state.value = AppUpdateState.NeedsInstallPermission(release, apkFile)
            return
        }
        _state.value = AppUpdateState.ReadyToInstall(release, apkFile)
        if (!apkInstaller.installApk(apkFile)) {
            _state.value = AppUpdateState.Error(release, "The downloaded APK could not be verified for this installation.", false)
        }
    }

    fun openInstallPermissionSettings() {
        apkInstaller.openUnknownAppSourcesSettings()
    }

    fun onReturnFromSettings() {
        val current = _state.value
        if (current is AppUpdateState.NeedsInstallPermission) {
            scope.launch { proceedToInstall(current.release, current.apkFile) }
        }
    }

    fun retriggerInstall() {
        val current = _state.value
        when (current) {
            is AppUpdateState.ReadyToInstall -> scope.launch { proceedToInstall(current.release, current.apkFile) }
            is AppUpdateState.NeedsInstallPermission -> scope.launch { proceedToInstall(current.release, current.apkFile) }
            else -> Unit
        }
    }

    fun openReleasePage(url: String) {
        apkInstaller.openReleasePage(url)
    }

    fun dismissNonMandatoryFeedback() {
        val current = _state.value
        if (current is AppUpdateState.UpToDate || (current is AppUpdateState.Error && !current.isMandatory)) {
            _state.value = AppUpdateState.Idle
        }
    }

    private fun cleanupStaleApks() {
        runCatching {
            if (updatesCacheDir.exists()) {
                updatesCacheDir.listFiles()?.forEach { it.delete() }
            }
        }
    }

    companion object {
        const val GITHUB_API_BASE_URL = "https://api.github.com"
        const val UPDATES_CACHE_SUBDIR = "app_updates"
        private const val APK_FILENAME = "amarstudy-update.apk"
        private val REPO_SLUG_REGEX = Regex("""^[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+$""")
    }
}

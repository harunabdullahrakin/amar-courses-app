package com.example.core.update

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass
import java.io.File

@JsonClass(generateAdapter = true)
data class GitHubReleaseAssetDto(
    val name: String = "",
    @Json(name = "browser_download_url") val browserDownloadUrl: String = "",
    val size: Long = 0L,
    @Json(name = "content_type") val contentType: String? = null
)

@JsonClass(generateAdapter = true)
data class GitHubReleaseDto(
    @Json(name = "tag_name") val tagName: String = "",
    val name: String? = null,
    val body: String? = null,
    val draft: Boolean = false,
    val prerelease: Boolean = false,
    @Json(name = "html_url") val htmlUrl: String = "",
    @Json(name = "published_at") val publishedAt: String? = null,
    val assets: List<GitHubReleaseAssetDto> = emptyList()
)

data class SemVer(
    val major: Int,
    val minor: Int,
    val patch: Int
) : Comparable<SemVer> {
    override fun compareTo(other: SemVer): Int {
        if (major != other.major) return major.compareTo(other.major)
        if (minor != other.minor) return minor.compareTo(other.minor)
        return patch.compareTo(other.patch)
    }

    override fun toString(): String = "$major.$minor.$patch"
}

data class AppReleaseInfo(
    val tagName: String,
    val title: String,
    val releaseNotes: String,
    val htmlUrl: String,
    val apkAssetName: String,
    val apkDownloadUrl: String,
    val apkSizeBytes: Long,
    val sha256AssetUrl: String? = null,
    val isPrerelease: Boolean = false,
    val parsedBuildNumber: Int? = null,
    val parsedAttemptNumber: Int = 0,
    val parsedSemVer: SemVer? = null,
    val expectedSha256: String? = null
)

@JsonClass(generateAdapter = true)
data class ManagedUpdateDto(
    val managed: Boolean = false,
    val mandatory: Boolean = false,
    val update: ManagedReleaseDto? = null
)

@JsonClass(generateAdapter = true)
data class ManagedReleaseDto(
    @Json(name = "version_code") val versionCode: Int,
    @Json(name = "version_name") val versionName: String,
    @Json(name = "release_channel") val channel: String,
    @Json(name = "artifact_url") val url: String,
    @Json(name = "artifact_sha256") val checksum: String,
    @Json(name = "artifact_size") val size: Long,
    @Json(name = "release_notes") val notes: String = ""
) {
    fun toRelease(repo: String, installed: Int): AppReleaseInfo? {
        val apk = url.substringAfterLast('/')
        if (versionCode <= installed || size <= 0 || !checksum.matches(Regex("[a-f0-9]{64}")) ||
            !url.startsWith("https://github.com/$repo/releases/download/") ||
            apk != "amarstudy-android.apk" || !AppUpdateVersionComparator.isTrustedGitHubUrl(url)) return null
        return AppReleaseInfo(versionName, versionName, notes, "https://github.com/$repo/releases",
            apk, url, size, isPrerelease = channel == "beta", parsedBuildNumber = versionCode, expectedSha256 = checksum)
    }
}

@JsonClass(generateAdapter = true)
data class AppBugReportDto(
    val title: String,
    val description: String,
    @Json(name = "version_code") val versionCode: Int
)

sealed interface AppUpdateState {
    data object Idle : AppUpdateState
    data object Checking : AppUpdateState
    data class UpToDate(val currentVersionLabel: String) : AppUpdateState
    data class UpdateRequired(val release: AppReleaseInfo) : AppUpdateState
    data class Downloading(
        val release: AppReleaseInfo,
        val downloadedBytes: Long,
        val totalBytes: Long
    ) : AppUpdateState {
        val progressFraction: Float?
            get() = if (totalBytes > 0L) {
                (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
            } else {
                null
            }
    }
    data class Verifying(val release: AppReleaseInfo) : AppUpdateState
    data class NeedsInstallPermission(
        val release: AppReleaseInfo,
        val apkFile: File
    ) : AppUpdateState
    data class ReadyToInstall(
        val release: AppReleaseInfo,
        val apkFile: File
    ) : AppUpdateState
    data class Error(
        val release: AppReleaseInfo?,
        val message: String,
        val isMandatory: Boolean
    ) : AppUpdateState
}

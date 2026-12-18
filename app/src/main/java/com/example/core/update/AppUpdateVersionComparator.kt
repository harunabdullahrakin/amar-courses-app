package com.example.core.update

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

object AppUpdateVersionComparator {

    private val STAGING_TAG_REGEX = Regex("""(?i)^staging[-_]?(\d+)(?:\.(\d+))?$""")
    private val SEMVER_REGEX = Regex("""(?i)^v?(\d+)\.(\d+)(?:\.(\d+))?(?:[-+].*)?$""")
    private val STAGING_VERSION_NAME_REGEX = Regex("""(?i)-staging\.(\d+)""")

    private val TRUSTED_GITHUB_HOSTS = setOf(
        "api.github.com",
        "github.com",
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
        "github-releases.githubusercontent.com"
    )

    fun isTrustedGitHubUrl(url: String, allowLoopbackForTests: Boolean = false): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (allowLoopbackForTests && (parsed.host == "127.0.0.1" || parsed.host == "localhost")) {
            return true
        }
        if (!parsed.isHttps) return false
        val host = parsed.host.lowercase()
        return host in TRUSTED_GITHUB_HOSTS || host.endsWith(".githubusercontent.com")
    }

    fun parseStagingTag(tagName: String): Pair<Int, Int>? {
        val match = STAGING_TAG_REGEX.matchEntire(tagName.trim()) ?: return null
        val build = match.groupValues[1].toIntOrNull() ?: return null
        val attempt = match.groupValues.getOrNull(2)?.toIntOrNull() ?: 0
        return build to attempt
    }

    fun parseSemVer(raw: String): SemVer? {
        val match = SEMVER_REGEX.matchEntire(raw.trim()) ?: return null
        val major = match.groupValues[1].toIntOrNull() ?: return null
        val minor = match.groupValues[2].toIntOrNull() ?: return null
        val patch = match.groupValues.getOrNull(3)?.toIntOrNull() ?: 0
        return SemVer(major, minor, patch)
    }

    fun extractSha256Hex(rawChecksumText: String): String? {
        val token = rawChecksumText.trim()
            .lineSequence()
            .firstOrNull { it.isNotBlank() }
            ?.trim()
            ?.split(Regex("\\s+"))
            ?.firstOrNull()
            ?.lowercase()
            ?: return null
        return token.takeIf { it.length == 64 && it.all { c -> c in '0'..'9' || c in 'a'..'f' } }
    }

    /**
     * Picks the newest installable Android release from GitHub Releases that is strictly newer
     * than the currently installed build.
     */
    fun selectNewerRelease(
        releases: List<GitHubReleaseDto>,
        currentVersionCode: Int,
        currentVersionName: String,
        isStagingBuild: Boolean,
        allowLoopbackForTests: Boolean = false,
        betaOptIn: Boolean = false
    ): AppReleaseInfo? {
        val installedStagingBuild = STAGING_VERSION_NAME_REGEX.find(currentVersionName)
            ?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: currentVersionCode
        val installedSemVer = parseSemVer(currentVersionName)

        val candidates = releases
            .asSequence()
            .filter { !it.draft }
            .filter { dto ->
                when {
                    !dto.prerelease -> true
                    dto.tagName.contains("-beta.", ignoreCase = true) -> betaOptIn
                    else -> isStagingBuild && STAGING_VERSION_NAME_REGEX.containsMatchIn(currentVersionName)
                }
            }
            .mapNotNull { dto -> toAppReleaseInfo(dto, isStagingBuild, allowLoopbackForTests) }
            .filter { candidate ->
                isCandidateNewer(
                    candidate = candidate,
                    currentVersionCode = currentVersionCode,
                    installedStagingBuild = installedStagingBuild,
                    installedSemVer = installedSemVer,
                    isStagingBuild = isStagingBuild
                )
            }
            .toList()

        if (candidates.isEmpty()) return null

        return candidates.maxWithOrNull(
            compareBy<AppReleaseInfo>(
                { it.parsedSemVer?.major ?: -1 },
                { it.parsedSemVer?.minor ?: -1 },
                { it.parsedSemVer?.patch ?: -1 },
                { it.parsedBuildNumber ?: -1 },
                { it.parsedAttemptNumber }
            )
        )
    }

    private fun toAppReleaseInfo(
        dto: GitHubReleaseDto,
        isStagingBuild: Boolean,
        allowLoopbackForTests: Boolean
    ): AppReleaseInfo? {
        val apkAssets = dto.assets.filter { asset ->
            asset.name.endsWith(".apk", ignoreCase = true) &&
                isTrustedGitHubUrl(asset.browserDownloadUrl, allowLoopbackForTests)
        }
        if (apkAssets.isEmpty()) return null

        val preferredApk = if (isStagingBuild) {
            apkAssets.firstOrNull { it.name.contains("staging", ignoreCase = true) } ?: apkAssets.first()
        } else {
            apkAssets.firstOrNull { !it.name.contains("staging", ignoreCase = true) } ?: apkAssets.first()
        }

        val shaAsset = dto.assets.firstOrNull { asset ->
            asset.name.equals("${preferredApk.name}.sha256", ignoreCase = true) &&
                isTrustedGitHubUrl(asset.browserDownloadUrl, allowLoopbackForTests)
        } ?: dto.assets.firstOrNull { asset ->
            asset.name.endsWith(".apk.sha256", ignoreCase = true) &&
                isTrustedGitHubUrl(asset.browserDownloadUrl, allowLoopbackForTests)
        }

        val stagingPair = parseStagingTag(dto.tagName)
        val semVer = parseSemVer(dto.tagName)
        val safeHtmlUrl = dto.htmlUrl.takeIf { isTrustedGitHubUrl(it, allowLoopbackForTests) }.orEmpty()

        return AppReleaseInfo(
            tagName = dto.tagName.trim(),
            title = dto.name?.trim().orEmpty().ifBlank { dto.tagName.trim() },
            releaseNotes = dto.body?.trim().orEmpty(),
            htmlUrl = safeHtmlUrl,
            apkAssetName = preferredApk.name,
            apkDownloadUrl = preferredApk.browserDownloadUrl,
            apkSizeBytes = preferredApk.size.coerceAtLeast(0L),
            sha256AssetUrl = shaAsset?.browserDownloadUrl,
            isPrerelease = dto.prerelease,
            parsedBuildNumber = stagingPair?.first,
            parsedAttemptNumber = stagingPair?.second ?: 0,
            parsedSemVer = semVer
        )
    }

    private fun isCandidateNewer(
        candidate: AppReleaseInfo,
        currentVersionCode: Int,
        installedStagingBuild: Int,
        installedSemVer: SemVer?,
        isStagingBuild: Boolean
    ): Boolean {
        if (isStagingBuild && candidate.parsedBuildNumber != null) {
            val effectiveInstalledBuild = maxOf(currentVersionCode, installedStagingBuild)
            return candidate.parsedBuildNumber > effectiveInstalledBuild
        }
        if (candidate.parsedSemVer != null && installedSemVer != null) {
            return candidate.parsedSemVer > installedSemVer
        }
        if (candidate.parsedBuildNumber != null) {
            return candidate.parsedBuildNumber > currentVersionCode
        }
        return false
    }
}

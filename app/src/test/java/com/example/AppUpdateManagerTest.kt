package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.core.update.ApkInstaller
import com.example.core.update.AppReleaseInfo
import com.example.core.update.AppUpdateManager
import com.example.core.update.AppUpdateState
import com.example.core.update.AppUpdateVersionComparator
import com.example.core.update.ForceUpdateCard
import com.example.core.update.GitHubReleaseAssetDto
import com.example.core.update.GitHubReleaseDto
import com.example.core.update.PackageInstallPermissionChecker
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.security.MessageDigest

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AppUpdateManagerTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var tempDir: File
    private lateinit var moshi: Moshi
    private var server: HttpServer? = null

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("amarstudy_update_test").toFile()
        moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()
    }

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
        tempDir.deleteRecursively()
    }

    @Test
    fun versionComparator_selectsNewerStagingAndStableReleases_andBlocksUntrustedHosts() {
        assertTrue(AppUpdateVersionComparator.isTrustedGitHubUrl("https://github.com/harunabdullahrakin/amar-courses-app/releases/download/staging-14.1/amar-courses-staging.apk"))
        assertTrue(AppUpdateVersionComparator.isTrustedGitHubUrl("https://objects.githubusercontent.com/github-production-release-asset/123"))
        assertFalse(AppUpdateVersionComparator.isTrustedGitHubUrl("http://github.com/harunabdullahrakin/amar-courses-app/releases/download/v1.0.0/app.apk"))
        assertFalse(AppUpdateVersionComparator.isTrustedGitHubUrl("https://evil.example.com/amar-courses-staging.apk"))

        val stagingReleases = listOf(
            GitHubReleaseDto(
                tagName = "staging-14.1",
                name = "AmarStudy Staging 14.1",
                body = "New MCQ practice and offline downloads",
                draft = false,
                prerelease = true,
                htmlUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/tag/staging-14.1",
                assets = listOf(
                    GitHubReleaseAssetDto(
                        name = "amar-courses-staging.apk",
                        browserDownloadUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/download/staging-14.1/amar-courses-staging.apk",
                        size = 42_000_000L
                    ),
                    GitHubReleaseAssetDto(
                        name = "amar-courses-staging.apk.sha256",
                        browserDownloadUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/download/staging-14.1/amar-courses-staging.apk.sha256",
                        size = 96L
                    )
                )
            ),
            GitHubReleaseDto(
                tagName = "staging-12.1",
                name = "AmarStudy Staging 12.1",
                prerelease = true,
                assets = listOf(
                    GitHubReleaseAssetDto(
                        name = "amar-courses-staging.apk",
                        browserDownloadUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/download/staging-12.1/amar-courses-staging.apk",
                        size = 40_000_000L
                    )
                )
            )
        )

        // Installed build 13 -> detects staging-14.1
        val detected = AppUpdateVersionComparator.selectNewerRelease(
            releases = stagingReleases,
            currentVersionCode = 13,
            currentVersionName = "1.0.0-staging.13",
            isStagingBuild = true
        )
        assertNotNull(detected)
        assertEquals("staging-14.1", detected!!.tagName)
        assertEquals(14, detected.parsedBuildNumber)
        assertNotNull(detected.sha256AssetUrl)

        // Already on build 14 -> up to date
        val alreadyLatest = AppUpdateVersionComparator.selectNewerRelease(
            releases = stagingReleases,
            currentVersionCode = 14,
            currentVersionName = "1.0.0-staging.14",
            isStagingBuild = true
        )
        assertNull(alreadyLatest)

        // Production build skips prereleases and selects stable semver > 1.0.0
        val mixedReleases = stagingReleases + GitHubReleaseDto(
            tagName = "v1.2.0",
            name = "AmarStudy 1.2.0",
            prerelease = false,
            htmlUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/tag/v1.2.0",
            assets = listOf(
                GitHubReleaseAssetDto(
                    name = "amarstudy-release.apk",
                    browserDownloadUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/download/v1.2.0/amarstudy-release.apk",
                    size = 45_000_000L
                )
            )
        )
        val prodUpdate = AppUpdateVersionComparator.selectNewerRelease(
            releases = mixedReleases,
            currentVersionCode = 1,
            currentVersionName = "1.0.0",
            isStagingBuild = false
        )
        assertNotNull(prodUpdate)
        assertEquals("v1.2.0", prodUpdate!!.tagName)

        val beta = mixedReleases.last().copy(tagName = "v1.2.1-beta.1", prerelease = true)
        val withBeta = mixedReleases + beta
        assertNull(AppUpdateVersionComparator.selectNewerRelease(withBeta, 38, "1.2.0", true))
        assertEquals("v1.2.1-beta.1",
            AppUpdateVersionComparator.selectNewerRelease(withBeta, 38, "1.2.0", true, betaOptIn = true)?.tagName)
        assertNull(AppUpdateVersionComparator.selectNewerRelease(withBeta, 38, "1.2.1-beta.1", true))
    }

    @Test
    fun checkDownloadVerifySha256_andAutoInstallAfterPermissionGranted() = runTest {
        val fakeApkBytes = ByteArray(16_384) { idx -> ((idx * 19 + 7) and 0xFF).toByte() }
        val expectedSha256 = sha256Hex(fakeApkBytes)
        var sha256ToServe = "$expectedSha256  amar-courses-staging.apk\n"

        val localServer = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val port = localServer.address.port
        val releasesJson = """
            [
              {
                "tag_name": "staging-15.1",
                "name": "AmarStudy Staging 15.1",
                "body": "Includes MCQ practice and encrypted offline downloads.",
                "draft": false,
                "prerelease": true,
                "html_url": "http://127.0.0.1:$port/releases/tag/staging-15.1",
                "assets": [
                  {
                    "name": "amar-courses-staging.apk",
                    "browser_download_url": "http://127.0.0.1:$port/download/amar-courses-staging.apk",
                    "size": ${fakeApkBytes.size}
                  },
                  {
                    "name": "amar-courses-staging.apk.sha256",
                    "browser_download_url": "http://127.0.0.1:$port/download/amar-courses-staging.apk.sha256",
                    "size": 90
                  }
                ]
              }
            ]
        """.trimIndent()

        localServer.createContext("/repos/harunabdullahrakin/amar-courses-app/releases") { ex ->
            val bytes = releasesJson.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        localServer.createContext("/download/amar-courses-staging.apk.sha256") { ex ->
            val bytes = sha256ToServe.toByteArray()
            ex.sendResponseHeaders(200, bytes.size.toLong())
            ex.responseBody.use { it.write(bytes) }
        }
        localServer.createContext("/download/amar-courses-staging.apk") { ex ->
            ex.sendResponseHeaders(200, fakeApkBytes.size.toLong())
            ex.responseBody.use { it.write(fakeApkBytes) }
        }
        localServer.start()
        server = localServer

        var installPermissionGranted = false
        val installedFiles = mutableListOf<File>()
        val manager = AppUpdateManager(
            updatesCacheDir = tempDir,
            httpClient = OkHttpClient(),
            moshi = moshi,
            permissionChecker = object : PackageInstallPermissionChecker {
                override fun canRequestPackageInstalls(): Boolean = installPermissionGranted
            },
            apkInstaller = object : ApkInstaller {
                override fun installApk(apkFile: File): Boolean {
                    installedFiles += apkFile
                    return true
                }
                override fun openUnknownAppSourcesSettings(): Boolean = true
                override fun openReleasePage(url: String): Boolean = true
            },
            githubRepo = "harunabdullahrakin/amar-courses-app",
            currentVersionCode = 14,
            currentVersionName = "1.0.0-staging.14",
            isStagingBuild = true,
            apiBaseUrl = "http://127.0.0.1:$port",
            ioDispatcher = UnconfinedTestDispatcher(),
            allowLoopbackForTests = true
        )

        // 1. Check finds staging-15.1 -> enters UpdateRequired
        manager.checkForUpdatesSuspend(isManualCheck = false)
        val reqState = manager.state.value as AppUpdateState.UpdateRequired
        assertEquals("staging-15.1", reqState.release.tagName)

        // 2. Tampered SHA-256 checksum fails verification and cleans up partial file
        sha256ToServe = "0000000000000000000000000000000000000000000000000000000000000000  amar-courses-staging.apk\n"
        manager.downloadAndInstallSuspend(reqState.release)
        val errState = manager.state.value as AppUpdateState.Error
        assertTrue(errState.isMandatory)
        assertTrue(errState.message.contains("SHA-256"))
        assertTrue(installedFiles.isEmpty())

        // 3. Valid SHA-256 succeeds -> prompts for Android install permission when not yet allowed
        sha256ToServe = "$expectedSha256  amar-courses-staging.apk\n"
        manager.downloadAndInstallSuspend(reqState.release)
        assertTrue(manager.state.value is AppUpdateState.NeedsInstallPermission)
        assertTrue(installedFiles.isEmpty())

        // 4. User enables "Install unknown apps" and returns -> auto-launches Android Package Installer!
        installPermissionGranted = true
        manager.onReturnFromSettings()
        assertTrue(manager.state.value is AppUpdateState.ReadyToInstall)
        assertEquals(1, installedFiles.size)
        assertTrue(installedFiles.first().exists())
        assertEquals(fakeApkBytes.size.toLong(), installedFiles.first().length())
    }

    @Test
    fun forceUpdateCardUi_asksAllowThenTriggersDownload() {
        val release = AppReleaseInfo(
            tagName = "staging-16.1",
            title = "AmarStudy Staging 16.1",
            releaseNotes = "- New MCQ Practice\n- Encrypted Offline Downloads",
            htmlUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/tag/staging-16.1",
            apkAssetName = "amar-courses-staging.apk",
            apkDownloadUrl = "https://github.com/harunabdullahrakin/amar-courses-app/releases/download/staging-16.1/amar-courses-staging.apk",
            apkSizeBytes = 38_000_000L
        )
        var allowed = false

        composeTestRule.setContent {
            AmarCoursesTheme {
                ForceUpdateCard(
                    updateState = AppUpdateState.UpdateRequired(release),
                    onAllowAndUpdate = { allowed = true },
                    onOpenInstallPermissionSettings = {},
                    onInstallNow = {},
                    onOpenReleasePage = {}
                )
            }
        }

        composeTestRule.onNodeWithText("Update Required").assertIsDisplayed()
        composeTestRule.onNodeWithTag("force_update_version_badge").assertIsDisplayed()
        composeTestRule.onNodeWithTag("force_update_allow_button").assertIsDisplayed().performClick()
        assertTrue(allowed)
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
}

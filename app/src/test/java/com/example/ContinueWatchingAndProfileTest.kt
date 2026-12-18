package com.example

import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollToNodeAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.unit.dp
import com.example.core.common.AppResult
import com.example.core.designsystem.components.LessonThumbnailLoader
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.core.network.FlexBooleanAdapter
import com.example.core.update.ApkInstaller
import com.example.core.update.AppUpdateManager
import com.example.core.update.PackageInstallPermissionChecker
import com.example.data.model.ContinueWatchingItemDto
import com.example.data.model.toDomain
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.AppAccent
import com.example.domain.model.AppLanguage
import com.example.domain.model.AppThemeMode
import com.example.domain.model.AuthSession
import com.example.domain.model.HealthStatus
import com.example.domain.model.User
import com.example.domain.repository.AuthRepository
import com.example.domain.repository.HealthRepository
import com.example.domain.repository.UserPreferencesRepository
import com.example.domain.usecase.CheckServerHealthUseCase
import com.example.domain.usecase.LogoutUseCase
import com.example.feature.profile.ProfileScreen
import com.example.feature.profile.ProfileViewModel
import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import okhttp3.OkHttpClient
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetSocketAddress
import java.nio.file.Files
import java.util.concurrent.atomic.AtomicInteger

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class ContinueWatchingAndProfileTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private lateinit var tempDir: File
    private var server: HttpServer? = null

    @Before
    fun setUp() {
        tempDir = Files.createTempDirectory("amarstudy_cw_profile_test").toFile()
    }

    @After
    fun tearDown() {
        server?.stop(0)
        server = null
        tempDir.deleteRecursively()
    }

    @Test
    fun lessonThumbnailLoader_decodesChunkedResponseWithoutContentLength_andCachesPerUser() = runTest {
        val sampleBitmap = Bitmap.createBitmap(160, 90, Bitmap.Config.ARGB_8888).apply {
            eraseColor(AndroidColor.rgb(16, 185, 129))
        }
        val pngBytes = ByteArrayOutputStream().use { out ->
            sampleBitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
            out.toByteArray()
        }

        val requestCount = AtomicInteger(0)
        server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
            createContext("/api/lessons/42/thumbnail") { exchange ->
                requestCount.incrementAndGet()
                exchange.responseHeaders.add("Content-Type", "image/png")
                // responseLength = 0 forces Transfer-Encoding: chunked (OkHttp contentLength() == -1L)
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.use { it.write(pngBytes) }
            }
            createContext("/api/lessons/99/thumbnail") { exchange ->
                exchange.sendResponseHeaders(404, -1)
                exchange.close()
            }
            start()
        }

        val port = server!!.address.port
        val moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val api = Retrofit.Builder()
            .baseUrl("http://127.0.0.1:$port/")
            .client(OkHttpClient())
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)

        var currentAccountId = "user-1"
        val loader = LessonThumbnailLoader(api = api, accountIdProvider = { currentAccountId })

        val first = loader.image(42L)
        assertNotNull("Chunked PNG response with contentLength == -1 should decode", first)
        assertEquals(160, first!!.width)
        assertEquals(90, first.height)
        assertEquals(1, requestCount.get())

        val cached = loader.image(42L)
        assertNotNull(cached)
        assertEquals(1, requestCount.get())

        currentAccountId = "user-2"
        val secondAccount = loader.image(42L)
        assertNotNull(secondAccount)
        assertEquals(2, requestCount.get())

        assertNull(loader.image(99L))
    }

    @Test
    fun continueWatchingDto_mapsOptionalThumbnailUrlsToWatchProgress() {
        val moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val json = """
            {
              "lesson_id": 501,
              "course_id": 77,
              "lesson_title": "Vector Calculus",
              "course_title": "HSC Math",
              "position_seconds": 120,
              "duration_seconds": 600,
              "completed": 0,
              "thumbnail_url": "https://cdn.example.com/thumb-501.jpg"
            }
        """.trimIndent()
        val dto = moshi.adapter(ContinueWatchingItemDto::class.java).fromJson(json)
        assertNotNull(dto)
        val domain = dto!!.toDomain()
        assertEquals("https://cdn.example.com/thumb-501.jpg", domain.thumbnailUrl)
        assertEquals(501L, domain.lessonId)
        assertEquals(77L, domain.courseId)
    }

    @Test
    fun upgradedProfileScreen_displaysHeroIdentity_groupedSections_andAccentDialog() {
        val authRepo = FakeProfileAuthRepository(
            User(
                id = "student-42",
                name = "Tahmid Hasan",
                email = "tahmid@example.com",
                role = "student",
                avatarId = "avatar-01",
                betaEnrolled = true
            )
        )
        val prefsRepo = FakeUserPreferencesRepository()
        val healthRepo = object : HealthRepository {
            override suspend fun checkHealth(): AppResult<HealthStatus> =
                AppResult.Success(HealthStatus(isHealthy = true, latencyMs = 34L, statusText = "ok"))
        }
        val moshi = Moshi.Builder()
            .add(FlexBooleanAdapter())
            .addLast(KotlinJsonAdapterFactory())
            .build()
        val api = Retrofit.Builder()
            .baseUrl("http://127.0.0.1:1/")
            .client(OkHttpClient())
            .addConverterFactory(MoshiConverterFactory.create(moshi))
            .build()
            .create(AmarCoursesApiService::class.java)
        val updateManager = AppUpdateManager(
            updatesCacheDir = tempDir,
            httpClient = OkHttpClient(),
            moshi = moshi,
            permissionChecker = object : PackageInstallPermissionChecker {
                override fun canRequestPackageInstalls(): Boolean = true
            },
            apkInstaller = object : ApkInstaller {
                override fun installApk(apkFile: File): Boolean = true
                override fun openUnknownAppSourcesSettings(): Boolean = true
                override fun openReleasePage(url: String): Boolean = true
            },
            githubRepo = "harunabdullahrakin/amar-courses-app",
            currentVersionCode = 1,
            currentVersionName = "1.0.0",
            isStagingBuild = false,
            ioDispatcher = UnconfinedTestDispatcher()
        )
        val viewModel = ProfileViewModel(
            authRepository = authRepo,
            preferencesRepository = prefsRepo,
            checkServerHealthUseCase = CheckServerHealthUseCase(healthRepo),
            logoutUseCase = LogoutUseCase(authRepo),
            appUpdateManager = updateManager,
            api = api
        )

        composeTestRule.setContent {
            AmarCoursesTheme {
                Box(modifier = Modifier.size(width = 412.dp, height = 915.dp)) {
                    ProfileScreen(
                        onLoggedOut = {},
                        onSignInClick = {},
                        onOpenDownloads = {},
                        viewModel = viewModel
                    )
                }
            }
        }

        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_screen_list").assertIsDisplayed()
        composeTestRule.onNodeWithText("Tahmid Hasan").assertIsDisplayed()
        composeTestRule.onNodeWithText("tahmid@example.com").assertIsDisplayed()
        composeTestRule.onNodeWithText("Personalization").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_theme_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_language_row").assertIsDisplayed()

        composeTestRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("profile_logout_button"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("profile_about_row").assertIsDisplayed()
        composeTestRule.onNodeWithTag("profile_logout_button").assertIsDisplayed()

        composeTestRule.onNode(hasScrollToNodeAction())
            .performScrollToNode(hasTestTag("profile_theme_row"))
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Accent color").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Ocean Blue").assertIsDisplayed().performClick()
        composeTestRule.onNodeWithText("Apply").performClick()
        composeTestRule.waitForIdle()
        assertEquals(AppAccent.OCEAN, prefsRepo.accentFlow.value)
    }

    private class FakeProfileAuthRepository(initialUser: User?) : AuthRepository {
        private val userState = MutableStateFlow(initialUser)
        override val currentUser: Flow<User?> = userState
        override val isAuthenticated: Flow<Boolean> = MutableStateFlow(initialUser != null)
        override suspend fun hasStoredSession(): Boolean = userState.value != null
        override suspend fun validateSession(): AppResult<User> =
            userState.value?.let { AppResult.Success(it) } ?: AppResult.Error("No session")
        override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> =
            AppResult.Error("Unused")
        override suspend fun logout(): AppResult<Unit> {
            userState.value = null
            return AppResult.Success(Unit)
        }
        override suspend fun clearLocalSession() {
            userState.value = null
        }
    }

    private class FakeUserPreferencesRepository : UserPreferencesRepository {
        val themeFlow = MutableStateFlow(AppThemeMode.SYSTEM)
        val accentFlow = MutableStateFlow(AppAccent.AMAR)
        val languageFlow = MutableStateFlow(AppLanguage.ENGLISH)

        override val themeMode: Flow<AppThemeMode> = themeFlow
        override val accent: Flow<AppAccent> = accentFlow
        override val language: Flow<AppLanguage> = languageFlow

        override suspend fun setThemeMode(mode: AppThemeMode) {
            themeFlow.value = mode
        }
        override suspend fun setAccent(accent: AppAccent) {
            accentFlow.value = accent
        }
        override suspend fun setLanguage(language: AppLanguage) {
            languageFlow.value = language
        }
    }
}

package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.example.core.designsystem.theme.AmarCoursesTheme
import com.example.domain.model.AuthSession
import com.example.domain.model.User
import com.example.domain.repository.AuthRepository
import com.example.domain.usecase.SignInWithGoogleUseCase
import com.example.domain.usecase.ValidateSessionUseCase
import com.example.feature.auth.GoogleCredentialHelper
import com.example.feature.auth.LoginScreen
import com.example.feature.auth.LoginViewModel
import com.example.feature.auth.SplashScreen
import com.example.feature.auth.SplashViewModel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class AuthScreensUiTest {

    @get:Rule
    val composeRule = createComposeRule()

    private class FakeAuthRepository(
        private val hasSession: Boolean = false,
        private val validateResult: AppResult<User> = AppResult.Error("Offline", ErrorKind.NETWORK)
    ) : AuthRepository {
        override val currentUser: Flow<User?> = flowOf(null)
        override val isAuthenticated: Flow<Boolean> = MutableStateFlow(false)
        override suspend fun hasStoredSession(): Boolean = hasSession
        override suspend fun validateSession(): AppResult<User> = validateResult
        override suspend fun signInWithGoogle(idToken: String): AppResult<AuthSession> =
            AppResult.Error("Not used")
        override suspend fun logout(): AppResult<Unit> = AppResult.Success(Unit)
        override suspend fun clearLocalSession() = Unit
    }

    @Test
    fun loginScreen_rendersGoogleSignIn_andHidesBrowsePublicCourses() {
        val fakeAuth = FakeAuthRepository()
        val vm = LoginViewModel(
            googleCredentialHelper = GoogleCredentialHelper(),
            signInWithGoogleUseCase = SignInWithGoogleUseCase(fakeAuth)
        )

        composeRule.setContent {
            AmarCoursesTheme {
                LoginScreen(
                    sessionExpired = false,
                    onLoginSuccess = {},
                    viewModel = vm
                )
            }
        }

        composeRule.onNodeWithTag("google_sign_in_button").assertIsDisplayed()
        composeRule.onNodeWithText("Browse Public Courses").assertDoesNotExist()
        composeRule.onNodeWithTag("browse_public_courses_button").assertDoesNotExist()
    }

    @Test
    fun splashScreen_networkError_displaysCleanRecoveryActions() {
        val fakeAuth = FakeAuthRepository(
            hasSession = true,
            validateResult = AppResult.Error("No connection", ErrorKind.NETWORK)
        )
        val splashVm = SplashViewModel(ValidateSessionUseCase(fakeAuth))

        composeRule.setContent {
            AmarCoursesTheme {
                SplashScreen(
                    onNavigateToHome = {},
                    onNavigateToLogin = {},
                    onOpenDownloads = {},
                    viewModel = splashVm
                )
            }
        }

        composeRule.waitForIdle()
        composeRule.onNodeWithTag("splash_retry_button").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_downloads_button").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_login_fallback_button").assertIsDisplayed()
        composeRule.onNodeWithTag("splash_continue_offline_button").assertDoesNotExist()
    }
}

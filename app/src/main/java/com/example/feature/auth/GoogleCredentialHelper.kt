package com.example.feature.auth

import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.example.BuildConfig
import com.example.core.common.AppResult
import com.example.core.common.ErrorKind
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import java.security.SecureRandom
import android.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Obtains a Google ID token via Android Jetpack Credential Manager.
 * Never embeds Google OAuth client secrets; uses only the public Web Client ID
 * configured via BuildConfig.GOOGLE_WEB_CLIENT_ID (.env / Secrets panel).
 */
@Singleton
class GoogleCredentialHelper @Inject constructor() {

    fun isWebClientIdConfigured(): Boolean {
        val clientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        return clientId.isNotBlank() &&
            !clientId.startsWith("YOUR_") &&
            clientId.endsWith(".apps.googleusercontent.com")
    }

    suspend fun requestGoogleIdToken(activityContext: Context): AppResult<String> {
        if (!isWebClientIdConfigured()) {
            return AppResult.Error(
                message = "Google Sign-In requires GOOGLE_WEB_CLIENT_ID in the Secrets panel (your Google OAuth 2.0 Web Client ID).",
                kind = ErrorKind.CONFIG
            )
        }

        val credentialManager = CredentialManager.create(activityContext)
        val nonce = generateSecureNonce()

        val signInWithGoogleOption = GetSignInWithGoogleOption.Builder(
            serverClientId = BuildConfig.GOOGLE_WEB_CLIENT_ID.trim()
        )
            .setNonce(nonce)
            .build()

        val request = GetCredentialRequest.Builder()
            .addCredentialOption(signInWithGoogleOption)
            .build()

        return try {
            val result = credentialManager.getCredential(
                context = activityContext,
                request = request
            )
            val credential = result.credential
            if (credential is CustomCredential &&
                credential.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                val googleIdTokenCredential = GoogleIdTokenCredential.createFrom(credential.data)
                val idToken = googleIdTokenCredential.idToken
                if (idToken.isBlank()) {
                    AppResult.Error("Received an empty Google ID token.", ErrorKind.UNKNOWN)
                } else {
                    AppResult.Success(idToken)
                }
            } else {
                AppResult.Error(
                    message = "Unexpected credential type returned by Credential Manager.",
                    kind = ErrorKind.UNKNOWN
                )
            }
        } catch (_: GetCredentialCancellationException) {
            AppResult.Error(
                message = "Sign-in cancelled.",
                kind = ErrorKind.UNKNOWN
            )
        } catch (_: NoCredentialException) {
            AppResult.Error(
                message = "No Google account found on this device. Please add a Google account in Settings.",
                kind = ErrorKind.UNKNOWN
            )
        } catch (e: GoogleIdTokenParsingException) {
            AppResult.Error(
                message = "Unable to verify Google account token.",
                kind = ErrorKind.UNKNOWN,
                cause = e
            )
        } catch (e: GetCredentialException) {
            AppResult.Error(
                message = e.errorMessage?.toString()
                    ?: "Google Sign-In failed. Ensure Google Play Services and SHA-1 OAuth configuration are ready.",
                kind = ErrorKind.UNKNOWN,
                cause = e
            )
        } catch (e: Exception) {
            AppResult.Error(
                message = e.localizedMessage ?: "Unable to complete Google Sign-In.",
                kind = ErrorKind.UNKNOWN,
                cause = e
            )
        }
    }

    private fun generateSecureNonce(): String {
        val bytes = ByteArray(24)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
    }
}

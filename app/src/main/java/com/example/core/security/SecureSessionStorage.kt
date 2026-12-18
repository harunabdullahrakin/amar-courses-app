package com.example.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.BuildConfig
import com.example.domain.model.AuthSession
import com.example.domain.model.User
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.secureSessionDataStore: DataStore<Preferences> by preferencesDataStore(
    name = if (BuildConfig.USE_STAGING_WORKER) "secure_session_staging" else "secure_session"
)

@Serializable
private data class StoredSessionPayload(
    val token: String,
    val expiresAt: String?,
    val userId: String,
    val userName: String,
    val userEmail: String,
    val userRole: String,
    val avatarId: String? = null,
    val betaEnrolled: Boolean = false
)

/**
 * Stores the opaque 64-character hex session token and authenticated user metadata
 * encrypted via Android Keystore AES-256-GCM inside a backup-excluded DataStore.
 */
@Singleton
class SecureSessionStorage @Inject constructor(
    @ApplicationContext private val context: Context,
    private val cryptoManager: CryptoManager
) {
    private val json = Json { ignoreUnknownKeys = true }

    val sessionFlow: Flow<AuthSession?> = context.secureSessionDataStore.data.map { prefs ->
        val encrypted = prefs[KEY_ENCRYPTED_SESSION] ?: return@map null
        val decrypted = cryptoManager.decrypt(encrypted) ?: return@map null
        runCatching {
            val payload = json.decodeFromString<StoredSessionPayload>(decrypted)
            AuthSession(
                token = payload.token,
                expiresAt = payload.expiresAt,
                user = User(
                    id = payload.userId,
                    name = payload.userName,
                    email = payload.userEmail,
                    role = payload.userRole,
                    avatarId = payload.avatarId,
                    betaEnrolled = payload.betaEnrolled
                )
            )
        }.getOrNull()
    }

    suspend fun getSession(): AuthSession? = sessionFlow.first()

    suspend fun saveSession(session: AuthSession) {
        val payload = StoredSessionPayload(
            token = session.token,
            expiresAt = session.expiresAt,
            userId = session.user.id,
            userName = session.user.name,
            userEmail = session.user.email,
            userRole = session.user.role,
            avatarId = session.user.avatarId,
            betaEnrolled = session.user.betaEnrolled
        )
        val encrypted = cryptoManager.encrypt(json.encodeToString(payload))
        context.secureSessionDataStore.edit { prefs ->
            prefs[KEY_ENCRYPTED_SESSION] = encrypted
        }
    }

    suspend fun updateUser(user: User) {
        val current = getSession() ?: return
        saveSession(current.copy(user = user))
    }

    suspend fun clearSession() {
        context.secureSessionDataStore.edit { prefs ->
            prefs.remove(KEY_ENCRYPTED_SESSION)
        }
    }

    private companion object {
        val KEY_ENCRYPTED_SESSION = stringPreferencesKey("enc_session_v1")
    }
}

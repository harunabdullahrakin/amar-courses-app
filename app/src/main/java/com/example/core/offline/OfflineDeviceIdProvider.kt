package com.example.core.offline

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

interface DeviceIdProvider {
    fun getDeviceId(): String
}

/**
 * Generates and persists an app-scoped installation ID inside `noBackupFilesDir` so offline
 * grants and key-wrapping AAD remain bound to this app installation without hardware identifiers
 * or cloud backup leakage.
 */
@Singleton
class AppScopedDeviceIdProvider @Inject constructor(
    @ApplicationContext private val context: Context
) : DeviceIdProvider {

    @Volatile
    private var cachedId: String? = null

    @Synchronized
    override fun getDeviceId(): String {
        cachedId?.let { return it }
        val dir = File(context.noBackupFilesDir, OfflineDownloadManager.OFFLINE_DIR_NAME)
        if (!dir.exists()) dir.mkdirs()
        val idFile = File(dir, "device_binding_id")
        val resolved = if (idFile.exists()) {
            idFile.readText().trim().takeIf { it.isNotBlank() }
        } else {
            null
        } ?: UUID.randomUUID().toString().also { generated ->
            idFile.writeText(generated)
        }
        cachedId = resolved
        return resolved
    }
}

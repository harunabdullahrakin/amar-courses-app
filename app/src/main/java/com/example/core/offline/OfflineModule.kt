package com.example.core.offline

import android.content.Context
import com.example.core.network.MediaOkHttpClient
import com.squareup.moshi.Moshi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object OfflineModule {

    @Provides
    @Singleton
    fun provideContentKeyWrapper(
        impl: AndroidKeystoreKeyWrapper
    ): ContentKeyWrapper = impl

    @Provides
    @Singleton
    fun provideDeviceIdProvider(
        impl: AppScopedDeviceIdProvider
    ): DeviceIdProvider = impl

    @Provides
    @Singleton
    fun provideOfflineGrantProvider(
        impl: WorkerOfflineGrantProvider
    ): OfflineGrantProvider = impl

    @Provides
    @Singleton
    fun provideOfflineNetworkStatusProvider(
        @ApplicationContext context: Context
    ): OfflineNetworkStatusProvider = AndroidOfflineNetworkStatusProvider(context)

    @Provides
    @Singleton
    fun provideFreeSpaceProvider(): FreeSpaceProvider = AndroidFreeSpaceProvider()

    @Provides
    @Singleton
    fun provideOfflineForegroundNotifier(
        @ApplicationContext context: Context
    ): OfflineForegroundNotifier = AndroidOfflineForegroundNotifier(context)

    @Provides
    @Singleton
    fun provideOfflineDownloadManager(
        @ApplicationContext context: Context,
        moshi: Moshi,
        keyWrapper: ContentKeyWrapper,
        deviceIdProvider: DeviceIdProvider,
        grantProvider: OfflineGrantProvider,
        @MediaOkHttpClient mediaOkHttpClient: OkHttpClient,
        networkStatusProvider: OfflineNetworkStatusProvider,
        freeSpaceProvider: FreeSpaceProvider,
        foregroundNotifier: OfflineForegroundNotifier
    ): OfflineDownloadManager {
        val storageDir = File(context.noBackupFilesDir, OfflineDownloadManager.OFFLINE_DIR_NAME)
        val queueStore = OfflineQueueStore(storageDir = storageDir, moshi = moshi)
        return OfflineDownloadManager(
            storageDir = storageDir,
            queueStore = queueStore,
            keyWrapper = keyWrapper,
            deviceIdProvider = deviceIdProvider,
            grantProvider = grantProvider,
            mediaHttpClient = mediaOkHttpClient,
            networkStatusProvider = networkStatusProvider,
            freeSpaceProvider = freeSpaceProvider,
            foregroundNotifier = foregroundNotifier
        )
    }
}

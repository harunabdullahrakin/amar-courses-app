package com.example.core.offline

import android.content.Context
import com.example.core.network.ApiConstants
import com.squareup.moshi.Moshi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.Interceptor
import okhttp3.OkHttpClient
import okhttp3.Response
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class OfflineDownloadOkHttpClient

/**
 * Network interceptor dedicated to encrypted offline downloads.
 * Keeps the grant's short-lived media `Authorization` header strictly on the exact HTTPS
 * media origin (`https://scholar.zone.id:443`, no userinfo) and strips it if any redirect
 * leaves that origin, without touching streaming playback's `MediaAuthHeaderStore` or the
 * Worker session bearer.
 */
class OfflineMediaOriginInterceptor(
    private val trustedHost: String = ApiConstants.MEDIA_HOST,
    private val requireHttps: Boolean = true
) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val request = chain.request()
        val url = request.url
        val isApprovedOrigin = (!requireHttps || (url.isHttps && url.port == 443)) &&
            url.username.isEmpty() &&
            url.password.isEmpty() &&
            url.host.equals(trustedHost, ignoreCase = true)

        if (!isApprovedOrigin && request.header(ApiConstants.HEADER_AUTHORIZATION) != null) {
            return chain.proceed(
                request.newBuilder()
                    .removeHeader(ApiConstants.HEADER_AUTHORIZATION)
                    .build()
            )
        }
        return chain.proceed(request)
    }
}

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
    fun provideOfflineCapabilitiesStore(
        @ApplicationContext context: Context,
        moshi: Moshi
    ): OfflineCapabilitiesStore {
        val storageDir = File(context.noBackupFilesDir, OfflineDownloadManager.OFFLINE_DIR_NAME)
        return OfflineCapabilitiesStore(storageDir = storageDir, moshi = moshi)
    }

    @Provides
    @Singleton
    fun provideOfflineLicenseVerifier(
        moshi: Moshi
    ): OfflineLicenseVerifier = OfflineLicenseVerifier(moshi = moshi)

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
    fun provideEncryptedStreamCache(
        @ApplicationContext context: Context,
        keyWrapper: ContentKeyWrapper,
        deviceIdProvider: DeviceIdProvider,
        moshi: Moshi
    ): EncryptedStreamCache {
        val offlineRoot = File(context.noBackupFilesDir, OfflineDownloadManager.OFFLINE_DIR_NAME)
        val cacheDir = File(offlineRoot, EncryptedStreamCache.CACHE_DIR_NAME)
        return EncryptedStreamCache(
            cacheRootDir = cacheDir,
            keyWrapper = keyWrapper,
            deviceIdProvider = deviceIdProvider,
            moshi = moshi
        )
    }

    @Provides
    @Singleton
    @OfflineDownloadOkHttpClient
    fun provideOfflineDownloadOkHttpClient(): OkHttpClient {
        val dispatcher = okhttp3.Dispatcher().apply {
            maxRequests = 16
            maxRequestsPerHost = 6
        }
        val pool = okhttp3.ConnectionPool(6, 60, TimeUnit.SECONDS)
        return OkHttpClient.Builder()
            .dispatcher(dispatcher)
            .connectionPool(pool)
            .connectTimeout(25, TimeUnit.SECONDS)
            .readTimeout(90, TimeUnit.SECONDS)
            .followRedirects(true)
            .addNetworkInterceptor(OfflineMediaOriginInterceptor())
            .build()
    }

    @Provides
    @Singleton
    fun provideOfflineDownloadManager(
        @ApplicationContext context: Context,
        moshi: Moshi,
        keyWrapper: ContentKeyWrapper,
        deviceIdProvider: DeviceIdProvider,
        grantProvider: OfflineGrantProvider,
        @OfflineDownloadOkHttpClient offlineDownloadOkHttpClient: OkHttpClient,
        networkStatusProvider: OfflineNetworkStatusProvider,
        freeSpaceProvider: FreeSpaceProvider,
        foregroundNotifier: OfflineForegroundNotifier,
        streamCache: EncryptedStreamCache
    ): OfflineDownloadManager {
        val storageDir = File(context.noBackupFilesDir, OfflineDownloadManager.OFFLINE_DIR_NAME)
        val queueStore = OfflineQueueStore(storageDir = storageDir, moshi = moshi)
        return OfflineDownloadManager(
            storageDir = storageDir,
            queueStore = queueStore,
            keyWrapper = keyWrapper,
            deviceIdProvider = deviceIdProvider,
            grantProvider = grantProvider,
            mediaHttpClient = offlineDownloadOkHttpClient,
            networkStatusProvider = networkStatusProvider,
            freeSpaceProvider = freeSpaceProvider,
            foregroundNotifier = foregroundNotifier,
            streamCache = streamCache,
            resolveServerOne = { videoId -> resolveOfflineServerOne(context, videoId) }
        )
    }
}

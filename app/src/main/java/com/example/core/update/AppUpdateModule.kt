package com.example.core.update

import android.content.Context
import android.os.Build
import com.example.BuildConfig
import com.example.core.security.SessionManager
import com.example.data.remote.AmarCoursesApiService
import retrofit2.HttpException
import com.squareup.moshi.Moshi
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import okhttp3.OkHttpClient
import java.io.File
import java.util.concurrent.TimeUnit
import javax.inject.Qualifier
import javax.inject.Singleton

@Qualifier
@Retention(AnnotationRetention.BINARY)
annotation class UpdateOkHttpClient

@Module
@InstallIn(SingletonComponent::class)
object AppUpdateModule {

    @Provides
    @Singleton
    @UpdateOkHttpClient
    fun provideUpdateOkHttpClient(): OkHttpClient {
        // Dedicated plain OkHttpClient: NEVER attaches AmarStudy Worker bearer or scholar.zone.id JWT.
        return OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(60, TimeUnit.SECONDS)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    @Provides
    @Singleton
    fun providePackageInstallPermissionChecker(
        @ApplicationContext context: Context
    ): PackageInstallPermissionChecker = AndroidPackageInstallPermissionChecker(context)

    @Provides
    @Singleton
    fun provideApkInstaller(
        @ApplicationContext context: Context
    ): ApkInstaller = AndroidApkInstaller(context)

    @Provides
    @Singleton
    fun provideAppUpdateManager(
        @ApplicationContext context: Context,
        @UpdateOkHttpClient httpClient: OkHttpClient,
        moshi: Moshi,
        permissionChecker: PackageInstallPermissionChecker,
        apkInstaller: ApkInstaller,
        sessionManager: SessionManager,
        api: AmarCoursesApiService
    ): AppUpdateManager {
        val updatesDir = File(context.cacheDir, AppUpdateManager.UPDATES_CACHE_SUBDIR)
        return AppUpdateManager(
            updatesCacheDir = updatesDir,
            httpClient = httpClient,
            moshi = moshi,
            permissionChecker = permissionChecker,
            apkInstaller = apkInstaller,
            githubRepo = BuildConfig.GITHUB_RELEASE_REPO,
            currentVersionCode = BuildConfig.VERSION_CODE,
            currentVersionName = BuildConfig.VERSION_NAME,
            isStagingBuild = BuildConfig.USE_STAGING_WORKER,
            betaEligibility = BetaUpdateEligibility { sessionManager.loadSession()?.user?.betaEnrolled == true },
            updateFeed = ManagedUpdateFeed {
                if (sessionManager.loadSession() == null) null
                else try {
                    api.managedUpdate(BuildConfig.VERSION_CODE, Build.VERSION.SDK_INT)
                } catch (failure: HttpException) {
                    if (failure.code() in listOf(401, 404)) null else throw failure
                }
            }
        )
    }
}

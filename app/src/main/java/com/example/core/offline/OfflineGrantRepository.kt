package com.example.core.offline

import com.example.core.network.ApiConstants
import com.example.data.model.OfflineCapabilitiesResponseDto
import com.example.data.model.OfflineEligibilityResponseDto
import com.example.data.model.OfflineGrantRequestDto
import com.example.data.model.OfflineGrantResponseDto
import com.example.data.model.OfflineRecheckRequestDto
import com.example.data.model.OfflineRecheckResponseDto
import com.example.data.model.OfflineVariantDto
import com.example.data.remote.AmarCoursesApiService
import com.example.domain.model.OfflineEligibility
import com.example.domain.model.OfflineGrant
import com.example.domain.model.OfflineQualityPreset
import com.example.domain.model.OfflineSourceType
import com.example.domain.model.OfflineVideoVariant
import com.squareup.moshi.Moshi
import kotlinx.coroutines.CancellationException
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import java.io.IOException
import java.time.Instant
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

sealed interface OfflineGrantRequestResult {
    data class Granted(val grant: OfflineGrant) : OfflineGrantRequestResult
    data class Preparing(
        val retryAfterSeconds: Long,
        val phase: String?,
        val progressPercent: Int?,
        val message: String
    ) : OfflineGrantRequestResult

    data class Denied(
        val reason: String,
        val code: String? = null
    ) : OfflineGrantRequestResult

    data class Error(
        val message: String,
        val httpCode: Int? = null
    ) : OfflineGrantRequestResult
}

sealed interface OfflineGrantRecheckResult {
    data class Valid(
        val updatedExpiresAtEpochMs: Long? = null,
        val contentVersion: String? = null,
        val licenseToken: String? = null,
        val grantId: String? = null
    ) : OfflineGrantRecheckResult

    data class ContentChanged(val reason: String) : OfflineGrantRecheckResult
    data class Expired(val reason: String) : OfflineGrantRecheckResult
    data class Revoked(val reason: String) : OfflineGrantRecheckResult
    data object OfflineOrUnreachable : OfflineGrantRecheckResult
    data object BackendNotSupported : OfflineGrantRecheckResult
}

interface OfflineGrantProvider {
    val isRealOfflineGrantSupported: Boolean

    suspend fun refreshCapabilities(force: Boolean = false): OfflineCapabilitiesSnapshot? = null

    fun cachedCapabilities(): OfflineCapabilitiesSnapshot? = null

    fun verifyPersistedLicense(
        licenseToken: String,
        expectedAccountId: String,
        expectedLessonId: Long,
        expectedDeviceId: String,
        expectedContentVersion: String,
        expectedGrantId: String? = null,
        nowMs: Long = System.currentTimeMillis()
    ): LicenseVerificationResult = LicenseVerificationResult.Valid(
        VerifiedOfflineLicense(
            grantId = expectedGrantId,
            accountId = expectedAccountId,
            lessonId = expectedLessonId,
            deviceId = expectedDeviceId,
            contentVersion = expectedContentVersion,
            issuedAtEpochMs = null,
            expiresAtEpochMs = nowMs + 60_000L
        )
    )

    suspend fun checkEligibility(lessonId: Long): OfflineEligibility

    suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String
    ): OfflineGrantRequestResult

    suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        preferredQuality: String,
        supportedCodecs: List<String>
    ): OfflineGrantRequestResult = requestOfflineGrant(lessonId, accountId, deviceId)

    suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        preferredQuality: String,
        supportedCodecs: List<String>,
        preferServerOne: Boolean
    ): OfflineGrantRequestResult =
        requestOfflineGrant(lessonId, accountId, deviceId, preferredQuality, supportedCodecs)

    suspend fun recheckOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        contentVersion: String
    ): OfflineGrantRecheckResult
}

/**
 * Live Cloudflare Worker offline grant provider.
 *
 * Implements the full staging/production offline contract:
 * - `GET /api/offline/capabilities` (public) — loads & caches ES256 `offline-v1` public keys
 * - `GET /api/lessons/{id}/offline/eligibility` (Worker bearer) — checks package & lesson eligibility
 * - `POST /api/lessons/{id}/offline/grant` (Worker bearer) — verifies ES256 license, isolates media bearer
 * - `POST /api/lessons/{id}/offline/recheck` (Worker bearer) — renews ES256 license, handles 403/409
 */
@Singleton
class WorkerOfflineGrantProvider internal constructor(
    private val apiService: AmarCoursesApiService,
    private val capabilitiesStore: OfflineCapabilitiesStore,
    private val licenseVerifier: OfflineLicenseVerifier,
    private val moshi: Moshi,
    private val clockMs: () -> Long = { System.currentTimeMillis() },
    private val allowLoopbackMediaForTests: Boolean = false
) : OfflineGrantProvider {

    @Inject
    constructor(
        apiService: AmarCoursesApiService,
        capabilitiesStore: OfflineCapabilitiesStore,
        licenseVerifier: OfflineLicenseVerifier,
        moshi: Moshi
    ) : this(
        apiService = apiService,
        capabilitiesStore = capabilitiesStore,
        licenseVerifier = licenseVerifier,
        moshi = moshi,
        clockMs = { System.currentTimeMillis() },
        allowLoopbackMediaForTests = false
    )

    private val capabilitiesAdapter by lazy { moshi.adapter(OfflineCapabilitiesResponseDto::class.java) }
    private val eligibilityAdapter by lazy { moshi.adapter(OfflineEligibilityResponseDto::class.java) }
    private val grantAdapter by lazy { moshi.adapter(OfflineGrantResponseDto::class.java) }
    private val recheckAdapter by lazy { moshi.adapter(OfflineRecheckResponseDto::class.java) }

    @Volatile
    private var lastCapabilitiesResult: OfflineCapabilitiesSnapshot? = capabilitiesStore.load()

    override val isRealOfflineGrantSupported: Boolean
        get() {
            val snapshot = lastCapabilitiesResult ?: capabilitiesStore.load()
            return snapshot == null || (snapshot.supported && snapshot.keys.isNotEmpty())
        }

    override fun cachedCapabilities(): OfflineCapabilitiesSnapshot? =
        lastCapabilitiesResult ?: capabilitiesStore.load()

    override suspend fun refreshCapabilities(force: Boolean): OfflineCapabilitiesSnapshot? {
        val existing = lastCapabilitiesResult ?: capabilitiesStore.load()
        val now = clockMs()
        if (!force &&
            existing != null &&
            existing.supported &&
            existing.keys.isNotEmpty() &&
            (now - existing.fetchedAtEpochMs) < CAPABILITIES_CACHE_TTL_MS
        ) {
            return existing
        }

        val response = try {
            apiService.getOfflineCapabilities()
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            return existing
        }

        val code = response.code()
        if (code == 404 || code == 501) {
            val unsupported = OfflineCapabilitiesSnapshot(
                supported = false,
                grantMaxSeconds = OfflineLicenseVerifier.MAX_LICENSE_LIFETIME_SECONDS,
                keys = emptyList(),
                fetchedAtEpochMs = now
            )
            lastCapabilitiesResult = unsupported
            capabilitiesStore.save(unsupported)
            return unsupported
        }
        if (!response.isSuccessful) {
            return existing
        }

        val body = response.body() ?: return existing
        val parsedKeys = body.keys.orEmpty().mapNotNull { jwk ->
            val kty = jwk.kty?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val crv = jwk.crv?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val x = jwk.x?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val y = jwk.y?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val kid = jwk.kid?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            OfflineVerificationKey(
                kty = kty,
                crv = crv,
                x = x,
                y = y,
                kid = kid,
                use = jwk.use?.trim(),
                alg = jwk.alg?.trim()
            )
        }
        val maxSeconds = (body.grantMaxSeconds ?: OfflineLicenseVerifier.MAX_LICENSE_LIFETIME_SECONDS)
            .coerceIn(60L, OfflineLicenseVerifier.MAX_LICENSE_LIFETIME_SECONDS)

        val snapshot = OfflineCapabilitiesSnapshot(
            supported = body.supported == true && parsedKeys.isNotEmpty(),
            grantMaxSeconds = maxSeconds,
            keys = parsedKeys,
            fetchedAtEpochMs = now
        )
        lastCapabilitiesResult = snapshot
        capabilitiesStore.save(snapshot)
        return snapshot
    }

    override fun verifyPersistedLicense(
        licenseToken: String,
        expectedAccountId: String,
        expectedLessonId: Long,
        expectedDeviceId: String,
        expectedContentVersion: String,
        expectedGrantId: String?,
        nowMs: Long
    ): LicenseVerificationResult {
        val caps = cachedCapabilities()
            ?: return LicenseVerificationResult.Invalid("Offline verification keys are unavailable. Go online to verify.")
        if (!caps.supported || caps.keys.isEmpty()) {
            return LicenseVerificationResult.Invalid("Offline verification keys are unavailable.")
        }
        return licenseVerifier.verify(
            licenseToken = licenseToken,
            keys = caps.keys,
            expectedAccountId = expectedAccountId,
            expectedLessonId = expectedLessonId,
            expectedDeviceId = expectedDeviceId,
            expectedContentVersion = expectedContentVersion,
            expectedGrantId = expectedGrantId,
            maxGrantSeconds = caps.grantMaxSeconds,
            nowMs = nowMs
        )
    }

    override suspend fun checkEligibility(lessonId: Long): OfflineEligibility {
        if (lessonId <= 0L) {
            return OfflineEligibility(lessonId = lessonId, isAllowed = false, reason = "Invalid lesson.")
        }

        val caps = refreshCapabilities(force = false)
        if (caps != null && !caps.supported) {
            return OfflineEligibility(lessonId = lessonId, isAllowed = false, reason = DISABLED_REASON)
        }

        val response = try {
            apiService.getLessonOfflineEligibility(lessonId)
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = "Connect to the internet to check offline download eligibility."
            )
        } catch (e: Exception) {
            return OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = e.localizedMessage ?: "Unable to verify offline download eligibility."
            )
        }

        val code = response.code()
        val body = response.body() ?: parseJson(response.errorBody()?.string(), eligibilityAdapter)

        return when (code) {
            200 -> {
                val allowed = body?.isAllowed == true
                val friendlyReason = if (allowed) {
                    null
                } else {
                    formatDenialMessage(
                        code = body?.code,
                        reason = body?.reason ?: body?.error ?: body?.message,
                        fallback = PACKAGE_DENIED_REASON
                    )
                }
                OfflineEligibility(
                    lessonId = body?.lessonId ?: lessonId,
                    isAllowed = allowed,
                    reason = friendlyReason,
                    variants = parseVariants(body?.variants),
                    defaultQuality = OfflineQualityPreset.fromKey(body?.defaultQuality).key,
                    durationSeconds = body?.durationSeconds?.takeIf { it > 0L }
                )
            }
            401 -> OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = "Sign in to download lessons for offline study."
            )
            403 -> OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = formatDenialMessage(
                    code = body?.code,
                    reason = body?.reason ?: body?.error ?: body?.message,
                    fallback = PACKAGE_DENIED_REASON
                )
            )
            404 -> OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = body?.reason ?: body?.error ?: "Offline downloads are not available for this lesson."
            )
            else -> OfflineEligibility(
                lessonId = lessonId,
                isAllowed = false,
                reason = body?.reason ?: body?.error ?: body?.message
                    ?: "Could not check offline eligibility (HTTP $code)."
            )
        }
    }

    override suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String
    ): OfflineGrantRequestResult = requestOfflineGrant(
        lessonId = lessonId,
        accountId = accountId,
        deviceId = deviceId,
        preferredQuality = OfflineQualityPreset.DEFAULT.key,
        supportedCodecs = DeviceCodecCapabilities.supportedVideoCodecs()
    )

    override suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        preferredQuality: String,
        supportedCodecs: List<String>
    ): OfflineGrantRequestResult =
        requestOfflineGrant(lessonId, accountId, deviceId, preferredQuality, supportedCodecs, true)

    override suspend fun requestOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        preferredQuality: String,
        supportedCodecs: List<String>,
        preferServerOne: Boolean
    ): OfflineGrantRequestResult {
        val caps = refreshCapabilities(force = false) ?: refreshCapabilities(force = true)
        if (caps == null || !caps.supported || caps.keys.isEmpty()) {
            return OfflineGrantRequestResult.Error(DISABLED_REASON)
        }

        val normalizedQuality = OfflineQualityPreset.fromKey(preferredQuality).key
        val normalizedCodecs = supportedCodecs.ifEmpty { DeviceCodecCapabilities.supportedVideoCodecs() }

        val response = try {
            apiService.requestLessonOfflineGrant(
                lessonId = lessonId,
                request = OfflineGrantRequestDto(
                    deviceId = deviceId,
                    preferredQuality = normalizedQuality,
                    supportedCodecs = normalizedCodecs,
                    acceptedFormats = listOf("mp4", "hls", "dash"),
                    preferServerOne = preferServerOne
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return OfflineGrantRequestResult.Error(
                "Network error while requesting offline download access. Please check your connection."
            )
        } catch (e: Exception) {
            return OfflineGrantRequestResult.Error(
                e.localizedMessage ?: "Failed to request offline download grant."
            )
        }

        val code = response.code()
        val body = response.body() ?: parseJson(response.errorBody()?.string(), grantAdapter)

        return when (code) {
            200 -> validateAndBuildGrant(
                body = body,
                caps = caps,
                expectedLessonId = lessonId,
                expectedAccountId = accountId,
                expectedDeviceId = deviceId,
                preferredQuality = normalizedQuality,
                supportedCodecs = normalizedCodecs
            )
            202 -> {
                val rawHeaderRetry = response.headers()[ApiConstants.HEADER_RETRY_AFTER]?.trim()
                val headerRetry = rawHeaderRetry?.toLongOrNull()
                    ?: rawHeaderRetry?.toDoubleOrNull()?.roundToInt()?.toLong()
                val retryAfterSec = (headerRetry ?: body?.retryAfterSeconds ?: DEFAULT_PREPARING_RETRY_SEC)
                    .coerceIn(1L, MAX_PREPARING_RETRY_SEC)
                val normalizedPhase = body?.phase?.trim()?.lowercase(Locale.US)?.takeIf { it.isNotEmpty() }
                val progressPercent = body?.progressPercent?.roundToInt()?.takeIf { it in 0..100 }
                val phaseLabel = formatPreparingMessage(normalizedPhase, body?.message, progressPercent)
                OfflineGrantRequestResult.Preparing(
                    retryAfterSeconds = retryAfterSec,
                    phase = normalizedPhase,
                    progressPercent = progressPercent,
                    message = phaseLabel
                )
            }
            401 -> OfflineGrantRequestResult.Error(
                message = "Session expired. Please sign in again.",
                httpCode = 401
            )
            403 -> OfflineGrantRequestResult.Denied(
                reason = formatDenialMessage(
                    code = body?.code,
                    reason = body?.reason ?: body?.error ?: body?.message,
                    fallback = PACKAGE_DENIED_REASON
                ),
                code = body?.code
            )
            404 -> OfflineGrantRequestResult.Error(
                message = body?.reason ?: body?.error ?: body?.message
                    ?: "Offline download is unavailable for this lesson.",
                httpCode = 404
            )
            409 -> OfflineGrantRequestResult.Error(
                message = body?.reason ?: body?.error ?: body?.message
                    ?: "Video source is not ready for offline download.",
                httpCode = 409
            )
            else -> OfflineGrantRequestResult.Error(
                message = body?.reason ?: body?.error ?: body?.message
                    ?: "Offline grant request failed (HTTP $code).",
                httpCode = code
            )
        }
    }

    override suspend fun recheckOfflineGrant(
        lessonId: Long,
        accountId: String,
        deviceId: String,
        contentVersion: String
    ): OfflineGrantRecheckResult {
        val caps = refreshCapabilities(force = false) ?: cachedCapabilities()
        if (caps != null && !caps.supported) {
            return OfflineGrantRecheckResult.BackendNotSupported
        }

        val response = try {
            apiService.recheckLessonOfflineGrant(
                lessonId = lessonId,
                request = OfflineRecheckRequestDto(
                    deviceId = deviceId,
                    contentVersion = contentVersion
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            return OfflineGrantRecheckResult.OfflineOrUnreachable
        } catch (_: Exception) {
            return OfflineGrantRecheckResult.OfflineOrUnreachable
        }

        val code = response.code()
        val body = response.body() ?: parseJson(response.errorBody()?.string(), recheckAdapter)

        return when (code) {
            200 -> {
                if (body == null || body.isOfflineAllowed == false) {
                    return OfflineGrantRecheckResult.Revoked(
                        formatDenialMessage(
                            code = body?.code,
                            reason = body?.reason ?: body?.error ?: body?.message,
                            fallback = ACCESS_REVOKED_REASON
                        )
                    )
                }
                val resolvedVersion = body.contentVersion?.trim()?.takeIf { it.isNotEmpty() } ?: contentVersion
                val resolvedAccount = body.accountId?.trim()?.takeIf { it.isNotEmpty() } ?: accountId
                val resolvedDevice = body.deviceId?.trim()?.takeIf { it.isNotEmpty() } ?: deviceId
                val resolvedLesson = body.lessonId ?: lessonId
                if (resolvedAccount != accountId || resolvedDevice != deviceId || resolvedLesson != lessonId) {
                    return OfflineGrantRecheckResult.Revoked("Offline access binding mismatch.")
                }
                if (resolvedVersion != contentVersion) {
                    return OfflineGrantRecheckResult.ContentChanged(CONTENT_CHANGED_REASON)
                }

                val licenseToken = body.licenseToken?.trim().orEmpty()
                val activeCaps = caps ?: refreshCapabilities(force = true)
                if (activeCaps == null || !activeCaps.supported || activeCaps.keys.isEmpty()) {
                    return OfflineGrantRecheckResult.OfflineOrUnreachable
                }
                val now = clockMs()
                val verified = licenseVerifier.verify(
                    licenseToken = licenseToken,
                    keys = activeCaps.keys,
                    expectedAccountId = accountId,
                    expectedLessonId = lessonId,
                    expectedDeviceId = deviceId,
                    expectedContentVersion = resolvedVersion,
                    expectedGrantId = body.grantId?.trim()?.takeIf { it.isNotEmpty() },
                    maxGrantSeconds = activeCaps.grantMaxSeconds,
                    nowMs = now
                )
                when (verified) {
                    is LicenseVerificationResult.Valid -> {
                        val responseExpiry = resolveExpiryEpochMs(body.expiresAtEpochMs, body.expiresAt)
                        val effectiveExpiry = if (responseExpiry != null && responseExpiry > 0L) {
                            minOf(responseExpiry, verified.license.expiresAtEpochMs)
                        } else {
                            verified.license.expiresAtEpochMs
                        }
                        if (effectiveExpiry <= now) {
                            OfflineGrantRecheckResult.Expired(EXPIRED_ACCESS_REASON)
                        } else {
                            OfflineGrantRecheckResult.Valid(
                                updatedExpiresAtEpochMs = effectiveExpiry,
                                contentVersion = resolvedVersion,
                                licenseToken = licenseToken,
                                grantId = body.grantId?.trim()?.takeIf { it.isNotEmpty() } ?: verified.license.grantId
                            )
                        }
                    }
                    is LicenseVerificationResult.Expired -> OfflineGrantRecheckResult.Expired(EXPIRED_ACCESS_REASON)
                    is LicenseVerificationResult.Invalid -> OfflineGrantRecheckResult.Revoked(verified.reason)
                }
            }
            403 -> OfflineGrantRecheckResult.Revoked(
                formatDenialMessage(
                    code = body?.code,
                    reason = body?.reason ?: body?.error ?: body?.message,
                    fallback = ACCESS_REVOKED_REASON
                )
            )
            409 -> {
                val isContentChanged = body?.code.equals(CODE_OFFLINE_CONTENT_CHANGED, ignoreCase = true)
                OfflineGrantRecheckResult.ContentChanged(
                    if (isContentChanged) {
                        CONTENT_CHANGED_REASON
                    } else {
                        body?.reason ?: body?.message ?: CONTENT_CHANGED_REASON
                    }
                )
            }
            404 -> OfflineGrantRecheckResult.Revoked(
                body?.reason ?: body?.error ?: "This lesson is no longer available for offline playback."
            )
            401 -> OfflineGrantRecheckResult.Expired("Session expired. Sign in again to renew offline access.")
            else -> OfflineGrantRecheckResult.OfflineOrUnreachable
        }
    }

    private suspend fun validateAndBuildGrant(
        body: OfflineGrantResponseDto?,
        caps: OfflineCapabilitiesSnapshot,
        expectedLessonId: Long,
        expectedAccountId: String,
        expectedDeviceId: String,
        preferredQuality: String,
        supportedCodecs: List<String>
    ): OfflineGrantRequestResult {
        if (body == null) {
            return OfflineGrantRequestResult.Error("Empty offline grant response from server.")
        }
        if (body.isOfflineAllowed == false) {
            return OfflineGrantRequestResult.Denied(
                reason = formatDenialMessage(
                    code = body.code,
                    reason = body.reason ?: body.error ?: body.message,
                    fallback = PACKAGE_DENIED_REASON
                ),
                code = body.code
            )
        }

        val grantId = body.grantId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return OfflineGrantRequestResult.Error("Offline grant is missing grant_id.")
        val lessonId = body.lessonId
            ?: return OfflineGrantRequestResult.Error("Offline grant is missing lesson_id.")
        val accountId = body.accountId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return OfflineGrantRequestResult.Error("Offline grant is missing account_id.")
        val deviceId = body.deviceId?.trim()?.takeIf { it.isNotEmpty() }
            ?: return OfflineGrantRequestResult.Error("Offline grant is missing device_id.")
        val contentVersion = body.contentVersion?.trim()?.takeIf { it.isNotEmpty() }
            ?: return OfflineGrantRequestResult.Error("Offline grant is missing content_version.")
        val videoId = body.youtubeVideoId
        if (videoId != null && !Regex("[A-Za-z0-9_-]{11}").matches(videoId)) {
            return OfflineGrantRequestResult.Error("Invalid Server 1 download grant.")
        }
        val primaryDownloadUrl = body.downloadUrl?.trim().orEmpty()
        val licenseToken = body.licenseToken?.trim()?.takeIf { it.isNotEmpty() }
            ?: return OfflineGrantRequestResult.Error("Offline grant is missing signed license_token.")

        if (lessonId != expectedLessonId || accountId != expectedAccountId || deviceId != expectedDeviceId) {
            return OfflineGrantRequestResult.Error("Offline grant binding did not match this account, device, or lesson.")
        }

        val parsedVariants = parseVariants(body.variants)
        val approvedVariants = parsedVariants.filter { variant ->
            val vUrl = variant.downloadUrl
            vUrl == null || isApprovedMediaOrigin(vUrl)
        }
        val selectedVariant = OfflineVariantSelector.selectBestVariant(
            variants = approvedVariants.filter { !it.downloadUrl.isNullOrBlank() },
            preferredQuality = preferredQuality,
            supportedCodecs = supportedCodecs
        )
        val downloadUrl = selectedVariant?.downloadUrl?.takeIf { it.isNotBlank() } ?: primaryDownloadUrl

        // Strict origin validation for media delivery URL
        if (videoId == null && !isApprovedMediaOrigin(downloadUrl)) {
            return OfflineGrantRequestResult.Error("Blocked unapproved media download origin.")
        }

        // Separate credentials: media Authorization header must never be the license_token
        val mediaAuthHeader = body.headers?.entries?.firstOrNull {
            it.key.equals(ApiConstants.HEADER_AUTHORIZATION, ignoreCase = true)
        }?.value?.trim()
        if (videoId == null && (mediaAuthHeader.isNullOrBlank() ||
            !mediaAuthHeader.startsWith(ApiConstants.BEARER_PREFIX) ||
            mediaAuthHeader.length <= ApiConstants.BEARER_PREFIX.length)
        ) {
            return OfflineGrantRequestResult.Error("Offline grant is missing a valid media bearer header.")
        }
        val mediaBearerToken = mediaAuthHeader?.removePrefix(ApiConstants.BEARER_PREFIX)?.trim()
        if (mediaBearerToken == licenseToken) {
            return OfflineGrantRequestResult.Error("Offline license token and media bearer must be separate credentials.")
        }

        // Verify ES256 signed license token against capabilities public keys (refresh keys once on failure)
        val now = clockMs()
        var activeCaps = caps
        var verification = licenseVerifier.verify(
            licenseToken = licenseToken,
            keys = activeCaps.keys,
            expectedAccountId = expectedAccountId,
            expectedLessonId = expectedLessonId,
            expectedDeviceId = expectedDeviceId,
            expectedContentVersion = contentVersion,
            expectedGrantId = grantId,
            maxGrantSeconds = activeCaps.grantMaxSeconds,
            nowMs = now
        )
        if (verification is LicenseVerificationResult.Invalid) {
            val refreshed = refreshCapabilities(force = true)
            if (refreshed != null && refreshed.supported && refreshed.keys.isNotEmpty()) {
                activeCaps = refreshed
                verification = licenseVerifier.verify(
                    licenseToken = licenseToken,
                    keys = activeCaps.keys,
                    expectedAccountId = expectedAccountId,
                    expectedLessonId = expectedLessonId,
                    expectedDeviceId = expectedDeviceId,
                    expectedContentVersion = contentVersion,
                    expectedGrantId = grantId,
                    maxGrantSeconds = activeCaps.grantMaxSeconds,
                    nowMs = now
                )
            }
        }

        val verifiedLicense = when (verification) {
            is LicenseVerificationResult.Valid -> verification.license
            is LicenseVerificationResult.Expired -> {
                return OfflineGrantRequestResult.Error(EXPIRED_ACCESS_REASON)
            }
            is LicenseVerificationResult.Invalid -> {
                return OfflineGrantRequestResult.Error(verification.reason)
            }
        }

        val responseExpiryMs = resolveExpiryEpochMs(body.expiresAtEpochMs, body.expiresAt)
            ?: verifiedLicense.expiresAtEpochMs
        val effectiveExpiryMs = minOf(
            responseExpiryMs,
            verifiedLicense.expiresAtEpochMs,
            now + activeCaps.grantMaxSeconds.coerceAtMost(OfflineLicenseVerifier.MAX_LICENSE_LIFETIME_SECONDS) * 1000L
        )
        if (effectiveExpiryMs <= now) {
            return OfflineGrantRequestResult.Error(EXPIRED_ACCESS_REASON)
        }

        val downloadExpiresAtMs = resolveExpiryEpochMs(body.downloadExpiresAtEpochMs, body.downloadExpiresAt)
        val sanitizedHeaders = if (videoId == null && mediaAuthHeader != null) {
            mapOf(ApiConstants.HEADER_AUTHORIZATION to mediaAuthHeader)
        } else emptyMap()
        val resolvedMimeType = selectedVariant?.mimeType
            ?: body.mimeType?.trim()?.takeIf { it.isNotEmpty() }
            ?: "video/mp4"
        val resolvedQuality = selectedVariant?.qualityKey
            ?: body.selectedQuality?.trim()?.takeIf { it.isNotEmpty() }
            ?: body.quality?.trim()?.takeIf { it.isNotEmpty() }
            ?: preferredQuality
        val resolvedCodec = selectedVariant?.codec
            ?: body.codec?.trim()?.takeIf { it.isNotEmpty() }
            ?: "h264"
        val resolvedSourceType = selectedVariant?.sourceType
            ?: OfflineSourceType.fromMimeOrUrl(resolvedMimeType, downloadUrl, body.sourceType)
        val resolvedTotalBytes = selectedVariant?.estimatedBytes?.takeIf { it > 0L }
            ?: body.totalBytes?.takeIf { it > 0L }

        return OfflineGrantRequestResult.Granted(
            OfflineGrant(
                grantId = grantId,
                lessonId = lessonId,
                accountId = accountId,
                deviceId = deviceId,
                contentVersion = contentVersion,
                downloadUrl = downloadUrl,
                headers = sanitizedHeaders,
                expiresAtEpochMs = effectiveExpiryMs,
                licenseToken = licenseToken,
                downloadExpiresAtEpochMs = downloadExpiresAtMs,
                totalBytes = resolvedTotalBytes,
                mimeType = resolvedMimeType,
                isOfflineAllowed = true,
                isMockGrant = false,
                selectedQuality = OfflineQualityPreset.fromKey(resolvedQuality).key,
                videoCodec = OfflineVariantSelector.normalizeCodec(resolvedCodec),
                sourceType = resolvedSourceType,
                variants = approvedVariants,
                youtubeVideoId = videoId
            )
        )
    }

    private fun parseVariants(rawVariants: List<OfflineVariantDto>?): List<OfflineVideoVariant> {
        return rawVariants.orEmpty().mapNotNull { dto ->
            val q = dto.quality?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val preset = OfflineQualityPreset.fromKey(q)
            val url = dto.downloadUrl?.trim()?.takeIf { it.isNotEmpty() }
            val mime = dto.mimeType?.trim()?.takeIf { it.isNotEmpty() } ?: "video/mp4"
            OfflineVideoVariant(
                qualityKey = preset.key,
                label = dto.label?.trim()?.takeIf { it.isNotEmpty() } ?: preset.label,
                codec = OfflineVariantSelector.normalizeCodec(dto.codec),
                mimeType = mime,
                sourceType = OfflineSourceType.fromMimeOrUrl(mime, url, dto.sourceType),
                width = dto.width?.takeIf { it > 0 },
                height = dto.height?.takeIf { it > 0 } ?: preset.targetHeightPx,
                bitrateBps = dto.bitrateBps?.takeIf { it > 0L },
                estimatedBytes = dto.estimatedBytes?.takeIf { it > 0L },
                isRecommended = dto.isRecommended ?: (preset == OfflineQualityPreset.RECOMMENDED),
                downloadUrl = url
            )
        }
    }

    private fun isApprovedMediaOrigin(url: String): Boolean {
        val parsed = url.toHttpUrlOrNull() ?: return false
        if (parsed.username.isNotEmpty() || parsed.password.isNotEmpty()) return false
        if (allowLoopbackMediaForTests && (parsed.host == "127.0.0.1" || parsed.host == "localhost")) {
            return parsed.scheme == "http" || parsed.scheme == "https"
        }
        return parsed.isHttps &&
            parsed.port == 443 &&
            parsed.host.equals(ApiConstants.MEDIA_HOST, ignoreCase = true)
    }

    private fun resolveExpiryEpochMs(epochMs: Long?, isoOrNumeric: String?): Long? {
        if (epochMs != null && epochMs > 0L) return epochMs
        val raw = isoOrNumeric?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        raw.toLongOrNull()?.let { numeric ->
            return if (numeric < 10_000_000_000L) numeric * 1000L else numeric
        }
        return runCatching { Instant.parse(raw).toEpochMilli() }.getOrNull()
    }

    private fun <T> parseJson(raw: String?, adapter: com.squareup.moshi.JsonAdapter<T>): T? {
        if (raw.isNullOrBlank()) return null
        return runCatching { adapter.fromJson(raw) }.getOrNull()
    }

    companion object {
        const val CODE_OFFLINE_CONTENT_CHANGED = "OFFLINE_CONTENT_CHANGED"
        const val DISABLED_REASON =
            "Offline downloads are currently unavailable on this server."
        const val PACKAGE_DENIED_REASON =
            "Offline downloads are not included in your current course package."
        const val EXPIRED_ACCESS_REASON =
            "Offline access has expired. Connect to the internet to renew."
        const val ACCESS_REVOKED_REASON =
            "Offline access is no longer available for your account or package."
        const val CONTENT_CHANGED_REASON =
            "This lesson video was updated on the server and must be downloaded again."

        private const val CAPABILITIES_CACHE_TTL_MS = 6L * 60L * 60L * 1000L // 6 hours
        private const val DEFAULT_PREPARING_RETRY_SEC = 3L
        private const val MAX_PREPARING_RETRY_SEC = 60L

        fun formatDenialMessage(code: String?, reason: String?, fallback: String): String {
            val normalizedCode = code?.trim()?.uppercase(Locale.US).orEmpty()
            val cleanReason = reason?.trim()?.takeIf { it.isNotEmpty() }
            return when {
                normalizedCode.contains("PACKAGE") ||
                    cleanReason?.contains("package", ignoreCase = true) == true -> {
                    cleanReason?.takeIf { it.contains(" ") } ?: PACKAGE_DENIED_REASON
                }
                normalizedCode.contains("EXPIRED") ||
                    cleanReason?.contains("expired", ignoreCase = true) == true -> {
                    cleanReason?.takeIf { it.contains(" ") } ?: EXPIRED_ACCESS_REASON
                }
                normalizedCode == CODE_OFFLINE_CONTENT_CHANGED -> CONTENT_CHANGED_REASON
                normalizedCode.contains("ENROLL") ||
                    cleanReason?.contains("enroll", ignoreCase = true) == true -> {
                    cleanReason?.takeIf { it.contains(" ") }
                        ?: "Active course enrollment is required for offline downloads."
                }
                cleanReason != null && cleanReason.contains(" ") -> cleanReason
                else -> fallback
            }
        }

        fun formatPreparingMessage(phase: String?, serverMessage: String?, progressPercent: Int?): String {
            val base = when (phase) {
                "queued" -> "Preparing video (queued)"
                "resolving" -> "Preparing video source"
                "downloading" -> "Preparing video on server"
                "uploading" -> "Finalizing offline video"
                "verifying" -> "Verifying video file"
                else -> serverMessage?.trim()?.takeIf { it.isNotEmpty() } ?: "Preparing video for offline download"
            }
            return if (progressPercent != null) "$base ($progressPercent%)" else base
        }
    }
}

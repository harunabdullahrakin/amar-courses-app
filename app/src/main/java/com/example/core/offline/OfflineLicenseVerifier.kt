package com.example.core.offline

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.io.File
import java.math.BigInteger
import java.nio.charset.StandardCharsets
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.Signature
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import java.util.Base64

@JsonClass(generateAdapter = true)
data class OfflineVerificationKey(
    val kty: String,
    val crv: String,
    val x: String,
    val y: String,
    val kid: String,
    val use: String? = null,
    val alg: String? = null
)

@JsonClass(generateAdapter = true)
data class OfflineCapabilitiesSnapshot(
    val supported: Boolean = false,
    val grantMaxSeconds: Long = OfflineLicenseVerifier.MAX_LICENSE_LIFETIME_SECONDS,
    val keys: List<OfflineVerificationKey> = emptyList(),
    val fetchedAtEpochMs: Long = 0L
)

data class VerifiedOfflineLicense(
    val grantId: String?,
    val accountId: String,
    val lessonId: Long,
    val deviceId: String,
    val contentVersion: String,
    val issuedAtEpochMs: Long?,
    val expiresAtEpochMs: Long
)

sealed interface LicenseVerificationResult {
    data class Valid(val license: VerifiedOfflineLicense) : LicenseVerificationResult
    data class Expired(val reason: String, val expiresAtEpochMs: Long? = null) : LicenseVerificationResult
    data class Invalid(val reason: String) : LicenseVerificationResult
}

/**
 * Persists the public ES256 verification keys fetched from `GET /api/offline/capabilities`
 * inside app-private `noBackupFilesDir/offline_media` so persisted offline licenses can be
 * cryptographically verified even when launching offline in airplane mode.
 */
class OfflineCapabilitiesStore(
    private val storageDir: File,
    private val moshi: Moshi
) {
    private val adapter = moshi.adapter(OfflineCapabilitiesSnapshot::class.java)
    private val file: File
        get() = File(storageDir, FILE_NAME)

    @Volatile
    private var cached: OfflineCapabilitiesSnapshot? = null

    @Synchronized
    fun load(): OfflineCapabilitiesSnapshot? {
        cached?.let { return it }
        if (!file.exists()) return null
        val loaded = runCatching { adapter.fromJson(file.readText()) }.getOrNull()
        cached = loaded
        return loaded
    }

    @Synchronized
    fun save(snapshot: OfflineCapabilitiesSnapshot) {
        if (!storageDir.exists()) storageDir.mkdirs()
        val json = adapter.toJson(snapshot)
        val tmp = File(storageDir, "$FILE_NAME.tmp")
        tmp.writeText(json)
        if (!tmp.renameTo(file)) {
            file.writeText(json)
            tmp.delete()
        }
        cached = snapshot
    }

    companion object {
        private const val FILE_NAME = "offline_capabilities_v1.json"
    }
}

/**
 * Verifies compact ES256 JWS offline licenses issued by the Amar Courses Worker.
 *
 * Strictly enforces:
 * - Header: `alg = ES256`, `kid = offline-v1`, `typ = amar-offline+jwt`
 * - Cryptographic ECDSA P-256 SHA-256 signature against the matching JWK from `/api/offline/capabilities`
 * - Claims: `iss = amar-courses-worker`, `aud = amar-offline-player`
 * - Binding: matching `account_id` (or `sub`), `lesson_id`, `device_id`, `content_version`
 * - Lifetime: non-expired and bounded to <= 48 hours (172,800 seconds)
 */
class OfflineLicenseVerifier(
    private val moshi: Moshi
) {
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )

    fun verify(
        licenseToken: String,
        keys: List<OfflineVerificationKey>,
        expectedAccountId: String,
        expectedLessonId: Long,
        expectedDeviceId: String,
        expectedContentVersion: String,
        expectedGrantId: String? = null,
        maxGrantSeconds: Long = MAX_LICENSE_LIFETIME_SECONDS,
        nowMs: Long = System.currentTimeMillis()
    ): LicenseVerificationResult {
        val trimmed = licenseToken.trim()
        if (trimmed.isEmpty()) {
            return LicenseVerificationResult.Invalid("Missing offline license token.")
        }

        val parts = trimmed.split('.')
        if (parts.size != 3 || parts.any { it.isEmpty() }) {
            return LicenseVerificationResult.Invalid("Malformed offline license token.")
        }

        val headerJson = runCatching {
            String(decodeBase64Url(parts[0]), StandardCharsets.UTF_8)
        }.getOrNull() ?: return LicenseVerificationResult.Invalid("Invalid license header encoding.")

        val payloadJson = runCatching {
            String(decodeBase64Url(parts[1]), StandardCharsets.UTF_8)
        }.getOrNull() ?: return LicenseVerificationResult.Invalid("Invalid license payload encoding.")

        val rawSignature = runCatching {
            decodeBase64Url(parts[2])
        }.getOrNull() ?: return LicenseVerificationResult.Invalid("Invalid license signature encoding.")

        val header = runCatching { mapAdapter.fromJson(headerJson) }.getOrNull()
            ?: return LicenseVerificationResult.Invalid("Unable to parse license header.")
        val payload = runCatching { mapAdapter.fromJson(payloadJson) }.getOrNull()
            ?: return LicenseVerificationResult.Invalid("Unable to parse license payload.")

        val alg = header["alg"] as? String
        val kid = header["kid"] as? String
        val typ = header["typ"] as? String

        if (alg != EXPECTED_ALG) {
            return LicenseVerificationResult.Invalid("Unsupported license algorithm: $alg.")
        }
        if (kid != EXPECTED_KID) {
            return LicenseVerificationResult.Invalid("Unexpected license key ID: $kid.")
        }
        if (typ != EXPECTED_TYP) {
            return LicenseVerificationResult.Invalid("Unexpected license token type: $typ.")
        }

        val matchingJwk = keys.firstOrNull { jwk ->
            jwk.kid == EXPECTED_KID &&
                jwk.kty.equals("EC", ignoreCase = true) &&
                jwk.crv.equals("P-256", ignoreCase = true) &&
                (jwk.alg == null || jwk.alg == EXPECTED_ALG) &&
                (jwk.use == null || jwk.use.equals("sig", ignoreCase = true))
        } ?: return LicenseVerificationResult.Invalid("No matching offline-v1 ES256 verification key available.")

        val publicKey = runCatching { buildEcPublicKey(matchingJwk) }.getOrElse {
            return LicenseVerificationResult.Invalid("Failed to construct P-256 verification key.")
        }

        val derSignature = runCatching { ieeeP1363ToDer(rawSignature) }.getOrElse {
            return LicenseVerificationResult.Invalid("Invalid ES256 signature format.")
        }

        val signingInput = "${parts[0]}.${parts[1]}".toByteArray(StandardCharsets.US_ASCII)
        val signatureValid = runCatching {
            val verifier = Signature.getInstance("SHA256withECDSA")
            verifier.initVerify(publicKey)
            verifier.update(signingInput)
            verifier.verify(derSignature)
        }.getOrDefault(false)

        if (!signatureValid) {
            return LicenseVerificationResult.Invalid("Offline license cryptographic signature failed verification.")
        }

        val iss = payload["iss"] as? String
        if (iss != EXPECTED_ISSUER) {
            return LicenseVerificationResult.Invalid("Invalid license issuer.")
        }

        if (!matchesAudience(payload["aud"], EXPECTED_AUDIENCE)) {
            return LicenseVerificationResult.Invalid("Invalid license audience.")
        }

        val claimAccountId = (payload["account_id"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val claimSub = (payload["sub"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        val resolvedAccountId = claimAccountId ?: claimSub
        if (resolvedAccountId == null || resolvedAccountId != expectedAccountId) {
            return LicenseVerificationResult.Invalid("Offline license account binding mismatch.")
        }
        if (claimAccountId != null && claimSub != null && claimSub != expectedAccountId && claimSub != claimAccountId) {
            // Allow sub to match account_id; if both present and sub differs from expectedAccountId, reject.
            return LicenseVerificationResult.Invalid("Offline license subject binding mismatch.")
        }

        val claimLessonId = parseLongClaim(payload["lesson_id"])
        if (claimLessonId == null || claimLessonId != expectedLessonId) {
            return LicenseVerificationResult.Invalid("Offline license lesson binding mismatch.")
        }

        val claimDeviceId = (payload["device_id"] as? String)?.trim()
        if (claimDeviceId.isNullOrEmpty() || claimDeviceId != expectedDeviceId) {
            return LicenseVerificationResult.Invalid("Offline license device binding mismatch.")
        }

        val claimContentVersion = (payload["content_version"] as? String)?.trim()
        if (claimContentVersion.isNullOrEmpty() || claimContentVersion != expectedContentVersion) {
            return LicenseVerificationResult.Invalid("Offline license content version mismatch.")
        }

        val claimGrantId = (payload["grant_id"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
            ?: (payload["jti"] as? String)?.trim()?.takeIf { it.isNotEmpty() }
        if (!expectedGrantId.isNullOrBlank() && claimGrantId != null && claimGrantId != expectedGrantId) {
            return LicenseVerificationResult.Invalid("Offline license grant ID mismatch.")
        }

        val expSeconds = parseLongClaim(payload["exp"])
            ?: return LicenseVerificationResult.Invalid("Offline license is missing expiry.")
        val expMs = expSeconds * 1000L

        val nbfSeconds = parseLongClaim(payload["nbf"])
        if (nbfSeconds != null && nowMs + CLOCK_SKEW_TOLERANCE_MS < nbfSeconds * 1000L) {
            return LicenseVerificationResult.Invalid("Offline license is not yet valid.")
        }

        val iatSeconds = parseLongClaim(payload["iat"])
        val iatMs = iatSeconds?.times(1000L)
        val effectiveMaxSeconds = maxGrantSeconds.coerceIn(60L, MAX_LICENSE_LIFETIME_SECONDS)
        if (iatMs != null && (expMs - iatMs) > (effectiveMaxSeconds * 1000L + CLOCK_SKEW_TOLERANCE_MS)) {
            return LicenseVerificationResult.Invalid("Offline license exceeds maximum 48-hour duration.")
        }
        if (expMs > nowMs + effectiveMaxSeconds * 1000L + CLOCK_SKEW_TOLERANCE_MS) {
            return LicenseVerificationResult.Invalid("Offline license expiry exceeds allowed 48-hour window.")
        }

        if (nowMs >= expMs) {
            return LicenseVerificationResult.Expired(
                reason = "Offline download license has expired. Connect to the internet to renew.",
                expiresAtEpochMs = expMs
            )
        }

        return LicenseVerificationResult.Valid(
            VerifiedOfflineLicense(
                grantId = claimGrantId,
                accountId = resolvedAccountId,
                lessonId = claimLessonId,
                deviceId = claimDeviceId,
                contentVersion = claimContentVersion,
                issuedAtEpochMs = iatMs,
                expiresAtEpochMs = expMs
            )
        )
    }

    private fun matchesAudience(audClaim: Any?, expected: String): Boolean {
        return when (audClaim) {
            is String -> audClaim == expected
            is List<*> -> audClaim.any { it is String && it == expected }
            else -> false
        }
    }

    private fun parseLongClaim(value: Any?): Long? {
        return when (value) {
            is Long -> value
            is Int -> value.toLong()
            is Double -> {
                val asLong = value.toLong()
                if (value == asLong.toDouble()) asLong else null
            }
            is Number -> value.toLong()
            is String -> value.trim().toLongOrNull()
            else -> null
        }
    }

    companion object {
        const val EXPECTED_ALG = "ES256"
        const val EXPECTED_KID = "offline-v1"
        const val EXPECTED_TYP = "amar-offline+jwt"
        const val EXPECTED_ISSUER = "amar-courses-worker"
        const val EXPECTED_AUDIENCE = "amar-offline-player"
        const val MAX_LICENSE_LIFETIME_SECONDS = 172_800L // 48 hours
        private const val CLOCK_SKEW_TOLERANCE_MS = 60_000L
        private const val ES256_RAW_SIG_BYTES = 64

        fun decodeBase64Url(input: String): ByteArray {
            val normalized = input.trim()
            val padding = when (normalized.length % 4) {
                2 -> "=="
                3 -> "="
                else -> ""
            }
            return Base64.getUrlDecoder().decode(normalized + padding)
        }

        fun encodeBase64Url(bytes: ByteArray): String =
            Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

        fun buildEcPublicKey(jwk: OfflineVerificationKey): ECPublicKey {
            val xBytes = decodeBase64Url(jwk.x)
            val yBytes = decodeBase64Url(jwk.y)
            val x = BigInteger(1, xBytes)
            val y = BigInteger(1, yBytes)
            val params = AlgorithmParameters.getInstance("EC")
            params.init(ECGenParameterSpec("secp256r1"))
            val ecSpec = params.getParameterSpec(ECParameterSpec::class.java)
            val keySpec = ECPublicKeySpec(ECPoint(x, y), ecSpec)
            return KeyFactory.getInstance("EC").generatePublic(keySpec) as ECPublicKey
        }

        /**
         * Converts a 64-byte raw IEEE P1363 ES256 JWS signature (`r || s`) to ASN.1 DER
         * so standard `SHA256withECDSA` works consistently on Android API 26+ and JVM.
         */
        fun ieeeP1363ToDer(rawSignature: ByteArray): ByteArray {
            require(rawSignature.size == ES256_RAW_SIG_BYTES) {
                "ES256 signature must be 64 bytes (got ${rawSignature.size})."
            }
            val r = BigInteger(1, rawSignature.copyOfRange(0, 32)).toByteArray()
            val s = BigInteger(1, rawSignature.copyOfRange(32, 64)).toByteArray()
            val seqLen = 2 + r.size + 2 + s.size
            val out = ArrayList<Byte>(seqLen + 3)
            out.add(0x30.toByte()) // SEQUENCE
            if (seqLen >= 128) {
                out.add(0x81.toByte())
            }
            out.add(seqLen.toByte())
            out.add(0x02.toByte()) // INTEGER r
            out.add(r.size.toByte())
            r.forEach { out.add(it) }
            out.add(0x02.toByte()) // INTEGER s
            out.add(s.size.toByte())
            s.forEach { out.add(it) }
            return out.toByteArray()
        }

        /**
         * Helper used in tests to convert ASN.1 DER signature back to 64-byte IEEE P1363 `r || s`.
         */
        fun derToIeeeP1363(der: ByteArray): ByteArray {
            var offset = 0
            require(der.size >= 8 && der[offset++].toInt() == 0x30) { "Invalid DER sequence." }
            val seqLenByte = der[offset++].toInt() and 0xFF
            if (seqLenByte == 0x81) {
                offset++
            }
            require(der[offset++].toInt() == 0x02) { "Expected DER INTEGER for r." }
            val rLen = der[offset++].toInt() and 0xFF
            val rBytes = der.copyOfRange(offset, offset + rLen)
            offset += rLen

            require(der[offset++].toInt() == 0x02) { "Expected DER INTEGER for s." }
            val sLen = der[offset++].toInt() and 0xFF
            val sBytes = der.copyOfRange(offset, offset + sLen)

            val out = ByteArray(ES256_RAW_SIG_BYTES)
            copyUnsignedBigInt32(rBytes, out, 0)
            copyUnsignedBigInt32(sBytes, out, 32)
            return out
        }

        private fun copyUnsignedBigInt32(src: ByteArray, dst: ByteArray, dstOffset: Int) {
            var start = 0
            while (start < src.size - 1 && src[start] == 0.toByte()) {
                start++
            }
            val len = src.size - start
            require(len <= 32) { "ECDSA coordinate exceeds 32 bytes." }
            System.arraycopy(src, start, dst, dstOffset + (32 - len), len)
        }
    }
}

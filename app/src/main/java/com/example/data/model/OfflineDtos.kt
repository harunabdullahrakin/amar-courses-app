package com.example.data.model

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class OfflineJwkDto(
    @Json(name = "kty") val kty: String? = null,
    @Json(name = "crv") val crv: String? = null,
    @Json(name = "x") val x: String? = null,
    @Json(name = "y") val y: String? = null,
    @Json(name = "kid") val kid: String? = null,
    @Json(name = "use") val use: String? = null,
    @Json(name = "alg") val alg: String? = null
)

@JsonClass(generateAdapter = true)
data class OfflineCapabilitiesResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "supported") val supported: Boolean? = null,
    @Json(name = "grant_max_seconds") val grantMaxSeconds: Long? = null,
    @Json(name = "keys") val keys: List<OfflineJwkDto>? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class OfflineEligibilityResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "lesson_id") val lessonId: Long? = null,
    @Json(name = "is_allowed") val isAllowed: Boolean? = null,
    @Json(name = "reason") val reason: String? = null,
    @Json(name = "code") val code: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class OfflineGrantRequestDto(
    @Json(name = "device_id") val deviceId: String
)

@JsonClass(generateAdapter = true)
data class OfflineGrantResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "grant_id") val grantId: String? = null,
    @Json(name = "lesson_id") val lessonId: Long? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "device_id") val deviceId: String? = null,
    @Json(name = "content_version") val contentVersion: String? = null,
    @Json(name = "expires_at_epoch_ms") val expiresAtEpochMs: Long? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    @Json(name = "is_offline_allowed") val isOfflineAllowed: Boolean? = null,
    @Json(name = "license_token") val licenseToken: String? = null,
    @Json(name = "download_url") val downloadUrl: String? = null,
    @Json(name = "headers") val headers: Map<String, String>? = null,
    @Json(name = "download_expires_at") val downloadExpiresAt: String? = null,
    @Json(name = "download_expires_at_epoch_ms") val downloadExpiresAtEpochMs: Long? = null,
    @Json(name = "mime_type") val mimeType: String? = null,
    @Json(name = "total_bytes") val totalBytes: Long? = null,
    // 202 preparing fields
    @Json(name = "status") val status: String? = null,
    @Json(name = "retry_after_seconds") val retryAfterSeconds: Long? = null,
    @Json(name = "phase") val phase: String? = null,
    @Json(name = "progress_percent") val progressPercent: Double? = null,
    // Error / denial fields
    @Json(name = "reason") val reason: String? = null,
    @Json(name = "code") val code: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

@JsonClass(generateAdapter = true)
data class OfflineRecheckRequestDto(
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "content_version") val contentVersion: String
)

@JsonClass(generateAdapter = true)
data class OfflineRecheckResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "grant_id") val grantId: String? = null,
    @Json(name = "lesson_id") val lessonId: Long? = null,
    @Json(name = "account_id") val accountId: String? = null,
    @Json(name = "device_id") val deviceId: String? = null,
    @Json(name = "content_version") val contentVersion: String? = null,
    @Json(name = "expires_at_epoch_ms") val expiresAtEpochMs: Long? = null,
    @Json(name = "expires_at") val expiresAt: String? = null,
    @Json(name = "is_offline_allowed") val isOfflineAllowed: Boolean? = null,
    @Json(name = "license_token") val licenseToken: String? = null,
    @Json(name = "reason") val reason: String? = null,
    @Json(name = "code") val code: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null
)

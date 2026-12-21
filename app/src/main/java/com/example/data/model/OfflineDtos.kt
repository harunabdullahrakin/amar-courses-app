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
data class OfflineVariantDto(
    @Json(name = "quality") val quality: String? = null,
    @Json(name = "label") val label: String? = null,
    @Json(name = "codec") val codec: String? = null,
    @Json(name = "mime_type") val mimeType: String? = null,
    @Json(name = "source_type") val sourceType: String? = null,
    @Json(name = "width") val width: Int? = null,
    @Json(name = "height") val height: Int? = null,
    @Json(name = "bitrate_bps") val bitrateBps: Long? = null,
    @Json(name = "estimated_bytes") val estimatedBytes: Long? = null,
    @Json(name = "is_recommended") val isRecommended: Boolean? = null,
    @Json(name = "download_url") val downloadUrl: String? = null
)

@JsonClass(generateAdapter = true)
data class OfflineEligibilityResponseDto(
    @Json(name = "success") val success: Boolean? = null,
    @Json(name = "lesson_id") val lessonId: Long? = null,
    @Json(name = "is_allowed") val isAllowed: Boolean? = null,
    @Json(name = "reason") val reason: String? = null,
    @Json(name = "code") val code: String? = null,
    @Json(name = "error") val error: String? = null,
    @Json(name = "message") val message: String? = null,
    @Json(name = "default_quality") val defaultQuality: String? = null,
    @Json(name = "duration_seconds") val durationSeconds: Long? = null,
    @Json(name = "variants") val variants: List<OfflineVariantDto>? = null
)

@JsonClass(generateAdapter = true)
data class OfflineGrantRequestDto(
    @Json(name = "device_id") val deviceId: String,
    @Json(name = "preferred_quality") val preferredQuality: String? = null,
    @Json(name = "supported_codecs") val supportedCodecs: List<String>? = null,
    @Json(name = "accepted_formats") val acceptedFormats: List<String>? = null,
    @Json(name = "prefer_server_one") val preferServerOne: Boolean = true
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
    @Json(name = "youtube_video_id") val youtubeVideoId: String? = null,
    @Json(name = "headers") val headers: Map<String, String>? = null,
    @Json(name = "download_expires_at") val downloadExpiresAt: String? = null,
    @Json(name = "download_expires_at_epoch_ms") val downloadExpiresAtEpochMs: Long? = null,
    @Json(name = "mime_type") val mimeType: String? = null,
    @Json(name = "total_bytes") val totalBytes: Long? = null,
    @Json(name = "quality") val quality: String? = null,
    @Json(name = "selected_quality") val selectedQuality: String? = null,
    @Json(name = "codec") val codec: String? = null,
    @Json(name = "source_type") val sourceType: String? = null,
    @Json(name = "variants") val variants: List<OfflineVariantDto>? = null,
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

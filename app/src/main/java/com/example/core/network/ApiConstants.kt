package com.example.core.network

import com.example.BuildConfig

object ApiConstants {
    val WORKER_HOST = if (BuildConfig.USE_STAGING_WORKER) {
        "course-platform-api-media-staging.harunabdullahrakin.workers.dev"
    } else {
        "course-platform-api.harunabdullahrakin.workers.dev"
    }
    val BASE_URL = "https://$WORKER_HOST/"
    const val MEDIA_HOST = "scholar.zone.id"
    const val HEADER_AUTHORIZATION = "Authorization"
    const val HEADER_RETRY_AFTER = "Retry-After"
    const val BEARER_PREFIX = "Bearer "
    const val CONNECT_TIMEOUT_SECONDS = 20L
    const val READ_TIMEOUT_SECONDS = 25L
    const val WRITE_TIMEOUT_SECONDS = 25L
}

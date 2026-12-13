package com.example.core.common

import java.text.NumberFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

sealed interface AppResult<out T> {
    data class Success<T>(val data: T) : AppResult<T>
    data class Error(
        val message: String,
        val kind: ErrorKind = ErrorKind.UNKNOWN,
        val httpCode: Int? = null,
        val cause: Throwable? = null
    ) : AppResult<Nothing>
}

enum class ErrorKind {
    NETWORK,
    UNAUTHORIZED,
    FORBIDDEN,
    NOT_FOUND,
    SERVER,
    CONFIG,
    UNKNOWN
}

object CurrencyFormatter {
    fun formatPaisaToBdt(pricePaisa: Long, isBangla: Boolean = false): String {
        if (pricePaisa <= 0L) {
            return if (isBangla) "ফ্রি" else "Free"
        }
        val taka = pricePaisa / 100.0
        val hasFraction = pricePaisa % 100L != 0L
        val locale = if (isBangla) Locale.forLanguageTag("bn-BD") else Locale.forLanguageTag("en-IN")
        val formatter = NumberFormat.getNumberInstance(locale).apply {
            minimumFractionDigits = if (hasFraction) 2 else 0
            maximumFractionDigits = if (hasFraction) 2 else 0
        }
        return "৳${formatter.format(taka)}"
    }
}

object DateFormatter {
    private val displayFormatter = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)

    fun formatIsoDate(isoDateTime: String?): String? {
        if (isoDateTime.isNullOrBlank()) return null
        return runCatching {
            val instant = Instant.parse(isoDateTime)
            instant.atZone(ZoneId.systemDefault()).format(displayFormatter)
        }.getOrElse {
            isoDateTime.take(10)
        }
    }

    fun daysRemaining(isoDateTime: String?): Long? {
        if (isoDateTime.isNullOrBlank()) return null
        return runCatching {
            val expiry = Instant.parse(isoDateTime)
            ChronoUnit.DAYS.between(Instant.now(), expiry)
        }.getOrNull()
    }

    fun isExpired(isoDateTime: String?): Boolean {
        if (isoDateTime.isNullOrBlank()) return false
        return runCatching {
            Instant.parse(isoDateTime).isBefore(Instant.now())
        }.getOrDefault(false)
    }
}

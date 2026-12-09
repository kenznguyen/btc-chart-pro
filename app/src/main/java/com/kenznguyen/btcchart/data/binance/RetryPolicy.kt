package com.kenznguyen.btcchart.data.binance

import java.io.IOException
import java.net.UnknownHostException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import javax.net.ssl.SSLException

/**
 * HTTP `Retry-After` in milliseconds: either delta-seconds or an HTTP-date.
 * Returns 0 when the header is absent or unparseable.
 */
internal fun retryAfterMs(header: String?, nowMs: Long): Long {
    val value = header?.trim().orEmpty()
    if (value.isEmpty()) return 0L
    value.toLongOrNull()?.let { seconds ->
        // Clamp before multiplying: a huge header would overflow into a negative wait.
        return seconds.coerceIn(0L, Long.MAX_VALUE / 1_000L) * 1_000L
    }
    val format = SimpleDateFormat("EEE, dd MMM yyyy HH:mm:ss zzz", Locale.US).apply {
        timeZone = TimeZone.getTimeZone("GMT")
    }
    val at = runCatching { format.parse(value)?.time }.getOrNull() ?: return 0L
    return (at - nowMs).coerceAtLeast(0L)
}

/** DNS/TLS/configuration faults do not heal by retrying; transient I/O faults do. */
internal fun isRetryableIo(error: IOException): Boolean = when (error) {
    is UnknownHostException, is SSLException -> false
    else -> true
}

internal fun isRetryable(error: Throwable): Boolean = when (error) {
    is UnknownHostException, is SSLException -> false
    else -> true
}

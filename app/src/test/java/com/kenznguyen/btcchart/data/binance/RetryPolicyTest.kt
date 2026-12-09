package com.kenznguyen.btcchart.data.binance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.net.UnknownHostException
import javax.net.ssl.SSLException

class RetryPolicyTest {
    @Test
    fun transientIoFailuresAreRetryable() {
        assertTrue(isRetryableIo(IOException("timeout")))
    }

    @Test
    fun dnsAndTlsFailuresAreTerminal() {
        assertFalse(isRetryableIo(UnknownHostException("no dns")))
        assertFalse(isRetryableIo(SSLException("bad cert")))
    }

    @Test
    fun retryAfterAcceptsSecondsAndHttpDates() {
        assertEquals(60_000L, retryAfterMs("60", nowMs = 0L))
        assertEquals(0L, retryAfterMs(null, nowMs = 0L))
        assertEquals(0L, retryAfterMs("not-a-date", nowMs = 0L))
        val now = 1_700_000_000_000L
        assertEquals(30_000L, retryAfterMs("Tue, 14 Nov 2023 22:13:50 GMT", nowMs = now))
        assertEquals(0L, retryAfterMs("Tue, 14 Nov 2023 22:00:00 GMT", nowMs = now))
    }

    @Test
    fun hugeRetryAfterDoesNotOverflowToZero() {
        assertEquals(
            Long.MAX_VALUE / 1_000L * 1_000L,
            retryAfterMs(Long.MAX_VALUE.toString(), nowMs = 0L),
        )
    }
}

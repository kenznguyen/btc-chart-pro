package com.kenznguyen.btcchart.notification

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertHistoryTest {
    @Test
    fun recordRoundTripsThroughJson() {
        val record = AlertRecord(
            postedAt = 1_700_000_000_000L,
            kind = "TAKE PROFIT",
            side = "LONG",
            price = 101.5,
            roePct = 5.2,
            note = "PnL ròng; phí 0.10 | ROE sau phí 5.20%",
            source = "RSI",
        )
        assertEquals(record, AlertRecord.fromJson(record.toJson()))
    }

    @Test
    fun recordWithoutRoeAndSideRoundTrips() {
        val record = AlertRecord(1L, "DCA", null, 99.0, null, "")
        val copy = AlertRecord.fromJson(record.toJson())!!
        assertNull(copy.side)
        assertNull(copy.roePct)
        assertNull(copy.source)
        assertEquals("DCA", copy.kind)
    }

    @Test
    fun malformedHistoryIsTolerated() {
        assertTrue(parseAlertHistory(null).isEmpty())
        assertTrue(parseAlertHistory("not json").isEmpty())
        assertTrue(parseAlertHistory("{}").isEmpty())
        assertTrue(parseAlertHistory("[{\"kind\":\"DCA\"}]").isEmpty())
    }

    @Test
    fun strategyTagShowsSource() {
        assertEquals("R", strategyTag("RSI"))
        assertEquals("M", strategyTag("MFI"))
        assertNull(strategyTag(null))
        assertNull(strategyTag(""))
    }

    @Test
    fun historyIsCappedAndKeepsOrder() {
        val records = (1..150).map { AlertRecord(it.toLong(), "ENTRY", "LONG", it.toDouble(), null, "") }
        val parsed = parseAlertHistory(formatAlertHistory(records))
        assertEquals(MAX_ALERT_HISTORY, parsed.size)
        assertEquals(records.first(), parsed.first())
        assertEquals(records[MAX_ALERT_HISTORY - 1], parsed.last())
    }
}

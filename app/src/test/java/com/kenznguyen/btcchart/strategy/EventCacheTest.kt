package com.kenznguyen.btcchart.strategy

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EventCacheTest {
    @Test
    fun eventCacheRoundTrips() {
        val events = listOf(
            StrategyEvent("LONG ENTRY", "LONG", 100.0, 1_000L, groupKey = "g1"),
            StrategyEvent("TAKE PROFIT", "LONG", 105.0, 2_000L, 5.0, groupKey = "g1"),
        )
        val (latest, restored) = decodeEventCache(encodeEventCache(2_000L, events))!!

        assertEquals(2_000L, latest)
        assertEquals(events.map { it.dedupeKey }, restored.map { it.dedupeKey })
    }

    @Test
    fun malformedOrMissingCacheIsIgnored() {
        assertNull(decodeEventCache(null))
        assertNull(decodeEventCache("not-json"))
        assertNull(decodeEventCache("{}"))
    }

    @Test
    fun shouldBackfillOnlyForNewOrUnknownClosedCandles() {
        assertFalse(shouldBackfill(1_000L, 1_000L))
        assertTrue(shouldBackfill(1_000L, 2_000L))
        assertTrue(shouldBackfill(2_000L, 1_000L))
        assertFalse(shouldBackfill(0L, 0L))
    }
}

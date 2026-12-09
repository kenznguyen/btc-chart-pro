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
    fun eventCachePreservesStrategySource() {
        val events = listOf(
            StrategyEvent("TAKE PROFIT", "LONG", 105.0, 2_000L, 5.0, source = "RSI"),
        )
        val (_, restored) = decodeEventCache(encodeEventCache(2_000L, events))!!

        assertEquals("RSI", restored.single().source)
    }

    @Test
    fun legacyCacheWithoutVersionIsIgnored() {
        assertNull(decodeEventCache("""{"latestClosed":1000,"events":[]}"""))
    }

    @Test
    fun mergePrefersTheEventWithASource() {
        val enriched = StrategyEvent("TAKE PROFIT", "LONG", 100.0, 200L, groupKey = "g1", source = "RSI")
        val legacy = StrategyEvent("TAKE PROFIT", "LONG", 100.0, 200L, groupKey = "g1")

        assertEquals(listOf(enriched), mergeStrategyEvents(listOf(legacy), listOf(enriched)))
    }

    @Test
    fun shouldBackfillOnlyForNewOrUnknownClosedCandles() {
        assertFalse(shouldBackfill(1_000L, 1_000L))
        assertTrue(shouldBackfill(1_000L, 2_000L))
        assertTrue(shouldBackfill(2_000L, 1_000L))
        assertFalse(shouldBackfill(0L, 0L))
    }
}

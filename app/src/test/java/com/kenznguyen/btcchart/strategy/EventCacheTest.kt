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
        val decoded = decodeEventCache(encodeEventCache(2_000L, events))!!

        assertEquals(2_000L, decoded.latestClosed)
        assertEquals(events.map { it.dedupeKey }, decoded.events.map { it.dedupeKey })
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
        val restored = decodeEventCache(encodeEventCache(2_000L, events))!!.events

        assertEquals("RSI", restored.single().source)
    }

    @Test
    fun eventCacheRoundTripsReportData() {
        val events = listOf(
            StrategyEvent("LONG ENTRY", "LONG", 100.0, 1_000L, groupKey = "g1", source = "RSI"),
        )
        val stats = listOf(StrategySourceStats("RSI", 1, 1, 1, 2.0, 0.1, 0.05))
        val equity = listOf(1_000L to 100.0, 2_000L to 102.0)
        val infos = listOf(
            ChartTradeInfo(
                groupKey = "g1", source = "RSI", side = "LONG", open = false,
                entryTime = 1_000L, entryPrice = 100.0, avgEntry = 99.0, qty = 0.5,
                initialMargin = 10.0, dcaMargin = 5.0, exitTime = 2_000L, exitPrice = 105.0,
                exitKind = "TAKE PROFIT", netPnl = 2.0, fees = 0.1, roePct = 5.0,
            )
        )
        val walkForward = listOf(WalkForwardWindow(0L, 1_000L, 3, 1, 1, 1, 2.0, 0.1, 0.05, 102.0, 1.5))

        val decoded = decodeEventCache(
            encodeEventCache(2_000L, events, stats, equity, infos, walkForward)
        )!!

        assertEquals(stats, decoded.stats)
        assertEquals(equity, decoded.equityCurve)
        assertEquals(infos, decoded.tradeInfos)
        assertEquals(walkForward, decoded.walkForward)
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
    fun mergeKeepsOnlyTheFirstEntryPerHourBucket() {
        val first = StrategyEvent("SHORT ENTRY", "SHORT", 100.0, 0L, source = "MFI")
        val duplicate = StrategyEvent("SHORT ENTRY", "SHORT", 100.0, 900_000L, source = "MFI")
        val dca = StrategyEvent("DCA", "SHORT", 100.0, 900_000L, source = "MFI")
        val nextHour = StrategyEvent("SHORT ENTRY", "SHORT", 100.0, 3_600_000L, source = "RSI")

        val merged = mergeStrategyEvents(listOf(duplicate, dca), listOf(first, nextHour))

        assertEquals(listOf(first, dca, nextHour), merged)
    }

    @Test
    fun versionTwoCacheIsIgnored() {
        assertNull(decodeEventCache("""{"version":2,"latestClosed":1000,"events":[]}"""))
    }

    @Test
    fun versionThreeCacheIsIgnored() {
        assertNull(decodeEventCache("""{"version":3,"latestClosed":1000,"events":[]}"""))
    }

    @Test
    fun eventCacheKeepsNewestEvents() {
        val events = (1..70).map { i ->
            StrategyEvent("LONG ENTRY", "LONG", i.toDouble(), i.toLong(), groupKey = "g$i")
        }
        val restored = decodeEventCache(encodeEventCache(70L, events))!!.events

        assertEquals(60, restored.size)
        assertEquals(11L, restored.first().candleTime)
        assertEquals(70L, restored.last().candleTime)
    }

    @Test
    fun shouldBackfillOnlyForNewOrUnknownClosedCandles() {
        assertFalse(shouldBackfill(1_000L, 1_000L))
        assertTrue(shouldBackfill(1_000L, 2_000L))
        assertTrue(shouldBackfill(2_000L, 1_000L))
        assertFalse(shouldBackfill(0L, 0L))
    }

    @Test
    fun reportBackfillRunsOnSessionStartDespiteCurrentEventCache() {
        assertTrue(shouldBackfill(0L, 2_000L))
        assertFalse(shouldBackfill(2_000L, 2_000L))
        assertTrue(shouldBackfill(2_000L, 3_000L))
    }
}

package com.kenznguyen.btcchart.strategy

import com.kenznguyen.btcchart.domain.Candle
import com.kenznguyen.btcchart.domain.Timeframe
import org.junit.Assert.*
import org.junit.Test

class StrategyEngineTest {
    private fun candle(
        openTime: Long,
        open: Double = 100.0,
        high: Double = 101.0,
        low: Double = 99.0,
        close: Double = 100.0,
        volume: Double = 1.0,
        closed: Boolean = true,
    ) = Candle(
        symbol = "BTCUSDT",
        interval = Timeframe.M15,
        openTime = openTime,
        closeTime = openTime + 15 * 60_000L - 1,
        open = open,
        high = high,
        low = low,
        close = close,
        volume = volume,
        isClosed = closed,
    )

    @Test fun strategyDefaultsMatchRequestedM15H1DcaProfile() {
        val cfg = StrategyConfig()
        assertEquals(13.0, cfg.leverage, 0.0)
        assertEquals(14, cfg.rsiLength)
        assertEquals(14, cfg.dmiLength)
        assertEquals(14, cfg.adxSmoothing)
        assertEquals(20.0, cfg.h1AdxEntry, 0.0)
        assertEquals(30.0, cfg.longRsiEntry, 0.0)
        assertEquals(70.0, cfg.shortRsiEntry, 0.0)
        assertEquals(5.0, cfg.tpRoe, 0.0)
        assertEquals(-20.0, cfg.dcaRoe, 0.0)
        assertEquals(-35.0, cfg.softSlRoe, 0.0)
        assertEquals(-90.0, cfg.emergencySlRoe, 0.0)
        assertEquals(35.0, cfg.softSlAdx, 0.0)
        assertEquals(45.0, cfg.dcaAdx, 0.0)
        assertEquals(80.0, cfg.shortDcaRsi, 0.0)
        assertEquals(20.0, cfg.longDcaRsi, 0.0)
        assertEquals(0.20, cfg.entryMarginPct, 0.0)
        assertEquals(1.0, cfg.dcaMarginRatio, 0.0)
        assertEquals(6, cfg.maxPyramidGroups)
        assertEquals(0.0005, cfg.feeRate, 0.0)
        assertEquals(5.0, cfg.slippageBps, 0.0)
        assertEquals(100.0, StrategyState().balance, 0.0)
    }


    private val engine = StrategyEngine()

    @Test fun roeAndThresholdsRespectLeverage() {
        assertEquals(5.0, engine.roeFor("LONG", 100.0, 100.0 * (1.0 + 5.0 / 1300.0)), 1e-8)
        assertEquals(-20.0, engine.roeFor("SHORT", 100.0, 100.0 * (1.0 + 20.0 / 1300.0)), 1e-8)
        assertEquals(100.0 * (1.0 - 25.0 / 1300.0), engine.thresholdPrice("LONG", 100.0, 25.0), 1e-8)
        assertEquals(100.0 * (1.0 + 90.0 / 1300.0), engine.thresholdPrice("SHORT", 100.0, 90.0), 1e-8)
    }

    @Test fun stopFillsAccountForGapsAndSlippage() {
        assertTrue(engine.stopFillPrice("LONG", 97.0, 95.0) < 95.0)
        assertTrue(engine.stopFillPrice("SHORT", 103.0, 105.0) > 105.0)
        assertEquals(97.0 * (1.0 - 5.0 / 10000.0), engine.stopFillPrice("LONG", 97.0, 100.0), 1e-8)
    }

    @Test fun entrySlippageIsAdverseForBothSides() {
        assertTrue(engine.executionFillPrice(100.0, "BUY") > 100.0)
        assertTrue(engine.executionFillPrice(100.0, "SELL") < 100.0)
        val noSlippage = StrategyEngine(StrategyConfig(slippageBps = 0.0))
        assertEquals(100.0, noSlippage.executionFillPrice(100.0, "BUY"), 0.0)
        assertEquals(100.0, noSlippage.executionFillPrice(100.0, "SELL"), 0.0)
    }

    @Test fun stateSurvivesSerialization() {
        val state = StrategyState(balance = 123.45,
            positions = listOf(StrategyPosition("LONG", 0.1, 65000.0, 50.0, 50.0, 6500.0, 1234L, true)),
            lastProcessedOpenTime = 4567L,
            recentEvents = listOf(StrategyEvent("DCA", "LONG", 63000.0, 4567L, -21.0, "test")))
        val restored = StrategyState.fromJson(state.toJson())
        assertEquals(state.balance, restored.balance, 1e-8)
        assertEquals(state.lastProcessedOpenTime, restored.lastProcessedOpenTime)
        assertNotNull(restored.position)
        assertEquals("LONG", restored.position?.side)
        assertEquals(100.0, restored.position?.reservedMargin ?: 0.0, 1e-8)
        assertEquals("DCA", restored.recentEvents.first().kind)
    }


    @Test fun entryRulesRequireCrossAndClosedH1TrendStrength() {
        assertTrue(engine.longEntrySignal(29.0, 31.0, 30.0, 20.0, 21.0))
        assertFalse(engine.longEntrySignal(31.0, 32.0, 30.0, 20.0, 21.0))
        assertFalse(engine.longEntrySignal(29.0, 31.0, 30.0, 20.0, 20.0))
        assertTrue(engine.shortEntrySignal(71.0, 69.0, 20.0, 30.0, 21.0))
        assertFalse(engine.shortEntrySignal(69.0, 68.0, 20.0, 30.0, 21.0))
    }

    private fun tpPoint(combined: Double, adx: Double, plus: Double, minus: Double) = IndicatorPoint(
        rsi = 50.0, adx = adx, plusDi = plus, minusDi = minus, mfiBProduct = combined,
    )

    @Test fun takeProfitRequiresCombinedZoneAdxColorAndRoe() {
        val green = tpPoint(1.0, 30.0, 25.0, 10.0)
        assertTrue(engine.takeProfitSignal("LONG", 5.0, green, 20.0, candleUp = true))
        assertFalse(engine.takeProfitSignal("LONG", 4.99, green, 20.0, candleUp = true))
        assertFalse(engine.takeProfitSignal("LONG", 5.0, green, 31.0, candleUp = true))
        assertFalse(engine.takeProfitSignal("LONG", 5.0, green, 20.0, candleUp = false))
        assertFalse(engine.takeProfitSignal("LONG", 5.0, tpPoint(0.5, 30.0, 25.0, 10.0), 20.0, true))

        val red = tpPoint(0.0, 30.0, 10.0, 25.0)
        assertTrue(engine.takeProfitSignal("SHORT", 5.0, red, 20.0, candleUp = false))
        assertFalse(engine.takeProfitSignal("SHORT", 8.0, red, 31.0, candleUp = false))
        assertFalse(engine.takeProfitSignal("SHORT", 5.0, red, 20.0, candleUp = true))
    }

    @Test fun rsiStrategyTakesProfitByRsiRuleOnly() {
        assertTrue(engine.takeProfitRsiSignal("LONG", 76.0, 5.0))
        assertFalse(engine.takeProfitRsiSignal("LONG", 75.9, 8.0))
        assertFalse(engine.takeProfitRsiSignal("LONG", 80.0, 4.99))
        assertTrue(engine.takeProfitRsiSignal("SHORT", 24.0, 5.0))
        assertFalse(engine.takeProfitRsiSignal("SHORT", 25.0, 8.0))
    }

    @Test fun entrySourcePrefersRsiWhenBothFire() {
        assertEquals("RSI", entrySource(true, true))
        assertEquals("MFI", entrySource(false, true))
        assertNull(entrySource(false, false))
    }

    @Test fun takeProfitRoutingFollowsGroupSource() {
        val candles = tpCombinedCandles("LONG", 80)
        fun group(source: String) = StrategyPosition(
            "LONG", 0.1, candles[70].close, 20.0, 0.0, 100.0, 1L, false, 1L, source,
        )
        val base = StrategyState(
            balance = 100.0,
            lastProcessedOpenTime = candles[candles.size - 2].openTime,
        )
        val rsiResult = engine.processClosedCandles(
            candles, bullishH1(), base.copy(positions = listOf(group("RSI"))),
        )
        val mfiResult = engine.processClosedCandles(
            candles, bullishH1(), base.copy(positions = listOf(group("MFI"))),
        )

        assertTrue(rsiResult.second.none { it.kind == "TAKE PROFIT" })
        assertTrue(mfiResult.second.any { it.kind == "TAKE PROFIT" })
    }

    @Test fun positionSourceSurvivesSerializationAndLegacyDefaultsToMfi() {
        val state = StrategyState(
            positions = listOf(
                StrategyPosition("LONG", 0.1, 100.0, 20.0, 0.0, 10.0, 1L, false, 1L, "RSI"),
            ),
        )
        assertEquals("RSI", StrategyState.fromJson(state.toJson()).positions.single().source)

        val legacy = """{"balance":100.0,"positions":[{"side":"LONG","qty":0.1,"avgEntry":100.0,"initialMargin":20.0,"entryNotional":10.0,"entryTime":1}],"lastProcessedOpenTime":0,"recentEvents":[]}"""
        assertEquals("MFI", StrategyState.fromJson(legacy).positions.single().source)
    }

    @Test fun mfiCombinedEntryRequiresCrossAndH1Trend() {
        val low = 9.0 / 60.0
        val justAboveLow = 11.0 / 60.0
        val high = 51.0 / 60.0
        val justBelowHigh = 49.0 / 60.0

        assertTrue(engine.longMfiEntrySignal(low, justAboveLow, 30.0, 20.0, 21.0))
        assertFalse(engine.longMfiEntrySignal(justAboveLow, 12.0 / 60.0, 30.0, 20.0, 21.0))
        assertFalse(engine.longMfiEntrySignal(low, justAboveLow, 20.0, 30.0, 21.0))
        assertFalse(engine.longMfiEntrySignal(low, justAboveLow, 30.0, 20.0, 20.0))

        assertTrue(engine.shortMfiEntrySignal(high, justBelowHigh, 20.0, 30.0, 21.0))
        assertFalse(engine.shortMfiEntrySignal(justBelowHigh, 48.0 / 60.0, 20.0, 30.0, 21.0))
        assertFalse(engine.shortMfiEntrySignal(high, justBelowHigh, 30.0, 20.0, 21.0))
    }

    @Test fun mfiCombinedCrossOpensEntryWhenRsiRuleCannotFire() {
        val mfiOnly = StrategyEngine(
            StrategyConfig(longRsiEntry = 1_000.0, shortRsiEntry = -1_000.0),
        )
        val result = mfiOnly.processClosedCandles(
            oscillatingM15(8), bullishH1(), StrategyState(),
        )

        assertTrue(result.second.any { it.kind == "LONG ENTRY" })
        assertTrue(result.first.positions.isNotEmpty())
        assertTrue(result.first.positions.all { it.source == "MFI" })
    }

    @Test fun dcaRequiresLossAdxAndCorrectRsiDirection() {
        // DCA threshold is -20% ROE; ADX must be strictly greater than 45.
        assertTrue(engine.dcaSignal("LONG", -20.0, 46.0, 25.0, 24.0))
        assertFalse(engine.dcaSignal("LONG", -19.9, 46.0, 25.0, 24.0))
        assertFalse(engine.dcaSignal("LONG", -20.0, 45.0, 25.0, 24.0))
        assertTrue(engine.dcaSignal("SHORT", -20.0, 46.0, 79.0, 80.0))
        assertFalse(engine.dcaSignal("SHORT", -20.0, 46.0, 81.0, 80.0))
    }

    @Test fun stopRulesRespectPriorityConditionsAndTwoCandleConfirmation() {
        val emergency = engine.thresholdPrice("LONG", 100.0, 90.0)
        assertTrue(engine.emergencyStopTriggered("LONG", emergency, 100.0, 100.0))
        val soft = engine.thresholdPrice("LONG", 100.0, 35.0)
        assertTrue(engine.softStopTriggered("LONG", soft, 99.0, 99.0, 98.0, 101.0, 99.0, 10.0, 20.0, 36.0, 100.0))
        assertFalse(engine.softStopTriggered("LONG", soft, 99.0, 99.0, 98.0, 101.0, 102.0, 10.0, 20.0, 36.0, 100.0))
        val shortSoft = engine.thresholdPrice("SHORT", 100.0, 35.0)
        assertTrue(engine.softStopTriggered("SHORT", 101.0, shortSoft, 98.0, 99.0, 98.0, 99.0, 20.0, 10.0, 36.0, 100.0))
    }

    @Test fun indicatorSeriesHandlesRisingFallingAndFlatMarkets() {
        fun candlesFor(step: Double): List<Candle> = (0 until 100).map { i ->
            val close = 1000.0 + step * i
            candle(
                openTime = i * 900000L,
                open = close - step / 2.0,
                high = close + 2.0,
                low = close - 2.0,
                close = close,
            )
        }

        val rising = engine.indicatorSeries(candlesFor(2.0)).last()
        assertEquals(100.0, rising.rsi!!, 1e-8)
        assertTrue(rising.plusDi!! > 0.0)
        assertEquals(0.0, rising.minusDi!!, 1e-8)
        assertTrue(rising.adx!! in 0.0..100.0)

        val falling = engine.indicatorSeries(candlesFor(-2.0)).last()
        assertEquals(0.0, falling.rsi!!, 1e-8)
        assertEquals(0.0, falling.plusDi!!, 1e-8)
        assertTrue(falling.minusDi!! > 0.0)
        assertTrue(falling.adx!! in 0.0..100.0)

        val flat = engine.indicatorSeries(candlesFor(0.0)).last()
        assertEquals(50.0, flat.rsi!!, 1e-8)
        assertEquals(0.0, flat.plusDi!!, 1e-8)
        assertEquals(0.0, flat.minusDi!!, 1e-8)
        // With no directional movement, DX/ADX is undefined rather than a fabricated trend.
        assertNull(flat.adx)
    }

    @Test fun mfiPercentBUsesHlc3VolumeAndAlignedWarmup() {
        val candles = (0 until 40).map { i ->
            val close = 100.0 + i
            candle(
                openTime = i * 900000L,
                open = close - 0.25,
                high = close + 1.0,
                low = close - 1.0,
                close = close,
                volume = (i + 1).toDouble(),
            )
        }
        val points = engine.indicatorSeries(candles)
        // MFI(14) first becomes valid after 14 price changes; %B(20) after 20 samples.
        assertNull(points[13].mfiScaled)
        assertNotNull(points[14].mfiScaled)
        assertNull(points[18].pricePercentB)
        assertNotNull(points[19].pricePercentB)
        assertNull(points[18].mfiBProduct)
        assertNotNull(points[19].mfiBProduct)
        // Rising HLC3 with positive volume gives MFI=100, scaled by (MFI-20)/60.
        assertEquals((100.0 - 20.0) / 60.0, points[19].mfiScaled!!, 1e-8)
        val mfi = points[19].mfiScaled!!
        val bbp = points[19].pricePercentB!!
        val expectedCombined = if (mfi > 0.5 && bbp > 0.5) minOf(mfi, bbp)
            else if (mfi < 0.5 && bbp < 0.5) maxOf(mfi, bbp) else (mfi + bbp) / 2.0
        assertEquals(expectedCombined, points[19].mfiBProduct!!, 1e-8)
    }

    @Test fun invalidStateDefaultsSafely() {
        assertEquals(100.0, StrategyState.fromJson(null).balance, 1e-8)
        assertNull(StrategyState.fromJson("{not-json").position)
    }

    @Test fun missingHourlyIndicatorsDoNotSuppressEmergencyExit() {
        val m15 = (0 until 100).map { i ->
            val close = if (i == 99) 90.0 else 100.0
            candle(i * 900000L, 100.0, 101.0, if (i == 99) 80.0 else 99.0, close)
        }
        // No H1 candles are available; protective emergency exits must still run.
        val h1 = emptyList<Candle>()
        val position = StrategyPosition("LONG", 1.0, 100.0, 50.0, 0.0, 100.0, 0L, false)
        val initial = StrategyState(balance = 100.0, positions = listOf(position), lastProcessedOpenTime = 98 * 900000L)
        val result = engine.processClosedCandles(m15, h1, initial)
        assertNull(result.first.position)
        val emergencyEvent = result.second.first { it.kind == "EMERGENCY SL" }
        assertNotNull(emergencyEvent.netPnl)
        assertNotNull(emergencyEvent.fees)
        assertTrue(emergencyEvent.fees!! > 0.0)
        assertTrue(emergencyEvent.netPnl!!.isFinite())
    }

    @Test fun strategyEventStructuredAccountingSurvivesStateSerialization() {
        val event = StrategyEvent("TAKE PROFIT", "LONG", 101.0, 900000L,
            5.0, "display note", netPnl = 1.25, fees = 0.15)
        val restored = StrategyState.fromJson(
            StrategyState(balance = 101.25, recentEvents = listOf(event)).toJson()
        )
        val copy = restored.recentEvents.single()
        assertEquals(1.25, copy.netPnl!!, 1e-8)
        assertEquals(0.15, copy.fees!!, 1e-8)
    }

    @Test
    fun evaluateCandlesSkipsAlreadyProcessed() {
        val c = candle(1000L, 100.0, 101.0, 99.0, 100.0)
        val state = StrategyState(lastProcessedOpenTime = 1000L)
        val (next, events) = engine.evaluateCandles(listOf(c), emptyList(), state)
        assertEquals(1000L, next.lastProcessedOpenTime)
        assertTrue(events.isEmpty())
    }

    @Test
    fun evaluateCandlesProcessesNewCandle() {
        val c1 = candle(1000L, 100.0, 101.0, 99.0, 100.0)
        val c2 = candle(2000L, 101.0, 102.0, 100.0, 101.0)
        val state = StrategyState(lastProcessedOpenTime = 1000L)
        val (next, events) = engine.evaluateCandles(listOf(c1, c2), emptyList(), state)
        assertEquals(2000L, next.lastProcessedOpenTime)
        assertTrue(next.positions.isEmpty() || events.isNotEmpty())
    }

    @Test
    fun eventSourceSurvivesStateSerialization() {
        val event = StrategyEvent("TAKE PROFIT", "LONG", 101.0, 900000L, source = "RSI")
        val restored = StrategyState.fromJson(
            StrategyState(recentEvents = listOf(event)).toJson(),
        )
        assertEquals("RSI", restored.recentEvents.single().source)
    }

    @Test fun emergencyStopStillRunsBeforeRsiWarmupCompletes() {
        val m15 = (0 until 25).map { i ->
            val breached = i == 1
            candle(
                openTime = i * 900000L,
                open = 100.0,
                high = 101.0,
                low = if (breached) 80.0 else 99.0,
                close = if (breached) 90.0 else 100.0,
            )
        }
        val position = StrategyPosition("LONG", 1.0, 100.0, 50.0, 0.0, 100.0, 0L, false)
        val initial = StrategyState(balance = 100.0, positions = listOf(position), lastProcessedOpenTime = 0L)
        val result = engine.processClosedCandles(m15, emptyList(), initial)
        assertNull(result.first.position)
        assertTrue(result.second.any { it.kind == "EMERGENCY SL" && it.candleTime == 900000L })
    }

    @Test fun indicatorsWarmUpAndStayInRange() {
        val candles = (0 until 120).map { i ->
            val close = 60000.0 + i * 12.0 + kotlin.math.sin(i / 3.0) * 35.0
            candle(i * 900000L, close - 5.0, close + 20.0, close - 20.0, close)
        }
        val points = engine.indicatorSeries(candles)
        assertEquals(candles.size, points.size)
        assertNotNull(points.last().rsi)
        assertNotNull(points.last().adx)
        assertFalse(points.last().rsi!!.isNaN())
        assertTrue(points.last().rsi!! in 0.0..100.0)
        // Reference values calculated by bot.py/add_indicators on the identical synthetic candles.
        assertEquals(100.0, points.last().rsi!!, 1e-8)
        assertEquals(100.0, points.last().adx!!, 1e-8)
        assertEquals(34.54663034626543, points.last().plusDi!!, 1e-6)
    }

    @Test fun perCandleCallbackOnlyTracksClosedCandlesAndPreservesFinalState() {
        val closed = (0 until 100).map { i ->
            val close = 1000.0 + i
            candle(i * 900000L, close - 0.5, close + 2.0, close - 2.0, close)
        }
        val input = closed + candle(100 * 900000L, 1100.0, 1110.0, 1090.0, 1105.0, closed = false)
        val tracked = mutableListOf<Long>()
        val (withoutCallback, events) = engine.processClosedCandles(closed, emptyList(), StrategyState(balance = 200.0))
        val (withCallback, trackedEvents) = engine.processClosedCandles(input, emptyList(), StrategyState(balance = 200.0)) { candle, _, _ ->
            tracked += candle.openTime
        }
        assertEquals(closed.size - 1, tracked.size)
        assertTrue(tracked.all { it < 100 * 900000L })
        assertEquals(withoutCallback.balance, withCallback.balance, 1e-8)
        assertEquals(withoutCallback.position, withCallback.position)
        assertEquals(events.map { it.kind to it.candleTime }, trackedEvents.map { it.kind to it.candleTime })
    }

    private fun bullishH1(count: Int = 60): List<Candle> = (0 until count).map { i ->
        val close = 100.0 + i * 5.0
        candle((i - count) * 3_600_000L, close - 4.0, close + 5.0, close - 4.0, close)
    }

    private fun oscillatingM15(cycles: Int): List<Candle> {
        var price = 1000.0
        var i = 0
        val out = mutableListOf<Candle>()
        repeat(cycles) {
            repeat(20) {
                price -= 3.0
                out += candle(i * 900_000L, price + 3.0, price + 3.0, price - 1.0, price)
                i++
            }
            repeat(4) {
                price += 15.0
                out += candle(i * 900_000L, price - 15.0, price + 1.0, price - 1.0, price)
                i++
            }
        }
        return out
    }

    @Test fun groupDedupeKeysAreUniqueWithinTheSameCandle() {
        val a = StrategyEvent("TAKE PROFIT", "LONG", 1.0, 1L, groupKey = "g1")
        val b = StrategyEvent("TAKE PROFIT", "LONG", 1.0, 1L, groupKey = "g2")
        assertNotEquals(a.dedupeKey, b.dedupeKey)
    }

    @Test fun pyramidOpensSameDirectionOnlyAndStopsAtMarginGuard() {
        val result = engine.processClosedCandles(oscillatingM15(8), bullishH1(), StrategyState(balance = 100.0))
        val entries = result.second.filter { it.kind == "LONG ENTRY" }
        // 20% margin each: five groups fill the whole balance, the sixth is blocked by the guard.
        assertEquals(5, entries.size)
        assertTrue(result.second.none { it.kind == "SHORT ENTRY" })
        assertEquals(5, result.first.positions.size)
        assertTrue(result.first.positions.all { it.side == "LONG" })
        assertEquals(5, entries.map { it.groupKey }.distinct().size)
    }

    @Test fun takeProfitClosesOnlyTheGroupThatReachesIt() {
        val candles = tpCombinedCandles("LONG", 80)
        val last = candles.last()
        val winner = StrategyPosition("LONG", 0.1, candles[70].close, 20.0, 0.0, 100.0, 1L, false, 1L)
        val loser = StrategyPosition("LONG", 0.1, last.close * 1.002, 20.0, 0.0, last.close * 0.1, 2L, false, 2L)
        val initial = StrategyState(balance = 100.0, positions = listOf(winner, loser),
            lastProcessedOpenTime = candles[candles.size - 2].openTime)
        val result = engine.processClosedCandles(candles, bullishH1(), initial)
        val tp = result.second.filter { it.kind == "TAKE PROFIT" }
        assertEquals(1, tp.size)
        assertEquals("g1", tp.first().groupKey)
        assertEquals(1, result.first.positions.size)
        assertEquals("g2", result.first.positions.first().groupKey)
        assertTrue(result.first.balance > 100.0)
    }

    @Test fun emergencyClosesOnlyTheGroupWhoseStopIsTouched() {
        val candles = (0 until 60).map { i ->
            val close = 1000.0 - i * 2.0
            candle(i * 900_000L, close + 3.0, close + 3.0, close - 3.0, close)
        }
        val deep = StrategyPosition("LONG", 0.1, 1000.0, 20.0, 0.0, 100.0, 1L, false, 1L)
        val safe = StrategyPosition("LONG", 0.1, 900.0, 20.0, 0.0, 90.0, 2L, false, 2L)
        val initial = StrategyState(balance = 100.0, positions = listOf(deep, safe),
            lastProcessedOpenTime = candles[candles.size - 2].openTime)
        val result = engine.processClosedCandles(candles, emptyList(), initial)
        val sl = result.second.filter { it.kind == "EMERGENCY SL" }
        assertEquals(1, sl.size)
        assertEquals("g1", sl.first().groupKey)
        assertEquals(1, result.first.positions.size)
        assertEquals("g2", result.first.positions.first().groupKey)
    }

    /**
     * Probe only: MFI combined crosses the red zone (>1) while RSI is still below the current
     * TP threshold. Shows what an MFI-based TP rule would catch that the RSI rule misses.
     */
    private fun mfiProbeCandles(): List<Candle> = (0 until 80).map { i ->
        val close = 100.0 + 0.5 * i + 10.0 * kotlin.math.sin(i * 0.5)
        val open = if (i == 0) close else 100.0 + 0.5 * (i - 1) + 10.0 * kotlin.math.sin((i - 1) * 0.5)
        candle(
            openTime = i * 900_000L,
            open = open,
            high = 100.0 * Math.pow(1.1, i.toDouble()),
            low = close - 2.0,
            close = close,
            volume = 10.0,
        )
    }

    private fun candidateTpByMfi(side: String, roePct: Double, combined: Double): Boolean =
        roePct >= 5.0 && if (side == "LONG") combined > 1.0 else combined < 0.0

    private fun tpCombinedCandles(side: String, count: Int): List<Candle> = (0 until count).map { i ->
        val close = if (side == "LONG") {
            100.0 + 0.5 * i + 2.0 * kotlin.math.sin(i * 0.7)
        } else {
            300.0 - 1.0 * i + 5.0 * kotlin.math.sin(i * 0.7)
        }
        val open = if (i == 0) close else {
            val p = i - 1
            if (side == "LONG") 100.0 + 0.5 * p + 2.0 * kotlin.math.sin(p * 0.7)
            else 300.0 - 1.0 * p + 5.0 * kotlin.math.sin(p * 0.7)
        }
        val high = if (side == "LONG") 100.0 * Math.pow(1.08, i.toDouble())
                   else if (i < 76) 310.0 else 10.0
        candle(
            openTime = i * 900_000L,
            open = open,
            high = high,
            low = close - 2.0,
            close = close,
            volume = 10.0,
        )
    }

    /** Mirrors zoneData() in app.js: strong, rising ADX and DI agreeing with the candle. */
    private fun adxZoneColor(point: IndicatorPoint, previousAdx: Double?, candleUp: Boolean): String {
        val a = point.adx ?: return "none"
        val p = point.plusDi ?: return "none"
        val m = point.minusDi ?: return "none"
        val strong = a >= 20.0
        val rising = previousAdx != null && a >= previousAdx
        return when {
            strong && rising && p > m && candleUp -> "green"
            strong && rising && m > p && !candleUp -> "red"
            else -> "none"
        }
    }

    private fun candidateTpByCombinedAndAdx(
        side: String, roePct: Double, combined: Double, color: String,
    ): Boolean = roePct >= 5.0 && if (side == "LONG") {
        combined > 56.0 / 60.0 && color == "green"
    } else {
        combined < 4.0 / 60.0 && color == "red"
    }

    @Test fun mfiCombinedWithAdxZoneColorSuggestsAdditionalTpSignals() {
        val engine = StrategyEngine()

        val longCandles = tpCombinedCandles("LONG", 80)
        val longPoints = engine.indicatorSeries(longCandles)
        val li = longCandles.lastIndex
        val longRoe = engine.roeFor("LONG", longCandles[65].close, longCandles[li].close)
        val longUp = longCandles[li].close > longCandles[li].open
        val longColor = adxZoneColor(longPoints[li], longPoints[li - 1].adx, longUp)
        assertTrue(longPoints[li].mfiBProduct!! > 56.0 / 60.0)
        assertEquals("green", longColor)
        assertTrue(longRoe >= 5.0)
        assertTrue(engine.takeProfitSignal("LONG", longRoe, longPoints[li], longPoints[li - 1].adx, longUp))
        assertTrue(candidateTpByCombinedAndAdx("LONG", longRoe, longPoints[li].mfiBProduct!!, longColor))

        val shortCandles = tpCombinedCandles("SHORT", 77)
        val shortPoints = engine.indicatorSeries(shortCandles)
        val si = 76
        val shortRoe = engine.roeFor("SHORT", shortCandles[65].close, shortCandles[si].close)
        val shortUp = shortCandles[si].close > shortCandles[si].open
        val shortColor = adxZoneColor(shortPoints[si], shortPoints[si - 1].adx, shortUp)
        assertTrue(shortPoints[si].mfiBProduct!! < 4.0 / 60.0)
        assertEquals("red", shortColor)
        assertTrue(shortRoe >= 5.0)
        assertTrue(engine.takeProfitSignal("SHORT", shortRoe, shortPoints[si], shortPoints[si - 1].adx, shortUp))
        assertTrue(candidateTpByCombinedAndAdx("SHORT", shortRoe, shortPoints[si].mfiBProduct!!, shortColor))
    }

    @Test fun mfiCombinedZonesSuggestAdditionalTpSignals() {
        val engine = StrategyEngine()
        val candles = mfiProbeCandles()
        val point = engine.indicatorSeries(candles).last()
        val roe = engine.roeFor("LONG", candles[70].close, candles.last().close)

        assertTrue(point.mfiBProduct!! > 1.0)
        assertTrue(point.rsi!! < 76.0)
        assertTrue(roe >= 5.0)
        assertTrue(candidateTpByMfi("LONG", roe, point.mfiBProduct!!))

        // Green zone for SHORT, checked directly without a candle fixture.
        assertTrue(candidateTpByMfi("SHORT", 6.0, -0.2))
    }

    @Test fun mergeStrategyEventsDeduplicatesAndSorts() {
        val a = StrategyEvent("TAKE PROFIT", "LONG", 100.0, 200L, groupKey = "g1")
        val b = StrategyEvent("LONG ENTRY", "LONG", 99.0, 100L, groupKey = "g2")
        val merged = mergeStrategyEvents(listOf(a), listOf(a.copy(), b))

        assertEquals(listOf(b, a), merged)
    }

    @Test fun backfillReplaysTheWholeClosedHistoryForChartLabels() {
        val m15 = oscillatingM15(8)
        val h1 = bullishH1()
        val events = backfillStrategyEvents(m15, h1)

        assertTrue(events.isNotEmpty())
        assertTrue(events.minOf { it.candleTime } < m15.last().openTime)
        assertEquals(events, backfillStrategyEvents(m15, h1))
    }

    @Test fun dcaIsAppliedToEveryQualifyingGroupUnderTheCumulativeGuard() {
        val closes = mutableListOf<Double>()
        var price = 1000.0
        repeat(50) { price += 2.0; closes += price }
        repeat(10) { price -= 4.0; closes += price }
        repeat(2) { price += 3.0; closes += price }
        val candles = closes.mapIndexed { i, close ->
            candle(i * 900_000L, close - 3.0, close + 3.0, close - 3.0, close)
        }
        val avg = closes.last() * 1.02
        val a = StrategyPosition("LONG", 0.1, avg, 20.0, 0.0, avg * 0.1, 1L, false, 1L)
        val b = StrategyPosition("LONG", 0.1, avg, 20.0, 0.0, avg * 0.1, 2L, false, 2L)
        val initial = StrategyState(balance = 200.0, positions = listOf(a, b),
            lastProcessedOpenTime = candles[candles.size - 2].openTime)
        val result = engine.processClosedCandles(candles, bullishH1(), initial)
        val dca = result.second.filter { it.kind == "DCA" }
        assertEquals(2, dca.size)
        assertEquals(setOf("g1", "g2"), dca.map { it.groupKey }.toSet())
        val dcaGroups = result.first.positions.filter { it.groupKey in setOf("g1", "g2") }
        assertEquals(2, dcaGroups.size)
        assertTrue(dcaGroups.all { it.dcaUsed })
        assertTrue(dcaGroups.all { it.avgEntry < avg })
    }
}

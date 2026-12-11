package com.kenznguyen.btcchart.data.binance

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FundingRatesTest {
    @Test
    fun parsesFundingTimesAndRates() {
        val json = """[{"symbol":"BTCUSDT","fundingTime":1700000000000,"fundingRate":"0.00010000"},{"symbol":"BTCUSDT","fundingTime":1700028800000,"fundingRate":"-0.00005000"}]"""

        val rates = parseFundingRates(json)

        assertEquals(0.0001, rates.getValue(1_700_000_000_000L), 0.0)
        assertEquals(-0.00005, rates.getValue(1_700_028_800_000L), 1e-12)
    }

    @Test
    fun malformedFundingJsonIsIgnored() {
        assertTrue(parseFundingRates("not json").isEmpty())
        assertTrue(parseFundingRates("""[{"fundingRate":"x"}]""").isEmpty())
    }
}

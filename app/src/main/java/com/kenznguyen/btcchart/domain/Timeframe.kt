package com.kenznguyen.btcchart.domain

enum class Timeframe(val exchangeInterval: String) {
    M1("1m"),
    M5("5m"),
    M15("15m"),
    H1("1h"),
    H4("4h"),
    D1("1d"),
    ;

    companion object {
        /** Maps a Binance interval string back to the app timeframe, or null when unknown. */
        fun fromExchangeInterval(value: String?): Timeframe? =
            entries.firstOrNull { it.exchangeInterval == value }
    }
}

package com.kenznguyen.btcchart.domain

object BtcUsdt {
    const val EXCHANGE_SYMBOL = "BTCUSDT"
    const val DISPLAY_SYMBOL = "BTCUSDT.P"
    /** Fetched in pages of at most 1500 rows; Binance rejects 1501 in one request. */
    const val historyLimit = 3000
}

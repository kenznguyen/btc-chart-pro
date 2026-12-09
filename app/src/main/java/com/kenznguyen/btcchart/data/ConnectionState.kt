package com.kenznguyen.btcchart.data

/**
 * Transport/connection status only. "Empty history" is not a connection state;
 * the UI derives it from an empty candle list.
 */
enum class ConnectionState {
    LOADING,
    CONNECTED,
    RECONNECTING,
    OFFLINE,
    ERROR,
}

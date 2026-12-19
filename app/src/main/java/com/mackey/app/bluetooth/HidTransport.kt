package com.mackey.app.bluetooth

enum class TransportMode {
    WIFI_HOTSPOT,
    BLUETOOTH
}

/**
 * Common transport abstraction implemented by both Bluetooth HID and Wi-Fi/Hotspot TCP.
 */
interface HidTransport {
    fun isConnected(): Boolean
    fun sendKeyDown(modifier: Byte, keycode: Byte)
    fun sendKeyUp(keycode: Byte, modifier: Byte)
    fun sendModifierUpdate(modifier: Byte)
    fun sendKeyStroke(modifier: Byte, keycode: Byte, holdMs: Long = 20L, onComplete: (() -> Unit)? = null)
    fun sendTextImmediate(text: CharSequence)
    fun sendBackspaces(count: Int)
    suspend fun sendKeyboardReportAwait(modifier: Byte, keycodes: ByteArray): Boolean
    fun sendConsumerKey(consumerMask: Short, holdMs: Long = 25L)
    fun releaseAllKeys()
}

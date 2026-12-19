package com.mackey.app.bluetooth

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.Executors

data class DiscoveredMacHost(
    val name: String,
    val host: String,
    val port: Int
)

/**
 * Ultra-low-latency TCP_NODELAY Wi-Fi / Phone Hotspot transport.
 * Communicates with mac-receiver/MacKeyReceiver.swift over 4-byte binary frames.
 */
class WifiHidClient(context: Context) : HidTransport {

    companion object {
        private const val TAG = "WifiHidClient"
        private const val SERVICE_TYPE = "_mackey._tcp."
        const val DEFAULT_PORT = 8765

        private const val OP_KEY_DOWN: Byte = 0x01
        private const val OP_KEY_UP: Byte = 0x02
        private const val OP_MODIFIER_UPDATE: Byte = 0x03
        private const val OP_RELEASE_ALL: Byte = 0x04
        private const val OP_CONSUMER_KEY: Byte = 0x05
    }

    private val nsdManager = context.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val wifiDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + wifiDispatcher)
    private val commandChannel = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _discoveredHosts = MutableStateFlow<List<DiscoveredMacHost>>(emptyList())
    val discoveredHosts: StateFlow<List<DiscoveredMacHost>> = _discoveredHosts.asStateFlow()

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var outputStream: OutputStream? = null

    private var discoveryListener: NsdManager.DiscoveryListener? = null
    private var isDiscovering = false

    init {
        scope.launch {
            for (command in commandChannel) {
                try {
                    command()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error executing Wi-Fi HID command", e)
                }
            }
        }
    }

    fun startDiscovery() {
        val nsd = nsdManager ?: return
        if (isDiscovering) return
        _discoveredHosts.value = emptyList()

        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(regType: String) {
                isDiscovering = true
            }

            override fun onServiceFound(serviceInfo: NsdServiceInfo) {
                if (!serviceInfo.serviceType.contains("_mackey")) return
                @Suppress("DEPRECATION")
                nsd.resolveService(serviceInfo, object : NsdManager.ResolveListener {
                    override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
                        Log.w(TAG, "NSD resolve failed: $errorCode")
                    }

                    override fun onServiceResolved(info: NsdServiceInfo) {
                        val hostAddr = info.host?.hostAddress ?: return
                        val resolved = DiscoveredMacHost(
                            name = info.serviceName.ifBlank { "Mac" },
                            host = hostAddr,
                            port = info.port
                        )
                        val current = _discoveredHosts.value.toMutableList()
                        current.removeAll { it.host == resolved.host && it.port == resolved.port }
                        current.add(resolved)
                        _discoveredHosts.value = current
                    }
                })
            }

            override fun onServiceLost(serviceInfo: NsdServiceInfo) {
                val name = serviceInfo.serviceName
                _discoveredHosts.value = _discoveredHosts.value.filterNot { it.name == name }
            }

            override fun onDiscoveryStopped(serviceType: String) {
                isDiscovering = false
            }

            override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                isDiscovering = false
            }

            override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                isDiscovering = false
            }
        }

        discoveryListener = listener
        try {
            nsd.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, listener)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start NSD discovery", e)
            isDiscovering = false
        }
    }

    fun stopDiscovery() {
        val nsd = nsdManager ?: return
        val listener = discoveryListener ?: return
        discoveryListener = null
        if (isDiscovering) {
            try {
                nsd.stopServiceDiscovery(listener)
            } catch (_: Exception) {
            }
        }
        isDiscovering = false
    }

    fun connect(host: String, port: Int = DEFAULT_PORT, displayName: String? = null) {
        val trimmed = host.trim()
        if (trimmed.isEmpty()) {
            _connectionState.value = ConnectionState.Error("Enter your Mac's IP address.")
            return
        }
        val label = displayName ?: trimmed
        _connectionState.value = ConnectionState.Connecting(label = label)

        commandChannel.trySend {
            closeSocketInternal()
            try {
                val s = Socket()
                s.tcpNoDelay = true
                s.keepAlive = true
                s.connect(InetSocketAddress(trimmed, port), 3000)
                socket = s
                outputStream = s.getOutputStream()
                _connectionState.value = ConnectionState.WifiConnected(
                    name = label,
                    host = trimmed,
                    port = port
                )
            } catch (e: Exception) {
                Log.e(TAG, "Wi-Fi connect failed", e)
                closeSocketInternal()
                _connectionState.value = ConnectionState.Error(
                    e.message ?: "Could not reach $trimmed:$port"
                )
            }
        }
    }

    fun disconnect() {
        commandChannel.trySend {
            sendPacketInternal(OP_RELEASE_ALL, 0, 0, 0)
            closeSocketInternal()
            _connectionState.value = ConnectionState.Disconnected
        }
    }

    private fun closeSocketInternal() {
        try {
            outputStream?.close()
        } catch (_: Exception) {
        }
        try {
            socket?.close()
        } catch (_: Exception) {
        }
        outputStream = null
        socket = null
    }

    private fun sendPacketInternal(op: Byte, modifier: Byte, b2: Byte, b3: Byte): Boolean {
        val out = outputStream ?: return false
        return try {
            val frame = byteArrayOf(op, modifier, b2, b3)
            out.write(frame)
            out.flush()
            true
        } catch (e: Exception) {
            Log.w(TAG, "Wi-Fi socket write failed: ${e.message}")
            closeSocketInternal()
            _connectionState.value = ConnectionState.Disconnected
            false
        }
    }

    override fun isConnected(): Boolean {
        return socket?.isConnected == true &&
            socket?.isClosed == false &&
            _connectionState.value is ConnectionState.WifiConnected
    }

    override fun sendKeyDown(modifier: Byte, keycode: Byte) {
        commandChannel.trySend {
            sendPacketInternal(OP_KEY_DOWN, modifier, keycode, 0)
        }
    }

    override fun sendKeyUp(keycode: Byte, modifier: Byte) {
        commandChannel.trySend {
            sendPacketInternal(OP_KEY_UP, modifier, keycode, 0)
        }
    }

    override fun sendModifierUpdate(modifier: Byte) {
        commandChannel.trySend {
            sendPacketInternal(OP_MODIFIER_UPDATE, modifier, 0, 0)
        }
    }

    override fun sendKeyStroke(modifier: Byte, keycode: Byte, holdMs: Long, onComplete: (() -> Unit)?) {
        commandChannel.trySend {
            try {
                sendPacketInternal(OP_KEY_DOWN, modifier, keycode, 0)
                delay(minOf(holdMs, 8L))
                sendPacketInternal(OP_KEY_UP, HidConstants.MODIFIER_NONE, keycode, 0)
            } finally {
                onComplete?.invoke()
            }
        }
    }

    override fun sendTextImmediate(text: CharSequence) {
        if (text.isEmpty()) return
        val snapshot = text.toString()
        commandChannel.trySend {
            for (ch in snapshot) {
                if (ch == '\r') continue
                if (!isConnected()) break
                val stroke = MacKeyMapper.charToKeyStroke(ch) ?: continue
                if (!sendPacketInternal(OP_KEY_DOWN, stroke.modifier, stroke.keycode, 0)) break
                delay(2L)
                if (!sendPacketInternal(OP_KEY_UP, HidConstants.MODIFIER_NONE, stroke.keycode, 0)) break
                delay(2L)
            }
        }
    }

    override fun sendBackspaces(count: Int) {
        if (count <= 0) return
        commandChannel.trySend {
            for (i in 0 until count) {
                if (!isConnected()) break
                if (!sendPacketInternal(OP_KEY_DOWN, HidConstants.MODIFIER_NONE, HidConstants.KEY_BACKSPACE, 0)) break
                delay(2L)
                if (!sendPacketInternal(OP_KEY_UP, HidConstants.MODIFIER_NONE, HidConstants.KEY_BACKSPACE, 0)) break
                delay(2L)
            }
        }
    }

    override suspend fun sendKeyboardReportAwait(modifier: Byte, keycodes: ByteArray): Boolean {
        if (!isConnected()) return false
        val deferred = CompletableDeferred<Boolean>()
        val sent = commandChannel.trySend {
            val ok = if (keycodes.isNotEmpty() && keycodes[0] != HidConstants.KEY_NONE) {
                sendPacketInternal(OP_KEY_DOWN, modifier, keycodes[0], 0)
            } else {
                sendPacketInternal(OP_RELEASE_ALL, 0, 0, 0)
            }
            deferred.complete(ok)
        }
        if (sent.isFailure) return false
        return deferred.await()
    }

    override fun sendConsumerKey(consumerMask: Short, holdMs: Long) {
        val lo = (consumerMask.toInt() and 0xFF).toByte()
        val hi = ((consumerMask.toInt() shr 8) and 0xFF).toByte()
        commandChannel.trySend {
            sendPacketInternal(OP_CONSUMER_KEY, 0, lo, hi)
        }
    }

    override fun releaseAllKeys() {
        commandChannel.trySend {
            sendPacketInternal(OP_RELEASE_ALL, 0, 0, 0)
        }
    }

    fun destroy() {
        stopDiscovery()
        closeSocketInternal()
        commandChannel.close()
        scope.cancel()
        wifiDispatcher.close()
    }
}

package com.mackey.app.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppQosSettings
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

/**
 * High-performance Bluetooth HID Device Manager.
 * Registers the Android phone as an authentic USB/Bluetooth HID Keyboard for macOS.
 */
class HidDeviceManager(private val context: Context) : HidTransport {

    companion object {
        private const val TAG = "HidDeviceManager"
        private const val DEVICE_NAME = "MacKey Keyboard"
        private const val DEVICE_DESCRIPTION = "Wireless Mac Keyboard"
        private const val DEVICE_PROVIDER = "MacKey"
        private const val MAX_KEYS = 6
        private const val MAX_RECONNECT_ATTEMPTS = 3
    }

    private val bluetoothManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
    val bluetoothAdapter: BluetoothAdapter? = bluetoothManager?.adapter

    private var hidDevice: BluetoothHidDevice? = null
    private var isAppRegistered = false
    private var isProxyRequested = false
    private val executor = Executors.newSingleThreadExecutor()
    private val hidDispatcher = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + hidDispatcher)
    private val commandChannel = Channel<suspend () -> Unit>(Channel.UNLIMITED)

    // 6KRO active key set & press timestamps, accessed exclusively from the single-threaded commandChannel consumer
    private val activeKeys = LinkedHashSet<Byte>()
    private val keyDownTimes = HashMap<Byte, Long>()

    private val _connectionState = MutableStateFlow<ConnectionState>(ConnectionState.Disconnected)
    val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

    private val _capsLockActive = MutableStateFlow(false)
    val capsLockActive: StateFlow<Boolean> = _capsLockActive.asStateFlow()

    private val _bondedDevices = MutableStateFlow<List<BluetoothDevice>>(emptyList())
    val bondedDevices: StateFlow<List<BluetoothDevice>> = _bondedDevices.asStateFlow()

    @Volatile
    private var currentHostDevice: BluetoothDevice? = null
    private var lastHostDevice: BluetoothDevice? = null
    private var isExplicitDisconnect = false
    private var reconnectAttempts = 0
    private var reconnectJob: Job? = null

    // Lock to prevent concurrent sendReport collisions during immediate destroy() teardown
    private val reportLock = Any()

    init {
        scope.launch {
            for (command in commandChannel) {
                try {
                    command()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.e(TAG, "Error executing HID command", e)
                }
            }
        }
    }

    private val profileListener = object : BluetoothProfile.ServiceListener {
        override fun onServiceConnected(profile: Int, proxy: BluetoothProfile) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                Log.d(TAG, "BluetoothProfile.HID_DEVICE connected.")
                isProxyRequested = false
                hidDevice = proxy as BluetoothHidDevice
                registerHidApp()
            }
        }

        override fun onServiceDisconnected(profile: Int) {
            if (profile == BluetoothProfile.HID_DEVICE) {
                Log.d(TAG, "BluetoothProfile.HID_DEVICE disconnected.")
                isProxyRequested = false
                hidDevice = null
                isAppRegistered = false
                currentHostDevice = null
                _connectionState.value = ConnectionState.Disconnected
                refreshBondedDevices()
            }
        }
    }

    private val hidCallback = object : BluetoothHidDevice.Callback() {
        @SuppressLint("MissingPermission")
        override fun onAppStatusChanged(pluggedDevice: BluetoothDevice?, registered: Boolean) {
            super.onAppStatusChanged(pluggedDevice, registered)
            isAppRegistered = registered
            Log.d(TAG, "onAppStatusChanged: registered = $registered, device = ${pluggedDevice?.name}")
            if (!registered) {
                _connectionState.value = ConnectionState.Error("HID App registration failed or unregistered.")
            } else if (pluggedDevice != null) {
                currentHostDevice = pluggedDevice
                lastHostDevice = pluggedDevice
                reconnectAttempts = 0
                _connectionState.value = ConnectionState.Connected(pluggedDevice)
                refreshBondedDevices()
            }
        }

        @SuppressLint("MissingPermission")
        override fun onConnectionStateChanged(device: BluetoothDevice?, state: Int) {
            super.onConnectionStateChanged(device, state)
            Log.d(TAG, "onConnectionStateChanged: device = ${device?.name}, state = $state")
            when (state) {
                BluetoothProfile.STATE_CONNECTED -> {
                    reconnectJob?.cancel()
                    reconnectJob = null
                    reconnectAttempts = 0
                    currentHostDevice = device
                    if (device != null) {
                        lastHostDevice = device
                        isExplicitDisconnect = false
                        _connectionState.value = ConnectionState.Connected(device)
                    }
                    refreshBondedDevices()
                }
                BluetoothProfile.STATE_CONNECTING -> {
                    _connectionState.value = ConnectionState.Connecting(device)
                }
                BluetoothProfile.STATE_DISCONNECTED -> {
                    if (currentHostDevice == device) {
                        currentHostDevice = null
                    }
                    _connectionState.value = ConnectionState.Disconnected
                    releaseAllKeys()
                    refreshBondedDevices()

                    // Auto-reconnect if connection dropped unexpectedly, BT is enabled, permissions granted, and within retry limit
                    val hostToReconnect = lastHostDevice
                    if (!isExplicitDisconnect &&
                        bluetoothAdapter?.isEnabled == true &&
                        hostToReconnect != null &&
                        checkMissingPermissions().isEmpty() &&
                        reconnectAttempts < MAX_RECONNECT_ATTEMPTS
                    ) {
                        reconnectAttempts++
                        reconnectJob?.cancel()
                        reconnectJob = scope.launch {
                            delay(2000L)
                            if (currentHostDevice == null &&
                                !isExplicitDisconnect &&
                                bluetoothAdapter?.isEnabled == true &&
                                checkMissingPermissions().isEmpty()
                            ) {
                                Log.d(TAG, "Attempting auto-reconnect ($reconnectAttempts/$MAX_RECONNECT_ATTEMPTS) to ${hostToReconnect.name}")
                                connect(hostToReconnect)
                            }
                        }
                    }
                }
                BluetoothProfile.STATE_DISCONNECTING -> {
                    _connectionState.value = ConnectionState.Disconnecting
                }
            }
        }

        @SuppressLint("MissingPermission")
        override fun onGetReport(device: BluetoothDevice?, type: Byte, id: Byte, bufferSize: Int) {
            super.onGetReport(device, type, id, bufferSize)
            if (device != null && hidDevice != null) {
                val emptyData = when (id) {
                    HidConstants.REPORT_ID_KEYBOARD -> ByteArray(8)
                    HidConstants.REPORT_ID_CONSUMER -> ByteArray(2)
                    else -> ByteArray(8)
                }
                try {
                    hidDevice?.replyReport(device, type, id, emptyData)
                } catch (e: SecurityException) {
                    Log.e(TAG, "Missing permission in onGetReport", e)
                }
            }
        }

        override fun onSetReport(device: BluetoothDevice?, type: Byte, id: Byte, data: ByteArray?) {
            super.onSetReport(device, type, id, data)
            // macOS sends LED state (Num Lock: 0x01, Caps Lock: 0x02, Scroll Lock: 0x04)
            if (type == BluetoothHidDevice.REPORT_TYPE_OUTPUT &&
                id == HidConstants.REPORT_ID_KEYBOARD &&
                data != null &&
                data.isNotEmpty()
            ) {
                val ledState = data[0].toInt()
                val isCaps = (ledState and 0x02) != 0
                _capsLockActive.value = isCaps
                Log.d(TAG, "Host sent LED update: CapsLock = $isCaps")
            }
        }
    }

    /**
     * Initializes the Bluetooth HID Proxy idempotently. Call during App startup.
     */
    fun initialize() {
        val adapter = bluetoothAdapter
        if (adapter == null) {
            _connectionState.value = ConnectionState.NotSupported
            return
        }

        if (!adapter.isEnabled) {
            _connectionState.value = ConnectionState.BluetoothDisabled
            return
        }

        val missing = checkMissingPermissions()
        if (missing.isNotEmpty()) {
            _connectionState.value = ConnectionState.PermissionDenied(missing)
            return
        }

        refreshBondedDevices()

        if (hidDevice != null) {
            if (!isAppRegistered) {
                registerHidApp()
            }
            return
        }

        if (isProxyRequested) {
            return
        }

        try {
            isProxyRequested = true
            val success = adapter.getProfileProxy(context, profileListener, BluetoothProfile.HID_DEVICE)
            if (!success) {
                isProxyRequested = false
                Log.e(TAG, "getProfileProxy returned false. HID Device profile not supported.")
                _connectionState.value = ConnectionState.NotSupported
            }
        } catch (e: Exception) {
            isProxyRequested = false
            Log.e(TAG, "Failed to get HID proxy", e)
            _connectionState.value = ConnectionState.Error(e.message ?: "Failed to initialize HID")
        }
    }

    @SuppressLint("MissingPermission")
    private fun registerHidApp() {
        val device = hidDevice ?: return
        if (isAppRegistered) return

        val sdpSettings = BluetoothHidDeviceAppSdpSettings(
            DEVICE_NAME,
            DEVICE_DESCRIPTION,
            DEVICE_PROVIDER,
            BluetoothHidDevice.SUBCLASS1_KEYBOARD,
            HidConstants.HID_REPORT_DESCRIPTOR
        )

        val qosSettings = BluetoothHidDeviceAppQosSettings(
            BluetoothHidDeviceAppQosSettings.SERVICE_GUARANTEED,
            800,
            9,
            0,
            2000,
            -1
        )

        try {
            val registered = device.registerApp(
                sdpSettings,
                null,
                qosSettings,
                executor,
                hidCallback
            )
            Log.d(TAG, "registerApp returned: $registered")
            if (!registered) {
                _connectionState.value = ConnectionState.Error("Failed to register HID Keyboard profile with Bluetooth stack.")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Exception during registerApp", e)
            _connectionState.value = ConnectionState.Error(e.localizedMessage ?: "Registration error")
        }
    }

    /**
     * Checks if all required Bluetooth permissions are granted.
     */
    fun checkMissingPermissions(): List<String> {
        val missing = mutableListOf<String>()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
                missing.add(android.Manifest.permission.BLUETOOTH_CONNECT)
            }
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_ADVERTISE) != PackageManager.PERMISSION_GRANTED) {
                missing.add(android.Manifest.permission.BLUETOOTH_ADVERTISE)
            }
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED) {
                missing.add(android.Manifest.permission.BLUETOOTH_SCAN)
            }
        } else {
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH) != PackageManager.PERMISSION_GRANTED) {
                missing.add(android.Manifest.permission.BLUETOOTH)
            }
            if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_ADMIN) != PackageManager.PERMISSION_GRANTED) {
                missing.add(android.Manifest.permission.BLUETOOTH_ADMIN)
            }
        }
        return missing
    }

    /**
     * Connect to a specific paired Mac device.
     */
    @SuppressLint("MissingPermission")
    fun connect(device: BluetoothDevice) {
        val missing = checkMissingPermissions()
        if (missing.isNotEmpty()) {
            _connectionState.value = ConnectionState.PermissionDenied(missing)
            return
        }

        val hid = hidDevice
        if (hid == null) {
            initialize()
            return
        }

        reconnectJob?.cancel()
        reconnectJob = null
        isExplicitDisconnect = false
        currentHostDevice = device
        _connectionState.value = ConnectionState.Connecting(device)
        refreshBondedDevices()

        try {
            val result = hid.connect(device)
            Log.d(TAG, "connect() returned: $result to ${device.name}")
        } catch (e: SecurityException) {
            Log.e(TAG, "Missing permission to connect", e)
            currentHostDevice = null
            _connectionState.value = ConnectionState.PermissionDenied(checkMissingPermissions())
        } catch (e: Exception) {
            Log.e(TAG, "Failed to connect to device", e)
            currentHostDevice = null
            _connectionState.value = ConnectionState.Error("Connection request failed: ${e.message}")
        }
    }

    /**
     * Disconnects the currently connected Mac.
     */
    @SuppressLint("MissingPermission")
    fun disconnect() {
        reconnectJob?.cancel()
        reconnectJob = null
        isExplicitDisconnect = true
        reconnectAttempts = 0

        val hid = hidDevice
        val host = currentHostDevice
        if (hid != null && host != null) {
            _connectionState.value = ConnectionState.Disconnecting
            releaseAllKeys()
            try {
                hid.disconnect(host)
            } catch (e: SecurityException) {
                Log.e(TAG, "Missing permission to disconnect", e)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to disconnect", e)
            }
        }
        currentHostDevice = null
        _connectionState.value = ConnectionState.Disconnected
        refreshBondedDevices()
    }

    /**
     * Retrieves currently bonded / paired devices safely.
     */
    @SuppressLint("MissingPermission")
    fun getBondedDevices(): List<BluetoothDevice> {
        if (checkMissingPermissions().isNotEmpty()) return emptyList()
        return try {
            bluetoothAdapter?.bondedDevices?.toList() ?: emptyList()
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException reading bondedDevices", e)
            emptyList()
        }
    }

    /**
     * Refreshes and updates the bondedDevices StateFlow safely.
     */
    fun refreshBondedDevices(): List<BluetoothDevice> {
        val devices = getBondedDevices()
        _bondedDevices.value = devices
        return devices
    }

    override fun isConnected(): Boolean {
        return currentHostDevice != null &&
            hidDevice != null &&
            _connectionState.value is ConnectionState.Connected
    }

    @SuppressLint("MissingPermission")
    private fun sendReportDirect(reportId: Int, payload: ByteArray): Boolean {
        val host = currentHostDevice ?: return false
        val hid = hidDevice ?: return false
        return synchronized(reportLock) {
            try {
                hid.sendReport(host, reportId, payload)
            } catch (e: SecurityException) {
                Log.e(TAG, "Missing permission sending report", e)
                false
            } catch (e: Exception) {
                Log.e(TAG, "Error sending HID report", e)
                false
            }
        }
    }

    private suspend fun sendReportWithRetry(reportId: Int, payload: ByteArray): Boolean {
        if (sendReportDirect(reportId, payload)) return true
        if (!isConnected()) return false
        delay(3L)
        if (sendReportDirect(reportId, payload)) return true
        if (!isConnected()) return false
        delay(6L)
        return sendReportDirect(reportId, payload)
    }

    /**
     * Sends an 8-byte standard keyboard report to the connected Mac via the FIFO queue.
     */
    fun sendKeyboardReport(modifier: Byte, keycodes: ByteArray) {
        val payload = MacKeyMapper.packKeyboardReport(modifier, keycodes.toList())
        commandChannel.trySend {
            sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), payload)
        }
    }

    /**
     * Adds keycode to the active 6KRO set (evicting the oldest if > 6) and enqueues the report.
     */
    override fun sendKeyDown(modifier: Byte, keycode: Byte) {
        commandChannel.trySend {
            if (keycode != HidConstants.KEY_NONE) {
                if (!activeKeys.contains(keycode) && activeKeys.size >= MAX_KEYS) {
                    val iterator = activeKeys.iterator()
                    if (iterator.hasNext()) {
                        val evicted = iterator.next()
                        iterator.remove()
                        keyDownTimes.remove(evicted)
                    }
                }
                activeKeys.add(keycode)
                keyDownTimes[keycode] = SystemClock.elapsedRealtime()
            }
            val payload = MacKeyMapper.packKeyboardReport(modifier, activeKeys)
            sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), payload)
        }
    }

    /**
     * Removes ONLY keycode from the active 6KRO set and enqueues the report, keeping other held keys pressed.
     */
    override fun sendKeyUp(keycode: Byte, modifier: Byte) {
        commandChannel.trySend {
            val downTime = keyDownTimes.remove(keycode)
            if (downTime != null && activeKeys.size <= 1) {
                val elapsed = SystemClock.elapsedRealtime() - downTime
                if (elapsed < 6L) {
                    delay(6L - elapsed)
                }
            }
            activeKeys.remove(keycode)
            val payload = MacKeyMapper.packKeyboardReport(modifier, activeKeys)
            sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), payload)
        }
    }

    /**
     * Updates the modifier byte while preserving all currently held keys.
     */
    override fun sendModifierUpdate(modifier: Byte) {
        commandChannel.trySend {
            val payload = MacKeyMapper.packKeyboardReport(modifier, activeKeys)
            sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), payload)
        }
    }

    /**
     * Sends an authentic Mac keystroke sequence strictly inside the FIFO queue:
     * If modifier != MODIFIER_NONE: mod down -> mod+key down -> mod key up -> mod up.
     * Otherwise: key down -> delay(holdMs) -> key up.
     */
    override fun sendKeyStroke(modifier: Byte, keycode: Byte, holdMs: Long, onComplete: (() -> Unit)?) {
        commandChannel.trySend {
            try {
                activeKeys.clear()
                keyDownTimes.clear()
                if (modifier != HidConstants.MODIFIER_NONE) {
                    // Step 1: Modifier Down
                    sendReportWithRetry(
                        HidConstants.REPORT_ID_KEYBOARD.toInt(),
                        MacKeyMapper.packKeyboardReport(modifier, emptyList())
                    )
                    delay(15L)
                    // Step 2: Key Down with Modifier
                    sendReportWithRetry(
                        HidConstants.REPORT_ID_KEYBOARD.toInt(),
                        MacKeyMapper.packKeyboardReport(modifier, listOf(keycode))
                    )
                    delay(holdMs)
                    // Step 3: Key Up with Modifier held
                    sendReportWithRetry(
                        HidConstants.REPORT_ID_KEYBOARD.toInt(),
                        MacKeyMapper.packKeyboardReport(modifier, emptyList())
                    )
                    delay(15L)
                    // Step 4: Modifier Up
                    sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), ByteArray(8))
                } else {
                    sendReportWithRetry(
                        HidConstants.REPORT_ID_KEYBOARD.toInt(),
                        MacKeyMapper.packKeyboardReport(HidConstants.MODIFIER_NONE, listOf(keycode))
                    )
                    delay(holdMs)
                    sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), ByteArray(8))
                }
            } finally {
                onComplete?.invoke()
            }
        }
    }

    /**
     * Fast FIFO enqueue for Live Type: streams each character sequentially.
     */
    override fun sendTextImmediate(text: CharSequence) {
        if (text.isEmpty()) return
        val snapshot = text.toString()
        commandChannel.trySend {
            activeKeys.clear()
            keyDownTimes.clear()
            var prevKeycode: Byte = HidConstants.KEY_NONE
            var prevModifier: Byte = HidConstants.MODIFIER_NONE
            for (ch in snapshot) {
                if (ch == '\r') continue
                if (!isConnected()) break
                val stroke = MacKeyMapper.charToKeyStroke(ch) ?: continue
                if (prevKeycode != HidConstants.KEY_NONE &&
                    (stroke.keycode == prevKeycode || stroke.modifier != prevModifier)
                ) {
                    delay(12L)
                }
                sendReportWithRetry(
                    HidConstants.REPORT_ID_KEYBOARD.toInt(),
                    MacKeyMapper.packKeyboardReport(stroke.modifier, listOf(stroke.keycode))
                )
                delay(10L)
                sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), ByteArray(8))
                delay(10L)
                prevKeycode = stroke.keycode
                prevModifier = stroke.modifier
            }
        }
    }

    /**
     * Fast FIFO enqueue of count backspace keystrokes for Live Type deletions.
     */
    override fun sendBackspaces(count: Int) {
        if (count <= 0) return
        commandChannel.trySend {
            activeKeys.clear()
            keyDownTimes.clear()
            val downPayload = MacKeyMapper.packKeyboardReport(
                HidConstants.MODIFIER_NONE,
                listOf(HidConstants.KEY_BACKSPACE)
            )
            val upPayload = ByteArray(8)
            for (i in 0 until count) {
                if (!isConnected()) break
                sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), downPayload)
                delay(10L)
                sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), upPayload)
                delay(if (i < count - 1) 12L else 10L)
            }
        }
    }

    /**
     * Enqueues a keyboard report on the FIFO queue and awaits the boolean return value
     * of hid.sendReport (with up to 2 brief retries on false).
     */
    override suspend fun sendKeyboardReportAwait(modifier: Byte, keycodes: ByteArray): Boolean {
        if (!isConnected()) return false
        val deferred = CompletableDeferred<Boolean>()
        val payload = MacKeyMapper.packKeyboardReport(modifier, keycodes.toList())
        val sent = commandChannel.trySend {
            val ok = sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), payload)
            deferred.complete(ok)
        }
        if (sent.isFailure) return false
        return deferred.await()
    }

    /**
     * Sends a 2-byte Consumer Control report (Media keys, Volume, Brightness) inside the FIFO queue.
     */
    override fun sendConsumerKey(consumerMask: Short, holdMs: Long) {
        val pressPayload = byteArrayOf(
            (consumerMask.toInt() and 0xFF).toByte(),
            ((consumerMask.toInt() shr 8) and 0xFF).toByte()
        )
        val releasePayload = byteArrayOf(0x00, 0x00)
        commandChannel.trySend {
            sendReportWithRetry(HidConstants.REPORT_ID_CONSUMER.toInt(), pressPayload)
            delay(holdMs)
            sendReportWithRetry(HidConstants.REPORT_ID_CONSUMER.toInt(), releasePayload)
        }
    }

    /**
     * Clears the active 6KRO set and enqueues zeroed keyboard + consumer reports in FIFO order.
     */
    override fun releaseAllKeys() {
        commandChannel.trySend {
            activeKeys.clear()
            keyDownTimes.clear()
            sendReportWithRetry(HidConstants.REPORT_ID_KEYBOARD.toInt(), ByteArray(8))
            sendReportWithRetry(HidConstants.REPORT_ID_CONSUMER.toInt(), ByteArray(2))
        }
    }

    /**
     * Clean up and release proxy, channels, and executors.
     */
    @SuppressLint("MissingPermission")
    fun destroy() {
        reconnectJob?.cancel()
        reconnectJob = null

        sendReportDirect(HidConstants.REPORT_ID_KEYBOARD.toInt(), ByteArray(8))
        sendReportDirect(HidConstants.REPORT_ID_CONSUMER.toInt(), ByteArray(2))

        commandChannel.close()
        scope.cancel()

        try {
            hidDevice?.let { hid ->
                isAppRegistered = false
                hid.unregisterApp()
                bluetoothAdapter?.closeProfileProxy(BluetoothProfile.HID_DEVICE, hid)
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error destroying HidDeviceManager", e)
        } finally {
            hidDevice = null
            currentHostDevice = null
            isProxyRequested = false
            executor.shutdown()
            hidDispatcher.close()
        }
    }
}

package com.mackey.app.viewmodel

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mackey.app.bluetooth.ConnectionState
import com.mackey.app.bluetooth.DiscoveredMacHost
import com.mackey.app.bluetooth.HidConstants
import com.mackey.app.bluetooth.HidDeviceManager
import com.mackey.app.bluetooth.HidTransport
import com.mackey.app.bluetooth.MacKeyMapper
import com.mackey.app.bluetooth.TransportMode
import com.mackey.app.bluetooth.WifiHidClient
import com.mackey.app.model.KeyItem
import com.mackey.app.model.KeyType
import com.mackey.app.model.ShortcutItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class KeyboardViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("mackey_settings", Context.MODE_PRIVATE)

    val hidManager = HidDeviceManager(application.applicationContext)
    val wifiClient = WifiHidClient(application.applicationContext)

    private val _transportMode = MutableStateFlow(
        if (prefs.getString("transport_mode", TransportMode.WIFI_HOTSPOT.name) == TransportMode.BLUETOOTH.name) {
            TransportMode.BLUETOOTH
        } else {
            TransportMode.WIFI_HOTSPOT
        }
    )
    val transportMode: StateFlow<TransportMode> = _transportMode.asStateFlow()

    private val _lastWifiHost = MutableStateFlow(prefs.getString("wifi_last_host", "") ?: "")
    val lastWifiHost: StateFlow<String> = _lastWifiHost.asStateFlow()

    val connectionState: StateFlow<ConnectionState> = combine(
        _transportMode,
        wifiClient.connectionState,
        hidManager.connectionState
    ) { mode, wifiState, btState ->
        if (mode == TransportMode.WIFI_HOTSPOT) wifiState else btState
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = if (_transportMode.value == TransportMode.WIFI_HOTSPOT) {
            wifiClient.connectionState.value
        } else {
            hidManager.connectionState.value
        }
    )

    val bondedDevices: StateFlow<List<BluetoothDevice>> = hidManager.bondedDevices
    val discoveredHosts: StateFlow<List<DiscoveredMacHost>> = wifiClient.discoveredHosts

    private val activeTransport: HidTransport
        get() = when {
            _transportMode.value == TransportMode.WIFI_HOTSPOT -> {
                if (!wifiClient.isConnected() && hidManager.isConnected()) hidManager else wifiClient
            }
            else -> {
                if (!hidManager.isConnected() && wifiClient.isConnected()) wifiClient else hidManager
            }
        }

    // Caps Lock state (combines host LED feedback + local toggle)
    private val _capsLockState = MutableStateFlow(false)
    val capsLockActive: StateFlow<Boolean> = _capsLockState.asStateFlow()

    // Modifier states
    private val _latchedModifiers = MutableStateFlow<Byte>(HidConstants.MODIFIER_NONE)
    val latchedModifiers: StateFlow<Byte> = _latchedModifiers.asStateFlow()

    private val _lockedModifiers = MutableStateFlow<Byte>(HidConstants.MODIFIER_NONE)
    val lockedModifiers: StateFlow<Byte> = _lockedModifiers.asStateFlow()

    // Fn layer toggle (shows F1-F12 and Mac Consumer keys)
    private val _fnActive = MutableStateFlow(false)
    val fnActive: StateFlow<Boolean> = _fnActive.asStateFlow()

    // Text Input Mode state
    private val _isSendingText = MutableStateFlow(false)
    val isSendingText: StateFlow<Boolean> = _isSendingText.asStateFlow()

    private val _sendProgress = MutableStateFlow(0f)
    val sendProgress: StateFlow<Float> = _sendProgress.asStateFlow()

    private var textStreamJob: Job? = null
    private val heldKeys = LinkedHashSet<Byte>()

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        application.getSystemService(VibratorManager::class.java)?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        application.getSystemService(Vibrator::class.java)
    }
    private val hasVibrator: Boolean = vibrator?.hasVibrator() == true

    init {
        try {
            hidManager.initialize()
        } catch (_: Exception) {
        }
        viewModelScope.launch {
            hidManager.capsLockActive.collect { hostCaps ->
                _capsLockState.value = hostCaps
            }
        }
        viewModelScope.launch {
            hidManager.connectionState.collect { btState ->
                if (btState is ConnectionState.Connected && !wifiClient.isConnected()) {
                    _transportMode.value = TransportMode.BLUETOOTH
                    prefs.edit().putString("transport_mode", TransportMode.BLUETOOTH.name).apply()
                }
            }
        }
        viewModelScope.launch {
            wifiClient.connectionState.collect { wifiState ->
                if (wifiState is ConnectionState.WifiConnected) {
                    _transportMode.value = TransportMode.WIFI_HOTSPOT
                    prefs.edit().putString("transport_mode", TransportMode.WIFI_HOTSPOT.name).apply()
                }
            }
        }
    }

    fun setTransportMode(mode: TransportMode) {
        if (_transportMode.value == mode) return
        clearAllModifiers()
        _transportMode.value = mode
        prefs.edit().putString("transport_mode", mode.name).apply()
    }

    fun startWifiDiscovery() {
        wifiClient.startDiscovery()
    }

    fun stopWifiDiscovery() {
        wifiClient.stopDiscovery()
    }

    fun connectWifi(host: String, port: Int = WifiHidClient.DEFAULT_PORT, displayName: String? = null) {
        val trimmed = host.trim()
        if (trimmed.isNotEmpty()) {
            _lastWifiHost.value = trimmed
            prefs.edit().putString("wifi_last_host", trimmed).apply()
        }
        wifiClient.connect(trimmed, port, displayName)
    }

    fun disconnectActive() {
        if (_transportMode.value == TransportMode.WIFI_HOTSPOT) {
            wifiClient.disconnect()
        } else {
            hidManager.disconnect()
        }
    }

    fun toggleCapsLock(hapticEnabled: Boolean = true, hapticStrength: Int = 2) {
        _capsLockState.value = !_capsLockState.value
        activeTransport.sendKeyStroke(HidConstants.MODIFIER_NONE, HidConstants.KEY_CAPSLOCK, holdMs = 40L)
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    fun triggerHaptic(enabled: Boolean = true, strength: Int = 1) {
        if (!enabled || !hasVibrator || vibrator == null) return
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val effectId = when (strength) {
                    1 -> VibrationEffect.EFFECT_TICK
                    2 -> VibrationEffect.EFFECT_CLICK
                    3 -> VibrationEffect.EFFECT_HEAVY_CLICK
                    else -> VibrationEffect.EFFECT_TICK
                }
                vibrator.vibrate(VibrationEffect.createPredefined(effectId))
            } else {
                val amplitude = when (strength) {
                    1 -> 40
                    2 -> 100
                    3 -> 180
                    else -> 60
                }
                vibrator.vibrate(VibrationEffect.createOneShot(6L, amplitude))
            }
        } catch (_: Exception) {
        }
    }

    fun onKeyDown(key: KeyItem, hapticEnabled: Boolean = true, hapticStrength: Int = 1) {
        if (key.type == KeyType.MODIFIER) {
            handleModifierTap(key.modifierBit, hapticEnabled = hapticEnabled, hapticStrength = hapticStrength)
            return
        }

        if (key.keycode != HidConstants.KEY_NONE) {
            val effectiveModifier = (_latchedModifiers.value.toInt() or _lockedModifiers.value.toInt()).toByte()
            heldKeys.add(key.keycode)
            activeTransport.sendKeyDown(effectiveModifier, key.keycode)
            if (_latchedModifiers.value != HidConstants.MODIFIER_NONE) {
                _latchedModifiers.value = HidConstants.MODIFIER_NONE
            }
        }
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    fun onKeyUp(key: KeyItem) {
        if (key.type == KeyType.MODIFIER || key.keycode == HidConstants.KEY_NONE) return

        heldKeys.remove(key.keycode)
        val currentModifier = (_latchedModifiers.value.toInt() or _lockedModifiers.value.toInt()).toByte()
        activeTransport.sendKeyUp(key.keycode, currentModifier)
    }

    fun onKeyRepeat(key: KeyItem) {
        if (key.type == KeyType.MODIFIER || key.keycode == HidConstants.KEY_NONE) return

        val effectiveModifier = (_latchedModifiers.value.toInt() or _lockedModifiers.value.toInt()).toByte()
        activeTransport.sendKeyUp(key.keycode, effectiveModifier)
        activeTransport.sendKeyDown(effectiveModifier, key.keycode)
    }

    fun handleModifierTap(modifierBit: Byte, hapticEnabled: Boolean = true, hapticStrength: Int = 1) {
        val isLocked = (_lockedModifiers.value.toInt() and modifierBit.toInt()) != 0
        val isLatched = (_latchedModifiers.value.toInt() and modifierBit.toInt()) != 0

        when {
            isLocked -> {
                _lockedModifiers.value = (_lockedModifiers.value.toInt() and modifierBit.toInt().inv()).toByte()
                _latchedModifiers.value = (_latchedModifiers.value.toInt() and modifierBit.toInt().inv()).toByte()
            }
            isLatched -> {
                _latchedModifiers.value = (_latchedModifiers.value.toInt() and modifierBit.toInt().inv()).toByte()
                _lockedModifiers.value = (_lockedModifiers.value.toInt() or modifierBit.toInt()).toByte()
            }
            else -> {
                _latchedModifiers.value = (_latchedModifiers.value.toInt() or modifierBit.toInt()).toByte()
            }
        }

        val currentMod = (_latchedModifiers.value.toInt() or _lockedModifiers.value.toInt()).toByte()
        activeTransport.sendModifierUpdate(currentMod)
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    fun toggleFn(hapticEnabled: Boolean = true, hapticStrength: Int = 1) {
        _fnActive.value = !_fnActive.value
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    fun triggerShortcut(shortcut: ShortcutItem, hapticEnabled: Boolean = true, hapticStrength: Int = 2) {
        activeTransport.sendKeyStroke(shortcut.modifierMask, shortcut.keycode)
        _latchedModifiers.value = HidConstants.MODIFIER_NONE
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    fun triggerConsumerKey(consumerMask: Short, hapticEnabled: Boolean = true, hapticStrength: Int = 1) {
        activeTransport.sendConsumerKey(consumerMask)
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    fun sendBatchText(text: String, onFinished: (Boolean) -> Unit) {
        if (_isSendingText.value || text.isEmpty()) return

        _isSendingText.value = true
        _sendProgress.value = 0f

        textStreamJob = viewModelScope.launch {
            var success = false
            try {
                success = MacKeyMapper.streamTextToMac(
                    text = text,
                    hidManager = activeTransport,
                    onProgress = { sent, total ->
                        _sendProgress.value = if (total > 0) sent.toFloat() / total else 0f
                    }
                )
            } finally {
                _isSendingText.value = false
                textStreamJob = null
            }
            onFinished(success)
        }
    }

    fun sendLiveTextDiff(previous: String, current: String) {
        val prev = previous.replace("\r", "")
        val curr = current.replace("\r", "")

        val minLen = minOf(prev.length, curr.length)
        var prefix = 0
        while (prefix < minLen && prev[prefix] == curr[prefix]) {
            prefix++
        }
        if (prefix > 0 && prefix < prev.length &&
            Character.isLowSurrogate(prev[prefix]) &&
            Character.isHighSurrogate(prev[prefix - 1])
        ) {
            prefix--
        }

        val deletions = prev.codePointCount(prefix, prev.length)
        val insertions = curr.substring(prefix)

        if (deletions > 0) {
            activeTransport.sendBackspaces(deletions)
        }
        if (insertions.isNotEmpty()) {
            activeTransport.sendTextImmediate(insertions)
        }
    }

    fun cancelTextStream() {
        textStreamJob?.cancel()
        textStreamJob = null
        _isSendingText.value = false
        activeTransport.releaseAllKeys()
    }

    fun clearAllModifiers() {
        heldKeys.clear()
        _latchedModifiers.value = HidConstants.MODIFIER_NONE
        _lockedModifiers.value = HidConstants.MODIFIER_NONE
        activeTransport.releaseAllKeys()
    }

    fun refreshBondedDevices() {
        hidManager.refreshBondedDevices()
    }

    override fun onCleared() {
        super.onCleared()
        hidManager.destroy()
        wifiClient.destroy()
    }
}

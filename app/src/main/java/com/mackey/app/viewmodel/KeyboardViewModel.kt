package com.mackey.app.viewmodel

import android.app.Application
import android.bluetooth.BluetoothDevice
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.mackey.app.bluetooth.ConnectionState
import com.mackey.app.bluetooth.HidConstants
import com.mackey.app.bluetooth.HidDeviceManager
import com.mackey.app.bluetooth.MacKeyMapper
import com.mackey.app.model.KeyItem
import com.mackey.app.model.KeyType
import com.mackey.app.model.ShortcutItem
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class KeyboardViewModel(application: Application) : AndroidViewModel(application) {

    val hidManager = HidDeviceManager(application.applicationContext)
    val connectionState: StateFlow<ConnectionState> = hidManager.connectionState
    val bondedDevices: StateFlow<List<BluetoothDevice>> = hidManager.bondedDevices

    // Caps Lock state (combines host LED feedback + local toggle)
    private val _capsLockState = MutableStateFlow(false)
    val capsLockActive: StateFlow<Boolean> = _capsLockState.asStateFlow()

    // Modifier states
    // Latched: active for the next normal key press, then clears automatically
    private val _latchedModifiers = MutableStateFlow<Byte>(HidConstants.MODIFIER_NONE)
    val latchedModifiers: StateFlow<Byte> = _latchedModifiers.asStateFlow()

    // Locked: permanently held active (double-tapped) until tapped again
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

    // Track currently held non-modifier keys for clean 6KRO rollover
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
        // Sync CapsLock with host LED reports from macOS
        viewModelScope.launch {
            hidManager.capsLockActive.collect { hostCaps ->
                _capsLockState.value = hostCaps
            }
        }
    }

    fun toggleCapsLock(hapticEnabled: Boolean = true, hapticStrength: Int = 2) {
        _capsLockState.value = !_capsLockState.value
        hidManager.sendKeyStroke(HidConstants.MODIFIER_NONE, HidConstants.KEY_CAPSLOCK, holdMs = 40L)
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

    /**
     * Handles normal key press down.
     * Captures latched + locked modifiers for this key down, then immediately consumes
     * latched modifiers so fast 6KRO rollover (e.g. Shift + H then 'e') does not
     * accidentally apply the latched modifier to subsequent keys.
     */
    fun onKeyDown(key: KeyItem, hapticEnabled: Boolean = true, hapticStrength: Int = 1) {
        if (key.type == KeyType.MODIFIER) {
            handleModifierTap(key.modifierBit, hapticEnabled = hapticEnabled, hapticStrength = hapticStrength)
            return
        }

        if (key.keycode != HidConstants.KEY_NONE) {
            val effectiveModifier = (_latchedModifiers.value.toInt() or _lockedModifiers.value.toInt()).toByte()
            heldKeys.add(key.keycode)
            hidManager.sendKeyDown(effectiveModifier, key.keycode)
            if (_latchedModifiers.value != HidConstants.MODIFIER_NONE) {
                _latchedModifiers.value = HidConstants.MODIFIER_NONE
            }
        }
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    /**
     * Handles key release up strictly in FIFO order via hidManager.
     */
    fun onKeyUp(key: KeyItem) {
        if (key.type == KeyType.MODIFIER || key.keycode == HidConstants.KEY_NONE) return

        heldKeys.remove(key.keycode)
        val currentModifier = (_latchedModifiers.value.toInt() or _lockedModifiers.value.toInt()).toByte()
        hidManager.sendKeyUp(key.keycode, currentModifier)
    }

    /**
     * Pulses a held key smoothly for key repeat without clearing modifier locks.
     */
    fun onKeyRepeat(key: KeyItem) {
        if (key.type == KeyType.MODIFIER || key.keycode == HidConstants.KEY_NONE) return

        val effectiveModifier = (_latchedModifiers.value.toInt() or _lockedModifiers.value.toInt()).toByte()
        hidManager.sendKeyUp(key.keycode, effectiveModifier)
        hidManager.sendKeyDown(effectiveModifier, key.keycode)
    }

    /**
     * Tap modifier logic:
     * - If locked, turn off.
     * - If latched, lock it (double tap).
     * - If off, latch it.
     */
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
        hidManager.sendModifierUpdate(currentMod)
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    fun toggleFn(hapticEnabled: Boolean = true, hapticStrength: Int = 1) {
        _fnActive.value = !_fnActive.value
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    /**
     * Executes a Mac shortcut atomically.
     */
    fun triggerShortcut(shortcut: ShortcutItem, hapticEnabled: Boolean = true, hapticStrength: Int = 2) {
        hidManager.sendKeyStroke(shortcut.modifierMask, shortcut.keycode)
        _latchedModifiers.value = HidConstants.MODIFIER_NONE
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    /**
     * Executes a consumer key (Volume, Brightness, Play/Pause).
     */
    fun triggerConsumerKey(consumerMask: Short, hapticEnabled: Boolean = true, hapticStrength: Int = 1) {
        hidManager.sendConsumerKey(consumerMask)
        triggerHaptic(hapticEnabled, hapticStrength)
    }

    /**
     * Streams text from dedicated Text Input Mode to the Mac.
     */
    fun sendBatchText(text: String, onFinished: (Boolean) -> Unit) {
        if (_isSendingText.value || text.isEmpty()) return

        _isSendingText.value = true
        _sendProgress.value = 0f

        textStreamJob = viewModelScope.launch {
            var success = false
            try {
                success = MacKeyMapper.streamTextToMac(
                    text = text,
                    hidManager = hidManager,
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

    /**
     * Computes longest common prefix between previous and current text and streams
     * only the minimal backspaces + new characters for Live Type mode.
     */
    fun sendLiveTextDiff(previous: String, current: String) {
        val prev = previous.replace("\r", "")
        val curr = current.replace("\r", "")

        val minLen = minOf(prev.length, curr.length)
        var prefix = 0
        while (prefix < minLen && prev[prefix] == curr[prefix]) {
            prefix++
        }
        // Do not split a UTF-16 surrogate pair at the diff boundary
        if (prefix > 0 && prefix < prev.length &&
            Character.isLowSurrogate(prev[prefix]) &&
            Character.isHighSurrogate(prev[prefix - 1])
        ) {
            prefix--
        }

        val deletions = prev.codePointCount(prefix, prev.length)
        val insertions = curr.substring(prefix)

        if (deletions > 0) {
            hidManager.sendBackspaces(deletions)
        }
        if (insertions.isNotEmpty()) {
            hidManager.sendTextImmediate(insertions)
        }
    }

    fun cancelTextStream() {
        textStreamJob?.cancel()
        textStreamJob = null
        _isSendingText.value = false
        hidManager.releaseAllKeys()
    }

    fun clearAllModifiers() {
        heldKeys.clear()
        _latchedModifiers.value = HidConstants.MODIFIER_NONE
        _lockedModifiers.value = HidConstants.MODIFIER_NONE
        hidManager.releaseAllKeys()
    }

    fun refreshBondedDevices() {
        hidManager.refreshBondedDevices()
    }

    override fun onCleared() {
        super.onCleared()
        hidManager.destroy()
    }
}

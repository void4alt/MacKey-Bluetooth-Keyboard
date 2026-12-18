package com.mackey.app.viewmodel

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import com.mackey.app.model.ShortcutItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val prefs = application.getSharedPreferences("mackey_settings", Context.MODE_PRIVATE)

    private val _isDarkMode = MutableStateFlow(prefs.getBoolean("dark_mode", true))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    private val _hapticEnabled = MutableStateFlow(prefs.getBoolean("haptic_enabled", true))
    val hapticEnabled: StateFlow<Boolean> = _hapticEnabled.asStateFlow()

    private val _hapticStrength = MutableStateFlow(prefs.getInt("haptic_strength", 2))
    val hapticStrength: StateFlow<Int> = _hapticStrength.asStateFlow()

    private val _rgbEnabled = MutableStateFlow(prefs.getBoolean("rgb_enabled", false))
    val rgbEnabled: StateFlow<Boolean> = _rgbEnabled.asStateFlow()

    private val _keySizeScale = MutableStateFlow(prefs.getFloat("key_size_scale", 1.0f))
    val keySizeScale: StateFlow<Float> = _keySizeScale.asStateFlow()

    private val _liveTypeEnabled = MutableStateFlow(prefs.getBoolean("live_type_enabled", false))
    val liveTypeEnabled: StateFlow<Boolean> = _liveTypeEnabled.asStateFlow()

    private val _shortcuts = MutableStateFlow(loadShortcuts())
    val shortcuts: StateFlow<List<ShortcutItem>> = _shortcuts.asStateFlow()

    fun setDarkMode(enabled: Boolean) {
        _isDarkMode.value = enabled
        prefs.edit().putBoolean("dark_mode", enabled).apply()
    }

    fun setHapticEnabled(enabled: Boolean) {
        _hapticEnabled.value = enabled
        prefs.edit().putBoolean("haptic_enabled", enabled).apply()
    }

    fun setHapticStrength(strength: Int) {
        _hapticStrength.value = strength
        prefs.edit().putInt("haptic_strength", strength).apply()
    }

    fun setRgbEnabled(enabled: Boolean) {
        _rgbEnabled.value = enabled
        prefs.edit().putBoolean("rgb_enabled", enabled).apply()
    }

    fun setKeySizeScale(scale: Float) {
        _keySizeScale.value = scale
        prefs.edit().putFloat("key_size_scale", scale).apply()
    }

    fun setLiveTypeEnabled(enabled: Boolean) {
        _liveTypeEnabled.value = enabled
        prefs.edit().putBoolean("live_type_enabled", enabled).apply()
    }

    fun addCustomShortcut(name: String, modifierMask: Byte, keycode: Byte, displayCombo: String) {
        val newItem = ShortcutItem(
            name = name,
            modifierMask = modifierMask,
            keycode = keycode,
            displayCombo = displayCombo,
            isPreset = false
        )
        val updated = _shortcuts.value.toMutableList().apply { add(newItem) }
        _shortcuts.value = updated
        saveShortcuts(updated)
    }

    fun removeShortcut(id: String) {
        val updated = _shortcuts.value.filterNot { it.id == id }
        _shortcuts.value = updated
        saveShortcuts(updated)
    }

    fun reorderShortcuts(fromIndex: Int, toIndex: Int) {
        val list = _shortcuts.value.toMutableList()
        if (fromIndex in list.indices && toIndex in list.indices) {
            val item = list.removeAt(fromIndex)
            list.add(toIndex, item)
            _shortcuts.value = list
            saveShortcuts(list)
        }
    }

    fun resetShortcutsToDefaults() {
        val defaults = ShortcutItem.DEFAULT_SHORTCUTS
        _shortcuts.value = defaults
        saveShortcuts(defaults)
    }

    private fun loadShortcuts(): List<ShortcutItem> {
        val raw = prefs.getString(KEY_SHORTCUTS, null) ?: return ShortcutItem.DEFAULT_SHORTCUTS
        return try {
            val array = JSONArray(raw)
            val loaded = ArrayList<ShortcutItem>(array.length())
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                loaded.add(
                    ShortcutItem(
                        id = obj.getString("id"),
                        name = obj.getString("name"),
                        modifierMask = obj.getInt("modifierMask").toByte(),
                        keycode = obj.getInt("keycode").toByte(),
                        displayCombo = obj.getString("displayCombo"),
                        isPreset = obj.optBoolean("isPreset", false)
                    )
                )
            }
            loaded
        } catch (_: Exception) {
            ShortcutItem.DEFAULT_SHORTCUTS
        }
    }

    private fun saveShortcuts(list: List<ShortcutItem>) {
        val array = JSONArray()
        for (item in list) {
            val obj = JSONObject().apply {
                put("id", item.id)
                put("name", item.name)
                put("modifierMask", item.modifierMask.toInt())
                put("keycode", item.keycode.toInt())
                put("displayCombo", item.displayCombo)
                put("isPreset", item.isPreset)
            }
            array.put(obj)
        }
        prefs.edit().putString(KEY_SHORTCUTS, array.toString()).apply()
    }

    private companion object {
        const val KEY_SHORTCUTS = "saved_shortcuts"
    }
}

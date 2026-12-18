package com.mackey.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.toArgb
import androidx.core.view.WindowCompat
import com.mackey.app.ui.screens.MainScreen
import com.mackey.app.ui.theme.MacDarkBackground
import com.mackey.app.ui.theme.MacKeyTheme
import com.mackey.app.ui.theme.MacLightBackground
import com.mackey.app.viewmodel.KeyboardViewModel
import com.mackey.app.viewmodel.SettingsViewModel

class MainActivity : ComponentActivity() {

    private val keyboardViewModel: KeyboardViewModel by viewModels()
    private val settingsViewModel: SettingsViewModel by viewModels()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        // Permissions updated, safely initialize Bluetooth HID proxy
        try {
            keyboardViewModel.hidManager.initialize()
        } catch (_: SecurityException) {
        }

        // Sequentially prompt to enable Bluetooth only after permissions are granted
        if (results.values.all { it }) {
            requestEnableBluetooth()
        }
    }

    private val bluetoothEnableLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { _ ->
        try {
            keyboardViewModel.hidManager.initialize()
        } catch (_: SecurityException) {
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Keep screen active to maintain continuous Bluetooth HID connection without sleeping
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        requestBluetoothPermissions()

        setContent {
            val isDark by settingsViewModel.isDarkMode.collectAsState()

            SideEffect {
                val barColor = (if (isDark) MacDarkBackground else MacLightBackground).toArgb()
                @Suppress("DEPRECATION")
                window.statusBarColor = barColor
                @Suppress("DEPRECATION")
                window.navigationBarColor = barColor
                val insetsController = WindowCompat.getInsetsController(window, window.decorView)
                insetsController.isAppearanceLightStatusBars = !isDark
                insetsController.isAppearanceLightNavigationBars = !isDark
            }

            MacKeyTheme(darkTheme = isDark) {
                MainScreen(
                    keyboardViewModel = keyboardViewModel,
                    settingsViewModel = settingsViewModel,
                    onRequestPermissions = { requestBluetoothPermissions() },
                    onEnableBluetooth = { requestEnableBluetooth() }
                )
            }
        }
    }

    private fun requestBluetoothPermissions() {
        val permissions = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            arrayOf(
                Manifest.permission.BLUETOOTH_CONNECT,
                Manifest.permission.BLUETOOTH_ADVERTISE,
                Manifest.permission.BLUETOOTH_SCAN
            )
        } else {
            arrayOf(
                Manifest.permission.BLUETOOTH,
                Manifest.permission.BLUETOOTH_ADMIN,
                Manifest.permission.ACCESS_FINE_LOCATION
            )
        }

        permissionLauncher.launch(permissions)
    }

    private fun requestEnableBluetooth() {
        val adapter = keyboardViewModel.hidManager.bluetoothAdapter ?: return
        try {
            if (!adapter.isEnabled) {
                val enableBtIntent = Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE)
                bluetoothEnableLauncher.launch(enableBtIntent)
            }
        } catch (_: SecurityException) {
        }
    }

    override fun onResume() {
        super.onResume()
        try {
            keyboardViewModel.hidManager.initialize()
        } catch (_: SecurityException) {
        }
    }

    override fun onPause() {
        super.onPause()
        // Release any held keys and clear modifiers when app goes into background
        keyboardViewModel.clearAllModifiers()
    }
}

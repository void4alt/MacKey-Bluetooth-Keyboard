package com.mackey.app.ui.screens

import android.content.res.Configuration
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mackey.app.bluetooth.HidConstants
import com.mackey.app.model.KeyItem
import com.mackey.app.model.KeyType
import com.mackey.app.model.ShortcutItem
import com.mackey.app.ui.components.ConnectionBadge
import com.mackey.app.ui.components.KeyButton
import com.mackey.app.ui.components.ModifierKeyButton
import com.mackey.app.ui.components.ShortcutBar
import com.mackey.app.ui.theme.MacBlueAccent
import com.mackey.app.ui.theme.MacDarkKeyBorder
import com.mackey.app.ui.theme.MacDarkSurface
import com.mackey.app.ui.theme.MacGreen
import com.mackey.app.ui.theme.MacLightKeyBorder
import com.mackey.app.ui.theme.MacLightSurface
import com.mackey.app.viewmodel.KeyboardViewModel
import com.mackey.app.viewmodel.SettingsViewModel

private enum class PortraitLayer {
    ALPHA,
    NUMBERS,
    SYMBOLS
}

private data class SymbolSpec(
    val label: String,
    val keycode: Byte,
    val needsShift: Boolean = false
)

@Composable
fun KeyboardScreen(
    keyboardViewModel: KeyboardViewModel,
    settingsViewModel: SettingsViewModel,
    onNavigateToConnection: () -> Unit
) {
    val connectionState by keyboardViewModel.connectionState.collectAsState()
    val latchedMods by keyboardViewModel.latchedModifiers.collectAsState()
    val lockedMods by keyboardViewModel.lockedModifiers.collectAsState()
    val isCapsActive by keyboardViewModel.capsLockActive.collectAsState()
    val fnActive by keyboardViewModel.fnActive.collectAsState()

    val isDark by settingsViewModel.isDarkMode.collectAsState()
    val hapticEnabled by settingsViewModel.hapticEnabled.collectAsState()
    val hapticStrength by settingsViewModel.hapticStrength.collectAsState()
    val keyScale by settingsViewModel.keySizeScale.collectAsState()
    val shortcuts by settingsViewModel.shortcuts.collectAsState()
    val rgbEnabled by settingsViewModel.rgbEnabled.collectAsState()

    val isLandscape = LocalConfiguration.current.orientation == Configuration.ORIENTATION_LANDSCAPE
    var portraitLayer by remember { mutableStateOf(PortraitLayer.ALPHA) }

    val onKeyDown: (KeyItem) -> Unit = { keyboardViewModel.onKeyDown(it, hapticEnabled, hapticStrength) }
    val onKeyUp: (KeyItem) -> Unit = { keyboardViewModel.onKeyUp(it) }
    val onKeyRepeat: (KeyItem) -> Unit = { keyboardViewModel.onKeyRepeat(it) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(horizontal = 4.dp, vertical = 2.dp),
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Connection & Control Bar
        Column {
            ConnectionBadge(
                connectionState = connectionState,
                onClick = onNavigateToConnection
            )

            // Status Strip with Caps Lock LED, RGB Toggle, and Reset Modifiers
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(7.dp)
                            .clip(RoundedCornerShape(3.5.dp))
                            .background(if (isCapsActive) MacGreen else Color.Gray.copy(alpha = 0.5f))
                    )
                    Text(
                        text = if (isCapsActive) "CAPS ON" else "Caps Off",
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (rgbEnabled) MacBlueAccent.copy(alpha = 0.16f)
                                else MaterialTheme.colorScheme.surfaceVariant
                            )
                            .border(
                                0.8.dp,
                                if (rgbEnabled) MacBlueAccent else Color.Transparent,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { settingsViewModel.setRgbEnabled(!rgbEnabled) }
                            .padding(horizontal = 9.dp, vertical = 3.dp)
                    ) {
                        Text(
                            text = if (rgbEnabled) "RGB ON" else "RGB OFF",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (rgbEnabled) MacBlueAccent else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    if (latchedMods != HidConstants.MODIFIER_NONE || lockedMods != HidConstants.MODIFIER_NONE) {
                        OutlinedButton(
                            onClick = { keyboardViewModel.clearAllModifiers() },
                            modifier = Modifier.height(24.dp),
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MacBlueAccent)
                        ) {
                            Text("Reset ⌘/⌥", fontSize = 10.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }

            ShortcutBar(
                shortcuts = shortcuts,
                onShortcutClicked = { keyboardViewModel.triggerShortcut(it, hapticEnabled, hapticStrength) },
                isDark = isDark,
                rgbEnabled = rgbEnabled,
                accentGlow = MacBlueAccent
            )
        }

        // Keyboard Chassis (RGB animation isolated to drawBehind so keys never recompose)
        KeyboardChassis(
            rgbEnabled = rgbEnabled,
            isDark = isDark
        ) {
            if (isLandscape) {
                LandscapeKeyboardContent(
                    baseKeyHeight = (36 * keyScale).dp,
                    isDark = isDark,
                    rgbEnabled = rgbEnabled,
                    fnActive = fnActive,
                    isCapsActive = isCapsActive,
                    latchedMods = latchedMods,
                    lockedMods = lockedMods,
                    onKeyDown = onKeyDown,
                    onKeyUp = onKeyUp,
                    onKeyRepeat = onKeyRepeat,
                    onToggleCapsLock = { keyboardViewModel.toggleCapsLock(hapticEnabled, hapticStrength) },
                    onToggleFn = { keyboardViewModel.toggleFn(hapticEnabled, hapticStrength) },
                    onModifierTap = { keyboardViewModel.handleModifierTap(it, hapticEnabled, hapticStrength) },
                    onConsumerKey = { keyboardViewModel.triggerConsumerKey(it, hapticEnabled, hapticStrength) }
                )
            } else {
                PortraitKeyboardContent(
                    baseKeyHeight = (46 * keyScale).dp,
                    isDark = isDark,
                    rgbEnabled = rgbEnabled,
                    fnActive = fnActive,
                    isCapsActive = isCapsActive,
                    latchedMods = latchedMods,
                    lockedMods = lockedMods,
                    layer = portraitLayer,
                    onLayerChange = { portraitLayer = it },
                    onKeyDown = onKeyDown,
                    onKeyUp = onKeyUp,
                    onKeyRepeat = onKeyRepeat,
                    onToggleFn = { keyboardViewModel.toggleFn(hapticEnabled, hapticStrength) },
                    onModifierTap = { keyboardViewModel.handleModifierTap(it, hapticEnabled, hapticStrength) },
                    onConsumerKey = { keyboardViewModel.triggerConsumerKey(it, hapticEnabled, hapticStrength) },
                    onShiftedSymbol = { spec ->
                        if (spec.needsShift) {
                            keyboardViewModel.triggerShortcut(
                                ShortcutItem(
                                    name = spec.label,
                                    modifierMask = HidConstants.MODIFIER_LEFT_SHIFT,
                                    keycode = spec.keycode,
                                    displayCombo = spec.label
                                ),
                                hapticEnabled,
                                hapticStrength
                            )
                        } else {
                            onKeyDown(KeyItem(spec.label, null, spec.keycode))
                        }
                    },
                    onShiftedSymbolUp = { spec ->
                        if (!spec.needsShift) {
                            onKeyUp(KeyItem(spec.label, null, spec.keycode))
                        }
                    }
                )
            }
        }
    }
}

@Composable
private fun KeyboardChassis(
    rgbEnabled: Boolean,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    val chassisBg = if (isDark) MacDarkSurface else MacLightSurface
    val staticBorder = if (isDark) MacDarkKeyBorder else MacLightKeyBorder
    val shape = RoundedCornerShape(12.dp)

    val borderModifier = if (rgbEnabled) {
        val infiniteTransition = rememberInfiniteTransition(label = "chassis_rgb")
        val animatedHue by infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = 360f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 5000, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "chassis_hue"
        )
        Modifier.drawBehind {
            val h1 = animatedHue % 360f
            val h2 = (animatedHue + 90f) % 360f
            val h3 = (animatedHue + 180f) % 360f
            val h4 = (animatedHue + 270f) % 360f
            val brush = Brush.horizontalGradient(
                listOf(
                    Color.hsl(h1, 0.9f, 0.58f),
                    Color.hsl(h2, 0.9f, 0.58f),
                    Color.hsl(h3, 0.9f, 0.58f),
                    Color.hsl(h4, 0.9f, 0.58f),
                    Color.hsl(h1, 0.9f, 0.58f)
                )
            )
            val radiusPx = 12.dp.toPx()
            drawRoundRect(
                brush = brush,
                cornerRadius = CornerRadius(radiusPx, radiusPx),
                style = Stroke(width = 1.5.dp.toPx())
            )
        }
    } else {
        Modifier.border(0.8.dp, staticBorder, shape)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .clip(shape)
            .background(chassisBg)
            .then(borderModifier)
            .padding(4.dp)
    ) {
        content()
    }
}

@Composable
private fun FnMediaRow(
    keyHeight: Dp,
    isDark: Boolean,
    rgbEnabled: Boolean,
    onConsumerKey: (Short) -> Unit
) {
    Row(modifier = Modifier.fillMaxWidth()) {
        KeyButton(KeyItem("B-", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_BRIGHTNESS_DOWN) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
        KeyButton(KeyItem("B+", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_BRIGHTNESS_UP) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
        KeyButton(KeyItem("⏮", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_PREV_TRACK) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
        KeyButton(KeyItem("⏯", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_PLAY_PAUSE) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
        KeyButton(KeyItem("⏭", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_NEXT_TRACK) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
        KeyButton(KeyItem("🔇", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_MUTE) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
        KeyButton(KeyItem("🔉", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_VOLUME_DOWN) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
        KeyButton(KeyItem("🔊", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL), { onConsumerKey(HidConstants.CONSUMER_VOLUME_UP) }, {}, Modifier.weight(1f), keyHeight, isDark, rgbEnabled)
    }
}

@Composable
private fun PortraitKeyboardContent(
    baseKeyHeight: Dp,
    isDark: Boolean,
    rgbEnabled: Boolean,
    fnActive: Boolean,
    isCapsActive: Boolean,
    latchedMods: Byte,
    lockedMods: Byte,
    layer: PortraitLayer,
    onLayerChange: (PortraitLayer) -> Unit,
    onKeyDown: (KeyItem) -> Unit,
    onKeyUp: (KeyItem) -> Unit,
    onKeyRepeat: (KeyItem) -> Unit,
    onToggleFn: () -> Unit,
    onModifierTap: (Byte) -> Unit,
    onConsumerKey: (Short) -> Unit,
    onShiftedSymbol: (SymbolSpec) -> Unit,
    onShiftedSymbolUp: (SymbolSpec) -> Unit
) {
    val isLeftShiftLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_SHIFT.toInt()) != 0
    val isLeftShiftLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_SHIFT.toInt()) != 0
    val isAnyShiftActive = ((latchedMods.toInt() or lockedMods.toInt()) and
        (HidConstants.MODIFIER_LEFT_SHIFT.toInt() or HidConstants.MODIFIER_RIGHT_SHIFT.toInt())) != 0
    val isUpperCase = isAnyShiftActive xor isCapsActive

    val utilityHeight = (baseKeyHeight.value * 0.78f).dp

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (fnActive) {
            FnMediaRow(
                keyHeight = utilityHeight,
                isDark = isDark,
                rgbEnabled = rgbEnabled,
                onConsumerKey = onConsumerKey
            )
        }

        // Compact Utility Strip: esc, tab, arrows, fn
        Row(modifier = Modifier.fillMaxWidth()) {
            KeyButton(KeyItem("esc", null, HidConstants.KEY_ESCAPE, type = KeyType.SPECIAL), onKeyDown, onKeyUp, Modifier.weight(1.1f), utilityHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("tab", null, HidConstants.KEY_TAB, type = KeyType.SPECIAL), onKeyDown, onKeyUp, Modifier.weight(1.1f), utilityHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("◀", null, HidConstants.KEY_LEFT_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.weight(1f), utilityHeight, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
            KeyButton(KeyItem("▲", null, HidConstants.KEY_UP_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.weight(1f), utilityHeight, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
            KeyButton(KeyItem("▼", null, HidConstants.KEY_DOWN_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.weight(1f), utilityHeight, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
            KeyButton(KeyItem("▶", null, HidConstants.KEY_RIGHT_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.weight(1f), utilityHeight, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
            ModifierKeyButton(
                label = "",
                symbol = "fn",
                isLatched = fnActive,
                isLocked = false,
                onToggle = onToggleFn,
                modifier = Modifier.weight(1.1f),
                height = utilityHeight,
                isDark = isDark,
                rgbEnabled = rgbEnabled
            )
        }

        when (layer) {
            PortraitLayer.ALPHA -> {
                val row1 = remember {
                    listOf(
                        "q" to HidConstants.KEY_Q, "w" to HidConstants.KEY_W, "e" to HidConstants.KEY_E,
                        "r" to HidConstants.KEY_R, "t" to HidConstants.KEY_T, "y" to HidConstants.KEY_Y,
                        "u" to HidConstants.KEY_U, "i" to HidConstants.KEY_I, "o" to HidConstants.KEY_O,
                        "p" to HidConstants.KEY_P
                    )
                }
                val row2 = remember {
                    listOf(
                        "a" to HidConstants.KEY_A, "s" to HidConstants.KEY_S, "d" to HidConstants.KEY_D,
                        "f" to HidConstants.KEY_F, "g" to HidConstants.KEY_G, "h" to HidConstants.KEY_H,
                        "j" to HidConstants.KEY_J, "k" to HidConstants.KEY_K, "l" to HidConstants.KEY_L
                    )
                }
                val row3 = remember {
                    listOf(
                        "z" to HidConstants.KEY_Z, "x" to HidConstants.KEY_X, "c" to HidConstants.KEY_C,
                        "v" to HidConstants.KEY_V, "b" to HidConstants.KEY_B, "n" to HidConstants.KEY_N,
                        "m" to HidConstants.KEY_M
                    )
                }

                // Q - P
                Row(modifier = Modifier.fillMaxWidth()) {
                    row1.forEach { (ch, code) ->
                        val label = if (isUpperCase) ch.uppercase() else ch
                        KeyButton(KeyItem(label, null, code), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
                    }
                }

                // A - L
                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.weight(0.45f))
                    row2.forEach { (ch, code) ->
                        val label = if (isUpperCase) ch.uppercase() else ch
                        KeyButton(KeyItem(label, null, code), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
                    }
                    Spacer(modifier = Modifier.weight(0.45f))
                }

                // Shift + Z - M + Backspace
                Row(modifier = Modifier.fillMaxWidth()) {
                    ModifierKeyButton(
                        label = "",
                        symbol = "⇧",
                        isLatched = isLeftShiftLatched,
                        isLocked = isLeftShiftLocked,
                        onToggle = { onModifierTap(HidConstants.MODIFIER_LEFT_SHIFT) },
                        modifier = Modifier.weight(1.45f),
                        height = baseKeyHeight,
                        isDark = isDark,
                        rgbEnabled = rgbEnabled
                    )
                    row3.forEach { (ch, code) ->
                        val label = if (isUpperCase) ch.uppercase() else ch
                        KeyButton(KeyItem(label, null, code), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
                    }
                    KeyButton(
                        KeyItem("⌫", null, HidConstants.KEY_BACKSPACE, type = KeyType.ACTION),
                        onKeyDown,
                        onKeyUp,
                        Modifier.weight(1.45f),
                        baseKeyHeight,
                        isDark,
                        rgbEnabled,
                        autoRepeat = true,
                        onRepeat = onKeyRepeat
                    )
                }
            }

            PortraitLayer.NUMBERS -> {
                val numRow = remember {
                    listOf(
                        "1" to HidConstants.KEY_1, "2" to HidConstants.KEY_2, "3" to HidConstants.KEY_3,
                        "4" to HidConstants.KEY_4, "5" to HidConstants.KEY_5, "6" to HidConstants.KEY_6,
                        "7" to HidConstants.KEY_7, "8" to HidConstants.KEY_8, "9" to HidConstants.KEY_9,
                        "0" to HidConstants.KEY_0
                    )
                }
                val symRow = remember {
                    listOf(
                        SymbolSpec("-", HidConstants.KEY_MINUS, false),
                        SymbolSpec("/", HidConstants.KEY_SLASH, false),
                        SymbolSpec(":", HidConstants.KEY_SEMICOLON, true),
                        SymbolSpec(";", HidConstants.KEY_SEMICOLON, false),
                        SymbolSpec("(", HidConstants.KEY_9, true),
                        SymbolSpec(")", HidConstants.KEY_0, true),
                        SymbolSpec("$", HidConstants.KEY_4, true),
                        SymbolSpec("&", HidConstants.KEY_7, true),
                        SymbolSpec("@", HidConstants.KEY_2, true),
                        SymbolSpec("\"", HidConstants.KEY_APOSTROPHE, true)
                    )
                }
                val punctRow = remember {
                    listOf(
                        SymbolSpec(".", HidConstants.KEY_DOT, false),
                        SymbolSpec(",", HidConstants.KEY_COMMA, false),
                        SymbolSpec("?", HidConstants.KEY_SLASH, true),
                        SymbolSpec("!", HidConstants.KEY_1, true),
                        SymbolSpec("'", HidConstants.KEY_APOSTROPHE, false)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    numRow.forEach { (lbl, code) ->
                        KeyButton(KeyItem(lbl, null, code), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    symRow.forEach { spec ->
                        KeyButton(
                            KeyItem(spec.label, null, spec.keycode),
                            { onShiftedSymbol(spec) },
                            { onShiftedSymbolUp(spec) },
                            Modifier.weight(1f),
                            baseKeyHeight,
                            isDark,
                            rgbEnabled
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    KeyButton(
                        KeyItem("#+=", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL),
                        { onLayerChange(PortraitLayer.SYMBOLS) },
                        {},
                        Modifier.weight(1.5f),
                        baseKeyHeight,
                        isDark,
                        rgbEnabled
                    )
                    punctRow.forEach { spec ->
                        KeyButton(
                            KeyItem(spec.label, null, spec.keycode),
                            { onShiftedSymbol(spec) },
                            { onShiftedSymbolUp(spec) },
                            Modifier.weight(1.1f),
                            baseKeyHeight,
                            isDark,
                            rgbEnabled
                        )
                    }
                    KeyButton(
                        KeyItem("⌫", null, HidConstants.KEY_BACKSPACE, type = KeyType.ACTION),
                        onKeyDown,
                        onKeyUp,
                        Modifier.weight(1.5f),
                        baseKeyHeight,
                        isDark,
                        rgbEnabled,
                        autoRepeat = true,
                        onRepeat = onKeyRepeat
                    )
                }
            }

            PortraitLayer.SYMBOLS -> {
                val symRow1 = remember {
                    listOf(
                        SymbolSpec("[", HidConstants.KEY_LEFTBRACE, false),
                        SymbolSpec("]", HidConstants.KEY_RIGHTBRACE, false),
                        SymbolSpec("{", HidConstants.KEY_LEFTBRACE, true),
                        SymbolSpec("}", HidConstants.KEY_RIGHTBRACE, true),
                        SymbolSpec("<", HidConstants.KEY_COMMA, true),
                        SymbolSpec(">", HidConstants.KEY_DOT, true),
                        SymbolSpec("\\", HidConstants.KEY_BACKSLASH, false),
                        SymbolSpec("|", HidConstants.KEY_BACKSLASH, true),
                        SymbolSpec("~", HidConstants.KEY_GRAVE, true),
                        SymbolSpec("`", HidConstants.KEY_GRAVE, false)
                    )
                }
                val symRow2 = remember {
                    listOf(
                        SymbolSpec("=", HidConstants.KEY_EQUAL, false),
                        SymbolSpec("+", HidConstants.KEY_EQUAL, true),
                        SymbolSpec("_", HidConstants.KEY_MINUS, true),
                        SymbolSpec("^", HidConstants.KEY_6, true),
                        SymbolSpec("*", HidConstants.KEY_8, true),
                        SymbolSpec("#", HidConstants.KEY_3, true),
                        SymbolSpec("%", HidConstants.KEY_5, true),
                        SymbolSpec(";", HidConstants.KEY_SEMICOLON, false),
                        SymbolSpec(":", HidConstants.KEY_SEMICOLON, true)
                    )
                }
                val punctRow = remember {
                    listOf(
                        SymbolSpec(".", HidConstants.KEY_DOT, false),
                        SymbolSpec(",", HidConstants.KEY_COMMA, false),
                        SymbolSpec("?", HidConstants.KEY_SLASH, true),
                        SymbolSpec("!", HidConstants.KEY_1, true),
                        SymbolSpec("'", HidConstants.KEY_APOSTROPHE, false)
                    )
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    symRow1.forEach { spec ->
                        KeyButton(
                            KeyItem(spec.label, null, spec.keycode),
                            { onShiftedSymbol(spec) },
                            { onShiftedSymbolUp(spec) },
                            Modifier.weight(1f),
                            baseKeyHeight,
                            isDark,
                            rgbEnabled
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    Spacer(modifier = Modifier.weight(0.45f))
                    symRow2.forEach { spec ->
                        KeyButton(
                            KeyItem(spec.label, null, spec.keycode),
                            { onShiftedSymbol(spec) },
                            { onShiftedSymbolUp(spec) },
                            Modifier.weight(1f),
                            baseKeyHeight,
                            isDark,
                            rgbEnabled
                        )
                    }
                    Spacer(modifier = Modifier.weight(0.45f))
                }
                Row(modifier = Modifier.fillMaxWidth()) {
                    KeyButton(
                        KeyItem("123", null, HidConstants.KEY_NONE, type = KeyType.SPECIAL),
                        { onLayerChange(PortraitLayer.NUMBERS) },
                        {},
                        Modifier.weight(1.5f),
                        baseKeyHeight,
                        isDark,
                        rgbEnabled
                    )
                    punctRow.forEach { spec ->
                        KeyButton(
                            KeyItem(spec.label, null, spec.keycode),
                            { onShiftedSymbol(spec) },
                            { onShiftedSymbolUp(spec) },
                            Modifier.weight(1.1f),
                            baseKeyHeight,
                            isDark,
                            rgbEnabled
                        )
                    }
                    KeyButton(
                        KeyItem("⌫", null, HidConstants.KEY_BACKSPACE, type = KeyType.ACTION),
                        onKeyDown,
                        onKeyUp,
                        Modifier.weight(1.5f),
                        baseKeyHeight,
                        isDark,
                        rgbEnabled,
                        autoRepeat = true,
                        onRepeat = onKeyRepeat
                    )
                }
            }
        }

        // Bottom Mac Modifier & Space Row
        val isCtrlLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_CTRL.toInt()) != 0
        val isCtrlLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_CTRL.toInt()) != 0
        val isOptLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_ALT.toInt()) != 0
        val isOptLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_ALT.toInt()) != 0
        val isLeftCmdLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_GUI.toInt()) != 0
        val isLeftCmdLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_GUI.toInt()) != 0
        val isRightCmdLatched = (latchedMods.toInt() and HidConstants.MODIFIER_RIGHT_GUI.toInt()) != 0
        val isRightCmdLocked = (lockedMods.toInt() and HidConstants.MODIFIER_RIGHT_GUI.toInt()) != 0

        Row(modifier = Modifier.fillMaxWidth()) {
            KeyButton(
                KeyItem(
                    label = if (layer == PortraitLayer.ALPHA) "123" else "ABC",
                    subLabel = null,
                    keycode = HidConstants.KEY_NONE,
                    type = KeyType.SPECIAL
                ),
                onDown = {
                    onLayerChange(if (layer == PortraitLayer.ALPHA) PortraitLayer.NUMBERS else PortraitLayer.ALPHA)
                },
                onUp = {},
                modifier = Modifier.weight(1.3f),
                height = baseKeyHeight,
                isDark = isDark,
                rgbEnabled = rgbEnabled
            )
            ModifierKeyButton("", "⌃", isCtrlLatched, isCtrlLocked, { onModifierTap(HidConstants.MODIFIER_LEFT_CTRL) }, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("", "⌥", isOptLatched, isOptLocked, { onModifierTap(HidConstants.MODIFIER_LEFT_ALT) }, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("", "⌘", isLeftCmdLatched, isLeftCmdLocked, { onModifierTap(HidConstants.MODIFIER_LEFT_GUI) }, Modifier.weight(1.1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("space", null, HidConstants.KEY_SPACE, type = KeyType.SPACE), onKeyDown, onKeyUp, Modifier.weight(3.2f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("", "⌘", isRightCmdLatched, isRightCmdLocked, { onModifierTap(HidConstants.MODIFIER_RIGHT_GUI) }, Modifier.weight(1.1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("return", null, HidConstants.KEY_RETURN, type = KeyType.ACTION), onKeyDown, onKeyUp, Modifier.weight(1.4f), baseKeyHeight, isDark, rgbEnabled)
        }
    }
}

@Composable
private fun LandscapeKeyboardContent(
    baseKeyHeight: Dp,
    isDark: Boolean,
    rgbEnabled: Boolean,
    fnActive: Boolean,
    isCapsActive: Boolean,
    latchedMods: Byte,
    lockedMods: Byte,
    onKeyDown: (KeyItem) -> Unit,
    onKeyUp: (KeyItem) -> Unit,
    onKeyRepeat: (KeyItem) -> Unit,
    onToggleCapsLock: () -> Unit,
    onToggleFn: () -> Unit,
    onModifierTap: (Byte) -> Unit,
    onConsumerKey: (Short) -> Unit
) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        if (fnActive) {
            FnMediaRow(
                keyHeight = baseKeyHeight * 0.85f,
                isDark = isDark,
                rgbEnabled = rgbEnabled,
                onConsumerKey = onConsumerKey
            )
        }

        // Row 1: Number Row
        Row(modifier = Modifier.fillMaxWidth()) {
            KeyButton(KeyItem("esc", null, HidConstants.KEY_ESCAPE, type = KeyType.SPECIAL), onKeyDown, onKeyUp, Modifier.weight(1.1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("`", "~", HidConstants.KEY_GRAVE), onKeyDown, onKeyUp, Modifier.weight(0.9f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("1", "!", HidConstants.KEY_1), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("2", "@", HidConstants.KEY_2), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("3", "#", HidConstants.KEY_3), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("4", "$", HidConstants.KEY_4), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("5", "%", HidConstants.KEY_5), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("6", "^", HidConstants.KEY_6), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("7", "&", HidConstants.KEY_7), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("8", "*", HidConstants.KEY_8), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("9", "(", HidConstants.KEY_9), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("0", ")", HidConstants.KEY_0), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("-", "_", HidConstants.KEY_MINUS), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("=", "+", HidConstants.KEY_EQUAL), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("⌫", null, HidConstants.KEY_BACKSPACE, type = KeyType.ACTION), onKeyDown, onKeyUp, Modifier.weight(1.3f), baseKeyHeight, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
        }

        // Row 2: QWERTY Row
        Row(modifier = Modifier.fillMaxWidth()) {
            KeyButton(KeyItem("Tab", null, HidConstants.KEY_TAB, type = KeyType.SPECIAL), onKeyDown, onKeyUp, Modifier.weight(1.3f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("Q", null, HidConstants.KEY_Q), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("W", null, HidConstants.KEY_W), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("E", null, HidConstants.KEY_E), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("R", null, HidConstants.KEY_R), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("T", null, HidConstants.KEY_T), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("Y", null, HidConstants.KEY_Y), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("U", null, HidConstants.KEY_U), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("I", null, HidConstants.KEY_I), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("O", null, HidConstants.KEY_O), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("P", null, HidConstants.KEY_P), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("[", "{", HidConstants.KEY_LEFTBRACE), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("]", "}", HidConstants.KEY_RIGHTBRACE), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("\\", "|", HidConstants.KEY_BACKSLASH), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
        }

        // Row 3: Home Row
        Row(modifier = Modifier.fillMaxWidth()) {
            KeyButton(
                key = KeyItem(
                    label = if (isCapsActive) "CAPS" else "caps",
                    subLabel = if (isCapsActive) "●" else null,
                    keycode = HidConstants.KEY_CAPSLOCK,
                    type = KeyType.SPECIAL
                ),
                onDown = { onToggleCapsLock() },
                onUp = {},
                modifier = Modifier.weight(1.3f),
                height = baseKeyHeight,
                isDark = isDark,
                rgbEnabled = rgbEnabled
            )
            KeyButton(KeyItem("A", null, HidConstants.KEY_A), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("S", null, HidConstants.KEY_S), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("D", null, HidConstants.KEY_D), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("F", null, HidConstants.KEY_F), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("G", null, HidConstants.KEY_G), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("H", null, HidConstants.KEY_H), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("J", null, HidConstants.KEY_J), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("K", null, HidConstants.KEY_K), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("L", null, HidConstants.KEY_L), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem(";", ":", HidConstants.KEY_SEMICOLON), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("'", "\"", HidConstants.KEY_APOSTROPHE), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("return", null, HidConstants.KEY_RETURN, type = KeyType.ACTION), onKeyDown, onKeyUp, Modifier.weight(1.7f), baseKeyHeight, isDark, rgbEnabled)
        }

        // Row 4: Shift Row
        Row(modifier = Modifier.fillMaxWidth()) {
            val isLeftShiftLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_SHIFT.toInt()) != 0
            val isLeftShiftLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_SHIFT.toInt()) != 0
            val isRightShiftLatched = (latchedMods.toInt() and HidConstants.MODIFIER_RIGHT_SHIFT.toInt()) != 0
            val isRightShiftLocked = (lockedMods.toInt() and HidConstants.MODIFIER_RIGHT_SHIFT.toInt()) != 0

            ModifierKeyButton("shift", "⇧", isLeftShiftLatched, isLeftShiftLocked, { onModifierTap(HidConstants.MODIFIER_LEFT_SHIFT) }, Modifier.weight(1.6f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("Z", null, HidConstants.KEY_Z), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("X", null, HidConstants.KEY_X), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("C", null, HidConstants.KEY_C), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("V", null, HidConstants.KEY_V), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("B", null, HidConstants.KEY_B), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("N", null, HidConstants.KEY_N), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("M", null, HidConstants.KEY_M), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem(",", "<", HidConstants.KEY_COMMA), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem(".", ">", HidConstants.KEY_DOT), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("/", "?", HidConstants.KEY_SLASH), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("shift", "⇧", isRightShiftLatched, isRightShiftLocked, { onModifierTap(HidConstants.MODIFIER_RIGHT_SHIFT) }, Modifier.weight(1.6f), baseKeyHeight, isDark, rgbEnabled)
        }

        // Row 5: Mac Modifiers & Arrows
        Row(modifier = Modifier.fillMaxWidth()) {
            val isCtrlLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_CTRL.toInt()) != 0
            val isCtrlLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_CTRL.toInt()) != 0
            val isOptLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_ALT.toInt()) != 0
            val isOptLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_ALT.toInt()) != 0
            val isLeftCmdLatched = (latchedMods.toInt() and HidConstants.MODIFIER_LEFT_GUI.toInt()) != 0
            val isLeftCmdLocked = (lockedMods.toInt() and HidConstants.MODIFIER_LEFT_GUI.toInt()) != 0
            val isRightCmdLatched = (latchedMods.toInt() and HidConstants.MODIFIER_RIGHT_GUI.toInt()) != 0
            val isRightCmdLocked = (lockedMods.toInt() and HidConstants.MODIFIER_RIGHT_GUI.toInt()) != 0

            ModifierKeyButton("fn", "fn", fnActive, false, onToggleFn, Modifier.weight(1.1f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("control", "⌃", isCtrlLatched, isCtrlLocked, { onModifierTap(HidConstants.MODIFIER_LEFT_CTRL) }, Modifier.weight(1.1f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("option", "⌥", isOptLatched, isOptLocked, { onModifierTap(HidConstants.MODIFIER_LEFT_ALT) }, Modifier.weight(1.2f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("command", "⌘", isLeftCmdLatched, isLeftCmdLocked, { onModifierTap(HidConstants.MODIFIER_LEFT_GUI) }, Modifier.weight(1.4f), baseKeyHeight, isDark, rgbEnabled)
            KeyButton(KeyItem("space", null, HidConstants.KEY_SPACE, type = KeyType.SPACE), onKeyDown, onKeyUp, Modifier.weight(3.6f), baseKeyHeight, isDark, rgbEnabled)
            ModifierKeyButton("command", "⌘", isRightCmdLatched, isRightCmdLocked, { onModifierTap(HidConstants.MODIFIER_RIGHT_GUI) }, Modifier.weight(1.4f), baseKeyHeight, isDark, rgbEnabled)

            KeyButton(KeyItem("◀", null, HidConstants.KEY_LEFT_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
            Column(modifier = Modifier.weight(1f)) {
                KeyButton(KeyItem("▲", null, HidConstants.KEY_UP_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.fillMaxWidth(), baseKeyHeight / 2, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
                KeyButton(KeyItem("▼", null, HidConstants.KEY_DOWN_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.fillMaxWidth(), baseKeyHeight / 2, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
            }
            KeyButton(KeyItem("▶", null, HidConstants.KEY_RIGHT_ARROW, type = KeyType.ARROW), onKeyDown, onKeyUp, Modifier.weight(1f), baseKeyHeight, isDark, rgbEnabled, autoRepeat = true, onRepeat = onKeyRepeat)
        }
    }
}

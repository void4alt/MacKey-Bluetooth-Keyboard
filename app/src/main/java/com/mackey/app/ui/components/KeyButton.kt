package com.mackey.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerId
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.changedToUpIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mackey.app.model.KeyItem
import com.mackey.app.model.KeyType
import com.mackey.app.ui.theme.MacBlueAccent
import com.mackey.app.ui.theme.MacDarkKey
import com.mackey.app.ui.theme.MacDarkKeyBorder
import com.mackey.app.ui.theme.MacDarkKeyPressed
import com.mackey.app.ui.theme.MacDarkKeySpecial
import com.mackey.app.ui.theme.MacLightKey
import com.mackey.app.ui.theme.MacLightKeyBorder
import com.mackey.app.ui.theme.MacLightKeyPressed
import com.mackey.app.ui.theme.MacLightKeySpecial
import com.mackey.app.ui.theme.MacLightTextPrimary
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

private val KeyShape = RoundedCornerShape(8.dp)

@Composable
fun KeyButton(
    key: KeyItem,
    onDown: (KeyItem) -> Unit,
    onUp: (KeyItem) -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    isDark: Boolean = true,
    rgbEnabled: Boolean = false,
    activeGlowColor: Color = MacBlueAccent,
    isPressedColor: Color? = null,
    autoRepeat: Boolean = false,
    onRepeat: (KeyItem) -> Unit = {}
) {
    var isPressed by remember { mutableStateOf(false) }
    val currentKey by rememberUpdatedState(key)
    val currentOnDown by rememberUpdatedState(onDown)
    val currentOnUp by rememberUpdatedState(onUp)
    val currentOnRepeat by rememberUpdatedState(onRepeat)
    val coroutineScope = rememberCoroutineScope()

    DisposableEffect(key.keycode, key.type) {
        onDispose {
            if (isPressed) {
                isPressed = false
                currentOnUp(currentKey)
            }
        }
    }

    val baseKeyColor = if (isDark) {
        if (key.type == KeyType.ACTION || key.type == KeyType.SPECIAL) MacDarkKeySpecial else MacDarkKey
    } else {
        if (key.type == KeyType.ACTION || key.type == KeyType.SPECIAL) MacLightKeySpecial else MacLightKey
    }

    val pressedBgColor = isPressedColor ?: when {
        rgbEnabled -> activeGlowColor
        isDark -> MacDarkKeyPressed
        else -> MacLightKeyPressed
    }

    val bgColor = if (isPressed) pressedBgColor else baseKeyColor

    val borderColor = when {
        isPressed && (isPressedColor != null || rgbEnabled) -> pressedBgColor
        isPressed -> MacBlueAccent
        rgbEnabled -> activeGlowColor.copy(alpha = 0.35f)
        isDark -> MacDarkKeyBorder
        else -> MacLightKeyBorder
    }

    val fgColor = if (isPressed) {
        if (isPressedColor != null || rgbEnabled) {
            if (pressedBgColor.luminance() > 0.5f) MacLightTextPrimary else Color.White
        } else {
            if (isDark) Color.White else MacLightTextPrimary
        }
    } else {
        MaterialTheme.colorScheme.onSurface
    }

    Box(
        modifier = modifier
            .height(height + 4.dp)
            .pointerInput(key.keycode, key.type, autoRepeat) {
                awaitPointerEventScope {
                    var activePointerId: PointerId? = null
                    var repeatJob: Job? = null
                    try {
                        while (true) {
                            val event = awaitPointerEvent()
                            if (activePointerId == null) {
                                val down = event.changes.firstOrNull { it.changedToDownIgnoreConsumed() }
                                if (down != null) {
                                    activePointerId = down.id
                                    down.consume()
                                    isPressed = true
                                    currentOnDown(currentKey)

                                    if (autoRepeat) {
                                        repeatJob?.cancel()
                                        repeatJob = coroutineScope.launch {
                                            delay(320L)
                                            while (isActive) {
                                                currentOnRepeat(currentKey)
                                                delay(45L)
                                            }
                                        }
                                    }
                                }
                            } else {
                                val tracked = event.changes.firstOrNull { it.id == activePointerId }
                                if (tracked == null || !tracked.pressed || tracked.changedToUpIgnoreConsumed()) {
                                    repeatJob?.cancel()
                                    repeatJob = null
                                    activePointerId = null
                                    isPressed = false
                                    if (tracked != null) {
                                        tracked.consume()
                                    }
                                    currentOnUp(currentKey)
                                } else {
                                    tracked.consume()
                                }
                            }
                        }
                    } finally {
                        repeatJob?.cancel()
                        if (isPressed) {
                            isPressed = false
                            currentOnUp(currentKey)
                        }
                    }
                }
            }
            .padding(horizontal = 1.5.dp, vertical = 2.dp)
            .graphicsLayer {
                val s = if (isPressed) 0.92f else 1.0f
                scaleX = s
                scaleY = s
            }
            .clip(KeyShape)
            .border(if (isPressed) 1.dp else 0.8.dp, borderColor, KeyShape)
            .background(bgColor),
        contentAlignment = Alignment.Center
    ) {
        if (key.subLabel != null) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(vertical = 2.dp)
            ) {
                Text(
                    text = key.subLabel,
                    fontSize = 9.sp,
                    color = if (isPressed) fgColor.copy(alpha = 0.8f) else MaterialTheme.colorScheme.onSurfaceVariant,
                    lineHeight = 10.sp,
                    maxLines = 1,
                    softWrap = false
                )
                Text(
                    text = key.label,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = fgColor,
                    lineHeight = 14.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        } else {
            Text(
                text = key.label,
                fontSize = when {
                    key.label.length > 4 -> 10.sp
                    key.label.length > 2 -> 12.sp
                    else -> 15.sp
                },
                fontWeight = if (key.type == KeyType.NORMAL) FontWeight.Medium else FontWeight.SemiBold,
                color = fgColor,
                textAlign = TextAlign.Center,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

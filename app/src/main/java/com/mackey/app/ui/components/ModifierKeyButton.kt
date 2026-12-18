package com.mackey.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mackey.app.ui.theme.MacBlueAccent
import com.mackey.app.ui.theme.MacDarkKeyBorder
import com.mackey.app.ui.theme.MacDarkKeySpecial
import com.mackey.app.ui.theme.MacLightKeyBorder
import com.mackey.app.ui.theme.MacLightKeySpecial
import com.mackey.app.ui.theme.MacLightTextPrimary

private val ModKeyShape = RoundedCornerShape(8.dp)

/**
 * Modifier key component for Mac:
 * Supports Command (⌘), Option (⌥), Control (⌃), Shift (⇧), Fn
 *
 * States:
 * - Off: standard special keycap with subtle border
 * - Latched (single tap): outlined accent border + indicator dot + soft tint
 * - Locked (double tap): solid accent fill + high-contrast foreground text
 */
@Composable
fun ModifierKeyButton(
    label: String,
    symbol: String,
    isLatched: Boolean,
    isLocked: Boolean,
    onToggle: () -> Unit,
    modifier: Modifier = Modifier,
    height: Dp = 44.dp,
    isDark: Boolean = true,
    rgbEnabled: Boolean = false,
    rgbGlowColor: Color = MacBlueAccent
) {
    val currentOnToggle by rememberUpdatedState(onToggle)
    val accent = if (rgbEnabled) rgbGlowColor else MacBlueAccent

    val backgroundColor = when {
        isLocked -> accent
        isLatched -> accent.copy(alpha = 0.18f)
        isDark -> MacDarkKeySpecial
        else -> MacLightKeySpecial
    }

    val borderColor = when {
        isLocked || isLatched -> accent
        rgbEnabled -> accent.copy(alpha = 0.40f)
        isDark -> MacDarkKeyBorder
        else -> MacLightKeyBorder
    }

    val lockedForeground = if (accent.luminance() > 0.5f) MacLightTextPrimary else Color.White

    val symbolColor = when {
        isLocked -> lockedForeground
        isLatched -> accent
        else -> MaterialTheme.colorScheme.onSurface
    }

    val labelColor = when {
        isLocked -> lockedForeground.copy(alpha = 0.9f)
        isLatched -> accent
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    Box(
        modifier = modifier
            .padding(horizontal = 1.5.dp, vertical = 2.dp)
            .height(height)
            .graphicsLayer {
                val s = if (isLocked) 0.95f else 1.0f
                scaleX = s
                scaleY = s
            }
            .clip(ModKeyShape)
            .border(if (isLatched || isLocked) 1.4.dp else 0.8.dp, borderColor, ModKeyShape)
            .background(backgroundColor)
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent()
                        val downChanges = event.changes.filter { it.changedToDownIgnoreConsumed() }
                        if (downChanges.isNotEmpty()) {
                            downChanges.forEach { it.consume() }
                            currentOnToggle()
                        }
                    }
                }
            },
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier
                .fillMaxSize()
                .padding(vertical = 2.dp)
        ) {
            Text(
                text = symbol,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = symbolColor,
                lineHeight = 15.sp,
                maxLines = 1,
                softWrap = false
            )
            if (label.isNotEmpty()) {
                Text(
                    text = label,
                    fontSize = 8.5.sp,
                    fontWeight = FontWeight.Medium,
                    color = labelColor,
                    lineHeight = 10.sp,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }

        if (isLatched || isLocked) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(top = 4.dp, end = 4.dp)
                    .size(5.dp)
                    .clip(CircleShape)
                    .background(if (isLocked) lockedForeground else accent)
            )
        }
    }
}

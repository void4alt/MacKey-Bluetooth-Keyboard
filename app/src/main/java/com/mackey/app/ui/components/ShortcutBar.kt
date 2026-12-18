package com.mackey.app.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mackey.app.model.ShortcutItem
import com.mackey.app.ui.theme.MacBlueAccent
import com.mackey.app.ui.theme.MacDarkKeyBorder
import com.mackey.app.ui.theme.MacDarkSurfaceVariant
import com.mackey.app.ui.theme.MacLightKeyBorder
import com.mackey.app.ui.theme.MacLightSurface

private val PillShape = RoundedCornerShape(8.dp)

/**
 * Dedicated Mac Shortcut Toolbar with compact pill cards.
 * Uses standard clickable() inside LazyRow so horizontal scrolling never misfires shortcuts.
 */
@Composable
fun ShortcutBar(
    shortcuts: List<ShortcutItem>,
    onShortcutClicked: (ShortcutItem) -> Unit,
    modifier: Modifier = Modifier,
    isDark: Boolean = true,
    rgbEnabled: Boolean = false,
    accentGlow: Color = MacBlueAccent
) {
    val accent = if (rgbEnabled) accentGlow else MacBlueAccent
    val pillBg = if (isDark) MacDarkSurfaceVariant else MacLightSurface
    val pillBorder = if (rgbEnabled) accent.copy(alpha = 0.5f) else if (isDark) MacDarkKeyBorder else MacLightKeyBorder

    LazyRow(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        contentPadding = PaddingValues(horizontal = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(shortcuts, key = { it.id }) { item ->
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(PillShape)
                    .border(0.8.dp, pillBorder, PillShape)
                    .background(pillBg)
                    .clickable { onShortcutClicked(item) }
                    .padding(horizontal = 11.dp, vertical = 2.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center
                ) {
                    Text(
                        text = item.displayCombo,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = accent,
                        lineHeight = 12.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                    Text(
                        text = item.name,
                        fontSize = 9.sp,
                        fontWeight = FontWeight.Medium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        lineHeight = 10.sp,
                        maxLines = 1,
                        softWrap = false
                    )
                }
            }
        }
    }
}

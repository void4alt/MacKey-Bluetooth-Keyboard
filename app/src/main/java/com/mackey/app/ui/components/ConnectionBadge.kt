package com.mackey.app.ui.components

import android.bluetooth.BluetoothDevice
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mackey.app.bluetooth.ConnectionState
import com.mackey.app.ui.theme.MacAmber
import com.mackey.app.ui.theme.MacBlueAccent
import com.mackey.app.ui.theme.MacGreen
import com.mackey.app.ui.theme.MacRed

private val BadgeShape = RoundedCornerShape(10.dp)

@Composable
fun ConnectionBadge(
    connectionState: ConnectionState,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val (statusText, actionText, dotColor) = when (connectionState) {
        is ConnectionState.Connected -> {
            val name = getSafeDeviceName(connectionState.device)
            Triple("Connected: $name", "Disconnect", MacGreen)
        }
        is ConnectionState.WifiConnected -> Triple(
            "Wi-Fi: ${connectionState.name}",
            "Disconnect",
            MacGreen
        )
        is ConnectionState.Connecting -> {
            val target = connectionState.label ?: "Mac"
            Triple("Connecting to $target…", "Connecting…", MacBlueAccent)
        }
        is ConnectionState.Disconnecting -> Triple("Disconnecting…", "Disconnecting…", MacAmber)
        is ConnectionState.Disconnected -> Triple("Disconnected", "Connect", MacAmber)
        is ConnectionState.BluetoothDisabled -> Triple("Bluetooth Disabled", "Enable BT", MacRed)
        is ConnectionState.NotSupported -> Triple("HID Not Supported", "Unavailable", MacRed)
        is ConnectionState.PermissionDenied -> Triple("Permissions Required", "Grant Permissions", MacRed)
        is ConnectionState.Error -> Triple("Connection Issue", "Connect", MacRed)
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 6.dp, vertical = 3.dp)
            .clip(BadgeShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 7.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(dotColor)
                )
                Text(
                    text = statusText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Text(
                text = actionText,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                color = MacBlueAccent,
                maxLines = 1
            )
        }
    }
}

private fun getSafeDeviceName(device: BluetoothDevice): String {
    return try {
        device.name?.ifEmpty { "MacBook" } ?: "MacBook"
    } catch (_: SecurityException) {
        "MacBook"
    }
}

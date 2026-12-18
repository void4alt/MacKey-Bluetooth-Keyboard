package com.mackey.app.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.mackey.app.bluetooth.ConnectionState
import com.mackey.app.ui.components.ConnectionBadge
import com.mackey.app.ui.theme.MacAmber
import com.mackey.app.ui.theme.MacBlueAccent
import com.mackey.app.ui.theme.MacGreen
import com.mackey.app.ui.theme.MacRed
import com.mackey.app.viewmodel.KeyboardViewModel
import com.mackey.app.viewmodel.SettingsViewModel

@Composable
fun TextInputScreen(
    keyboardViewModel: KeyboardViewModel,
    settingsViewModel: SettingsViewModel,
    onNavigateToConnection: () -> Unit
) {
    val connectionState by keyboardViewModel.connectionState.collectAsState()
    val isSending by keyboardViewModel.isSendingText.collectAsState()
    val progress by keyboardViewModel.sendProgress.collectAsState()
    val liveTypeDefault by settingsViewModel.liveTypeEnabled.collectAsState()

    var liveTypeEnabled by remember { mutableStateOf(liveTypeDefault) }
    LaunchedEffect(liveTypeDefault) {
        liveTypeEnabled = liveTypeDefault
    }

    var textInput by remember { mutableStateOf("") }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isError by remember { mutableStateOf(false) }

    val (charCount, wordCount) = remember(textInput) {
        val words = if (textInput.isBlank()) 0 else textInput.trim().split(Regex("\\s+")).size
        textInput.length to words
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .imePadding()
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        ConnectionBadge(
            connectionState = connectionState,
            onClick = onNavigateToConnection
        )

        // Title and Live Type toggle
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(
                    text = "Text Input Mode",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = if (liveTypeEnabled) {
                        "Live Type ON: every edit streams straight to your Mac."
                    } else {
                        "Type or paste longer text, then send it directly to your Mac."
                    },
                    fontSize = 12.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Text(
                    text = "Live Type",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (liveTypeEnabled) MacBlueAccent else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Switch(
                    checked = liveTypeEnabled,
                    onCheckedChange = { enabled ->
                        liveTypeEnabled = enabled
                        statusMessage = null
                        isError = false
                    },
                    enabled = !isSending,
                    colors = SwitchDefaults.colors(checkedThumbColor = MacBlueAccent)
                )
            }
        }

        if (liveTypeEnabled && connectionState !is ConnectionState.Connected) {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                colors = CardDefaults.cardColors(containerColor = MacAmber.copy(alpha = 0.15f))
            ) {
                Text(
                    text = "Mac is not connected — keystrokes won't stream until connected.",
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = MacAmber,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                )
            }
        }

        // Multi-line Text Area
        OutlinedTextField(
            value = textInput,
            onValueChange = { newText ->
                if (liveTypeEnabled) {
                    if (connectionState is ConnectionState.Connected) {
                        keyboardViewModel.sendLiveTextDiff(textInput, newText)
                        statusMessage = null
                        isError = false
                    } else {
                        statusMessage = "Cannot stream: Mac is not connected."
                        isError = true
                    }
                } else {
                    statusMessage = null
                    isError = false
                }
                textInput = newText
            },
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            placeholder = {
                Text(
                    text = if (liveTypeEnabled) {
                        "Start typing — keystrokes appear live on your Mac…"
                    } else {
                        "Type or paste text here… (e.g. paragraphs, URLs, code snippets, notes)"
                    },
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            shape = RoundedCornerShape(10.dp),
            keyboardOptions = if (liveTypeEnabled) {
                KeyboardOptions(autoCorrect = false, keyboardType = KeyboardType.Ascii)
            } else {
                KeyboardOptions.Default
            },
            enabled = !isSending
        )

        // Character counter and Clear button
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "$charCount characters • $wordCount words",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (textInput.isNotEmpty() && !isSending) {
                OutlinedButton(
                    onClick = {
                        // Clear local box only without sending backspaces to Mac
                        textInput = ""
                        statusMessage = null
                        isError = false
                    },
                    modifier = Modifier.height(30.dp),
                    shape = RoundedCornerShape(6.dp)
                ) {
                    Text("Clear", fontSize = 11.sp)
                }
            }
        }

        // Progress Indicator while sending
        if (isSending) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                LinearProgressIndicator(
                    progress = { progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp)),
                    color = MacBlueAccent
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = "Streaming to Mac: ${(progress * 100).toInt()}%",
                        fontSize = 11.sp,
                        color = MacBlueAccent
                    )
                    OutlinedButton(
                        onClick = { keyboardViewModel.cancelTextStream() },
                        modifier = Modifier.height(28.dp),
                        shape = RoundedCornerShape(6.dp)
                    ) {
                        Text("Cancel", fontSize = 11.sp)
                    }
                }
            }
        }

        if (statusMessage != null) {
            Text(
                text = statusMessage ?: "",
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
                color = if (isError) MacRed else MacGreen
            )
        }

        // Send Button (Batch mode when Live Type is OFF)
        if (!liveTypeEnabled) {
            Button(
                onClick = {
                    if (connectionState !is ConnectionState.Connected) {
                        statusMessage = "Cannot send: Mac is not connected."
                        isError = true
                        return@Button
                    }

                    keyboardViewModel.sendBatchText(textInput) { success ->
                        if (success) {
                            statusMessage = "Sent successfully to your Mac!"
                            isError = false
                        } else {
                            statusMessage = "Transmission interrupted."
                            isError = true
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp),
                shape = RoundedCornerShape(10.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MacBlueAccent),
                enabled = textInput.isNotEmpty() && !isSending
            ) {
                Text(
                    text = if (isSending) "Sending to Mac…" else "Send to Mac ⏎",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
        }

        // Zero-storage privacy guarantee notice
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(8.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Text(
                text = "Privacy Protected: Typed text is never saved to disk or logged. Keystrokes are converted in memory and transmitted directly over Bluetooth.",
                fontSize = 10.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(8.dp)
            )
        }

        Spacer(modifier = Modifier.height(4.dp))
    }
}


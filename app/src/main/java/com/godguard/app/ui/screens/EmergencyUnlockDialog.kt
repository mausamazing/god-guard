package com.godguard.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.godguard.app.engine.EmergencyUnlockState
import com.godguard.app.engine.EmergencyUnlockStateMachine
import com.godguard.app.security.HashedSecret

@Composable
fun EmergencyUnlockDialog(
    friendPinHash: HashedSecret?,
    onDismiss: () -> Unit,
    onUnlocked: () -> Unit
) {
    val machine = remember(friendPinHash) {
        EmergencyUnlockStateMachine(enabled = true, friendPinHash = friendPinHash)
    }
    var stage by remember { mutableStateOf(machine.state) }
    var typedPhrase by remember { mutableStateOf("") }
    var typedPin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                when (stage) {
                    is EmergencyUnlockState.Stage1Phrase -> "Stage 1 of 2: Type Carefully"
                    EmergencyUnlockState.Stage2FriendPin -> "Stage 2 of 2: Friend PIN"
                    else -> "Emergency Unlock"
                }
            )
        },
        text = {
            Column(modifier = Modifier.fillMaxWidth()) {
                when (val s = stage) {
                    is EmergencyUnlockState.Stage1Phrase -> {
                        Text(
                            "Type the paragraph below word-for-word (paste & autocorrect off):",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            s.phrase,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = typedPhrase,
                            onValueChange = {
                                // Discourage bulk paste: accept only small incremental typing deltas
                                if (it.length - typedPhrase.length <= 3) {
                                    typedPhrase = it
                                    error = null
                                }
                            },
                            label = { Text("Exact phrase (${typedPhrase.length}/${s.phrase.length})") },
                            modifier = Modifier.fillMaxWidth(),
                            minLines = 4,
                            keyboardOptions = KeyboardOptions(
                                capitalization = KeyboardCapitalization.None,
                                autoCorrect = false,
                                keyboardType = KeyboardType.Ascii
                            )
                        )
                    }
                    EmergencyUnlockState.Stage2FriendPin -> {
                        Text(
                            "Pass your phone to your friend to enter the accountability PIN.",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Spacer(Modifier.height(10.dp))
                        OutlinedTextField(
                            value = typedPin,
                            onValueChange = {
                                typedPin = it
                                error = null
                            },
                            label = { Text("Friend PIN") },
                            visualTransformation = PasswordVisualTransformation(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                    }
                    else -> {
                        Text("Emergency unlock is not enabled.")
                    }
                }
                if (error != null) {
                    Spacer(Modifier.height(6.dp))
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            when (stage) {
                is EmergencyUnlockState.Stage1Phrase -> Button(onClick = {
                    if (machine.submitPhrase(typedPhrase)) {
                        stage = machine.state
                        error = null
                    } else {
                        error = "Phrase does not match character-for-character yet."
                    }
                }) { Text("Continue") }
                EmergencyUnlockState.Stage2FriendPin -> Button(onClick = {
                    if (machine.submitPin(typedPin)) {
                        onUnlocked()
                    } else {
                        error = "Incorrect Friend PIN."
                    }
                }) { Text("Unlock") }
                else -> Button(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

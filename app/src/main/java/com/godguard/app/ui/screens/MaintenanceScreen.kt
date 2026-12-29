package com.godguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.godguard.app.engine.MaintenanceAuthResult
import com.godguard.app.model.DeviceRole
import com.godguard.app.ui.components.SectionHeader
import com.godguard.app.ui.viewmodel.MainViewModel

@Composable
fun MaintenanceScreen(viewModel: MainViewModel) {
    val role by viewModel.deviceRole.collectAsState()
    val friendEnabled by viewModel.friendEnabled.collectAsState()
    val maintenance by viewModel.maintenanceWindow.collectAsState()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(maintenance.active, maintenance.expiresAtMillis) {
        while (maintenance.active && System.currentTimeMillis() < maintenance.expiresAtMillis) {
            delay(1_000L)
            now = System.currentTimeMillis()
        }
        now = System.currentTimeMillis()
    }
    val isMaintNow = maintenance.isCurrentlyActive(now)

    var disableInput by remember { mutableStateOf("") }
    var disableFeedback by remember { mutableStateOf<String?>(null) }

    var newPin by remember { mutableStateOf("") }
    var newLocalDisable by remember { mutableStateOf("") }
    var newGodPass by remember { mutableStateOf("") }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Guard & Maintenance", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        SectionHeader("Disable God Guard (15-Min Maintenance)")
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (role == DeviceRole.MANAGED) {
                        "Enter today's online disabling password from your admin. If there is no internet connection, use the offline emergency God Password (admin will be notified)."
                    } else {
                        "Enter your disabling password (or offline God Password) to open a 15-minute window to update, adjust, or uninstall God Guard."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (isMaintNow) {
                    Text("Maintenance Window is currently OPEN.", color = MaterialTheme.colorScheme.tertiary, fontWeight = FontWeight.Bold)
                    Button(onClick = { viewModel.relockMaintenanceNow() }, modifier = Modifier.fillMaxWidth()) {
                        Text("Re-lock Immediately")
                    }
                } else {
                    OutlinedTextField(
                        value = disableInput,
                        onValueChange = { disableInput = it; disableFeedback = null },
                        label = { Text("Disabling Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = {
                            viewModel.attemptMaintenanceUnlock(disableInput) { res ->
                                disableFeedback = when (res) {
                                    is MaintenanceAuthResult.Unlocked -> "Unlocked for 15 minutes."
                                    is MaintenanceAuthResult.Denied -> res.message
                                }
                                disableInput = ""
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Unlock Maintenance Window") }
                    disableFeedback?.let {
                        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
            }
        }

        if (role != DeviceRole.MANAGED) {
            SectionHeader("Friend Accountability (OFF by default)")
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Enable Emergency 2-Stage Unlock", fontWeight = FontWeight.Medium)
                            Text(
                                "Default is Zero Early Exit. When ON: 1-minute phrase typing → Friend PIN.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = friendEnabled,
                            onCheckedChange = { enable ->
                                viewModel.updateFriendAccountability(enable, newPin.ifBlank { null })
                            }
                        )
                    }
                    OutlinedTextField(
                        value = newPin,
                        onValueChange = { newPin = it.filter(Char::isDigit).take(6) },
                        label = { Text("Set Friend PIN (4–6 digits)") },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedButton(
                        enabled = newPin.length >= 4,
                        onClick = {
                            viewModel.updateFriendAccountability(true, newPin)
                            newPin = ""
                        }
                    ) { Text("Save Friend PIN & Enable") }
                }
            }

            SectionHeader("Local Password Settings")
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newLocalDisable,
                        onValueChange = { newLocalDisable = it },
                        label = { Text("Set/Rotate Local Disabling Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedButton(onClick = {
                        viewModel.setLocalDisablePassword(newLocalDisable)
                        newLocalDisable = ""
                    }) { Text("Save Disabling Password") }

                    OutlinedTextField(
                        value = newGodPass,
                        onValueChange = { newGodPass = it },
                        label = { Text("Rotate Offline God Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedButton(onClick = {
                        viewModel.setLocalGodPassword(newGodPass)
                        newGodPass = ""
                    }) { Text("Save God Password") }
                }
            }
        }

        SectionHeader("App Updates")
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Row(
                modifier = Modifier.fillMaxWidth().padding(14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Version ${com.godguard.app.BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Medium)
                    Text("Build ${com.godguard.app.BuildConfig.VERSION_CODE}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                val updateChecking by viewModel.updateChecking.collectAsState()
                val availableUpdate by viewModel.availableUpdate.collectAsState()
                if (availableUpdate != null) {
                    Button(onClick = { viewModel.downloadAndInstallUpdate() }) {
                        Text("Update Now")
                    }
                } else {
                    OutlinedButton(
                        enabled = !updateChecking,
                        onClick = { viewModel.checkForUpdates(silent = false) }
                    ) {
                        Text(if (updateChecking) "Checking..." else "Check Now")
                    }
                }
            }
        }
    }
}

package com.godguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import android.Manifest
import android.os.Build
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.godguard.app.system.PermissionInspector
import com.godguard.app.ui.components.SectionHeader
import com.godguard.app.ui.components.StatusPill
import com.godguard.app.ui.viewmodel.MainViewModel

@Composable
fun SetupScreen(viewModel: MainViewModel) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val health by viewModel.health.collectAsState()
    var showManagedLogin by remember { mutableStateOf(false) }
    var adminEmail by remember { mutableStateOf("") }
    var adminPassword by remember { mutableStateOf("") }
    var deviceName by remember { mutableStateOf("Redmi 8") }
    var bindError by remember { mutableStateOf<String?>(null) }
    var binding by remember { mutableStateOf(false) }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refreshDeviceState()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Welcome to God Guard", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Enable the permissions below once to start study lockdowns and daily limits.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        PermissionRow("Accessibility Service", "Core app & anti-tamper guard", health.accessibility) {
            runCatching { context.startActivity(PermissionInspector.accessibilityIntent()) }
        }
        PermissionRow("Usage Access", "Tracks daily app time", health.usageStats) {
            runCatching { context.startActivity(PermissionInspector.usageAccessIntent()) }
        }
        PermissionRow("Display Over Other Apps", "Shows focus block screen", health.overlay) {
            runCatching { context.startActivity(PermissionInspector.overlayIntent(context)) }
        }
        PermissionRow("Device Admin", "Prevents accidental uninstall", health.deviceAdmin) {
            runCatching { context.startActivity(PermissionInspector.deviceAdminIntent(context)) }
        }
        PermissionRow("Unrestricted Battery", "Keeps background guard reliable", health.ignoreBatteryOpt) {
            runCatching { context.startActivity(PermissionInspector.batteryOptIntent(context)) }
        }

        if (health.adbSelfHeal) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("ADB Self-Heal", fontWeight = FontWeight.Medium)
                    StatusPill("Active", true)
                }
            }
        }

        if (PermissionInspector.isXiaomiOrRedmi()) {
            SectionHeader("Redmi / MIUI Keep-Alive Steps")
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Turn on Autostart, set Battery Saver to 'No restrictions', and lock God Guard in Recents so MIUI doesn't close it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { runCatching { context.startActivity(PermissionInspector.miuiAutostartIntent(context)) } }) {
                            Text("Autostart")
                        }
                        OutlinedButton(onClick = { runCatching { context.startActivity(PermissionInspector.miuiBatteryIntent(context)) } }) {
                            Text("Battery")
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(4.dp))
        SectionHeader("Choose Device Role")
        Button(
            onClick = {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                }
                viewModel.completeStandardSetup()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("This is my phone (Standard / Admin)")
        }

        OutlinedButton(
            onClick = { showManagedLogin = !showManagedLogin },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text("Set up as Managed Device")
        }

        if (showManagedLogin) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Managed by your accountability partner — allowed apps, daily limits, and focus status are shared and managed here.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!viewModel.remoteSync.isConfigured) {
                        Text(
                            "Cloud Sync is not configured yet. Add app/google-services.json and rebuild to bind a Managed Device.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    } else {
                        OutlinedTextField(
                            value = deviceName,
                            onValueChange = { deviceName = it },
                            label = { Text("Device Label") },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = adminEmail,
                            onValueChange = { adminEmail = it; bindError = null },
                            label = { Text("Admin Email") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        OutlinedTextField(
                            value = adminPassword,
                            onValueChange = { adminPassword = it; bindError = null },
                            label = { Text("Admin Password") },
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )
                        if (bindError != null) {
                            Text(bindError!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(
                            enabled = !binding && adminEmail.isNotBlank() && adminPassword.isNotBlank(),
                            onClick = {
                                binding = true
                                viewModel.bindManagedDevice(adminEmail, adminPassword, deviceName) { res ->
                                    binding = false
                                    if (res.isFailure) bindError = res.exceptionOrNull()?.message ?: "Binding failed."
                                }
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(if (binding) "Connecting..." else "Confirm & Bind Device")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PermissionRow(title: String, subtitle: String, granted: Boolean, onFix: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (granted) {
                StatusPill("On", true)
            } else {
                TextButton(onClick = onFix) { Text("Enable") }
            }
        }
    }
}

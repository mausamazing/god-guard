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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.godguard.app.ui.components.SectionHeader
import com.godguard.app.ui.components.StatusPill
import com.godguard.app.ui.viewmodel.AdminViewModel

@Composable
fun AdminScreen(adminViewModel: AdminViewModel) {
    val isSignedIn by adminViewModel.isSignedIn.collectAsState()
    val devices by adminViewModel.devices.collectAsState()
    val selectedId by adminViewModel.selectedDeviceId.collectAsState()
    val events by adminViewModel.events.collectAsState()
    val requests by adminViewModel.requests.collectAsState()
    val apps by adminViewModel.apps.collectAsState()
    val allowlist by adminViewModel.allowlist.collectAsState()
    val limits by adminViewModel.limits.collectAsState()
    val feedback by adminViewModel.feedback.collectAsState()

    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var newDisablePass by remember { mutableStateOf("") }
    var newGodPass by remember { mutableStateOf("") }
    var customLockMinutes by remember { mutableStateOf("45") }
    var appSearch by remember { mutableStateOf("") }
    var editingLimitApp by remember { mutableStateOf<com.godguard.app.model.AppUsageStat?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Admin Panel", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text(
            "Controls linked Managed Devices (like the Redmi 8). Your S25 Ultra's own locks stay strictly local.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        feedback?.let {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                    TextButton(onClick = { adminViewModel.clearFeedback() }) { Text("OK") }
                }
            }
        }

        if (!adminViewModel.isConfigured) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Cloud Sync: Not configured yet", fontWeight = FontWeight.Bold)
                    Text(
                        "Follow docs/firebase-setup.md to create your free Firebase Spark project, drop google-services.json into app/, and rebuild.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Column
        }

        if (!isSignedIn) {
            Card {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = email,
                        onValueChange = { email = it },
                        label = { Text("Admin Email") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedTextField(
                        value = password,
                        onValueChange = { password = it },
                        label = { Text("Admin Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(
                        onClick = { adminViewModel.signIn(email, password) },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Sign In as Admin") }
                }
            }
            return@Column
        }

        SectionHeader("Managed Devices (${devices.size})") {
            TextButton(onClick = { adminViewModel.signOut() }) { Text("Sign Out") }
        }

        if (devices.isEmpty()) {
            Text("No Managed Devices bound yet. Set up the Redmi 8 using 'Set up as Managed Device'.", style = MaterialTheme.typography.bodySmall)
            return@Column
        }

        devices.forEach { dev ->
            val stale = (System.currentTimeMillis() - dev.lastSeenAtMillis) > 30 * 60_000L
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (dev.deviceId == selectedId) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface
                ),
                onClick = { adminViewModel.selectDevice(dev.deviceId) }
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(dev.displayName, fontWeight = FontWeight.Bold)
                        StatusPill(if (stale) "Offline >30m" else "Online", !stale && dev.health.coreHealthy)
                    }
                    Text("${dev.manufacturer} ${dev.model} • Android ${dev.androidVersion}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill("Access", dev.health.accessibility)
                        StatusPill("Usage", dev.health.usageStats)
                        StatusPill("Admin", dev.health.deviceAdmin)
                    }
                }
            }
        }

        if (selectedId != null) {
            SectionHeader("Remote Lockdown Control")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(15 to "15m", 30 to "30m", 60 to "1h", 120 to "2h", 180 to "3h").forEach { (mins, lbl) ->
                    Button(
                        onClick = { adminViewModel.startRemoteLockdown(mins) },
                        modifier = Modifier.weight(1f),
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 4.dp, vertical = 8.dp)
                    ) { Text(lbl) }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = customLockMinutes,
                    onValueChange = { customLockMinutes = it.filter(Char::isDigit).take(4) },
                    label = { Text("Custom (min)") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(onClick = {
                    val mins = (customLockMinutes.toIntOrNull() ?: 30).coerceIn(1, 1440)
                    adminViewModel.startRemoteLockdown(mins)
                }) { Text("Lock") }
                OutlinedButton(onClick = { adminViewModel.endRemoteLockdown() }) { Text("End") }
            }

            SectionHeader("Disabling & God Password Rotation")
            Card {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newDisablePass,
                        onValueChange = { newDisablePass = it },
                        label = { Text("New Online Disabling Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    Button(onClick = {
                        adminViewModel.rotateDisablePassword(newDisablePass)
                        newDisablePass = ""
                    }, modifier = Modifier.fillMaxWidth()) { Text("Rotate Disabling Password") }

                    OutlinedTextField(
                        value = newGodPass,
                        onValueChange = { newGodPass = it },
                        label = { Text("Rotate Offline God Password") },
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true
                    )
                    OutlinedButton(onClick = {
                        adminViewModel.rotateGodPassword(newGodPass)
                        newGodPass = ""
                    }, modifier = Modifier.fillMaxWidth()) { Text("Update God Password") }
                }
            }

            val pendingRequests = requests.filter { it.status == "PENDING" }
            if (pendingRequests.isNotEmpty()) {
                SectionHeader("Pending Requests (${pendingRequests.size})")
                pendingRequests.forEach { req ->
                    Card {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            val reqTitle = if (req.requestedMinutes != null) {
                                "${req.type}: ${req.appLabel} (${req.requestedMinutes}m)"
                            } else "${req.type}: ${req.appLabel}"
                            Text(reqTitle, fontWeight = FontWeight.Medium)
                            Text(req.reason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { adminViewModel.resolveRequest(req, true) }) { Text("Approve") }
                                OutlinedButton(onClick = { adminViewModel.resolveRequest(req, false) }) { Text("Deny") }
                            }
                        }
                    }
                }
            }

            SectionHeader("Allowed Apps & Limits (${apps.size})")
            OutlinedTextField(
                value = appSearch,
                onValueChange = { appSearch = it },
                label = { Text("Search apps") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            val limitsMap = limits.associateBy { it.packageName }
            val filteredApps = remember(apps, appSearch, allowlist) {
                val base = if (appSearch.isBlank()) apps else apps.filter {
                    it.appLabel.contains(appSearch, ignoreCase = true) ||
                        it.packageName.contains(appSearch, ignoreCase = true)
                }
                base.sortedWith(compareByDescending<com.godguard.app.model.AppUsageStat> { it.packageName in allowlist }
                    .thenBy { it.appLabel.lowercase() })
            }
            filteredApps.forEach { app ->
                val allowed = app.packageName in allowlist
                val limit = limitsMap[app.packageName]
                Card {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(app.appLabel, fontWeight = FontWeight.Medium)
                            Text(
                                "${app.todayMinutes}m today • avg ${app.avgDailyMinutes}m" +
                                    (if (limit != null) " • limit ${limit.limitMinutes}m" else ""),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(onClick = { editingLimitApp = app }) {
                            Text(if (limit != null) "${limit.limitMinutes}m" else "Limit")
                        }
                        Switch(checked = allowed, onCheckedChange = { adminViewModel.toggleRemoteAllowlist(app.packageName, it) })
                    }
                }
            }

            editingLimitApp?.let { app ->
                val existing = limitsMap[app.packageName]
                var minsText by remember(app.packageName) { mutableStateOf((existing?.limitMinutes ?: 30).toString()) }
                AlertDialog(
                    onDismissRequest = { editingLimitApp = null },
                    title = { Text("Remote Limit: ${app.appLabel}") },
                    text = {
                        OutlinedTextField(
                            value = minsText,
                            onValueChange = { minsText = it.filter(Char::isDigit).take(3) },
                            label = { Text("Minutes per day") },
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            singleLine = true
                        )
                    },
                    confirmButton = {
                        Button(onClick = {
                            val mins = (minsText.toIntOrNull() ?: 30).coerceIn(1, 720)
                            adminViewModel.setRemoteLimit(app.packageName, app.appLabel, mins)
                            editingLimitApp = null
                        }) { Text("Save") }
                    },
                    dismissButton = {
                        Row {
                            if (existing != null) {
                                TextButton(onClick = {
                                    adminViewModel.setRemoteLimit(app.packageName, app.appLabel, null)
                                    editingLimitApp = null
                                }) { Text("Remove") }
                            }
                            TextButton(onClick = { editingLimitApp = null }) { Text("Cancel") }
                        }
                    }
                )
            }

            Spacer(Modifier.height(4.dp))
            SectionHeader("Alerts & Event Log")
            events.take(15).forEach { ev ->
                val isCritical = ev.type.name.contains("GOD_PASSWORD") ||
                    ev.type.name.contains("ACCESSIBILITY_DISABLED") ||
                    ev.type.name.contains("CLOCK") ||
                    ev.type.name.contains("EMERGENCY_UNLOCK")
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = if (isCritical) MaterialTheme.colorScheme.errorContainer else MaterialTheme.colorScheme.surface
                    )
                ) {
                    Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                        Text(ev.type.name.replace("_", " "), fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                        Text(ev.detail, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

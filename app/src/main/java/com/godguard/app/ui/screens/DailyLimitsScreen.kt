package com.godguard.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.unit.dp
import com.godguard.app.model.DeviceRole
import com.godguard.app.model.LaunchableApp
import com.godguard.app.ui.components.SectionHeader
import com.godguard.app.ui.viewmodel.MainViewModel

@Composable
fun DailyLimitsScreen(viewModel: MainViewModel) {
    val apps by viewModel.installedApps.collectAsState()
    val limits by viewModel.dailyLimits.collectAsState()
    val todayUsage by viewModel.todayUsage.collectAsState()
    val role by viewModel.deviceRole.collectAsState()

    var editingApp by remember { mutableStateOf<LaunchableApp?>(null) }
    var search by remember { mutableStateOf("") }
    val limitsMap = remember(limits) { limits.associateBy { it.packageName } }
    val filtered = remember(apps, search) {
        if (search.isBlank()) apps else apps.filter { it.label.contains(search, ignoreCase = true) }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Daily Limits", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Tightening applies right away. Increasing or removing a limit takes effect at midnight (or requires admin approval on Managed Devices).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Filter apps") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(6.dp))
            SectionHeader("Apps (${limits.size} limited)")
        }

        items(filtered, key = { it.packageName }) { app ->
            val rule = limitsMap[app.packageName]
            val used = todayUsage[app.packageName] ?: 0
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.label, fontWeight = FontWeight.Medium)
                        val info = if (rule != null) {
                            val pending = when {
                                rule.pendingRemove -> " (removes midnight)"
                                rule.pendingLimitMinutes != null -> " (→ ${rule.pendingLimitMinutes}m midnight)"
                                else -> ""
                            }
                            "Used ${used}m / ${rule.limitMinutes}m$pending"
                        } else {
                            "Used ${used}m today • No limit"
                        }
                        Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    OutlinedButton(onClick = { editingApp = app }) {
                        Text(if (rule != null) "Edit" else "Set")
                    }
                }
            }
        }
    }

    editingApp?.let { app ->
        val existing = limitsMap[app.packageName]
        var minutesText by remember(app.packageName) { mutableStateOf((existing?.limitMinutes ?: 30).toString()) }
        AlertDialog(
            onDismissRequest = { editingApp = null },
            title = { Text("Daily Limit: ${app.label}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = minutesText,
                        onValueChange = { minutesText = it.filter(Char::isDigit) },
                        label = { Text("Minutes per day") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        singleLine = true
                    )
                    if (existing != null && role == DeviceRole.MANAGED) {
                        TextButton(onClick = {
                            val reqMin = (minutesText.toIntOrNull() ?: (existing.limitMinutes + 15)).coerceAtLeast(1)
                            viewModel.submitManagedRequest("EXTRA_TIME", app.packageName, app.label, reqMin, "Need more time")
                            editingApp = null
                        }) { Text("Request extra time from Admin") }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    val mins = (minutesText.toIntOrNull() ?: 30).coerceIn(1, 720)
                    viewModel.editDailyLimit(app.packageName, app.label, mins)
                    editingApp = null
                }) { Text("Save") }
            },
            dismissButton = {
                Row {
                    if (existing != null && role != DeviceRole.MANAGED) {
                        TextButton(onClick = {
                            viewModel.editDailyLimit(app.packageName, app.label, null)
                            editingApp = null
                        }) { Text("Remove") }
                    }
                    TextButton(onClick = { editingApp = null }) { Text("Cancel") }
                }
            }
        )
    }
}

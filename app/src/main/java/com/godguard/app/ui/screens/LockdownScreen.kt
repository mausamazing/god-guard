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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import com.godguard.app.ui.components.SectionHeader
import com.godguard.app.ui.viewmodel.MainViewModel

@Composable
fun LockdownScreen(viewModel: MainViewModel) {
    val apps by viewModel.installedApps.collectAsState()
    val allowlist by viewModel.allowlistPackages.collectAsState()
    val role by viewModel.deviceRole.collectAsState()
    var customMinutes by remember { mutableStateOf("90") }
    var search by remember { mutableStateOf("") }

    val filtered = remember(apps, search) {
        if (search.isBlank()) apps else apps.filter {
            it.label.contains(search, ignoreCase = true) || it.packageName.contains(search, ignoreCase = true)
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item {
            Text("Full Lockdown", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text(
                "Blocks every app except essential phone basics and the allowed study apps below.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = customMinutes,
                    onValueChange = { customMinutes = it.filter(Char::isDigit) },
                    label = { Text("Minutes") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                    singleLine = true
                )
                Button(onClick = {
                    val mins = (customMinutes.toIntOrNull() ?: 60).coerceIn(5, 1440)
                    viewModel.startLockdown(mins)
                }) {
                    Text("Start Lockdown")
                }
            }
            Spacer(Modifier.height(10.dp))
            SectionHeader("Allowed Apps (${allowlist.size})")
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("Filter apps") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
        }

        items(filtered, key = { it.packageName }) { app ->
            val allowed = app.packageName in allowlist
            Card(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(app.label, fontWeight = FontWeight.Medium)
                        Text(app.packageName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (role == DeviceRole.MANAGED && !allowed) {
                        OutlinedButton(onClick = {
                            viewModel.submitManagedRequest("ALLOW_APP", app.packageName, app.label, null, "Need for studying")
                        }) {
                            Text("Request")
                        }
                    } else {
                        Switch(
                            checked = allowed,
                            onCheckedChange = { viewModel.toggleAllowlist(app.packageName, app.label, it) }
                        )
                    }
                }
            }
        }
    }
}

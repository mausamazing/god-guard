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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.godguard.app.model.DeviceRole
import com.godguard.app.system.PermissionInspector
import com.godguard.app.ui.components.SectionHeader
import com.godguard.app.ui.components.StatusPill
import com.godguard.app.ui.components.formatDuration
import com.godguard.app.ui.viewmodel.MainViewModel
import kotlinx.coroutines.delay

@Composable
fun HomeScreen(viewModel: MainViewModel, onOpenLockdown: () -> Unit, onOpenAi: () -> Unit) {
    val context = LocalContext.current
    val health by viewModel.health.collectAsState()
    val lockdown by viewModel.lockdownState.collectAsState()
    val maintenance by viewModel.maintenanceWindow.collectAsState()
    val role by viewModel.deviceRole.collectAsState()
    val limits by viewModel.dailyLimits.collectAsState()
    val events by viewModel.recentEvents.collectAsState()
    val availableUpdate by viewModel.availableUpdate.collectAsState()
    val updateDownloading by viewModel.updateDownloading.collectAsState()
    val updateProgress by viewModel.updateProgress.collectAsState()

    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(lockdown.active, maintenance.active) {
        while (lockdown.active || maintenance.active) {
            delay(1_000L)
            now = System.currentTimeMillis()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("God Guard", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)

        if (role == DeviceRole.MANAGED) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Text(
                    "Managed by your accountability partner — allowed apps, daily limits, and focus status are shared and managed here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(12.dp)
                )
            }
        }

        availableUpdate?.let { release ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Column(modifier = Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Update Available: v${release.versionName}", fontWeight = FontWeight.Bold)
                    if (release.changelog.isNotBlank()) {
                        Text(release.changelog, style = MaterialTheme.typography.bodySmall)
                    }
                    if (updateDownloading) {
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { updateProgress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        Button(onClick = { viewModel.downloadAndInstallUpdate() }) {
                            Text("Update Now")
                        }
                    }
                }
            }
        }

        if (maintenance.isCurrentlyActive(now)) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text("Maintenance Window Open", fontWeight = FontWeight.Bold)
                        Text("Re-arms in ${formatDuration(maintenance.expiresAtMillis - now)}", style = MaterialTheme.typography.bodySmall)
                    }
                    Button(onClick = { viewModel.relockMaintenanceNow() }) { Text("Re-lock Now") }
                }
            }
        }

        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
            Column(modifier = Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Protection Status", fontWeight = FontWeight.SemiBold)
                    StatusPill(if (health.coreHealthy) "Armed" else "Setup Needed", health.coreHealthy)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    StatusPill("Access", health.accessibility)
                    StatusPill("Usage", health.usageStats)
                    StatusPill("Admin", health.deviceAdmin)
                    if (health.adbSelfHeal) StatusPill("ADB Heal", true)
                }
                if (!health.accessibility) {
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(PermissionInspector.accessibilityIntent()) }
                    }) {
                        Text("Turn On Accessibility")
                    }
                }
                if (!health.deviceAdmin) {
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(PermissionInspector.deviceAdminIntent(context)) }
                    }) {
                        Text("Enable Device Admin")
                    }
                }
                if (!health.usageStats) {
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(PermissionInspector.usageAccessIntent()) }
                    }) {
                        Text("Enable Usage Access")
                    }
                }
                if (!health.overlay) {
                    OutlinedButton(onClick = {
                        runCatching { context.startActivity(PermissionInspector.overlayIntent(context)) }
                    }) {
                        Text("Enable Overlay")
                    }
                }
            }
        }

        if (lockdown.active && now < lockdown.endsAtMillis) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(
                    modifier = Modifier.fillMaxWidth().padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("Full Study Lockdown Active", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        formatDuration(lockdown.endsAtMillis - now),
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text("Zero Early Exit active", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        } else {
            SectionHeader("Quick Study Lockdown")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(30 to "30m", 60 to "1h", 120 to "2h", 240 to "4h").forEach { (mins, label) ->
                    Button(
                        onClick = { viewModel.startLockdown(mins) },
                        modifier = Modifier.weight(1f)
                    ) { Text(label) }
                }
            }
            OutlinedButton(onClick = onOpenLockdown, modifier = Modifier.fillMaxWidth()) {
                Text("Customize Lockdown & Allowed Apps")
            }
        }

        SectionHeader("Today's Summary")
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Card(modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Active Limits", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${limits.size}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
            Card(modifier = Modifier.weight(1f)) {
                Column(modifier = Modifier.padding(14.dp)) {
                    Text("Recent Events", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("${events.size}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                }
            }
        }

        OutlinedButton(onClick = onOpenAi, modifier = Modifier.fillMaxWidth()) {
            Text("Get Gemini AI Safe Limits")
        }

        if (events.isNotEmpty()) {
            SectionHeader("Recent Activity")
            events.take(5).forEach { ev ->
                Card(modifier = Modifier.fillMaxWidth(), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Text(ev.type.name.replace("_", " "), style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                        Text(ev.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}

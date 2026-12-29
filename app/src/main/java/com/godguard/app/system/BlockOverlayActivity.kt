package com.godguard.app.system

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.lifecycleScope
import com.godguard.app.GodGuardApp
import com.godguard.app.model.EventType
import com.godguard.app.ui.components.formatDuration
import com.godguard.app.ui.screens.EmergencyUnlockDialog
import com.godguard.app.ui.theme.GodGuardTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BlockOverlayActivity : ComponentActivity() {

    private var reasonState = mutableStateOf("Focus protection active")
    private var modeState = mutableStateOf(MODE_LOCKDOWN)
    private var remainingState = mutableLongStateOf(0L)

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        applyIntent(intent)
    }

    private fun applyIntent(intent: Intent) {
        reasonState.value = intent.getStringExtra(EXTRA_REASON) ?: "Focus protection active"
        modeState.value = intent.getStringExtra(EXTRA_MODE) ?: MODE_LOCKDOWN
        remainingState.longValue = intent.getLongExtra(EXTRA_REMAINING_MILLIS, 0L)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val app = application as GodGuardApp
        applyIntent(intent)

        setContent {
            GodGuardTheme {
                val reason by reasonState
                val mode by modeState
                var remaining by remainingState
                var showEmergency by remember { mutableStateOf(false) }
                var allowlistApps by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
                val friendEnabled = remember {
                    app.securePrefs.friendAccountabilityEnabled && app.securePrefs.friendPinHash != null
                }

                LaunchedEffect(Unit) {
                    val pkgs = app.repository.getAllowlistPackages()
                    allowlistApps = pkgs.map { it to AppCatalog.getAppLabel(this@BlockOverlayActivity, it) }
                }

                LaunchedEffect(mode) {
                    while (remaining > 0L) {
                        delay(1_000L)
                        val endsAt = app.securePrefs.lockdownState.endsAtMillis
                        remaining = (endsAt - System.currentTimeMillis()).coerceAtLeast(0L)
                    }
                }

                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        verticalArrangement = Arrangement.Center,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(64.dp)
                        )
                        Spacer(Modifier.height(16.dp))
                        Text(
                            text = when (mode) {
                                MODE_TAMPER -> "Protection Guarded"
                                MODE_DAILY_LIMIT -> "Daily Limit Reached"
                                else -> "God Guard Active"
                            },
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = reason,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )

                        if (remaining > 0L) {
                            Spacer(Modifier.height(20.dp))
                            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 28.dp, vertical = 14.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    Text("Remaining", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    Text(formatDuration(remaining), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                                }
                            }
                        }

                        Spacer(Modifier.height(24.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            OutlinedButton(onClick = {
                                val dial = Intent(Intent.ACTION_DIAL).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { startActivity(dial) }
                            }) {
                                Icon(Icons.Default.Call, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Calls")
                            }
                            Button(onClick = {
                                val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { startActivity(home) }
                                finish()
                            }) {
                                Text("Go Home")
                            }
                        }

                        if (allowlistApps.isNotEmpty() && mode != MODE_TAMPER) {
                            Spacer(Modifier.height(24.dp))
                            Text("Allowed Study Apps", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            Spacer(Modifier.height(8.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)
                            ) {
                                allowlistApps.take(3).forEach { (pkg, label) ->
                                    OutlinedButton(onClick = {
                                        val launch = packageManager.getLaunchIntentForPackage(pkg)
                                        if (launch != null) {
                                            runCatching { startActivity(launch) }
                                            finish()
                                        }
                                    }) {
                                        Text(label)
                                    }
                                }
                            }
                        }

                        if (friendEnabled && (mode == MODE_LOCKDOWN || mode == MODE_DAILY_LIMIT)) {
                            Spacer(Modifier.height(32.dp))
                            TextButton(onClick = { showEmergency = true }) {
                                Text("Emergency Unlock", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }

                    if (showEmergency) {
                        EmergencyUnlockDialog(
                            friendPinHash = app.securePrefs.friendPinHash,
                            onDismiss = { showEmergency = false },
                            onUnlocked = {
                                showEmergency = false
                                val current = app.securePrefs.lockdownState
                                app.securePrefs.lockdownState = current.copy(active = false)
                                val now = System.currentTimeMillis()
                                app.securePrefs.maintenanceWindow = com.godguard.app.model.MaintenanceWindow(
                                    active = true,
                                    expiresAtMillis = now + 5 * 60_000L,
                                    usedGodPassword = false
                                )
                                lifecycleScope.launch {
                                    val ev = app.repository.recordEvent(EventType.EMERGENCY_UNLOCK_USED, "Two-stage emergency unlock completed")
                                    if (app.securePrefs.deviceRole == com.godguard.app.model.DeviceRole.MANAGED && app.remoteSync.isConfigured) {
                                        app.remoteSync.pushHeartbeatAndEvents(PermissionInspector.inspect(this@BlockOverlayActivity), emptyList(), listOf(ev))
                                    }
                                }
                                finish()
                            }
                        )
                    }
                }
            }
        }
    }

    companion object {
        const val EXTRA_REASON = "reason"
        const val EXTRA_MODE = "mode"
        const val EXTRA_REMAINING_MILLIS = "remaining_millis"
        const val MODE_LOCKDOWN = "lockdown"
        const val MODE_DAILY_LIMIT = "daily_limit"
        const val MODE_TAMPER = "tamper"
    }
}

package com.godguard.app.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.godguard.app.model.DeviceRole
import com.godguard.app.ui.screens.AdminScreen
import com.godguard.app.ui.screens.AiLimitsScreen
import com.godguard.app.ui.screens.DailyLimitsScreen
import com.godguard.app.ui.screens.HomeScreen
import com.godguard.app.ui.screens.LockdownScreen
import com.godguard.app.ui.screens.MaintenanceScreen
import com.godguard.app.ui.screens.SetupScreen
import com.godguard.app.ui.viewmodel.AdminViewModel
import com.godguard.app.ui.viewmodel.MainViewModel

enum class GuardTab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Default.Home),
    LOCKDOWN("Lock", Icons.Default.Lock),
    LIMITS("Limits", Icons.Default.Timer),
    AI("AI", Icons.Default.AutoAwesome),
    GUARD("Guard", Icons.Default.Security),
    ADMIN("Admin", Icons.Default.AdminPanelSettings)
}

@Composable
fun GodGuardRoot(mainViewModel: MainViewModel, adminViewModel: AdminViewModel) {
    val role by mainViewModel.deviceRole.collectAsState()
    val statusMessage by mainViewModel.statusMessage.collectAsState()
    val availableUpdate by mainViewModel.availableUpdate.collectAsState()
    val showUpdatePrompt by mainViewModel.showUpdatePrompt.collectAsState()
    val updateDownloading by mainViewModel.updateDownloading.collectAsState()
    val updateProgress by mainViewModel.updateProgress.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var currentTab by remember { mutableStateOf(GuardTab.HOME) }

    LaunchedEffect(statusMessage) {
        statusMessage?.let {
            snackbarHostState.showSnackbar(it)
            mainViewModel.clearStatusMessage()
        }
    }

    if (showUpdatePrompt && availableUpdate != null) {
        val release = availableUpdate!!
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { if (!updateDownloading) mainViewModel.dismissUpdatePrompt() },
            title = { Text("Update Available: v${release.versionName}") },
            text = {
                androidx.compose.foundation.layout.Column {
                    Text(
                        release.changelog.ifBlank { "A newer version of God Guard is ready to install." }
                    )
                    if (updateDownloading) {
                        androidx.compose.foundation.layout.Spacer(androidx.compose.ui.Modifier.padding(top = 12.dp))
                        androidx.compose.material3.LinearProgressIndicator(
                            progress = { updateProgress },
                            modifier = androidx.compose.ui.Modifier.padding(top = 4.dp)
                        )
                    }
                }
            },
            confirmButton = {
                androidx.compose.material3.Button(
                    enabled = !updateDownloading,
                    onClick = { mainViewModel.downloadAndInstallUpdate() }
                ) {
                    Text(if (updateDownloading) "Downloading..." else "Update Now")
                }
            },
            dismissButton = {
                if (!updateDownloading) {
                    androidx.compose.material3.TextButton(
                        onClick = { mainViewModel.dismissUpdatePrompt() }
                    ) { Text("Later") }
                }
            }
        )
    }

    if (role == DeviceRole.UNSET) {
        Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { padding ->
            androidx.compose.foundation.layout.Box(modifier = Modifier.padding(padding)) {
                SetupScreen(mainViewModel)
            }
        }
        return
    }

    val tabs = if (role == DeviceRole.MANAGED) {
        GuardTab.entries.filter { it != GuardTab.ADMIN }
    } else {
        GuardTab.entries
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = currentTab == tab,
                        onClick = { currentTab = tab },
                        icon = { Icon(tab.icon, contentDescription = tab.label) },
                        label = { Text(tab.label) }
                    )
                }
            }
        }
    ) { padding ->
        androidx.compose.foundation.layout.Box(modifier = Modifier.padding(padding)) {
            when (currentTab) {
                GuardTab.HOME -> HomeScreen(
                    viewModel = mainViewModel,
                    onOpenLockdown = { currentTab = GuardTab.LOCKDOWN },
                    onOpenAi = { currentTab = GuardTab.AI }
                )
                GuardTab.LOCKDOWN -> LockdownScreen(mainViewModel)
                GuardTab.LIMITS -> DailyLimitsScreen(mainViewModel)
                GuardTab.AI -> AiLimitsScreen(mainViewModel)
                GuardTab.GUARD -> MaintenanceScreen(mainViewModel)
                GuardTab.ADMIN -> AdminScreen(adminViewModel)
            }
        }
    }
}

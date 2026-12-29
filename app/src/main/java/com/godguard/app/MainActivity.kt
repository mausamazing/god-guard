package com.godguard.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import com.godguard.app.ui.navigation.GodGuardRoot
import com.godguard.app.ui.theme.GodGuardTheme
import com.godguard.app.ui.viewmodel.AdminViewModel
import com.godguard.app.ui.viewmodel.MainViewModel

class MainActivity : ComponentActivity() {
    private val mainViewModel: MainViewModel by viewModels()
    private val adminViewModel: AdminViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            GodGuardTheme {
                GodGuardRoot(mainViewModel, adminViewModel)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        mainViewModel.refreshDeviceState()
        mainViewModel.checkForUpdatesIfDue()
    }
}

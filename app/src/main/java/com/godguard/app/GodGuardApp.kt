package com.godguard.app

import android.app.Application
import com.godguard.app.data.AllowlistEntity
import com.godguard.app.data.AppRepository
import com.godguard.app.data.GodGuardDatabase
import com.godguard.app.engine.DefaultAllowlist
import com.godguard.app.security.SecurePrefs
import com.godguard.app.sync.FirebaseProvider
import com.godguard.app.sync.RemoteSyncRepository
import com.godguard.app.system.AppCatalog
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class GodGuardApp : Application() {
    lateinit var securePrefs: SecurePrefs
        private set
    lateinit var database: GodGuardDatabase
        private set
    lateinit var repository: AppRepository
        private set
    lateinit var remoteSync: RemoteSyncRepository
        private set

    private val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onCreate() {
        super.onCreate()
        securePrefs = SecurePrefs(this)
        database = GodGuardDatabase.getInstance(this)
        repository = AppRepository(database)
        remoteSync = FirebaseProvider.createSyncRepository(this, repository, securePrefs)

        if (!securePrefs.defaultsSeeded) {
            appScope.launch {
                val installed = AppCatalog.getLaunchableApps(this@GodGuardApp).associateBy { it.packageName }
                val defaults = DefaultAllowlist.S25_STUDY_DEFAULTS.mapNotNull { pkg ->
                    installed[pkg]?.let { AllowlistEntity(pkg, it.label) }
                }
                if (defaults.isNotEmpty()) {
                    repository.replaceAllowlist(defaults)
                }
                securePrefs.defaultsSeeded = true
            }
        }
    }
}

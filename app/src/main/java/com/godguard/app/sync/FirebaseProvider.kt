package com.godguard.app.sync

import android.content.Context
import com.godguard.app.BuildConfig
import com.godguard.app.data.AppRepository
import com.godguard.app.security.SecurePrefs
import com.google.firebase.FirebaseApp

object FirebaseProvider {
    fun createSyncRepository(
        context: Context,
        repository: AppRepository,
        securePrefs: SecurePrefs
    ): RemoteSyncRepository {
        if (!BuildConfig.FIREBASE_CONFIGURED) {
            return NoOpRemoteSyncRepository()
        }
        return runCatching {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                FirebaseRemoteSyncRepository(context, repository, securePrefs)
            } else {
                NoOpRemoteSyncRepository()
            }
        }.getOrDefault(NoOpRemoteSyncRepository())
    }
}

package com.godguard.app.sync

import android.content.Context
import android.util.Log
import com.godguard.app.data.AppRepository
import com.godguard.app.security.SecurePrefs
import com.google.firebase.FirebaseApp

object FirebaseProvider {
    private const val TAG = "FirebaseProvider"

    fun hasGoogleServicesResource(context: Context): Boolean {
        val resId = context.resources.getIdentifier("google_app_id", "string", context.packageName)
        return resId != 0
    }

    fun createSyncRepository(
        context: Context,
        repository: AppRepository,
        securePrefs: SecurePrefs
    ): RemoteSyncRepository {
        if (!hasGoogleServicesResource(context)) {
            Log.w(TAG, "google_app_id resource missing; using NoOpRemoteSyncRepository")
            return NoOpRemoteSyncRepository()
        }
        return try {
            if (FirebaseApp.getApps(context).isEmpty()) {
                FirebaseApp.initializeApp(context)
            }
            if (FirebaseApp.getApps(context).isNotEmpty()) {
                Log.i(TAG, "FirebaseRemoteSyncRepository active")
                FirebaseRemoteSyncRepository(context, repository, securePrefs)
            } else {
                Log.w(TAG, "FirebaseApp.initializeApp returned empty; using NoOpRemoteSyncRepository")
                NoOpRemoteSyncRepository()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to initialize Firebase sync", e)
            NoOpRemoteSyncRepository()
        }
    }
}

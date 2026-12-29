package com.godguard.app.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.godguard.app.GodGuardApp
import com.godguard.app.engine.ClockGuard
import com.godguard.app.model.EventType
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class TimeChangedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext as? GodGuardApp ?: return
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()
        val currentKey = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(nowWall))
        val eval = ClockGuard.evaluate(
            lastWallMillis = app.securePrefs.lastWallMillis,
            lastElapsedMillis = app.securePrefs.lastElapsedMillis,
            lastResetDateKey = app.securePrefs.lastResetDateKey,
            nowWallMillis = nowWall,
            nowElapsedMillis = nowElapsed,
            currentDateKey = currentKey
        )
        if (eval.clockTampered) {
            val pending = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    app.repository.recordEvent(EventType.CLOCK_CHANGED, "System time/timezone changed manually")
                } finally {
                    pending.finish()
                }
            }
        }
    }
}

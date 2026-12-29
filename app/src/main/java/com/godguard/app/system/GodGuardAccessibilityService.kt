package com.godguard.app.system

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.godguard.app.GodGuardApp
import com.godguard.app.engine.BlockDecision
import com.godguard.app.engine.BlockingEngine
import com.godguard.app.engine.BounceDebouncer
import com.godguard.app.engine.ClockGuard
import com.godguard.app.engine.OemFamily
import com.godguard.app.engine.OemTamperRules
import com.godguard.app.engine.WindowSnapshot
import com.godguard.app.model.DeviceRole
import com.godguard.app.model.EventType
import com.godguard.app.sync.HeartbeatSyncWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class GodGuardAccessibilityService : AccessibilityService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val oemRules = OemTamperRules(OemFamily.detect(Build.MANUFACTURER))
    private val debouncer = BounceDebouncer(cooldownMillis = 400L)
    private val dateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

    private var lastCacheRefreshElapsed = 0L
    private var cachedEssential: Set<String> = emptySet()
    private var cachedAllowlist: Set<String> = emptySet()
    private var cachedLimits: Map<String, com.godguard.app.model.DailyLimitRule> = emptyMap()
    private var cachedUsage: Map<String, Int> = emptyMap()

    override fun onServiceConnected() {
        super.onServiceConnected()
        val app = application as? GodGuardApp ?: return
        cachedEssential = AppCatalog.resolveEssentialPackages(this)
        refreshCaches(force = true)
        HeartbeatSyncWorker.schedule(this)
        if (app.securePrefs.deviceRole == DeviceRole.MANAGED) {
            app.remoteSync.startManagedRealtimeSync(scope)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val app = application as? GodGuardApp ?: return
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()

        // Run periodic cache refresh + clock spoof check
        if (nowElapsed - lastCacheRefreshElapsed > 5_000L) {
            refreshCaches(force = false)
            checkClockRollover(app, nowWall, nowElapsed)
        }

        val maintenance = app.securePrefs.maintenanceWindow
        val maintenanceActive = maintenance.isCurrentlyActive(nowWall)
        if (maintenance.active && !maintenanceActive) {
            app.securePrefs.maintenanceWindow = maintenance.copy(active = false)
        }
        if (maintenanceActive) return

        // Expire completed lockdown cleanly
        var lockdown = app.securePrefs.lockdownState
        if (lockdown.active && nowWall >= lockdown.endsAtMillis) {
            lockdown = lockdown.copy(active = false)
            app.securePrefs.lockdownState = lockdown
            scope.launch { app.repository.recordEvent(EventType.LOCKDOWN_ENDED, "Lockdown finished normally") }
        }

        val anyLimitExhausted = cachedLimits.values.any { rule ->
            (cachedUsage[rule.packageName] ?: 0) >= rule.limitMinutes
        }
        val tierBActive = lockdown.active || anyLimitExhausted

        // 1. Check OEM Anti-Tamper Rules
        val cls = event.className?.toString().orEmpty()
        val visibleTexts = collectVisibleTexts(rootInActiveWindow, limit = 80)
        val tamperDecision = oemRules.evaluate(
            snapshot = WindowSnapshot(packageName = pkg, className = cls, visibleTexts = visibleTexts),
            tierBActive = tierBActive,
            maintenanceActive = false
        )
        if (tamperDecision is com.godguard.app.engine.TamperDecision.Block) {
            if (debouncer.shouldTrigger("tamper:$pkg:$cls", nowElapsed)) {
                scope.launch {
                    app.repository.recordEvent(EventType.SETTINGS_TAMPER_BLOCKED, "${tamperDecision.tier}: ${tamperDecision.reason} ($pkg)")
                }
                bounceOut(
                    reason = tamperDecision.reason,
                    mode = BlockOverlayActivity.MODE_TAMPER,
                    remainingMillis = if (lockdown.active) lockdown.endsAtMillis - nowWall else 0L
                )
            }
            return
        }

        // 2. Check Full Lockdown & Daily Limit Blocking
        if (cachedEssential.isEmpty()) {
            cachedEssential = AppCatalog.resolveEssentialPackages(this)
        }
        val decision = BlockingEngine.evaluate(
            packageName = pkg,
            essentialPackages = cachedEssential,
            userAllowlist = cachedAllowlist,
            dailyLimits = cachedLimits,
            todayUsageMinutes = cachedUsage,
            lockdownState = lockdown,
            maintenance = maintenance,
            nowWallMillis = nowWall
        )
        when (decision) {
            BlockDecision.Allow -> Unit
            is BlockDecision.BlockLockdown -> {
                if (debouncer.shouldTrigger("block:$pkg", nowElapsed)) {
                    bounceOut(
                        reason = "Study Lockdown active",
                        mode = BlockOverlayActivity.MODE_LOCKDOWN,
                        remainingMillis = decision.remainingMillis
                    )
                }
            }
            is BlockDecision.BlockDailyLimit -> {
                if (debouncer.shouldTrigger("limit:$pkg", nowElapsed)) {
                    scope.launch {
                        app.repository.recordEvent(EventType.LIMIT_REACHED, "${decision.appLabel} reached ${decision.limitMinutes} min limit")
                    }
                    bounceOut(
                        reason = "${decision.appLabel} daily limit (${decision.limitMinutes} min) reached — resets at 12:00 AM",
                        mode = BlockOverlayActivity.MODE_DAILY_LIMIT,
                        remainingMillis = 0L
                    )
                }
            }
        }
    }

    private fun bounceOut(reason: String, mode: String, remainingMillis: Long) {
        performGlobalAction(GLOBAL_ACTION_HOME)
        val intent = Intent(this, BlockOverlayActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            putExtra(BlockOverlayActivity.EXTRA_REASON, reason)
            putExtra(BlockOverlayActivity.EXTRA_MODE, mode)
            putExtra(BlockOverlayActivity.EXTRA_REMAINING_MILLIS, remainingMillis)
        }
        runCatching { startActivity(intent) }
    }

    private fun refreshCaches(force: Boolean) {
        lastCacheRefreshElapsed = SystemClock.elapsedRealtime()
        val app = application as? GodGuardApp ?: return
        scope.launch {
            runCatching {
                cachedAllowlist = app.repository.getAllowlistPackages()
                cachedLimits = app.repository.getDailyLimitsMap()
                cachedUsage = UsageTracker.getTodayUsageMinutes(this@GodGuardAccessibilityService)
                if (force) {
                    cachedEssential = AppCatalog.resolveEssentialPackages(this@GodGuardAccessibilityService)
                }
            }
        }
    }

    private fun checkClockRollover(app: GodGuardApp, nowWall: Long, nowElapsed: Long) {
        val currentKey = dateFormat.format(Date(nowWall))
        val eval = ClockGuard.evaluate(
            lastWallMillis = app.securePrefs.lastWallMillis,
            lastElapsedMillis = app.securePrefs.lastElapsedMillis,
            lastResetDateKey = app.securePrefs.lastResetDateKey,
            nowWallMillis = nowWall,
            nowElapsedMillis = nowElapsed,
            currentDateKey = currentKey
        )
        if (eval.clockTampered) {
            scope.launch {
                app.repository.recordEvent(EventType.CLOCK_CHANGED, "System clock jump detected")
            }
        } else if (eval.shouldResetDaily) {
            scope.launch { app.repository.applyMidnightRollover() }
            app.securePrefs.lastResetDateKey = currentKey
        }
        if (!eval.clockTampered && app.securePrefs.lastResetDateKey.isBlank()) {
            app.securePrefs.lastResetDateKey = currentKey
        }
        app.securePrefs.lastWallMillis = nowWall
        app.securePrefs.lastElapsedMillis = nowElapsed
    }

    private fun collectVisibleTexts(root: AccessibilityNodeInfo?, limit: Int): List<String> {
        if (root == null) return emptyList()
        val texts = mutableListOf<String>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        while (stack.isNotEmpty() && texts.size < limit) {
            val node = stack.removeLast()
            node.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
            node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
            for (i in 0 until node.childCount) {
                node.getChild(i)?.let { stack.add(it) }
            }
        }
        return texts
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        val app = application as? GodGuardApp
        if (app != null) {
            scope.launch {
                app.repository.recordEvent(EventType.ACCESSIBILITY_DISABLED, "Accessibility service unbound")
                app.remoteSync.pushHeartbeatAndEvents(
                    PermissionInspector.inspect(this@GodGuardAccessibilityService),
                    emptyList(),
                    app.repository.getUnsyncedEvents()
                )
            }
            app.remoteSync.stopManagedRealtimeSync()
            // Optional ADB self-heal (only active on S25 Ultra when WRITE_SECURE_SETTINGS was granted)
            if (!app.securePrefs.maintenanceWindow.isCurrentlyActive(System.currentTimeMillis())) {
                AdbSelfHealWatchdog.ensureAccessibilityEnabled(this)
            }
        }
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

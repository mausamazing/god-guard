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
import com.godguard.app.engine.TamperDecision
import com.godguard.app.engine.WindowSnapshot
import com.godguard.app.model.DailyLimitRule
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

    @Volatile private var lastCacheRefreshElapsed = 0L
    @Volatile private var cachedEssential: Set<String> = emptySet()
    @Volatile private var cachedAllowlist: Set<String> = emptySet()
    @Volatile private var cachedLimits: Map<String, DailyLimitRule> = emptyMap()
    @Volatile private var cachedUsage: Map<String, Int> = emptyMap()
    @Volatile private var cachedLaunchable: Set<String> = emptySet()
    @Volatile private var lastActivityPkg: String = ""
    @Volatile private var lastActivityClass: String = ""

    override fun onServiceConnected() {
        super.onServiceConnected()
        val app = application as? GodGuardApp ?: return
        cachedEssential = AppCatalog.resolveEssentialPackages(this)
        refreshCaches(force = true)
        // Observe allowlist & daily limits atomically so remote changes apply instantly without empty-set races.
        scope.launch {
            app.repository.observeAllowlist().collect { list ->
                cachedAllowlist = list.map { it.packageName }.toSet()
            }
        }
        scope.launch {
            app.repository.observeDailyLimits().collect { list ->
                cachedLimits = list.associateBy { it.packageName }
            }
        }
        HeartbeatSyncWorker.schedule(this)
        if (app.securePrefs.deviceRole == DeviceRole.MANAGED) {
            app.remoteSync.startManagedRealtimeSync(app.appScope)
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (event == null) return
        val pkg = event.packageName?.toString() ?: return
        if (pkg == packageName) return

        val app = application as? GodGuardApp ?: return
        val nowWall = System.currentTimeMillis()
        val nowElapsed = SystemClock.elapsedRealtime()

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

        // Expire completed lockdown cleanly only when wall clock has not been tampered backward/forward
        var lockdown = app.securePrefs.lockdownState
        if (lockdown.active && nowWall >= lockdown.endsAtMillis) {
            val clockCheck = ClockGuard.evaluate(
                lastWallMillis = app.securePrefs.lastWallMillis,
                lastElapsedMillis = app.securePrefs.lastElapsedMillis,
                lastResetDateKey = app.securePrefs.lastResetDateKey,
                nowWallMillis = nowWall,
                nowElapsedMillis = nowElapsed,
                currentDateKey = dateFormat.format(Date(nowWall))
            )
            if (!clockCheck.clockTampered) {
                lockdown = lockdown.copy(active = false)
                app.securePrefs.lockdownState = lockdown
                scope.launch { app.repository.recordEvent(EventType.LOCKDOWN_ENDED, "Lockdown finished normally") }
            }
        }

        val anyLimitExhausted = cachedLimits.values.any { rule ->
            (cachedUsage[rule.packageName] ?: 0) >= rule.limitMinutes
        }
        val tierBActive = lockdown.active || anyLimitExhausted

        // 1. Check OEM Anti-Tamper Rules safely
        val rootNode = runCatching { rootInActiveWindow }.getOrNull()
        val activePkg = runCatching { rootNode?.packageName?.toString() }.getOrNull()
        val eventCls = event.className?.toString().orEmpty()
        if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && eventCls.isNotBlank()) {
            lastActivityPkg = pkg
            lastActivityClass = eventCls
        }
        // On TYPE_WINDOW_CONTENT_CHANGED, Android reports widget class names; prefer the active Activity class for that package.
        val effectiveCls = if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED || lastActivityPkg != pkg) {
            eventCls
        } else {
            lastActivityClass.ifBlank { eventCls }
        }
        val visibleTexts = collectVisibleTextsSafe(rootNode, maxNodes = 120, maxTexts = 80)
        val tamperDecision = oemRules.evaluate(
            snapshot = WindowSnapshot(packageName = pkg, className = effectiveCls, visibleTexts = visibleTexts),
            tierBActive = tierBActive,
            maintenanceActive = false,
            deviceAdminEnabled = PermissionInspector.isDeviceAdminEnabled(this)
        )
        when (tamperDecision) {
            is TamperDecision.Block -> {
                if (debouncer.shouldTrigger("tamper:$pkg", nowElapsed)) {
                    scope.launch {
                        app.repository.recordEvent(EventType.SETTINGS_TAMPER_BLOCKED, "${tamperDecision.tier}: ${tamperDecision.reason} ($pkg)")
                    }
                    bounceOut(
                        reason = tamperDecision.reason,
                        mode = BlockOverlayActivity.MODE_TAMPER,
                        remainingMillis = if (lockdown.active) (lockdown.endsAtMillis - nowWall).coerceAtLeast(0L) else 0L
                    )
                }
                return
            }
            TamperDecision.AllowSafeSettings -> {
                // Explicitly let Tier C safe Settings (Wi-Fi/Bluetooth/Display/Sound) bypass Full Lockdown
                return
            }
            TamperDecision.Allow -> Unit
        }

        // Only evaluate app-blocking for foreground window transitions or matching active window
        val isWindowChange = event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
        if (!isWindowChange && activePkg != null && activePkg != pkg) return

        // Avoid kicking users out of an allowed foreground app (e.g. YouTube) due to non-launchable ad/system/MIUI overlays
        if (BlockingEngine.shouldIgnoreBackgroundOverlayEvent(
                eventPackage = pkg,
                activeWindowPackage = activePkg,
                essentialPackages = cachedEssential,
                userAllowlist = cachedAllowlist,
                launchableApps = cachedLaunchable
            )
        ) {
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
                    android.util.Log.i("GodGuard", "Lockdown blocked pkg=$pkg active=$activePkg")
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
                if (force || cachedLaunchable.isEmpty()) {
                    cachedEssential = AppCatalog.resolveEssentialPackages(this@GodGuardAccessibilityService)
                    cachedLaunchable = AppCatalog.getLaunchableApps(this@GodGuardAccessibilityService)
                        .map { it.packageName }.toSet()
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
            // Do NOT overwrite lastWallMillis/lastElapsedMillis while clock is tampered so spoofed jump stays blocked!
            if (debouncer.shouldTrigger("clock_tamper", nowElapsed)) {
                scope.launch {
                    app.repository.recordEvent(EventType.CLOCK_CHANGED, "System clock jump detected")
                }
            }
            return
        }
        if (eval.shouldResetDaily) {
            scope.launch { app.repository.applyMidnightRollover() }
            app.securePrefs.lastResetDateKey = currentKey
        }
        if (app.securePrefs.lastResetDateKey.isBlank()) {
            app.securePrefs.lastResetDateKey = currentKey
        }
        app.securePrefs.lastWallMillis = nowWall
        app.securePrefs.lastElapsedMillis = nowElapsed
    }

    private fun collectVisibleTextsSafe(root: AccessibilityNodeInfo?, maxNodes: Int, maxTexts: Int): List<String> {
        if (root == null) return emptyList()
        val texts = mutableListOf<String>()
        val stack = ArrayDeque<AccessibilityNodeInfo>()
        stack.add(root)
        var visited = 0
        while (stack.isNotEmpty() && visited < maxNodes && texts.size < maxTexts) {
            val node = stack.removeLast()
            visited++
            runCatching {
                node.text?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
                node.contentDescription?.toString()?.takeIf { it.isNotBlank() }?.let { texts.add(it) }
                val count = node.childCount
                for (i in 0 until count) {
                    node.getChild(i)?.let { stack.add(it) }
                }
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU && node !== root) {
                @Suppress("DEPRECATION")
                runCatching { node.recycle() }
            }
        }
        return texts
    }

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: Intent?): Boolean {
        val app = application as? GodGuardApp
        if (app != null) {
            // Use app.appScope (not service scope) so onDestroy() never cancels the alert upload!
            val healthSnapshot = PermissionInspector.inspect(this@GodGuardAccessibilityService)
            app.appScope.launch {
                app.repository.recordEvent(EventType.ACCESSIBILITY_DISABLED, "Accessibility service unbound")
                app.remoteSync.pushHeartbeatAndEvents(
                    healthSnapshot,
                    emptyList(),
                    app.repository.getUnsyncedEvents()
                )
            }
            app.remoteSync.stopManagedRealtimeSync()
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

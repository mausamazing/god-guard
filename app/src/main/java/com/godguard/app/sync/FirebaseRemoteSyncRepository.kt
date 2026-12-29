package com.godguard.app.sync

import android.content.Context
import android.os.Build
import com.godguard.app.data.AllowlistEntity
import com.godguard.app.data.AppRepository
import com.godguard.app.engine.FetchResult
import com.godguard.app.model.AppUsageStat
import com.godguard.app.model.DailyLimitRule
import com.godguard.app.model.DeviceRole
import com.godguard.app.model.EventType
import com.godguard.app.model.LockdownState
import com.godguard.app.model.ProtectionHealth
import com.godguard.app.model.RemoteRequest
import com.godguard.app.model.TamperEvent
import com.godguard.app.security.HashedSecret
import com.godguard.app.security.SecurePrefs
import com.godguard.app.system.AppCatalog
import com.godguard.app.system.PermissionInspector
import com.godguard.app.system.UsageTracker
import com.google.firebase.FirebaseApp
import com.google.firebase.FirebaseOptions
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.ListenerRegistration
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.Source
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.UUID

class FirebaseRemoteSyncRepository(
    private val context: Context,
    private val repository: AppRepository,
    private val securePrefs: SecurePrefs
) : RemoteSyncRepository {

    private val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    private val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    private val listeners = mutableListOf<ListenerRegistration>()
    private val processedCommandIds = mutableSetOf<String>()
    private val json = Json { ignoreUnknownKeys = true }

    override val isConfigured: Boolean = true
    override val isAdminSignedIn: Boolean
        get() = auth.currentUser != null && !auth.currentUser!!.isAnonymous

    override suspend fun signInAdmin(email: String, password: String): Result<String> = runCatching {
        val result = auth.signInWithEmailAndPassword(email.trim(), password).await()
        val uid = result.user?.uid ?: throw IllegalStateException("Admin sign-in returned no user.")
        securePrefs.adminUid = uid
        uid
    }

    override fun signOutAdmin() {
        auth.signOut()
    }

    override suspend fun bindAsManagedDevice(
        adminEmail: String,
        adminPassword: String,
        displayName: String
    ): Result<Unit> = runCatching {
        // 1. Keep the restricted anonymous deviceUid on the DEFAULT FirebaseApp so Firestore
        //    on this Managed Device is strictly bound to deviceUid forever.
        val deviceUser = auth.signInAnonymously().await().user
            ?: throw IllegalStateException("Could not create anonymous device identity.")
        val deviceUid = deviceUser.uid

        // 2. Temporarily sign into the Admin account on an isolated SECONDARY FirebaseApp
        //    to write the immutable binding + device record, then sign out immediately.
        val adminAppName = "god_guard_admin_bootstrap"
        val existingAdminApp = FirebaseApp.getApps(context).firstOrNull { it.name == adminAppName }
        val defaultOptions = FirebaseApp.getInstance().options
        val adminApp = existingAdminApp ?: FirebaseApp.initializeApp(
            context,
            FirebaseOptions.Builder(defaultOptions).build(),
            adminAppName
        )
        val adminAuth = FirebaseAuth.getInstance(adminApp)
        val adminDb = FirebaseFirestore.getInstance(adminApp)

        try {
            val adminUid = adminAuth.signInWithEmailAndPassword(adminEmail.trim(), adminPassword).await().user?.uid
                ?: throw IllegalStateException("Admin login failed.")
            // Persist deviceId BEFORE writing immutable deviceBindings so retries reuse the same UUID.
            val deviceId = securePrefs.deviceId.ifBlank { UUID.randomUUID().toString() }
            securePrefs.deviceId = deviceId
            securePrefs.adminUid = adminUid

            val health = PermissionInspector.inspect(context)
            val currentAllow = repository.getAllowlistPackages().toList()
            val currentLimits = repository.getDailyLimitsMap().values.map {
                mapOf("packageName" to it.packageName, "appLabel" to it.appLabel, "limitMinutes" to it.limitMinutes)
            }
            val batch = adminDb.batch()
            batch.set(
                adminDb.collection("deviceBindings").document(deviceUid),
                mapOf("adminUid" to adminUid, "deviceId" to deviceId)
            )
            batch.set(
                adminDb.collection("admins").document(adminUid).collection("devices").document(deviceId),
                mapOf(
                    "deviceUid" to deviceUid,
                    "displayName" to displayName.ifBlank { Build.MODEL },
                    "model" to Build.MODEL,
                    "androidVersion" to Build.VERSION.RELEASE,
                    "manufacturer" to Build.MANUFACTURER,
                    "lastSeenAt" to System.currentTimeMillis(),
                    "protectionHealth" to healthToMap(health)
                ),
                SetOptions.merge()
            )
            batch.set(
                adminDb.collection("admins").document(adminUid).collection("devices").document(deviceId)
                    .collection("config").document("current"),
                mapOf(
                    "allowlist" to currentAllow,
                    "dailyLimits" to currentLimits,
                    "updatedAt" to System.currentTimeMillis(),
                    "updatedBy" to "setup"
                ),
                SetOptions.merge()
            )
            batch.commit().await()

            securePrefs.deviceDisplayName = displayName.ifBlank { Build.MODEL }
            securePrefs.deviceRole = DeviceRole.MANAGED
        } finally {
            adminAuth.signOut()
        }
    }

    private fun deviceDocRef(adminUid: String, deviceId: String) =
        db.collection("admins").document(adminUid).collection("devices").document(deviceId)

    private fun commandTarget(): CommandTarget = object : CommandTarget {
        override suspend fun replaceAllowlist(packages: Set<String>) {
            val entities = packages.map { pkg -> AllowlistEntity(pkg, AppCatalog.getAppLabel(context, pkg)) }
            repository.replaceAllowlist(entities)
        }

        override suspend fun replaceDailyLimits(rules: List<DailyLimitRule>) {
            repository.replaceDailyLimits(rules)
        }

        override suspend fun setLockdownState(state: LockdownState) {
            securePrefs.lockdownState = state
            repository.recordEvent(
                if (state.active) EventType.LOCKDOWN_STARTED else EventType.LOCKDOWN_ENDED,
                "Updated remotely by admin"
            )
        }

        override suspend fun setDisablePasswordHash(hash: HashedSecret, version: Int) {
            securePrefs.dynamicDisablePasswordHash = hash
            securePrefs.dynamicDisablePasswordVersion = version
        }

        override suspend fun setGodPasswordHash(hash: HashedSecret) {
            securePrefs.godPasswordHash = hash
        }

        override suspend fun setFriendPin(enabled: Boolean, hash: HashedSecret?) {
            securePrefs.friendAccountabilityEnabled = enabled
            securePrefs.friendPinHash = hash
        }

        override suspend fun requestAppSummaryRefresh() {
            val health = PermissionInspector.inspect(context)
            val apps = UsageTracker.getSevenDayStats(context)
            pushHeartbeatAndEvents(health, apps, repository.getUnsyncedEvents())
        }
    }

    override fun startManagedRealtimeSync(scope: CoroutineScope) {
        stopManagedRealtimeSync()
        val adminUid = securePrefs.adminUid
        val deviceId = securePrefs.deviceId
        if (adminUid.isBlank() || deviceId.isBlank()) return
        val deviceRef = deviceDocRef(adminUid, deviceId)
        val target = commandTarget()

        // Listen for live config changes
        listeners += deviceRef.collection("config").document("current")
            .addSnapshotListener { snap, _ ->
                if (snap == null || !snap.exists()) return@addSnapshotListener
                scope.launch {
                    @Suppress("UNCHECKED_CAST")
                    val allow = (snap.get("allowlist") as? List<String>)?.toSet()
                    if (allow != null) {
                        target.replaceAllowlist(allow)
                    }
                    val dHash = snap.getString("disablePasswordHash")
                    val dSalt = snap.getString("disablePasswordSalt")
                    val dVer = snap.getLong("disablePasswordVersion")?.toInt() ?: 0
                    if (!dHash.isNullOrBlank() && !dSalt.isNullOrBlank()) {
                        target.setDisablePasswordHash(HashedSecret(dHash, dSalt), dVer)
                    }
                    val gHash = snap.getString("godPasswordHash")
                    val gSalt = snap.getString("godPasswordSalt")
                    if (!gHash.isNullOrBlank() && !gSalt.isNullOrBlank()) {
                        target.setGodPasswordHash(HashedSecret(gHash, gSalt))
                    }
                    val fEnabled = snap.getBoolean("friendAccountabilityEnabled")
                    val fHash = snap.getString("friendPinHash")
                    val fSalt = snap.getString("friendPinSalt")
                    if (fEnabled != null) {
                        val pin = if (!fHash.isNullOrBlank() && !fSalt.isNullOrBlank()) HashedSecret(fHash, fSalt) else null
                        target.setFriendPin(fEnabled, pin)
                    }
                    @Suppress("UNCHECKED_CAST")
                    val rawLimits = snap.get("dailyLimits") as? List<Map<String, Any>>
                    if (rawLimits != null) {
                        val parsed = rawLimits.mapNotNull { m ->
                            val pkg = m["packageName"] as? String ?: return@mapNotNull null
                            val lbl = m["appLabel"] as? String ?: pkg
                            val min = (m["limitMinutes"] as? Number)?.toInt() ?: return@mapNotNull null
                            DailyLimitRule(pkg, lbl, min, null, false, "admin")
                        }
                        target.replaceDailyLimits(parsed)
                    }
                }
            }

        // Listen for queued unacknowledged commands (deduped by ID)
        listeners += deviceRef.collection("commands")
            .whereEqualTo("acknowledged", false)
            .addSnapshotListener { query, _ ->
                if (query == null) return@addSnapshotListener
                for (doc in query.documents) {
                    val alreadySeen = synchronized(processedCommandIds) { !processedCommandIds.add(doc.id) }
                    if (alreadySeen) continue
                    val cmd = RemoteCommand(
                        id = doc.id,
                        type = doc.getString("type") ?: continue,
                        payloadJson = doc.getString("payloadJson") ?: "{}",
                        createdAtMillis = doc.getLong("createdAtMillis") ?: 0L
                    )
                    scope.launch {
                        val res = RemoteCommandHandler.apply(cmd, target)
                        runCatching {
                            doc.reference.update(
                                mapOf(
                                    "acknowledged" to true,
                                    "acknowledgedAt" to System.currentTimeMillis(),
                                    "error" to (res.exceptionOrNull()?.message ?: "")
                                )
                            ).await()
                        }.onFailure {
                            synchronized(processedCommandIds) { processedCommandIds.remove(doc.id) }
                        }
                    }
                }
            }
    }

    override fun stopManagedRealtimeSync() {
        listeners.forEach { runCatching { it.remove() } }
        listeners.clear()
    }

    override suspend fun pushHeartbeatAndEvents(
        health: ProtectionHealth,
        apps: List<AppUsageStat>,
        unsyncedEvents: List<TamperEvent>
    ): Result<List<String>> = runCatching {
        val adminUid = securePrefs.adminUid
        val deviceId = securePrefs.deviceId
        if (adminUid.isBlank() || deviceId.isBlank()) return@runCatching emptyList()

        val deviceRef = deviceDocRef(adminUid, deviceId)
        deviceRef.update(
            mapOf(
                "lastSeenAt" to System.currentTimeMillis(),
                "protectionHealth" to healthToMap(health),
                "androidVersion" to Build.VERSION.RELEASE,
                "model" to Build.MODEL,
                "manufacturer" to Build.MANUFACTURER
            )
        ).await()

        if (apps.isNotEmpty()) {
            deviceRef.collection("apps").document("summary")
                .set(
                    mapOf(
                        "updatedAt" to System.currentTimeMillis(),
                        "items" to apps.map {
                            mapOf(
                                "packageName" to it.packageName,
                                "appLabel" to it.appLabel,
                                "todayMinutes" to it.todayMinutes,
                                "avgDailyMinutes" to it.avgDailyMinutes
                            )
                        }
                    )
                ).await()
        }

        val syncedIds = mutableListOf<String>()
        for (ev in unsyncedEvents) {
            try {
                deviceRef.collection("events").document(ev.id)
                    .set(
                        mapOf(
                            "type" to ev.type.name,
                            "detail" to ev.detail,
                            "timestampMillis" to ev.timestampMillis
                        )
                    ).await()
                syncedIds.add(ev.id)
            } catch (e: com.google.firebase.firestore.FirebaseFirestoreException) {
                // Append-only rules deny re-writing an already-uploaded event ID; treat as already synced so queue never stalls!
                if (e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.PERMISSION_DENIED ||
                    e.code == com.google.firebase.firestore.FirebaseFirestoreException.Code.ALREADY_EXISTS
                ) {
                    syncedIds.add(ev.id)
                }
            }
        }
        syncedIds
    }

    override suspend fun pullMissedConfigAndCommands(): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid
        val deviceId = securePrefs.deviceId
        if (adminUid.isBlank() || deviceId.isBlank()) return@runCatching
        val deviceRef = deviceDocRef(adminUid, deviceId)
        val target = commandTarget()

        val snap = deviceRef.collection("config").document("current").get(Source.SERVER).await()
        if (snap.exists()) {
            @Suppress("UNCHECKED_CAST")
            val allow = (snap.get("allowlist") as? List<String>)?.toSet()
            if (allow != null) target.replaceAllowlist(allow)
            val dHash = snap.getString("disablePasswordHash")
            val dSalt = snap.getString("disablePasswordSalt")
            val dVer = snap.getLong("disablePasswordVersion")?.toInt() ?: 0
            if (!dHash.isNullOrBlank() && !dSalt.isNullOrBlank()) {
                target.setDisablePasswordHash(HashedSecret(dHash, dSalt), dVer)
            }
            val gHash = snap.getString("godPasswordHash")
            val gSalt = snap.getString("godPasswordSalt")
            if (!gHash.isNullOrBlank() && !gSalt.isNullOrBlank()) {
                target.setGodPasswordHash(HashedSecret(gHash, gSalt))
            }
            @Suppress("UNCHECKED_CAST")
            val rawLimits = snap.get("dailyLimits") as? List<Map<String, Any>>
            if (rawLimits != null) {
                val parsed = rawLimits.mapNotNull { m ->
                    val pkg = m["packageName"] as? String ?: return@mapNotNull null
                    val lbl = m["appLabel"] as? String ?: pkg
                    val min = (m["limitMinutes"] as? Number)?.toInt() ?: return@mapNotNull null
                    DailyLimitRule(pkg, lbl, min, null, false, "admin")
                }
                target.replaceDailyLimits(parsed)
            }
        }

        val cmds = deviceRef.collection("commands").whereEqualTo("acknowledged", false).get(Source.SERVER).await()
        for (doc in cmds.documents) {
            val alreadySeen = synchronized(processedCommandIds) { !processedCommandIds.add(doc.id) }
            if (alreadySeen) continue
            val cmd = RemoteCommand(
                id = doc.id,
                type = doc.getString("type") ?: continue,
                payloadJson = doc.getString("payloadJson") ?: "{}",
                createdAtMillis = doc.getLong("createdAtMillis") ?: 0L
            )
            val res = RemoteCommandHandler.apply(cmd, target)
            runCatching {
                doc.reference.update(
                    mapOf(
                        "acknowledged" to true,
                        "acknowledgedAt" to System.currentTimeMillis(),
                        "error" to (res.exceptionOrNull()?.message ?: "")
                    )
                ).await()
            }
        }
    }

    override suspend fun fetchOnlineDisablePasswordHash(): FetchResult {
        val adminUid = securePrefs.adminUid
        val deviceId = securePrefs.deviceId
        if (adminUid.isBlank() || deviceId.isBlank()) return FetchResult.NotConfigured
        return try {
            val snap = deviceDocRef(adminUid, deviceId)
                .collection("config").document("current")
                .get(Source.SERVER)
                .await()
            val hash = snap.getString("disablePasswordHash")
            val salt = snap.getString("disablePasswordSalt")
            val version = snap.getLong("disablePasswordVersion")?.toInt() ?: 0
            if (hash.isNullOrBlank() || salt.isNullOrBlank()) {
                FetchResult.NotConfigured
            } else {
                FetchResult.Found(HashedSecret(hash, salt), version)
            }
        } catch (e: Exception) {
            FetchResult.Unreachable(e.message ?: "Network unavailable")
        }
    }

    override suspend fun submitRequest(request: RemoteRequest): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid
        val deviceId = securePrefs.deviceId
        if (adminUid.isBlank() || deviceId.isBlank()) throw IllegalStateException("Device not bound.")
        deviceDocRef(adminUid, deviceId).collection("requests").document(request.id)
            .set(
                mapOf(
                    "type" to request.type,
                    "packageName" to request.packageName,
                    "appLabel" to request.appLabel,
                    "requestedMinutes" to (request.requestedMinutes ?: 0),
                    "reason" to request.reason,
                    "status" to "PENDING",
                    "createdAtMillis" to request.createdAtMillis
                )
            ).await()
    }

    override fun observeManagedDevices(): Flow<List<ManagedDeviceSummary>> = callbackFlow {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (adminUid.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val reg = db.collection("admins").document(adminUid).collection("devices")
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.map { doc ->
                    @Suppress("UNCHECKED_CAST")
                    val h = doc.get("protectionHealth") as? Map<String, Any> ?: emptyMap()
                    ManagedDeviceSummary(
                        deviceId = doc.id,
                        displayName = doc.getString("displayName") ?: doc.id,
                        model = doc.getString("model") ?: "Android",
                        androidVersion = doc.getString("androidVersion") ?: "",
                        manufacturer = doc.getString("manufacturer") ?: "",
                        lastSeenAtMillis = doc.getLong("lastSeenAt") ?: 0L,
                        health = ProtectionHealth(
                            accessibility = h["accessibility"] as? Boolean ?: false,
                            usageStats = h["usageStats"] as? Boolean ?: false,
                            overlay = h["overlay"] as? Boolean ?: false,
                            deviceAdmin = h["deviceAdmin"] as? Boolean ?: false,
                            adbSelfHeal = h["adbSelfHeal"] as? Boolean ?: false,
                            ignoreBatteryOpt = h["ignoreBatteryOpt"] as? Boolean ?: false
                        )
                    )
                }.orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    override fun observeDeviceEvents(deviceId: String): Flow<List<TamperEvent>> = callbackFlow {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (adminUid.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val reg = deviceDocRef(adminUid, deviceId).collection("events")
            .orderBy("timestampMillis", Query.Direction.DESCENDING)
            .limit(50)
            .addSnapshotListener { snap, _ ->
                val events = snap?.documents?.mapNotNull { doc ->
                    val type = runCatching { EventType.valueOf(doc.getString("type").orEmpty()) }.getOrNull() ?: return@mapNotNull null
                    TamperEvent(
                        id = doc.id,
                        type = type,
                        detail = doc.getString("detail").orEmpty(),
                        timestampMillis = doc.getLong("timestampMillis") ?: 0L,
                        synced = true
                    )
                }.orEmpty()
                trySend(events)
            }
        awaitClose { reg.remove() }
    }

    override fun observeDeviceRequests(deviceId: String): Flow<List<RemoteRequest>> = callbackFlow {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (adminUid.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val reg = deviceDocRef(adminUid, deviceId).collection("requests")
            .orderBy("createdAtMillis", Query.Direction.DESCENDING)
            .limit(30)
            .addSnapshotListener { snap, _ ->
                val reqs = snap?.documents?.map { doc ->
                    RemoteRequest(
                        id = doc.id,
                        type = doc.getString("type").orEmpty(),
                        packageName = doc.getString("packageName").orEmpty(),
                        appLabel = doc.getString("appLabel").orEmpty(),
                        requestedMinutes = doc.getLong("requestedMinutes")?.toInt()?.takeIf { it > 0 },
                        reason = doc.getString("reason").orEmpty(),
                        status = doc.getString("status") ?: "PENDING",
                        createdAtMillis = doc.getLong("createdAtMillis") ?: 0L
                    )
                }.orEmpty()
                trySend(reqs)
            }
        awaitClose { reg.remove() }
    }

    override fun observeDeviceApps(deviceId: String): Flow<List<AppUsageStat>> = callbackFlow {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (adminUid.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val reg = deviceDocRef(adminUid, deviceId).collection("apps").document("summary")
            .addSnapshotListener { snap, _ ->
                @Suppress("UNCHECKED_CAST")
                val items = (snap?.get("items") as? List<Map<String, Any>>).orEmpty()
                val stats = items.mapNotNull { m ->
                    val pkg = m["packageName"] as? String ?: return@mapNotNull null
                    AppUsageStat(
                        packageName = pkg,
                        appLabel = m["appLabel"] as? String ?: pkg,
                        todayMinutes = (m["todayMinutes"] as? Number)?.toInt() ?: 0,
                        avgDailyMinutes = (m["avgDailyMinutes"] as? Number)?.toInt() ?: 0
                    )
                }
                trySend(stats)
            }
        awaitClose { reg.remove() }
    }

    override fun observeDeviceAllowlist(deviceId: String): Flow<Set<String>> = callbackFlow {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (adminUid.isBlank()) {
            trySend(emptySet())
            awaitClose { }
            return@callbackFlow
        }
        val reg = deviceDocRef(adminUid, deviceId).collection("config").document("current")
            .addSnapshotListener { snap, _ ->
                @Suppress("UNCHECKED_CAST")
                val list = (snap?.get("allowlist") as? List<String>)?.toSet().orEmpty()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    override fun observeDeviceLimits(deviceId: String): Flow<List<DailyLimitRule>> = callbackFlow {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        if (adminUid.isBlank()) {
            trySend(emptyList())
            awaitClose { }
            return@callbackFlow
        }
        val reg = deviceDocRef(adminUid, deviceId).collection("config").document("current")
            .addSnapshotListener { snap, _ ->
                @Suppress("UNCHECKED_CAST")
                val raw = (snap?.get("dailyLimits") as? List<Map<String, Any>>).orEmpty()
                val list = raw.mapNotNull { m ->
                    val pkg = m["packageName"] as? String ?: return@mapNotNull null
                    val lbl = m["appLabel"] as? String ?: pkg
                    val min = (m["limitMinutes"] as? Number)?.toInt() ?: return@mapNotNull null
                    DailyLimitRule(pkg, lbl, min, null, false, "admin")
                }
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    override suspend fun sendCommand(deviceId: String, type: String, payloadJson: String): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        deviceDocRef(adminUid, deviceId).collection("commands").add(
            mapOf(
                "type" to type,
                "payloadJson" to payloadJson,
                "acknowledged" to false,
                "createdAtMillis" to System.currentTimeMillis()
            )
        ).await()
    }

    override suspend fun updateRemoteAllowlist(deviceId: String, packages: Set<String>): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        deviceDocRef(adminUid, deviceId).collection("config").document("current")
            .set(mapOf("allowlist" to packages.toList(), "updatedAt" to System.currentTimeMillis(), "updatedBy" to "admin"), SetOptions.merge())
            .await()
    }

    override suspend fun updateRemoteDailyLimits(deviceId: String, rules: List<DailyLimitRule>): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        deviceDocRef(adminUid, deviceId).collection("config").document("current")
            .set(
                mapOf(
                    "dailyLimits" to rules.map {
                        mapOf("packageName" to it.packageName, "appLabel" to it.appLabel, "limitMinutes" to it.limitMinutes)
                    },
                    "updatedAt" to System.currentTimeMillis(),
                    "updatedBy" to "admin"
                ),
                SetOptions.merge()
            ).await()
    }

    override suspend fun rotateDisablePassword(deviceId: String, newHash: HashedSecret): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        val configRef = deviceDocRef(adminUid, deviceId).collection("config").document("current")
        val currentVersion = configRef.get().await().getLong("disablePasswordVersion")?.toInt() ?: 0
        val nextVersion = currentVersion + 1
        configRef.set(
            mapOf(
                "disablePasswordHash" to newHash.hashHex,
                "disablePasswordSalt" to newHash.saltHex,
                "disablePasswordVersion" to nextVersion,
                "updatedAt" to System.currentTimeMillis()
            ),
            SetOptions.merge()
        ).await()
    }

    override suspend fun rotateGodPassword(deviceId: String, newHash: HashedSecret): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        val configRef = deviceDocRef(adminUid, deviceId).collection("config").document("current")
        configRef.set(
            mapOf(
                "godPasswordHash" to newHash.hashHex,
                "godPasswordSalt" to newHash.saltHex,
                "updatedAt" to System.currentTimeMillis()
            ),
            SetOptions.merge()
        ).await()
    }

    override suspend fun resolveRequest(deviceId: String, request: RemoteRequest, approved: Boolean): Result<Unit> = runCatching {
        val adminUid = securePrefs.adminUid.ifBlank { auth.currentUser?.uid.orEmpty() }
        val deviceRef = deviceDocRef(adminUid, deviceId)
        if (approved) {
            val configSnap = deviceRef.collection("config").document("current").get().await()
            if (request.type == "ALLOW_APP") {
                @Suppress("UNCHECKED_CAST")
                val allow = (configSnap.get("allowlist") as? List<String>)?.toMutableSet() ?: mutableSetOf()
                allow.add(request.packageName)
                updateRemoteAllowlist(deviceId, allow).getOrThrow()
            } else if (request.type == "EXTRA_TIME" && request.requestedMinutes != null) {
                @Suppress("UNCHECKED_CAST")
                val raw = (configSnap.get("dailyLimits") as? List<Map<String, Any>>).orEmpty()
                var found = false
                val updated = raw.map { m ->
                    val pkg = m["packageName"] as? String ?: ""
                    val lbl = m["appLabel"] as? String ?: pkg
                    val min = (m["limitMinutes"] as? Number)?.toInt() ?: 30
                    if (pkg == request.packageName) {
                        found = true
                        DailyLimitRule(pkg, lbl, request.requestedMinutes, null, false, "admin")
                    } else {
                        DailyLimitRule(pkg, lbl, min, null, false, "admin")
                    }
                }.toMutableList()
                if (!found) {
                    updated.add(DailyLimitRule(request.packageName, request.appLabel, request.requestedMinutes, null, false, "admin"))
                }
                updateRemoteDailyLimits(deviceId, updated).getOrThrow()
            }
        }
        deviceRef.collection("requests").document(request.id)
            .update(mapOf("status" to if (approved) "APPROVED" else "DENIED", "resolvedAt" to System.currentTimeMillis()))
            .await()
    }

    private fun healthToMap(h: ProtectionHealth) = mapOf(
        "accessibility" to h.accessibility,
        "usageStats" to h.usageStats,
        "overlay" to h.overlay,
        "deviceAdmin" to h.deviceAdmin,
        "adbSelfHeal" to h.adbSelfHeal,
        "ignoreBatteryOpt" to h.ignoreBatteryOpt
    )
}

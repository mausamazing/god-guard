# God Guard — Design Specification

**Date:** 2026-12-29  
**Status:** Ready for user approval (builder review completed & incorporated)  
**Target Devices:**
- Primary (Admin): Samsung Galaxy S25 Ultra (`SM-S938B`), Android 17, One UI 9.0 (`2026-12-05`), locked bootloader, unrooted, Knox `0`, Secure Folder active (`User 150`), ADB available over USB.
- Secondary (Managed): Xiaomi Redmi 8, Android 10, MIUI 12.5, no USB debugging / no ADB.

---

## 1. Intent and Why

The user wants **God Guard**, a personal Android study-discipline blocker built to replace YourHour. YourHour failed because it was trivially bypassed via `Quick Panel → Settings → Search "Your Hour" → Clear Data + Force Stop`. The primary goal is making both **Full Lockdown** and **Daily Limits** genuinely hard to bypass during study sessions, while keeping daily phone essentials usable, integrating Gemini AI to recommend "safe daily limits", and giving the user remote visibility and control over their friend's Redmi 8 (as a managed accountability device).

Because Device Owner mode on Samsung requires removing all 17 accounts and permanently losing Secure Folder (and rooting permanently trips Knox), this project intentionally uses standard Android APIs (Option 3) strengthened with modular OEM anti-tamper rules, Device Admin, and an optional one-time ADB permission grant **only** on the S25 Ultra.

---

## 2. Goals, Non-Goals, and Anti-Goals

### Goals
- **Unbypassable-in-practice daily limits and full lockdown** for studying, blocking Settings/Clear Data/Force Stop/Uninstall/Accessibility/Device Admin paths on both Samsung One UI and Xiaomi MIUI.
- **Single APK** working on Android 8.0+ (`minSdk = 26`) through Android 17 (`targetSdk = 34` built with installed SDK 34).
- **Zero Early Exit by default** for active sessions/limits, with an optional **two-stage emergency session override** (1-minute difficult phrase typing → Friend Accountability PIN) that stays **OFF by default**.
- **Two-tier Disabling / Maintenance Password** for legitimately updating, pausing, or uninstalling God Guard: a rotatable **online Admin password** (primary) plus an **offline emergency "God Password"** fallback that logs & notifies the Admin whenever used.
- **Default allowlist preserved during Full Lockdown** on the S25 Ultra: Calling/Dialer/Contacts, Messaging/SMS, Touchify (`com.touchify.tablet`), and Flip (`kr.co.rinasoft.yktime`) — plus dynamic default-dialer/SMS detection for the Redmi 8.
- **Gemini AI Safe Limits:** user enters their own Gemini API key in-app; Gemini reviews aggregated daily app usage and proposes study-safe daily limits with a one-tap accept-and-lock flow.
- **Optional ADB hardening (S25 Ultra only):** `WRITE_SECURE_SETTINGS` enables automatic re-enabling of God Guard's Accessibility Service if turned off; Redmi 8 runs completely without ADB.
- **Remote Admin Panel (Full Remote Control via Firebase Spark):** manage and monitor the Redmi 8 from the S25 Ultra app (view installed/allowlisted apps, daily limits, active lock status, protection health/tamper alerts, approve/deny app or time requests, rotate disabling password, remotely edit allowlists/limits, and start/stop lockdowns).

### Non-Goals
- iOS support or desktop client app.
- True kernel-level or root-level enforcement, or blocking hardware Safe Mode / ADB uninstall from a laptop (OS-level limits without root/Device Owner).
- Blocking inside Samsung Secure Folder (`User 150`) — Secure Folder remains untouched and separate.
- Full web portal in v1 (remote admin lives inside the S25 Ultra God Guard app's Admin tab; web dashboard can be added later against the same Firestore schema).
- Firebase Cloud Functions / Blaze billing plan (stays strictly on the free Spark tier).

### Anti-Goals
- **Covert surveillance / spyware behavior:** must NOT collect or transmit messages, photos, call logs, contacts, browsing history, keystrokes, or location; must NOT hide that remote management is active. On a managed device, display a calm, plain-language notice (*"This device is managed by your accountability partner — they can view and update your allowed apps, daily limits, and focus status."*).
- **Hardcoded Gemini API key or open Firebase rules:** never embed the user's Gemini API key or leave Firestore readable/writable without authentication.
- **Trapping the user without phone basics:** calls, emergency dialer, SMS/OTPs, active launcher, keyboard (IME), and safe basic Settings (Wi-Fi/Bluetooth/Display/Sound) remain usable even during Full Lockdown.
- **Requiring ADB/Developer Options on the Redmi 8** or requiring account/Secure Folder removal on the S25 Ultra.

---

## 3. Constraints

- **Local toolchain (verified):** JDK 17 (`17.0.21.1 LTS`), Android SDK at `%LOCALAPPDATA%\Android\Sdk` with `android-34` and `build-tools 34.0.0`.
- **Android 17 / One UI 9.0 (`SM-S938B`):** must install and run cleanly at `targetSdk = 34`; must preserve Secure Folder (`User 150`) and all 17 existing accounts.
- **Redmi 8 (Android 10 / MIUI 12.5):** low RAM (3–4 GB Snapdragon 439), aggressive MIUI background killer requiring Autostart + Battery "No restrictions" + Recents lock guidance; separate Security Center package (`com.miui.securitycenter`).
- **Firebase setup timing:** the user will create the Firebase project later, guided by instructions. The codebase must compile, install, and run fully offline on the S25 Ultra before `google-services.json` is supplied, and activate cloud sync smoothly once added.
- **Honest OS-level ceiling:** without root or Device Owner, a hardware Safe Mode reboot or computer-initiated `adb uninstall` cannot be blocked by Android APIs. God Guard handles this via prevention, quick-restoration (on ADB-boosted S25 Ultra), and remote tamper/offline alerts (on Managed Device).

---

## 4. Approaches Considered

### Local App Architecture
| Approach | Summary | Trade-offs | Decision |
|---|---|---|---|
| **1. Native Kotlin + Jetpack Compose + Accessibility + Device Admin + Modular OEM Rules** | Single lightweight APK (`minSdk 26`, `targetSdk 34`), `AccessibilityService` anti-tamper engine (One UI + MIUI + AOSP), standard `DeviceAdminReceiver`, optional ADB `WRITE_SECURE_SETTINGS` watchdog, direct Gemini REST call. | Android only; small OEM rule table to maintain. Lightest RAM/battery footprint, survives reboots cleanly, zero companion apps needed on Redmi 8. | **Picked** |
| 2. Approach 1 + Shizuku package suspension | Adds Shizuku shell calls to `pm suspend` blocked apps. | Shizuku dies on reboot and needs Wireless Debugging to restart; fragile on Redmi 8 and easily killed in Developer Options. | Rejected |
| 3. Approach 1 + Local VPN blocker | Adds `VpnService` to cut internet to blocked apps. | Consumes Android's single VPN slot (conflicts with real VPNs/adblockers), extra battery drain on Redmi 8, and Android still allows stopping VPN in Settings. | Rejected |

### Remote Friend Admin Sync
| Approach | Summary | Trade-offs | Decision |
|---|---|---|---|
| 1. Visibility + Alerts only | Managed device pushes allowlist, limits, status, and tamper alerts to Firebase. | Simpler, but admin cannot remotely adjust rules. | Not picked |
| **2. Full Remote Control (Firebase Spark: Firestore + Auth)** | Same device permissions as #1; admin can also approve/edit allowlists, daily limits, requests, disabling password, and start/stop lockdowns from the S25 Ultra Admin tab. | Requires one free Spark Firebase project (`google-services.json` + Email/Password & Anonymous Auth). No laptop server, no billing card, zero extra permissions on Redmi 8. | **Picked** |
| 3. Manual export / WhatsApp | User manually shares status reports. | No real accountability; sneaky edits go unreported. | Rejected |

*(Device Owner / Root ruled out earlier: Device Owner requires removing 17 accounts and losing Secure Folder permanently; root permanently trips Knox on Samsung.)*

---

## 5. System Design

### 5.1 Dual Setup Profiles & Auth Isolation (Single APK)
On first launch, setup offers two calm, plain-language choices:

1. **This is my phone (Standard / Admin — e.g. S25 Ultra):**
   - Its own blocking rules, stats, Gemini key, and Zero Early Exit stay **strictly local-only** (never registered under `/admins/{adminUid}/devices/` so the Admin tab can never be used to bypass its own locks).
   - Optional Admin login (Firebase Email/Password) inside the Admin tab to monitor and manage linked Managed Devices.
   - Guides required permissions: Accessibility Service, Usage Access, Display over other apps, Device Admin, Battery optimization exemption.
   - Detects whether `WRITE_SECURE_SETTINGS` is granted via ADB. If granted, shows **"ADB Self-Heal: Active"**; otherwise skips quietly.

2. **Set up as Managed Device (done by admin ahead of time — e.g. Redmi 8):**
   - Admin signs in **once** during setup using Email/Password (no pairing code for the friend to type).
   - Setup registers the device using a **separate restricted anonymous Firebase Auth UID (`deviceUid`)**:
     1. Temporarily signs into `adminUid`, generates `deviceId = UUID`, signs into a secondary Firebase Auth instance anonymously to obtain `deviceUid`, and writes `/admins/{adminUid}/devices/{deviceId}` with `deviceUid` (plus index `/deviceBindings/{deviceUid} -> { adminUid, deviceId }`).
     2. Immediately signs out of `adminUid` on the Managed Device — only `deviceUid` stays signed in locally!
     3. Firestore Security Rules lock `deviceUid` strictly to **read-only** on `config/current` + `commands` (may only update command ack status) and **write-only** on `status`, `apps/summary`, `events`, and `requests`. A Managed Device can never overwrite rules, rotate passwords, send itself `END_LOCKDOWN`, delete tamper events, or see other devices.
   - Walks through required permissions + MIUI-specific keep-alive steps (**Autostart ON**, **Battery: No restrictions**, **Lock in Recents**) via one-tap Settings intents.
   - Shows a calm, honest banner on the home screen (never alarming jargon): *"Managed by your accountability partner — allowed apps, daily limits, and focus status are shared and managed here."*
   - **Local edits vs Admin-only:**
     - Friend **can** start her own Full Lockdown or **tighten** limits locally (lower minutes / add a limit).
     - **Loosening** limits, removing a limit, or adding an app to the Full Lockdown allowlist cannot be done locally — instead she taps **"Request App / Extra Time"**, which submits a request to the Admin tab's **Approve / Deny** queue.

### 5.2 Core Blocking Engine

1. **Full Lockdown Mode:**
   - Start with duration (e.g., 30 min, 1 hr, 2 hr, 4 hr, custom) or "Until HH:MM".
   - Blocks every launchable app **except**:
     - Essential system allowlist (auto-resolved per device): default dialer, in-call UI (`com.samsung.android.incallui` / `com.android.incallui`), telecom (`com.android.server.telecom*`), default SMS app, Contacts, active launcher, active input method (IME), Emergency dialer, safe basic Settings screens (see §5.4), and God Guard itself.
     - Pre-configured study allowlist on S25 Ultra: **Touchify** (`com.touchify.tablet`), **Flip** (`kr.co.rinasoft.yktime`), plus any extras the user adds before starting. *(User is checking if any additional apps should be added.)*
     - Admin-approved allowlist on Managed Device.
   - While a Full Lockdown is active, **adding** apps to the allowlist is blocked locally (takes effect only after lockdown ends; remote Admin override can update it anytime).

2. **Daily Limits Mode:**
   - Per-app daily time budget in minutes (e.g., YouTube: 30m, Instagram: 15m).
   - Tracks usage combining `UsageStatsManager` daily foreground totals (survives app restarts) with real-time foreground session tracking inside the `AccessibilityService` (instant cutoff the moment budget hits 0; optional subtle warning at 5 min and 1 min left).
   - Resets at **local midnight** (`00:00`); monotonic elapsed-realtime check + `ACTION_TIME_CHANGED` listener detect clock-forward spoofing and log a `CLOCK_CHANGED` tamper event.
   - **Rule-edit lock (Standard phone):** tightening a limit (lower minutes / adding an app) applies **immediately**; loosening a limit (higher minutes / removing a limit) queues as **pending until next local midnight** (unless Maintenance Mode is unlocked).

3. **Blocking Overlay / Bounce:**
   - Triggered immediately by `AccessibilityService` on forbidden foreground window.
   - Executes `GLOBAL_ACTION_HOME` and/or launches God Guard's full-screen blocking Activity showing remaining lockdown time or "Daily limit reached — resets at 12:00 AM", plus quick buttons to open allowlisted study apps or phone/emergency.

### 5.3 Exit, Emergency Override, and Disabling Passwords

Three distinct, non-overlapping controls:

1. **Zero Early Exit (Default for active sessions/limits):**
   - No cancel/stop button is shown for running Full Lockdowns or exhausted Daily Limits.

2. **Optional Emergency Session Unlock (Friend Accountability toggle — OFF by default):**
   - Locked whenever a Full Lockdown is running or any Daily Limit is exhausted (only editable when unlocked or in Maintenance Mode).
   - Requires a 4–6 digit Friend PIN (stored as salted SHA-256 hash).
   - When enabled, a small **"Emergency Unlock"** link appears on the block screen:
     - **Stage 1 — Long Typing Challenge:** difficult, randomized multi-sentence phrase (~300–350 characters, ~1 minute of careful typing). Paste, autofill, and autocorrect are disabled; typos must be fixed before advancing.
     - **Stage 2 — Friend Accountability PIN:** unlocks *only* after Stage 1 passes 100%. Hand the phone to the friend to enter the PIN. Success unlocks the active session (logs `EMERGENCY_UNLOCK_USED` and notifies Admin if paired).

3. **Disabling / Maintenance Mode Password (for updating, disabling, or uninstalling God Guard):**
   - Inside God Guard → **Disable / Maintenance Mode**, entering a valid disabling password opens a **15-minute Maintenance Window** (temporarily pauses anti-tamper guards so you can update, disable Device Admin/Accessibility, edit locked settings, or uninstall God Guard; shows a live countdown + "Re-lock Now" button, and automatically re-arms after 15 minutes).
   - **Primary — Dynamic Admin Password (Online):**
     - On a **Managed Device (Redmi 8):** the Admin sets/rotates this password anytime from the S25 Ultra Admin tab (daily or whenever). Stored as salted SHA-256 hash (`disablePasswordHash`, `disablePasswordSalt`, `disablePasswordVersion`) in Firestore `config/current`. When entered, God Guard fetches the **live** hash from Firestore over the internet and checks it (does **not** trust a stale cached dynamic password when checking online). On match, opens Maintenance Window and writes `DISABLE_PASSWORD_USED` event.
     - On **S25 Ultra (local-only):** uses a local user-configured Disabling Password hash (same flow).
   - **Fallback — Offline "God Password":**
     - Used **only** when the dynamic online password cannot be verified (no internet connection / Firestore unreachable) or no dynamic password has been configured yet.
     - Initial configured secret: `12345678`, stored **exclusively as a salted SHA-256 hash** (never raw plaintext string in code or logs) and rotatable later from Admin settings / local Maintenance Mode *(recommended since a simple sequential default is guessable if ever learned)*.
     - Whenever the God Password is used, God Guard immediately records a high-priority **`GOD_PASSWORD_USED`** event (synced & surfaced prominently on the Admin tab as soon as internet is available, plus timestamped locally on S25 Ultra).

### 5.4 Anti-Tamper Engine (Split Timing & Modular OEM Rules)

**Enforcement timing (resolves the daily-use vs airtightness boundary):**
- **Tier A — 24/7 whenever protection is enabled (not in Maintenance Window):**
  - God Guard's own **App Info**, **Clear Data / Clear Storage**, **Force Stop**, **Uninstall**, **Accessibility Service toggle**, **Device Admin deactivation**, Samsung **Device Care** targeting God Guard, Samsung Quick Panel **Active Apps** `Stop` button, Play/Galaxy Store uninstall button for God Guard, and MIUI **Security Center / PowerKeeper** app-management/autostart/battery pages targeting God Guard.
- **Tier B — During active Full Lockdown OR whenever any Daily Limit is exhausted:**
  - **Settings Search** (`com.android.settings.intelligence` — blocked completely because keyword filtering is fragile), **Date & Time** (blocks clock spoofing), **Developer Options** (USB debugging toggle), and **Factory Reset** pages.
- **Tier C — Always allowed (even during Full Lockdown):**
  - Safe basic Settings top-level pages and Quick Panel tiles: **Wi-Fi / Connections**, **Bluetooth**, **Display / Brightness**, **Sound / Vibration**, **Flashlight**, **Do Not Disturb**, and **Battery percentage/status** (excluding Force Stop / Deep Sleep controls for God Guard).

**OEM rule packs (`OemTamperRules`)** selected automatically via `Build.MANUFACTURER` + installed packages:
- **Common AOSP:** `com.android.settings`, `com.android.packageinstaller`, `com.google.android.packageinstaller`, standard `DeviceAdminReceiver` (blocks direct uninstall while active).
- **Samsung One UI (S25 Ultra):** `com.android.settings.intelligence`, `com.samsung.android.lool` (Device Care), `com.android.systemui` (Active Apps dialog), `com.android.vending`, `com.sec.android.app.samsungapps`.
- **Xiaomi MIUI (Redmi 8, Android 10 / MIUI 12.5):** `com.miui.securitycenter` (Manage Apps, Cleaner, Permissions, Autostart, App Lock), `com.miui.powerkeeper` (Battery Saver restrictions).

**ADB Self-Heal Watchdog (S25 Ultra ONLY, auto-detected):**
- Checks `ContextCompat.checkSelfPermission(ctx, WRITE_SECURE_SETTINGS)`. Never prompted or required on Redmi 8.
- When granted: `BootReceiver` + periodic `WorkManager` check verifies `Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES` contains God Guard and silently re-adds it if missing.
- Helper script `scripts/grant-s25-permissions.ps1` grants `WRITE_SECURE_SETTINGS`, `PACKAGE_USAGE_STATS`, `SYSTEM_ALERT_WINDOW`, and battery whitelist over USB without touching accounts or Secure Folder.

### 5.5 Gemini AI Safe Limits
- **API Key Management:** User pastes their own Gemini API key on the **AI Safe Limits** screen. Stored locally via AndroidX `EncryptedSharedPreferences` (Android Keystore). Never hardcoded, never committed, and never synced to Firebase.
- **Model:** Configurable in Advanced AI Settings (default: `gemini-2.5-flash` via standard REST `generativelanguage.googleapis.com` `generateContent` endpoint with structured JSON response schema — lightweight `OkHttp` call).
- **Privacy-Minimal Prompt Input:** Sends only aggregated 7-day usage stats (`appName`, `packageName`, `avgDailyMinutes`, `todayMinutes`) plus the user's study goal. Zero messages, notifications, browsing data, or contacts.
- **UX Flow:**
  1. User taps **"Analyze with Gemini"**.
  2. Shows proposed safe limits per distracting app with one-line rationale and total screen-time target: *"Here are the safe limits suggested by AI. Do you want to follow these standard safe limits?"*
  3. User can review/tighten values and tap **"Apply & Lock In"**.
  4. Accepted limits save to local Room DB and enforce completely **offline** (and sync if bound as Managed Device).

### 5.6 Remote Admin Panel (Firebase Spark — Firestore + Auth)
- **Billing & Sync Strategy (Spark-only, zero billing card):**
  - While the `AccessibilityService` is alive in memory on a Managed Device, it holds a lightweight Firestore real-time snapshot listener on `config/current` and `commands` for **near-instant** rule/lockdown/password updates with no extra permanent foreground service.
  - A periodic **`WorkManager` job (15 min)** sends a heartbeat (`lastSeenAt`, `protectionHealth`), flushes queued events/app summaries, and polls missed commands as a reliable fallback if MIUI kills the listener.
  - On the **S25 Ultra Admin tab**, if a Managed Device misses heartbeats (>30 min), flips any `protectionHealth` flag to `false`, or logs a high-priority event (`GOD_PASSWORD_USED`, `ACCESSIBILITY_DISABLED`, `CLOCK_CHANGED`, `EMERGENCY_UNLOCK_USED`), the Admin tab surfaces a prominent alert card (plus a local notification when the S25 Ultra checks sync).
- **Firestore Schema:**
  - `/deviceBindings/{deviceUid}`: `{ adminUid, deviceId }` (created once during Admin setup; immutable by `deviceUid`).
  - `/admins/{adminUid}/devices/{deviceId}`: `{ deviceUid, displayName, model, androidVersion, manufacturer, lastSeenAt, protectionHealth: { accessibility, usageStats, overlay, deviceAdmin, adbSelfHeal } }`.
  - `/admins/{adminUid}/devices/{deviceId}/config/current`: `{ allowlist, dailyLimits, lockdownState, friendAccountabilityEnabled, friendPinHash, disablePasswordHash, disablePasswordSalt, disablePasswordVersion, godPasswordHash, godPasswordSalt, updatedBy, updatedAt }`.
  - `/admins/{adminUid}/devices/{deviceId}/apps/summary`: list of installed launchable apps (`packageName`, `appLabel`, `todayMinutes`, `avgDailyMinutes`) — **no** notification content, messages, photos, or location.
  - `/admins/{adminUid}/devices/{deviceId}/events/{eventId}`: tamper/override/status events (`ACCESSIBILITY_DISABLED`, `SETTINGS_TAMPER_BLOCKED`, `CLOCK_CHANGED`, `EMERGENCY_UNLOCK_USED`, `DISABLE_PASSWORD_USED`, `GOD_PASSWORD_USED`, `LIMIT_REACHED`, `LOCKDOWN_STARTED`).
  - `/admins/{adminUid}/devices/{deviceId}/requests/{requestId}`: `{ type: "ALLOW_APP" | "EXTRA_TIME", packageName, appLabel, requestedMinutes, reason, status: "PENDING" | "APPROVED" | "DENIED", createdAt, resolvedAt }`.
  - `/admins/{adminUid}/devices/{deviceId}/commands/{cmdId}`: queued commands (`SET_ALLOWLIST`, `SET_DAILY_LIMITS`, `START_LOCKDOWN`, `END_LOCKDOWN`, `SET_FRIEND_PIN`, `ROTATE_DISABLE_PASSWORD`, `SET_GOD_PASSWORD`, `REFRESH_APPS`, `RESOLVE_REQUEST`) acknowledged on receipt.
- **Security Rules:**
  - `match /admins/{uid}/{document=**}` → full read/write if `request.auth.uid == uid`.
  - For a registered `deviceUid` (verified via `get(/databases/$(database)/documents/deviceBindings/$(request.auth.uid))`):
    - Allow `read` on its own `device` doc, `config/current`, and `commands`.
    - Allow `update` only on `commands` ack fields and `device` heartbeat/health fields.
    - Allow `create` on `events` and `requests`; `write` on `apps/summary`.
    - Deny everything else (no writing `config/current`, no deleting `events`, no touching other devices).
- **No-Firebase-Yet Build Strategy:**
  - All cloud calls sit behind `RemoteSyncRepository`.
  - When `google-services.json` is absent, the app compiles and runs cleanly using a local no-op implementation and shows `"Cloud Sync: Not configured yet"` in the Admin tab.
  - Once the user creates the Spark Firebase project (guided by `docs/firebase-setup.md`) and drops in `google-services.json`, the Firestore implementation activates automatically.

---

## 6. Left to the Builder

- Exact Compose UI screens, color palette, typography, and icons (dark, calm, distraction-free aesthetic).
- Exact Room schema, DAO definitions, and repository implementations.
- Exact pool of difficult ~1-minute typing phrases (at least 10 randomized phrases).
- Exact Firestore serialization models, retry/backoff logic, and `firestore.rules` file.
- Exact resource IDs / window text heuristics on One UI 9.0 and MIUI 12.5 — **verified directly on the connected S25 Ultra** via `adb shell uiautomator dump` during implementation (kept configurable/broad for MIUI 12.5).
- Unit tests for: limit calculation & midnight rollover, rule-edit locking, split anti-tamper tier gating, two-stage unlock state machine, online-vs-offline disabling/God Password verification & `GOD_PASSWORD_USED` logging, Gemini JSON parsing + fallback, and Firestore command application.
- Helper scripts/guides: `scripts/grant-s25-permissions.ps1` and `docs/firebase-setup.md`.

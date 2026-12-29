# Optional one-time ADB permission boost for Samsung Galaxy S25 Ultra ONLY.
# Does NOT touch accounts, Secure Folder, Knox, or bootloader.
# Do NOT run on Xiaomi Redmi 8 (it runs cleanly without ADB).

param(
    [string]$PackageName = "com.godguard.app"
)

$ErrorActionPreference = "Stop"
$adbCandidates = @(
    (Get-Command adb -ErrorAction SilentlyContinue | Select-Object -ExpandProperty Source -ErrorAction SilentlyContinue),
    "$env:LOCALAPPDATA\Android\Sdk\platform-tools\adb.exe"
) | Where-Object { $_ -and (Test-Path $_) }
$adbCandidates = @($adbCandidates)

if ($adbCandidates.Count -eq 0) {
    throw "adb.exe not found. Ensure Android SDK platform-tools is installed."
}
$adb = [string]$adbCandidates[0]

Write-Host "Checking connected devices..." -ForegroundColor Cyan
$devices = (& $adb devices) -join "`n"
Write-Host $devices
if ($devices -notmatch "\tdevice\b") {
    throw "No authorized Android device connected via USB."
}

Write-Host "Granting optional self-heal permissions to $PackageName..." -ForegroundColor Cyan
& $adb shell pm grant $PackageName android.permission.WRITE_SECURE_SETTINGS
& $adb shell pm grant $PackageName android.permission.POST_NOTIFICATIONS 2>$null
& $adb shell appops set $PackageName GET_USAGE_STATS allow
& $adb shell appops set $PackageName SYSTEM_ALERT_WINDOW allow
& $adb shell dumpsys deviceidle whitelist +$PackageName

Write-Host "Verifying grants..." -ForegroundColor Cyan
$perm = & $adb shell dumpsys package $PackageName | Select-String "android.permission.WRITE_SECURE_SETTINGS: granted=true"
if ($perm) {
    Write-Host "SUCCESS: ADB Self-Heal (WRITE_SECURE_SETTINGS) is active on this device." -ForegroundColor Green
} else {
    Write-Warning "Could not confirm WRITE_SECURE_SETTINGS grant. Verify USB debugging permissions on phone."
}
Write-Host "Next: Open God Guard on your phone and turn on Accessibility, Device Admin, and Notifications." -ForegroundColor Yellow

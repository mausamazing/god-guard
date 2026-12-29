# Prints SHA-256 and Firestore /appMeta/latest payload for publishing a God Guard update.
# Upload the APK to GitHub Releases first, then paste the direct HTTPS release asset URL below.

param(
    [Parameter(Mandatory = $true)][int]$VersionCode,
    [Parameter(Mandatory = $true)][string]$VersionName,
    [Parameter(Mandatory = $true)][string]$ApkUrl,
    [string]$Changelog = "Bug fixes and improvements",
    [string]$ApkPath = "app\build\outputs\apk\debug\app-debug.apk"
)

if (-not (Test-Path $ApkPath)) {
    throw "APK not found at $ApkPath. Run .\gradlew.bat assembleDebug first."
}
$hash = (Get-FileHash -Path $ApkPath -Algorithm SHA256).Hash.ToLower()
Write-Host ""
Write-Host "Firestore document path: /appMeta/latest" -ForegroundColor Cyan
Write-Host "----------------------------------------"
Write-Host "latestVersionCode : $VersionCode (number)"
Write-Host "latestVersionName : $VersionName (string)"
Write-Host "apkUrl            : $ApkUrl (string)"
Write-Host "sha256            : $hash (string)"
Write-Host "changelog         : $Changelog (string)"
Write-Host "updatedAt         : $([DateTimeOffset]::UtcNow.ToUnixTimeMilliseconds()) (number)"
Write-Host "----------------------------------------"

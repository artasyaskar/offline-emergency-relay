<#
.SYNOPSIS
Turnkey pre-flight, data-preserving APK installer, and sanitized evidence collector for
AFTERNET Phase 1-7 Physical Two-Phone-to-Laptop Offline Gateway Acceptance Testing.

.DESCRIPTION
Strict safety rules enforced by this script:
- Installs ONLY the signed debug APK (`app-debug.apk`) with `adb -s <serial> install -r` to preserve
  existing Room SQLite user data and trigger additive Room migrations cleanly.
- Never installs an unsigned release APK.
- Never hardcodes an IPv4 address; dynamically queries active LAN interfaces & Windows profiles.
- Never switches a Public Wi-Fi profile to Private or disables Windows Firewall automatically.
- Automatically scrubs raw ADB serials, Bluetooth MAC addresses, and responder tokens from all
  written evidence files under `docs/validation/`.

.EXAMPLE
# Phase 1-3 pre-flight audit (checks APK, ADB devices, LAN IP, firewall profile, and gateway health)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-physical-gateway-acceptance.ps1 -CheckOnly

# Install latest v0.3.0-beta debug APK preserving existing data on connected phones (Phase 1)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-physical-gateway-acceptance.ps1 -InstallDebug

# Collect sanitized logs & gateway snapshot after running the manual BLE -> LAN transfer (Phase 7)
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-physical-gateway-acceptance.ps1 -CollectEvidence
#>
param(
    [switch]$CheckOnly,
    [switch]$InstallDebug,
    [switch]$CollectEvidence,
    [int]$GatewayPort = 8765,
    [string]$EvidenceDate = (Get-Date -Format 'yyyy-MM-dd')
)

$ErrorActionPreference = 'Stop'

if (-not $CheckOnly -and -not $InstallDebug -and -not $CollectEvidence) {
    $CheckOnly = $true
}

$repoRoot = Split-Path $PSScriptRoot -Parent
$debugApk = Join-Path $repoRoot 'android-app\app\build\outputs\apk\debug\app-debug.apk'
$unsignedApk = Join-Path $repoRoot 'android-app\app\build\outputs\apk\release\app-release-unsigned.apk'

if (-not $env:ANDROID_HOME) {
    $sdkCandidate = "$env:USERPROFILE\Android\Sdk"
    if (Test-Path $sdkCandidate) { $env:ANDROID_HOME = $sdkCandidate }
}
$adb = Join-Path $env:ANDROID_HOME 'platform-tools\adb.exe'
$buildTools = Get-ChildItem (Join-Path $env:ANDROID_HOME 'build-tools') -ErrorAction SilentlyContinue |
    Sort-Object Name -Descending |
    Select-Object -First 1

function Sanitize-Text {
    param(
        [string]$Text,
        [hashtable]$SerialRedactions
    )
    if ([string]::IsNullOrEmpty($Text)) { return $Text }
    $out = $Text
    # Redact all full ADB serials observed in this session
    foreach ($kv in $SerialRedactions.GetEnumerator()) {
        if (-not [string]::IsNullOrWhiteSpace($kv.Key)) {
            $out = $out -replace [regex]::Escape($kv.Key), $kv.Value
        }
    }
    # Redact Bluetooth / Wi-Fi MAC addresses
    $out = [regex]::Replace($out, '(?i)\b([0-9a-f]{2}:){5}[0-9a-f]{2}\b', '<MAC_REDACTED>')
    # Redact responder tokens if any header or env var value leaks
    $out = [regex]::Replace($out, '(?i)(x-responder-token\s*[:=]\s*)([^\s,;]+)', '$1<TOKEN_REDACTED>')
    if (-not [string]::IsNullOrWhiteSpace($env:AFTERNET_RESPONDER_TOKEN)) {
        $out = $out -replace [regex]::Escape($env:AFTERNET_RESPONDER_TOKEN), '<TOKEN_REDACTED>'
    }
    return $out
}

Write-Host ""
Write-Host "=== PHASE 1: APK VERIFICATION (DEBUG BUILD ONLY FOR PHYSICAL ACCEPTANCE) ===" -ForegroundColor Cyan
if (-not (Test-Path $debugApk)) {
    throw "Debug APK not found at $debugApk. Build first with .\gradlew.bat :app:assembleDebug."
}
$apkInfo = Get-Item $debugApk
$apkSha256 = (Get-FileHash $debugApk -Algorithm SHA256).Hash
$badgingLines = @()
if ($buildTools) {
    $aapt2 = Join-Path $buildTools.FullName 'aapt2.exe'
    if (Test-Path $aapt2) {
        $badgingLines = & $aapt2 dump badging $debugApk | Select-String -Pattern '^(package:|sdkVersion:|targetSdkVersion:|application-label:)'
    }
}
Write-Host ("Debug APK: {0}" -f $apkInfo.FullName)
Write-Host ("Size:      {0:N2} MB ({1} bytes)" -f ($apkInfo.Length / 1MB), $apkInfo.Length)
Write-Host ("SHA-256:   {0}" -f $apkSha256)
foreach ($line in $badgingLines) { Write-Host ("Metadata:  {0}" -f $line.Line.Trim()) }
if (Test-Path $unsignedApk) {
    Write-Host "Guardrail: Unsigned release APK present at app-release-unsigned.apk -> explicitly excluded from ADB install." -ForegroundColor DarkGray
}

Write-Host ""
Write-Host "=== PHASE 1B: CONNECTED PHYSICAL DEVICES (ADB) ===" -ForegroundColor Cyan
if (-not (Test-Path $adb)) {
    throw "adb.exe not found at $adb. Ensure Android SDK platform-tools are installed."
}

$rawAdbLines = & $adb devices -l
$devices = @()
$serialRedactions = @{}
$unknownIdx = 1

foreach ($line in $rawAdbLines) {
    if ($line -match '^(\S+)\s+device\b(.*)$') {
        $serial = $matches[1]
        $model = (& $adb -s $serial shell getprop ro.product.model 2>$null | Out-String).Trim()
        $manufacturer = (& $adb -s $serial shell getprop ro.product.manufacturer 2>$null | Out-String).Trim()
        $releaseVer = (& $adb -s $serial shell getprop ro.build.version.release 2>$null | Out-String).Trim()
        $sdkInt = (& $adb -s $serial shell getprop ro.build.version.sdk 2>$null | Out-String).Trim()

        $roleSlug = switch -Regex ("$manufacturer $model") {
            'realme|RMX3834' { '<REALME_NOTE50_SERIAL_REDACTED>'; break }
            'itel|A669L|A50C' { '<ITEL_A50C_SERIAL_REDACTED>'; break }
            'samsung|SM-A217' { '<SAMSUNG_A21S_SERIAL_REDACTED>'; break }
            'SEGO|Note_70' { '<SEGO_NOTE70_SERIAL_REDACTED>'; break }
            default { $tag = "<ANDROID_DEVICE_${unknownIdx}_SERIAL_REDACTED>"; $unknownIdx++; $tag }
        }
        $serialRedactions[$serial] = $roleSlug
        $devices += [PSCustomObject]@{
            Serial       = $serial
            RedactedTag  = $roleSlug
            Manufacturer = $manufacturer
            Model        = $model
            Android      = $releaseVer
            Sdk          = $sdkInt
        }
    } elseif ($line -match '^(\S+)\s+(unauthorized|offline)\b') {
        Write-Host ("WARNING: ADB device detected in state '{0}' — unlock phone and accept USB debugging RSA prompt." -f $matches[2]) -ForegroundColor Yellow
    }
}

if ($devices.Count -eq 0) {
    Write-Host "No physical Android phones currently connected to ADB (0 devices attached)." -ForegroundColor Yellow
    Write-Host "Connect Realme Note 50 and Itel A50C via USB (with USB Debugging enabled) and re-run:" -ForegroundColor Gray
    Write-Host "  powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-physical-gateway-acceptance.ps1 -InstallDebug" -ForegroundColor Gray
} else {
    foreach ($d in $devices) {
        $masked = if ($d.Serial.Length -gt 4) { "***$($d.Serial.Substring($d.Serial.Length - 4))" } else { "****" }
        Write-Host ("  Connected [{0}]: {1} {2} (Android {3}, SDK {4}) -> {5}" -f $masked, $d.Manufacturer, $d.Model, $d.Android, $d.Sdk, $d.RedactedTag) -ForegroundColor Green
    }
}

if ($InstallDebug) {
    if ($devices.Count -eq 0) {
        throw "Cannot run -InstallDebug: 0 physical Android devices connected to ADB."
    }
    Write-Host ""
    Write-Host "Installing v0.3.0-beta debug APK via 'adb install -r' (preserving Room SQLite data)..." -ForegroundColor Cyan
    foreach ($d in $devices) {
        Write-Host ("-> Installing onto {0} {1} ({2})..." -f $d.Manufacturer, $d.Model, $d.RedactedTag)
        $installOut = & $adb -s $d.Serial install -r $debugApk 2>&1 | Out-String
        Write-Host $installOut.Trim()
        if ($LASTEXITCODE -ne 0) {
            throw "ADB install failed on $($d.RedactedTag). If replacing a different signature, back up data first; do not wipe unexpectedly."
        }
        $verInfo = (& $adb -s $d.Serial shell dumpsys package com.afternet 2>$null | Select-String -Pattern 'versionCode=|versionName=' | Out-String).Trim()
        if ($verInfo) { Write-Host ("   Package check: {0}" -f ($verInfo -replace '\s+', ' ')) -ForegroundColor Green }
        $dbFiles = (& $adb -s $d.Serial shell "run-as com.afternet ls -1 databases 2>/dev/null" 2>$null | Out-String).Trim()
        if ($dbFiles) {
            Write-Host ("   App databases preserved: {0}" -f ($dbFiles -replace "`r?`n", ', ')) -ForegroundColor DarkGreen
        }
    }
}

Write-Host ""
Write-Host "=== PHASE 2 & 3: DYNAMIC LAN NETWORK & LOCAL GATEWAY CHECK ===" -ForegroundColor Cyan
$lanInterfaces = Get-NetIPAddress -AddressFamily IPv4 -ErrorAction SilentlyContinue |
    Where-Object { $_.IPAddress -notlike '127.*' -and $_.IPAddress -notlike '169.254.*' -and $_.PrefixOrigin -ne 'WellKnown' } |
    Select-Object InterfaceAlias, IPAddress -Unique

$profileByAlias = @{}
Get-NetConnectionProfile -ErrorAction SilentlyContinue | ForEach-Object {
    $profileByAlias[$_.InterfaceAlias] = $_
}

$reachableLanUrls = @()
foreach ($iface in $lanInterfaces) {
    $prof = if ($profileByAlias.ContainsKey($iface.InterfaceAlias)) { $profileByAlias[$iface.InterfaceAlias] } else { $null }
    $ssid = if ($prof) { $prof.Name } else { 'Unknown' }
    $cat = if ($prof) { "$($prof.NetworkCategory)" } else { 'Unknown' }
    $conn = if ($prof) { "$($prof.IPv4Connectivity)" } else { 'Unknown' }
    $lanUrl = "http://$($iface.IPAddress):$GatewayPort"
    Write-Host ("  Interface [{0}] SSID='{1}' Profile={2} Connectivity={3} -> {4}" -f $iface.InterfaceAlias, $ssid, $cat, $conn, $lanUrl)
    if ($cat -eq 'Public') {
        Write-Host ("    WARNING: '{0}' is Public. Never convert shared university/hostel Wi-Fi to Private." -f $ssid) -ForegroundColor DarkYellow
        Write-Host "    Use your own trusted offline hotspot/router and set ONLY that profile to Private." -ForegroundColor Gray
    }
    if ($conn -match 'Internet') {
        Write-Host ("    WARNING: '{0}' reports Internet connectivity. Turn WAN/mobile data OFF for offline acceptance testing." -f $ssid) -ForegroundColor DarkYellow
    }
}

$loopbackHealth = $null
try {
    $loopbackHealth = Invoke-RestMethod -Uri "http://127.0.0.1:$GatewayPort/api/v1/health" -Method Get -TimeoutSec 2
    Write-Host ("Gateway loopback (127.0.0.1:{0}): ONLINE (gatewayId={1}, incidents={2})" -f $GatewayPort, $loopbackHealth.gatewayId, $loopbackHealth.incidentCount) -ForegroundColor Green
    $dashHtml = (Invoke-WebRequest -Uri "http://127.0.0.1:$GatewayPort/" -UseBasicParsing -TimeoutSec 2).Content
    Write-Host ("Dashboard GET /: 200 OK ({0} bytes)" -f $dashHtml.Length) -ForegroundColor Green

    foreach ($iface in $lanInterfaces) {
        $lanUrl = "http://$($iface.IPAddress):$GatewayPort"
        try {
            $lanHealth = Invoke-RestMethod -Uri "$lanUrl/api/v1/health" -Method Get -TimeoutSec 2
            Write-Host ("Gateway LAN ({0}): REACHABLE from host stack (use this URL on Itel if on the same isolated Wi-Fi)" -f $lanUrl) -ForegroundColor Green
            $reachableLanUrls += $lanUrl
        } catch {
            Write-Host ("Gateway LAN ({0}): NOT REACHABLE ({1})" -f $lanUrl, $_.Exception.Message) -ForegroundColor Red
        }
    }
} catch {
    Write-Host ("Gateway on port {0}: NOT RUNNING (start via gateway\backend\run_gateway.ps1)" -f $GatewayPort) -ForegroundColor Yellow
}

if ($CollectEvidence) {
    Write-Host ""
    Write-Host "=== PHASE 7: COLLECTING SANITIZED EVIDENCE ===" -ForegroundColor Cyan
    if ($devices.Count -eq 0) {
        throw "Cannot collect physical two-phone evidence: 0 ADB devices connected."
    }
    if ($null -eq $loopbackHealth) {
        throw "Cannot collect gateway receipt evidence: local gateway is not running on port $GatewayPort."
    }

    $evidenceDir = Join-Path $repoRoot "docs\validation\$EvidenceDate-two-phone-offline-gateway"
    New-Item -ItemType Directory -Force -Path $evidenceDir | Out-Null

    $propSummary = New-Object System.Text.StringBuilder
    [void]$propSummary.AppendLine("# Sanitized Physical Acceptance Evidence ($EvidenceDate)")
    [void]$propSummary.AppendLine("")
    [void]$propSummary.AppendLine('- **APK:** `app-debug.apk` (`com.afternet`, `versionCode=3`, `versionName=0.3.0-beta`)')
    [void]$propSummary.AppendLine("- **APK SHA-256:** ``$apkSha256``")
    [void]$propSummary.AppendLine("- **Gateway ID:** ``$($loopbackHealth.gatewayId)``")
    [void]$propSummary.AppendLine("")
    [void]$propSummary.AppendLine("## Connected Devices (Sanitized)")
    [void]$propSummary.AppendLine("")
    [void]$propSummary.AppendLine("| Sanitized ID | Manufacturer | Model | Android | SDK |")
    [void]$propSummary.AppendLine("|---|---|---|---|---|")

    foreach ($d in $devices) {
        [void]$propSummary.AppendLine("| ``$($d.RedactedTag)`` | $($d.Manufacturer) | $($d.Model) | $($d.Android) | $($d.Sdk) |")
        $slug = ($d.RedactedTag -replace '[<>]', '' -replace '_SERIAL_REDACTED', '').ToLower()
        $rawLog = (& $adb -s $d.Serial logcat -d -v time 2>$null |
            Select-String -Pattern 'AfterNet|OutgoingDelivery|IncomingMessageHandler|LocalGatewayClient|afternet|Gatt' |
            Select-Object -Last 300 |
            Out-String)
        $cleanLog = Sanitize-Text -Text $rawLog -SerialRedactions $serialRedactions
        Set-Content -Path (Join-Path $evidenceDir "$slug-logcat-sanitized.txt") -Value $cleanLog -Encoding UTF8
    }

    $incidentsJson = Invoke-RestMethod -Uri "http://127.0.0.1:$GatewayPort/api/v1/incidents" -Method Get -TimeoutSec 3 |
        ConvertTo-Json -Depth 6
    $cleanIncidents = Sanitize-Text -Text $incidentsJson -SerialRedactions $serialRedactions
    Set-Content -Path (Join-Path $evidenceDir "gateway-incidents-snapshot.json") -Value $cleanIncidents -Encoding UTF8

    [void]$propSummary.AppendLine("")
    [void]$propSummary.AppendLine("## Observed Gateway State at Collection Time")
    [void]$propSummary.AppendLine("")
    [void]$propSummary.AppendLine("- Total received incidents: **$($loopbackHealth.incidentCount)**")
    [void]$propSummary.AppendLine("- Critical/High (P1-P2): **$($loopbackHealth.criticalHighCount)**")
    [void]$propSummary.AppendLine("- Responder Acknowledged: **$($loopbackHealth.acknowledgedCount)**")
    [void]$propSummary.AppendLine("")
    [void]$propSummary.AppendLine("Attach manual dashboard screenshots (`01-gateway-empty.png`, `02-gateway-received-synthetic.png`, `03-gateway-responder-ack-synthetic.png`) after visual redaction check.")

    Set-Content -Path (Join-Path $evidenceDir "README.md") -Value ($propSummary.ToString()) -Encoding UTF8
    Write-Host ("Sanitized evidence saved to: {0}" -f $evidenceDir) -ForegroundColor Green
}

Write-Host ""

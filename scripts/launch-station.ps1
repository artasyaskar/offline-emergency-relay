<#
.SYNOPSIS
    Zero-friction 1-click AFTERNET Local Emergency Station launcher for Windows.
.DESCRIPTION
    1) Bootstraps gateway\backend\.venv if missing (when Python is available).
    2) Builds the offline React PWA (gateway\dashboard\dist) if missing and npm is installed.
    3) Reports whether a signed Android APK is staged for offline LAN sideloading via "Get Mobile App".
    4) Starts the local FastAPI gateway and automatically opens http://127.0.0.1:8765 once healthy.
#>
param(
    [int]$Port = 8765,
    [string]$BindHost = "0.0.0.0",
    [string]$StationName = "AFTERNET Local Station",
    [switch]$PromptResponderToken,
    [switch]$NoBrowser
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$backendDir = Join-Path $repoRoot 'gateway\backend'
$dashboardDir = Join-Path $repoRoot 'gateway\dashboard'
$distIndex = Join-Path $dashboardDir 'dist\index.html'
$runGatewayScript = Join-Path $backendDir 'run_gateway.ps1'

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host "  AFTERNET Local Emergency Station Launcher (Zero Cloud)" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor Cyan

# Check Python availability early if .venv is not built yet
$venvPy = Join-Path $backendDir '.venv\Scripts\python.exe'
if (-not (Test-Path $venvPy)) {
    $pyCmd = Get-Command python -ErrorAction SilentlyContinue
    if (-not $pyCmd) {
        throw "Python 3.10+ not found on PATH and gateway\backend\.venv does not exist yet. Install Python 3.10+ and re-run."
    }
}

# Build dashboard dist if missing
if (-not (Test-Path $distIndex)) {
    $npmCmd = Get-Command npm -ErrorAction SilentlyContinue
    if ($npmCmd) {
        Write-Host "[Setup] Building offline React PWA (gateway\dashboard\dist)..." -ForegroundColor Yellow
        Push-Location $dashboardDir
        try {
            if (-not (Test-Path (Join-Path $dashboardDir 'node_modules'))) {
                & npm install
                if ($LASTEXITCODE -ne 0) { throw "npm install failed with exit code $LASTEXITCODE" }
            }
            & npm run build
            if ($LASTEXITCODE -ne 0) { throw "npm run build failed with exit code $LASTEXITCODE" }
        } finally {
            Pop-Location
        }
    } else {
        Write-Host "[Notice] gateway\dashboard\dist missing and npm is not on PATH; API & JSON endpoints still work, run 'npm install && npm run build' in gateway\dashboard for the full browser UI." -ForegroundColor DarkYellow
    }
}

# Detect locally staged signed Android APK
$apkCandidates = @(
    $env:AFTERNET_ANDROID_APK_PATH,
    (Join-Path $backendDir 'downloads\afternet-release.apk'),
    (Join-Path $repoRoot 'android-app\app\build\outputs\apk\release\app-release.apk')
) | Where-Object { -not [string]::IsNullOrWhiteSpace($_) }
$stagedApk = $apkCandidates | Where-Object { Test-Path $_ -PathType Leaf } | Select-Object -First 1

if ($stagedApk) {
    $apkSizeMb = [Math]::Round((Get-Item $stagedApk).Length / 1MB, 2)
    Write-Host "Offline Android APK ready ($apkSizeMb MB): $stagedApk" -ForegroundColor Green
    Write-Host "  -> Phones on the same Wi-Fi/hotspot can sideload it via 'Get Mobile App' in the dashboard." -ForegroundColor Gray
} else {
    Write-Host "No local Android APK staged; 'Get Mobile App' will link to GitHub Releases (or build locally via scripts\build-signed-release.ps1)." -ForegroundColor DarkYellow
}

if (-not $NoBrowser) {
    $healthUrl = "http://127.0.0.1:$Port/api/v1/health"
    $uiUrl = "http://127.0.0.1:$Port"
    Start-Process -WindowStyle Hidden -FilePath "powershell.exe" -ArgumentList @(
        "-NoProfile",
        "-Command",
        "`$deadline = (Get-Date).AddSeconds(35); while ((Get-Date) -lt `$deadline) { try { `$r = Invoke-WebRequest -UseBasicParsing -Uri '$healthUrl' -TimeoutSec 2; if (`$r.StatusCode -eq 200) { Start-Process '$uiUrl'; break } } catch { Start-Sleep -Milliseconds 500 } }"
    ) | Out-Null
    Write-Host "Browser will open automatically at $uiUrl once the gateway is ready..." -ForegroundColor Cyan
}

$gwArgs = @{
    Port = $Port
    BindHost = $BindHost
    StationName = $StationName
}
if ($PromptResponderToken) {
    $gwArgs.PromptResponderToken = $true
}

& $runGatewayScript @gwArgs

<#
.SYNOPSIS
    Offline 60-second verification suite for AFTERNET judges & developers (no internet, no phones required).
.DESCRIPTION
    Runs:
      1) Pure-Kotlin protocol core JVM unit tests (:protocol:test)
      2) Offline React/TypeScript Vite PWA bundle verification (npm run build)
      3) FastAPI gateway + triage + clustering + welfare + SITREP + stdio MCP pytest suite
      4) Optional full Android Robolectric/Room/Compose UI tests, Lint, and Debug APK (-IncludeAndroid)
#>
param(
    [switch]$IncludeAndroid
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot

if (-not $env:JAVA_HOME) {
    $jdkCandidate = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
    if (Test-Path $jdkCandidate) {
        $env:JAVA_HOME = $jdkCandidate
    }
}
if (-not $env:ANDROID_HOME) {
    foreach ($sdkCandidate in @(
        (Join-Path $env:USERPROFILE 'Android\Sdk'),
        (Join-Path $env:LOCALAPPDATA 'Android\Sdk'),
        'C:\Android\Sdk'
    )) {
        if ($sdkCandidate -and (Test-Path $sdkCandidate)) {
            $env:ANDROID_HOME = $sdkCandidate
            break
        }
    }
}

Write-Host "[1/3] Running platform-independent Kotlin protocol tests..." -ForegroundColor Cyan
powershell -NoProfile -ExecutionPolicy Bypass -File (Join-Path $repoRoot 'scripts\run-protocol-tests.ps1')
if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }

Write-Host "[2/3] Verifying offline React/TypeScript PWA build (gateway/dashboard)..." -ForegroundColor Cyan
Push-Location (Join-Path $repoRoot 'gateway\dashboard')
try {
    npm run build
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}

Write-Host "[3/3] Running FastAPI Gateway, Welfare, SITREP & Kiro MCP pytest suite..." -ForegroundColor Cyan
$venvPy = Join-Path $repoRoot 'gateway\backend\.venv\Scripts\python.exe'
$pyExe = if (Test-Path $venvPy) { $venvPy } else { 'python' }
Push-Location (Join-Path $repoRoot 'gateway\backend')
try {
    & $pyExe -m pytest -v tests\test_gateway.py
    if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
} finally {
    Pop-Location
}

if ($IncludeAndroid) {
    Write-Host "[4/4] Running Android Room, 3-node routing simulation, Compose UI, Lint & Debug APK..." -ForegroundColor Cyan
    Push-Location (Join-Path $repoRoot 'android-app')
    try {
        .\gradlew.bat :app:testDebugUnitTest :app:lintDebug :app:assembleDebug --no-daemon
        if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
    } finally {
        Pop-Location
    }
}

Write-Host ""
Write-Host "AFTERNET offline verification completed successfully." -ForegroundColor Green

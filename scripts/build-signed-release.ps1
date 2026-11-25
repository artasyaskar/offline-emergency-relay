<#
.SYNOPSIS
Builds, signs, and verifies a distributable AFTERNET Android release APK using an external keystore.

.DESCRIPTION
Zero secrets are stored in this repository. The keystore lives outside Git (default:
%USERPROFILE%\afternet-release-keys\afternet-release.jks). Passwords are read securely via
Read-Host -AsSecureString (or existing AFTERNET_KEYSTORE_* env vars / gitignored android-app\keystore.properties)
and cleared from process environment variables immediately after Gradle finishes.

.EXAMPLE
powershell -NoProfile -ExecutionPolicy Bypass -File scripts\build-signed-release.ps1
#>
param(
    [string]$KeystorePath = "$env:USERPROFILE\afternet-release-keys\afternet-release.jks",
    [string]$KeyAlias = "afternet-release",
    [switch]$SkipTests
)

$ErrorActionPreference = 'Stop'

$repoRoot = Split-Path $PSScriptRoot -Parent
$androidRoot = Join-Path $repoRoot 'android-app'
$keystoreProps = Join-Path $androidRoot 'keystore.properties'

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

if (-not $env:JAVA_HOME -or -not (Test-Path (Join-Path $env:JAVA_HOME 'bin\keytool.exe'))) {
    throw "JDK 17 not found. Set JAVA_HOME to your JDK 17 installation."
}
if (-not $env:ANDROID_HOME -or -not (Test-Path $env:ANDROID_HOME)) {
    throw "Android SDK not found. Set ANDROID_HOME to your Android SDK directory."
}

$resolvedKeystore = [System.IO.Path]::GetFullPath($KeystorePath)
$resolvedRepo = [System.IO.Path]::GetFullPath($repoRoot)
if ($resolvedKeystore.StartsWith($resolvedRepo, [System.StringComparison]::OrdinalIgnoreCase)) {
    throw "Refusing to create or use a keystore inside the Git repository ($resolvedRepo). Keep keystores outside Git."
}

$usePropsFile = Test-Path $keystoreProps
$usingEnvVars = -not [string]::IsNullOrWhiteSpace($env:AFTERNET_KEYSTORE_PATH) -and
    -not [string]::IsNullOrWhiteSpace($env:AFTERNET_KEYSTORE_PASSWORD) -and
    -not [string]::IsNullOrWhiteSpace($env:AFTERNET_KEY_ALIAS) -and
    -not [string]::IsNullOrWhiteSpace($env:AFTERNET_KEY_PASSWORD)

$injectedEnv = $false

try {
    if (-not $usePropsFile -and -not $usingEnvVars) {
        if (-not (Test-Path $resolvedKeystore)) {
            $ksDir = Split-Path $resolvedKeystore -Parent
            New-Item -ItemType Directory -Force -Path $ksDir | Out-Null
            Write-Host "No external keystore found at $resolvedKeystore." -ForegroundColor Yellow
            Write-Host "Launching interactive keytool to create a persistent RSA-2048 release keystore outside Git..." -ForegroundColor Cyan
            Write-Host "IMPORTANT: Back up this keystore file in two secure locations for all future AFTERNET updates." -ForegroundColor Yellow
            & (Join-Path $env:JAVA_HOME 'bin\keytool.exe') -genkeypair `
                -v -keystore $resolvedKeystore `
                -alias $KeyAlias `
                -keyalg RSA -keysize 2048 -validity 10000
            if ($LASTEXITCODE -ne 0) { throw "keytool failed with exit code $LASTEXITCODE" }
        }

        Write-Host ""
        Write-Host "Enter signing credentials for $resolvedKeystore (input hidden; never written to disk):" -ForegroundColor Cyan
        $storeSec = Read-Host "Keystore password" -AsSecureString
        $keySec = Read-Host "Key password (press Enter if identical to keystore password)" -AsSecureString

        $storePlain = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
            [Runtime.InteropServices.Marshal]::SecureStringToBSTR($storeSec)
        )
        $keyPlain = [Runtime.InteropServices.Marshal]::PtrToStringAuto(
            [Runtime.InteropServices.Marshal]::SecureStringToBSTR($keySec)
        )
        if ([string]::IsNullOrEmpty($keyPlain)) {
            $keyPlain = $storePlain
        }

        $env:AFTERNET_KEYSTORE_PATH = $resolvedKeystore
        $env:AFTERNET_KEY_ALIAS = $KeyAlias
        $env:AFTERNET_KEYSTORE_PASSWORD = $storePlain
        $env:AFTERNET_KEY_PASSWORD = $keyPlain
        $injectedEnv = $true
    }

    $tasks = if ($SkipTests) {
        @(':app:lintRelease', ':app:assembleRelease', '--no-daemon')
    } else {
        @(':protocol:test', ':app:testDebugUnitTest', ':app:lintRelease', ':app:assembleRelease', '--no-daemon')
    }

    Write-Host ""
    Write-Host "Building signed R8-minified AFTERNET release APK..." -ForegroundColor Cyan
    Push-Location $androidRoot
    try {
        & .\gradlew.bat @tasks
        if ($LASTEXITCODE -ne 0) { throw "Gradle build failed with exit code $LASTEXITCODE" }
    } finally {
        Pop-Location
    }
} finally {
    if ($injectedEnv) {
        Remove-Item Env:AFTERNET_KEYSTORE_PATH -ErrorAction SilentlyContinue
        Remove-Item Env:AFTERNET_KEY_ALIAS -ErrorAction SilentlyContinue
        Remove-Item Env:AFTERNET_KEYSTORE_PASSWORD -ErrorAction SilentlyContinue
        Remove-Item Env:AFTERNET_KEY_PASSWORD -ErrorAction SilentlyContinue
    }
}

$signedApk = Join-Path $androidRoot 'app\build\outputs\apk\release\app-release.apk'
if (-not (Test-Path $signedApk)) {
    throw "Expected signed release APK not found at $signedApk. Check signing credentials."
}

$buildTools = Get-ChildItem (Join-Path $env:ANDROID_HOME 'build-tools') | Sort-Object Name -Descending | Select-Object -First 1
if (-not $buildTools) { throw "Android SDK build-tools not found under $env:ANDROID_HOME\build-tools" }

Write-Host ""
Write-Host "=== 1. APKSIGNER VERIFICATION ===" -ForegroundColor Green
& (Join-Path $buildTools.FullName 'apksigner.bat') verify --verbose $signedApk
if ($LASTEXITCODE -ne 0) { throw "apksigner verification failed!" }

Write-Host ""
Write-Host "=== 2. APK METADATA (APPLICATION ID / VERSION) ===" -ForegroundColor Green
& (Join-Path $buildTools.FullName 'aapt2.exe') dump badging $signedApk |
    Select-String -Pattern '^(package:|sdkVersion:|targetSdkVersion:|application-label:)'

Write-Host ""
Write-Host "=== 3. FINAL SIGNED RELEASE APK ARTIFACT & SHA-256 ===" -ForegroundColor Green
$fileInfo = Get-Item $signedApk
$sha256 = (Get-FileHash $signedApk -Algorithm SHA256).Hash
Write-Host ("Path:    {0}" -f $fileInfo.FullName)
Write-Host ("Size:    {0:N2} MB ({1} bytes)" -f ($fileInfo.Length / 1MB), $fileInfo.Length)
Write-Host ("SHA-256: {0}" -f $sha256)
Write-Host ""
Write-Host "Signed release APK is ready for direct Android installation (no ADB or USB debugging required)." -ForegroundColor Cyan

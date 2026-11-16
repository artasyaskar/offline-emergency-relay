# Runs the platform-independent protocol module tests (JVM only, no device needed).
# Used by the Kiro hook "protocol-tests-on-save" and usable from a terminal:
#   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-protocol-tests.ps1
$ErrorActionPreference = 'Stop'
$repo = Split-Path -Parent $PSScriptRoot
$env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:USERPROFILE 'Android\Sdk' }
Set-Location (Join-Path $repo 'android-app')
.\gradlew.bat :protocol:test --no-daemon
exit $LASTEXITCODE

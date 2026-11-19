---
name: android-build-validation
description: >-
  Runs protocol tests, Android JVM/Robolectric unit and Compose UI tests,
  Android Lint, debug and release APK builds, and computes APK SHA-256
  checksums. Use after modifying Kotlin, Compose UI, resources, Room, or Gradle
  files in android-app/ or protocol/.
---

# Android Build & Validation Procedure

Execute this sequence on Windows PowerShell before declaring any Android or protocol milestone complete.

## Steps

1. **Configure JDK 17 and Android SDK environment variables**:
   ```powershell
   $env:JAVA_HOME = 'C:\Program Files\Eclipse Adoptium\jdk-17.0.21.9-hotspot'
   if (-not $env:ANDROID_HOME) { $env:ANDROID_HOME = Join-Path $env:USERPROFILE 'Android\Sdk' }
   ```

2. **Run platform-independent protocol tests**:
   ```powershell
   powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-protocol-tests.ps1
   ```
   Verify exit code `0` and read the actual test report under `protocol/build/test-results/test/`.

3. **Run Android unit, Room, and Compose UI tests**:
   ```powershell
   Push-Location android-app
   .\gradlew.bat :app:testDebugUnitTest --no-daemon
   Pop-Location
   ```
   Inspect XML results in `android-app/app/build/test-results/testDebugUnitTest/`.

4. **Run Android Lint and assemble debug APK**:
   ```powershell
   Push-Location android-app
   .\gradlew.bat :app:lintDebug :app:assembleDebug --no-daemon
   Pop-Location
   ```

5. **Inspect rendered UI screenshots** (when UI changed):
   - Open generated Compose screenshot PNGs with `read_file` and verify visual hierarchy, contrast, typography, 320dp layout fit, dark/light themes, and RTL layout.

6. **Compute debug APK SHA-256 checksum**:
   ```powershell
   Get-FileHash android-app\app\build\outputs\apk\debug\app-debug.apk -Algorithm SHA256
   ```

7. **Report accurately**:
   - Label results explicitly as `IMPLEMENTED` / `AUTOMATED_TESTED` (never `PHYSICALLY_VALIDATED` without real device testing).
   - Never describe a debug APK as a signed production release.

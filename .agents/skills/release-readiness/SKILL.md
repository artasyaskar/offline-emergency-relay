---
name: release-readiness
description: >-
  Verifies AFTERNET Android release packaging, signing hygiene, debug-tool
  stripping, lint checks, checksum generation, and end-user installation
  readiness. Use when preparing or auditing a distributable release APK.
---

# Release Readiness Checklist

Use this runbook before producing or distributing an Android release APK.

## Security & Secret Hygiene

1. Verify `git status` and `.gitignore` ensure no `*.jks`, `*.keystore`, `*.p12`, `*.pfx`, `keystore.properties`, `signing.properties`, `.env*`, `*.db`, or `*.apk` files are tracked.
2. Confirm release signing reads credentials strictly from environment variables or a gitignored file outside version control. Never request keystore credentials in chat.
3. Confirm `BuildConfig.DEBUG` gates all developer fault injection (`StorageFaults`, `MessagingFaults`, `DevTransferFaults`, `DevSwitches`, `DeveloperMessageTest`) and raw BLE `DiagnosticsScreen` out of release UI.
4. Confirm `backup_rules.xml` and `data_extraction_rules.xml` exclude databases and SharedPreferences.

## Build & Quality Gates

1. Run protocol tests: `powershell -NoProfile -ExecutionPolicy Bypass -File scripts\run-protocol-tests.ps1`.
2. Run Android tests & lint:
   ```powershell
   Push-Location android-app
   .\gradlew.bat :app:testDebugUnitTest :app:lintRelease :app:assembleRelease --no-daemon
   Pop-Location
   ```
3. Verify R8/ProGuard mapping keeps `kotlinx.serialization` models and Room entities intact without runtime crashes.
4. Verify APK signature (`apksigner verify --verbose <apk>`) and compute SHA-256:
   ```powershell
   Get-FileHash <path-to-release-apk> -Algorithm SHA256
   ```
5. Confirm installation instructions require no Android Studio, ADB, USB debugging, or laptop.
6. Update `.kiro/specs/android-release/` and `IMPLEMENTATION_STATUS.md` with exact artifact path, versionCode/versionName, and checksum.

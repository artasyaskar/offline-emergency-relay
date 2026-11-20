# Feature Specification: Android Release Packaging & Distribution (Milestone 7)

**Domain:** `.kiro/specs/android-release/`  
**Status:** `IMPLEMENTED` (R8-minified/shrunk unsigned release APK builds cleanly at 2.13 MB with externalized signing config & install guide; final signed release APK awaits maintainer's local external keystore)

## Requirements

- Stable application ID (`com.afternet`), monotonic `versionCode` (`3`), semantic `versionName` (`0.3.0-beta`).
- Release build type with R8/ProGuard verification (`isMinifyEnabled = true`, `isShrinkResources = true`, keeping `kotlinx.serialization`, `com.afternet.protocol.**`, `com.afternet.gateway.**`, Room entities/DAOs/rows, and Compose cleanly).
- Debug diagnostics and fault-injection controls strictly excluded from release builds (`BuildConfig.DEBUG`).
- Signing credentials provided strictly via environment variables (`AFTERNET_KEYSTORE_*`) or gitignored external `android-app/keystore.properties` — never committed, never requested in chat.
- Reproducible release APK with published SHA-256 checksum and ordinary-user installation instructions (`docs/RELEASE_AND_INSTALLATION_GUIDE.md`) requiring no Android Studio, ADB, USB debugging, or laptop.
- GitHub Actions workflow (`.github/workflows/build-apk.yml`) covering Android tests/lint/debug/release + FastAPI `pytest` + React dashboard build.

## Linked Tasks

| ID | Task | Status |
|---|---|---|
| REL-1 | Externalized signing configuration (env vars `AFTERNET_KEYSTORE_*` / gitignored `keystore.properties`) | `IMPLEMENTED` |
| REL-2 | R8 minification, resource shrinking & ProGuard verification (`:app:minifyReleaseWithR8`, `:app:lintVitalRelease`, `:app:assembleRelease` -> 2.13 MB) | `AUTOMATED_TESTED` |
| REL-3 | Signed release APK build, `apksigner` verify, and final signed SHA-256 checksum (requires maintainer's local keystore outside repo) | `IN_PROGRESS` |
| REL-4 | Ordinary-user installation guide & sanitized public Git export guide (`docs/RELEASE_AND_INSTALLATION_GUIDE.md`) | `IMPLEMENTED` |
| REL-5 | Clean GitHub Actions CI build verification (workflow updated; remote CI run pending push approval) | `IMPLEMENTED` |

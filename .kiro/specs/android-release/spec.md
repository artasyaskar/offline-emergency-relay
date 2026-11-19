# Feature Specification: Android Release Packaging & Distribution (Milestone 7)

**Domain:** `.kiro/specs/android-release/`  
**Status:** `NOT_STARTED` (debug APK builds today; signed release packaging scheduled for Milestone 7)

## Requirements

- Stable application ID (`com.afternet`), monotonic `versionCode`, semantic `versionName`.
- Release build type with R8/ProGuard verification (keeping `kotlinx.serialization`, Room entities/DAOs, and Compose cleanly) and resource shrinking.
- Debug diagnostics and fault-injection controls strictly excluded from release builds (`BuildConfig.DEBUG`).
- Signing credentials provided strictly via environment variables or gitignored external file — never committed, never requested in chat.
- Reproducible release APK with published SHA-256 checksum and ordinary-user installation instructions requiring no Android Studio, ADB, USB debugging, or laptop.
- GitHub Actions workflow (`.github/workflows/build-apk.yml`) verified from a clean checkout.

## Linked Tasks

| ID | Task | Status |
|---|---|---|
| REL-1 | Externalized signing configuration (env vars / gitignored properties) | `NOT_STARTED` |
| REL-2 | R8 minification, resource shrinking & ProGuard verification | `NOT_STARTED` |
| REL-3 | Signed release APK build, `apksigner` check, and SHA-256 checksum | `NOT_STARTED` |
| REL-4 | Ordinary-user installation guide (no USB/ADB required) | `NOT_STARTED` |
| REL-5 | Clean GitHub Actions CI build verification | `NOT_STARTED` |

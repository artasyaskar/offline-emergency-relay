# Android Architecture Rules

- Gradle root is `android-app/` (modules `:app` and `:protocol` via `../protocol`). Dependency versions live in `android-app/gradle/libs.versions.toml`.
- Platform targets: `compileSdk = 36`, `targetSdk = 36`, `minSdk = 26`, Java 17, Kotlin 2.0.21, AGP 8.9.1, Room 2.6.1 (KSP), Compose Material 3.
- `AfternetApplication` owns process-wide singletons (`localDeviceId`, `AfternettDatabase`, `ReportRepository`, `TransportManager`, `OutgoingDelivery`, `AppPreferences`).
- `ReportRepository` is the sole writer to Room (`emergency_messages`, `copy_state`, `peer_delivery`). All multi-table writes must execute inside `database.withTransaction`.
- Room migrations MUST be strictly additive (`MIGRATION_1_2`, `MIGRATION_2_3`, ...). Destructive fallback migrations are forbidden on databases holding emergency reports.
- `AndroidManifest.xml` keeps BLE optional (`android:required="false"`), `usesCleartextTraffic="false"`, backup exclusion rules (`backup_rules.xml`, `data_extraction_rules.xml`), and `android:supportsRtl="true"` for Urdu RTL support.
- Support small phones (~320dp width), tablets/landscape (`NavigationRail` on medium/expanded widths), large font scaling, light/dark themes, TalkBack semantics, and minimum 48dp touch targets.
- Authoritative references: `.kiro/steering/tech.md`, `.kiro/specs/android-application/`.

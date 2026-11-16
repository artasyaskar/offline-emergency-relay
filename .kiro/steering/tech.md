# AFTERNET technical guidance

## Android application (`android-app/`)

- Kotlin 2.0.21, Android Gradle Plugin 8.9.1, Gradle 8.11.1, Compose BOM 2024.12.01, Material 3.
- Room 2.6.1 with KSP. Schema version 2 with the additive migration `MIGRATION_1_2`. Never use destructive migrations on data that holds reports.
- minSdk 26, targetSdk 36, compileSdk 36.
- Coroutines 1.9.0, lifecycle 2.8.7.
- Version catalog: `android-app/gradle/libs.versions.toml`.
- Build from `android-app/` with `gradlew.bat :app:assembleDebug --no-daemon`. JDK 17 is required.
- The app depends on the `:protocol` module.

## Protocol module (`protocol/`)

- Pure Kotlin/JVM with kotlinx-serialization. No Android types. Shared by the Android app and by any future JVM gateway tooling.
- Wire format: `docs/AFTERNET_PROTOCOL.md`. Frame kinds 0x01 to 0x06 (HELLO, MESSAGE, ACK_NACK, INVENTORY, PING, PONG).
- Tests: JUnit through `kotlin-test-junit`. Run with `gradlew.bat :protocol:test --no-daemon`.

## BLE transport

- Native Android BLE only: GATT server and client, advertising the AFTERNET service UUID, filtered scanning. No Google Play services and no Nearby Connections in the release path.
- Identity is the AFTERNET device ID from HELLO. Bluetooth addresses are never identities.
- Outgoing attempts are bounded by `OutgoingConnectionPolicy` (cooldown plus exponential backoff). Duplicates are resolved after HELLO by keeping one link per device ID. Do not call `cancelConnection` on a link that is kept.
- Scanner watchdog restarts a silent scan after 5 minutes.
- Heartbeat PING/PONG is foreground-only, negotiated in HELLO. It is liveness evidence only, not evidence that a message was transferred.

## Storage

- Room is the only writer for reports and delivery state. Writes happen in one transaction.
- Original report fields are immutable. The immutable digest decides whether a repeated ID is a duplicate or a conflict.
- Database encryption is not implemented. Do not claim it.

## Developer tooling

- Fault injection, test-report generators, MTU experiments and conflicting-copy generators are in debug-only code. Release builds must not expose them.
- Device-test helper scripts are outside the repository (`C:\Users\DELL\afternet-device-test\`). Do not commit them.

## Testing rules

- Add automated tests for protocol, routing and policy logic. Keep them JVM-only where possible.
- Do not mark a task validated from a unit test. Physical evidence is required.
- Do not introduce device-specific or manufacturer-specific branches. Behaviour must come from runtime capability detection and negotiated protocol.

## Secrets and sensitive files

Never commit keystores, signing passwords, `local.properties`, databases, raw logcat captures or device serial numbers. Signing credentials are read from environment variables or a file kept outside the repository.

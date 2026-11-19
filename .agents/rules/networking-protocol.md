# Networking & Protocol Rules

- `protocol/` (`:protocol`) is pure Kotlin/JVM with zero Android imports. Any wire format, constant, UUID, frame kind, validation rule, or routing change must update `docs/AFTERNET_PROTOCOL.md` and pass `:protocol:test`.
- Native Android BLE GATT (`NativeBleTransport`) is the primary cross-platform transport. Do not replace it with Google Nearby Connections, Wi-Fi Direct, LoRa, or cloud relays.
- Identity is the random UUID `deviceId` exchanged in HELLO — NEVER Bluetooth MAC addresses (which rotate).
- Advertisements MUST carry only the AFTERNET 128-bit service UUID (`a1f70e00-7a0b-4c6e-9b00-000000000001`). Never broadcast emergency content, location, user info, or permanent identifiers. Follow `docs/adr/0001-advertisement-token.md` before proposing advertisement changes.
- Preserve `OutgoingConnectionPolicy` (cooldown + exponential backoff) and the 5-minute scanner watchdog. Do not mark them physically validated until hardware evidence is recorded under `docs/validation/`.
- Receiver rule: NEVER send `ACK STORED` before the Room transaction commits. Conflicting payloads for an existing `messageId` MUST be rejected with `NACK CONFLICTING_DUPLICATE` and never overwrite the original.
- Sender rule: Transport write completion is NOT storage confirmation. Only a session-matched `ACK STORED` / `DUPLICATE_STORED` transitions a peer record to `STORED_BY_PEER`.
- Heartbeat (`PING`/`PONG`) is currently foreground-only liveness detection, not delivery confirmation.
- Authoritative references: `docs/AFTERNET_PROTOCOL.md`, `docs/NETWORKING_ARCHITECTURE.md`, `docs/ADDRESS_ROTATION_AND_IDENTITY.md`.

# AFTERNET Requirements

**Version:** 2.0
**Status legend:** `Designed` = written in the design. `Implemented` = code exists and compiles. `Validated` = tested on physical phones with recorded evidence.

## 1. Product statement

AFTERNET is an open, cross-platform, internet-independent emergency communication protocol for participating Android and iOS devices. It uses native Bluetooth transports and store-carry-forward routing.

AFTERNET is not a universal alert system. Two devices can exchange data only when both run a compatible AFTERNET app. A phone without AFTERNET cannot be forced to receive a report. Universal public alerts require carrier-level Cell Broadcast, which is outside this project.

## 2. Principles

- **P1. Local first.** An SOS is saved on the creating phone before any networking. No network or peer is required to create or keep a report.
- **P2. No central server.** Core functions do not depend on the internet, a cloud service or a gateway.
- **P3. Honest status.** The app never states that help is coming unless a responder acknowledged the report. A peer's storage is not rescue.
- **P4. Cross-platform by design.** No requirement or behaviour depends on a manufacturer or model. Compatibility comes from protocol negotiation and runtime capabilities.
- **P5. No hidden background claims.** Background relay is best effort and limited by the OS. The UI shows the real state.

## 3. Local emergency functions

| ID | Requirement | Status |
|---|---|---|
| L1 | Create an SOS with category, priority, description (1 to 1000 UTF-8 bytes) and optional location. | Designed |
| L2 | Location is attached only when the user enables it for that report. | Designed |
| L3 | The report is committed to local storage before the user sees a success message. | Designed |
| L4 | Reports survive app restart, force-close and device reboot. | Designed |
| L5 | Incident history and detail view work offline. | Designed |
| L6 | The user can cancel a report before it expires. Cancelling stops forwarding. | Designed |
| L7 | Each report has a UUID `messageId`, origin device ID and timestamps. | Designed (protocol). Storage model to be aligned. |

## 4. Transports

| ID | Requirement | Status |
|---|---|---|
| T1 | Native BLE GATT is the primary transport. It does not require Google Play services. | Implemented (Android). Validated: No. |
| T2 | Google Nearby Connections is an optional Android transport. It is never required for SOS or for BLE. | Designed |
| T3 | Transports implement one interface. Each reports availability and real link state. | Implemented (Android) |
| T4 | A transport is used only when it has an established link to the peer. No simulated fallback. | Implemented (Android) |
| T5 | Local Wi-Fi/LAN is an optional future transport for networks without internet. | Designed |
| T6 | Wi-Fi Direct and Wi-Fi Aware are documented as future options. They are not implemented. | Designed |
| T7 | Advertisements contain only the AFTERNET service UUID. | Implemented (Android) |

## 5. Protocol and compatibility

| ID | Requirement | Status |
|---|---|---|
| C1 | A versioned, language-independent protocol is documented in `docs/AFTERNET_PROTOCOL.md`. | Designed |
| C2 | The protocol defines service and characteristic UUIDs, HELLO negotiation, capabilities, envelopes, fragmentation, reassembly, integrity, ACK/NACK, IDs, duplicates, expiry, hops, replication, routing and delivery states. | Designed |
| C3 | Protocol version negotiation picks the highest shared version. Otherwise the link is closed. | Implemented (Kotlin) |
| C4 | Devices report measured capabilities at runtime. | Implemented (Android) |
| C5 | Devices are not rejected for manufacturer or model. | Implemented (Android). Enforced by design: no model checks exist. |
| C6 | Android to iPhone and iPhone to iPhone use native CoreBluetooth with the same UUIDs and rules. | Designed (`docs/IOS_INTEROPERABILITY.md`) |
| C7 | Google Nearby Connections is not the cross-platform BLE protocol. | Designed |
| C8 | Compatibility claims use three statuses: designed, implemented, validated. | Designed (this document and `docs/NETWORKING_ARCHITECTURE.md`) |

## 6. Routing and reliability

| ID | Requirement | Status |
|---|---|---|
| R1 | Each holder stores each message once, keyed by `messageId`. | Designed (protocol). Not implemented. |
| R2 | Duplicate arrivals are not stored twice and do not reset budgets. | Designed |
| R3 | Inventory exchange: send only messages the peer does not list. | Designed. Not implemented. |
| R4 | Priority order: 1 first, then oldest. | Designed. Pure function implemented (`Routing.transferOrder`). |
| R5 | Hop and replication budgets follow binary spray. | Designed. Pure function implemented. Not wired. |
| R6 | Expired messages are not forwarded. | Designed. Partly implemented (validation). |
| R7 | A receiver sends ACK only after its storage transaction commits. | Designed. Not implemented (no storage). |
| R8 | Sender retries: 3 attempts, 10 s ACK timeout, 2 s and 4 s backoff. | Designed. Not implemented. |
| R9 | A successful radio write is never treated as delivery. | Designed. Enforced at API level (`send` returns transport success only). |
| R10 | Interrupted transfers are recovered without duplicates. | Designed. Not implemented. |

## 7. Background relay

| ID | Requirement | Status |
|---|---|---|
| B1 | The user turns relay mode on and off. It is off by default. | Designed |
| B2 | A visible foreground notification shows while relay is active. | Designed. Stub service exists. |
| B3 | The UI shows whether the phone is advertising, scanning, connected, or stopped by the OS. | Designed. Partly implemented (foreground status screen). |
| B4 | Background limits are documented. No guarantee is claimed. | Designed |
| B5 | Relay state is restored after process recreation, without claiming an unbroken connection. | Designed |

## 8. Privacy and security

| ID | Requirement | Status |
|---|---|---|
| S1 | Device identifier is a random per-install UUID. It is not tied to a phone number or account. | Implemented (Android) |
| S2 | Reports and the identifier are excluded from OS backup. | Implemented (Android rules) |
| S3 | Message integrity uses SHA-256 over the body. | Implemented (Kotlin) |
| S4 | Message authenticity (signatures) is future work. Content is treated as unverified. | Designed |
| S5 | Encryption at rest for the local database. | Designed as future work. Not implemented. Must not be claimed. |
| S6 | Link encryption for message characteristics. | Future option. Not implemented. |

## 9. Responders and gateways

| ID | Requirement | Status |
|---|---|---|
| G1 | A gateway device (for example a responder's phone or a laptop) can receive reports and returns `RECEIVED_BY_GATEWAY` after storage. | Designed |
| G2 | `ACKNOWLEDGED_BY_RESPONDER` is set only by an authorized responder action. | Designed. Not implemented. |
| G3 | Responder authentication and dashboard. | Future milestone |

## 10. Development rules

- Build the Android application first. Keep iOS as a documented design until a Mac and iPhone are available.
- Do not delay the local SOS flow for the transport work. Storage and SOS UI come before routing.
- Claims about compatibility, networking or background behaviour require the matching evidence in section 6 of `docs/NETWORKING_ARCHITECTURE.md`.
- The original `android-poc/` project is reference material. It is not migrated blindly.

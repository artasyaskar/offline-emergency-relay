# AFTERNET Lightweight Threat Model & Trust Boundaries

**Version:** 1.2 (`v0.5.0-rc`)  
**Date:** 2026-11-21  
**Scope:** Protocol v1 (hardware-backed ECDSA P-256 authenticity + TOFU key pinning), Android application (offline SOS, native BLE GATT, background `RelayService`), multi-hop routing + BLE receipt propagation, Citizen Web SOS Portal (`?mode=sos`), and local emergency gateway.

This document states honest, verifiable security properties. AFTERNET must never claim cryptographic guarantees (end-to-end encryption, central PKI identity certificates, or encrypted storage) that are not implemented and validated in code.

---

## 1. Trust Boundaries

```text
[Origin Device]  ---(BLE GATT / plaintext JSON + ECDSA sig)--->  [Relay Peer(s)]  ---(BLE or Local LAN)--->  [Local Gateway]  --->  [Authorized Responder]
  (Room SQLite)                                                    (Room SQLite)                              (FastAPI/SQLite)         (Human Verification)
```

| Boundary | What is trusted | What is NOT trusted |
|---|---|---|
| **Origin Device** | Local user input, local Room transaction atomicity, random per-install UUID (`deviceId`), hardware/OS-backed non-exportable `AndroidKeyStore` ECDSA P-256 signing key on Android (`DeviceSigningKey`, with pure-JVM fallback in non-Android unit tests only). | OS cloud backup (excluded via `backup_rules.xml` & `data_extraction_rules.xml`), external networks, cleartext browser WebCrypto on non-HTTPS LANs. |
| **BLE Air Interface / Relay Peer** | SHA-256 envelope digest detects bit corruption. ECDSA P-256 (`SHA256withECDSA` over `immutableDigest`) proves key possession and detects mid-flight payload/metadata tampering. **TOFU key pinning:** Room & Gateway pin `originDeviceId -> first verified senderPublicKey` and reject key changes or stripped-signature downgrades (`NACK INVALID_SIGNATURE` / `HTTP 422`) once pinned. | Confidentiality against passive BLE eavesdroppers (plaintext JSON in v1), first-contact identity against an attacker inventing a **never-before-seen** `originDeviceId` (no global CA/PKI), peer inventory honesty. |
| **Local Emergency Gateway** | Local LAN ingestion persistence, identical Python pure-stdlib FIPS 186-4 ECDSA P-256 & SHA-256 parity check, TOFU per-origin key pinning + signature-downgrade rejection (`HTTP 422 INVALID_SIGNATURE`), token-gated responder ack (`AFTERNET_RESPONDER_TOKEN` via `hmac.compare_digest`), explicit `RECEIVED_BY_GATEWAY` vs `ACKNOWLEDGED_BY_RESPONDER`. | Internet connectivity (not assumed), automatic truth of self-signed citizen claims without human responder verification, browser SOS WebCrypto over cleartext `http://<lan-ip>:8765` (falls back to unsigned v1 + manual GPS). |
| **Authorized Responder** | Human/authorized station confirmation setting `ACKNOWLEDGED_BY_RESPONDER` (propagated back to phones via `/api/v1/receipts` and BLE `RECEIPT` frames). | Peer `ACK STORED` or gateway receipt (never equated with rescue dispatch). |

---

## 2. Threat Analysis & Current Mitigations

| Threat | Risk | Current Mitigation (Verified in Code) | Residual Risk / Future Decision |
|---|---|---|---|
| **False emergency submissions** | Malicious or accidental fake SOS wastes responder effort. | Confirmation step on SOS creation, debounce against double-taps, local cancel option. Responders treat v1 reports as citizen-submitted until verified. | Self-signed ECDSA keys prevent silent tampering in transit, not malicious first-hand false alarms from an anonymous install. Future: optional responder CA / web-of-trust. |
| **Spoofed edits / tampering / signature stripping** | Relay peer alters text/coordinates, swaps public keys, or strips a signature to downgrade an already-pinned origin. | **v0.5.0-rc (`AUTOMATED_TESTED` & `PHYSICALLY_VALIDATED`):** Android phones sign `immutableDigest` using non-exportable `AndroidKeyStore` ECDSA P-256 (`device_sign_hw_keystore=true`, verified in hardware prefs), checked identically by Kotlin (`NACK INVALID_SIGNATURE`) and Python (`HTTP 422`). Both Room and Gateway SQLite enforce **TOFU `originDeviceId` key pinning** (`getPinnedPublicKeyForOrigin`), blocking mismatched keys and stripped-signature downgrades once an origin has a verified key. | **Honest TOFU & legacy boundary:** Unsigned Protocol v1 records remain accepted ONLY if `originDeviceId` has not yet pinned a verified key (including legacy `v0.3.0-beta` records or cleartext HTTP Citizen Portal browser uploads, which lack `crypto.subtle`/GPS over non-HTTPS LANs). Without global CA/PKI, TOFU cannot reject an impostor using a brand-new unseen `originDeviceId`. |
| **Duplicate reports** | Re-sent reports fill storage or distort incident counts. | Primary key on `messageId` in Room & Gateway SQLite; `immutableDigest` comparison returns `DUPLICATE_STORED` without duplicating rows or resetting budgets. | Validated on physical pairs and automated tests. |
| **Modified payloads (ID collision / tampering)** | Peer alters text/location while reusing an existing `messageId`. | ECDSA P-256 rejects altered signed reports immediately; `MessagePolicy.immutableDigest()` detects ID collisions with `NACK CONFLICTING_DUPLICATE` / `HTTP 409`. | Protected against mid-flight alteration on signed payloads even before original arrives. |
| **Unauthorized peers** | Arbitrary nearby BLE device connects to AFTERNET GATT server. | Frame-kind-per-characteristic filtering, strict UTF-8 JSON decoding, `MessagePolicy.validate()` before Room write. | Open peer participation is intentional for opportunistic disaster relay; future link bonding/group keys evaluated in ADR 0001 Option D. |
| **Replay attempts** | Old SOS replayed days later. | `expiresAtMs <= nowMs` rejected with `NACK EXPIRED`; TTL capped at 72 h; `createdAtMs` clock skew capped at +10 min. | Within active TTL window, duplicates are deduplicated by `messageId`. |
| **Location privacy** | Coordinates leaked passively or without consent. | Location is OFF by default per report, never required to save SOS, never placed in BLE advertisements (service UUID only). | Coordinates inside a consented SOS travel in plaintext JSON over BLE GATT in v1; future link encryption (bonding) or gateway-bound encryption is separate work. |
| **Passive BLE tracking** | Observer tracks a phone by advertising identity. | Advertisements contain only the fixed AFTERNET 128-bit service UUID; random OS BLE address rotation preserved (ADR 0001). | Permanent `deviceId` and public key are only disclosed inside GATT HELLO / MESSAGE after connection. |
| **Device loss / physical access** | Someone with physical access reads local SQLite reports. | Reports, `deviceId`, and signing keypair metadata are excluded from OS cloud backup (`backup_rules.xml`, `data_extraction_rules.xml`), and Android private signing keys are stored in non-exportable `AndroidKeyStore` (no plaintext private key in prefs). | **Local SQLite databases (Room & Gateway) remain unencrypted at rest in v1.** Explicitly disclosed in Settings & Privacy UI. Future: SQLCipher evaluation. |
| **Database corruption / partial commit** | Crash mid-write causes orphaned state or false ACK. | Atomic `database.withTransaction` inserting `emergency_messages` + `copy_state` together; `ACK STORED` sent strictly after commit returns. Additive migrations `v1 -> v5` only. | Rollback verified on physical `v0.3.0-beta` and automated Room v5 tests. |
| **Malicious forwarding / flooding / DoS** | Flood of large or rapid messages exhausts storage or radio. | Max body 16 KB, max content 1000 UTF-8 bytes, max hops 16 (default 8), max replication 32 (default 16), binary-spray bounded budgets, `OutgoingConnectionPolicy` backoff, 10 s reassembly timeout, max 3 outgoing links, capped transfer windows. | Per-peer ingestion rate limiting and total storage quota cap remain future enhancements. |
| **Sensitive data in logs** | Emergency descriptions or coordinates leaked to logcat. | Production handlers log `messageId` and truncated `peerId` only; release builds strip debug fault/test panels via R8 (`BuildConfig.DEBUG`). | Ongoing lint/review check to keep emergency `content` and coordinates out of `Log.*` statements. |

---

## 3. Mandatory Honest Disclosures (UI & Documentation)

1. Per-device `AndroidKeyStore` ECDSA P-256 signatures, TOFU `originDeviceId` key pinning, and SHA-256 digests prove key possession and protect against transit tampering/downgrade once an origin has pinned a key; without a global CA/PKI, TOFU cannot authenticate an impersonator creating a previously unseen `originDeviceId`.
2. Local emergency records are stored in standard SQLite (unencrypted at rest in v1) and excluded from OS cloud backups; Android private signing keys are hardware/OS-bound in `AndroidKeyStore` when available (with pure-JVM test fallback).
3. BLE peer transfers carry plaintext JSON in v1, and private LAN gateway HTTP is cleartext on isolated local Wi-Fi (public HTTP hosts are blocked; browser Citizen SOS submissions on cleartext HTTP LAN use unsigned v1 + manual coordinates because WebCrypto/Geolocation require HTTPS or `localhost`). Only share location when you choose to attach it to a specific report.
4. Peer storage (`Stored by nearby peer`) and gateway receipt (`Received by gateway`) do **not** confirm emergency dispatch or rescue; only explicit responder confirmation (`ACKNOWLEDGED_BY_RESPONDER`) does.

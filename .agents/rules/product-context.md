# Product Context & Honesty Rules

- AFTERNET is an offline-first, peer-to-peer emergency communication and store-carry-forward system for participating devices.
- Creating and saving an SOS locally must NEVER require internet, a server, location access, or a nearby peer.
- Always distinguish:
  1. Saved locally on this device (`SAVED_LOCALLY`)
  2. Queued / awaiting transfer (`QUEUED`)
  3. Stored by a nearby peer (`RECEIVED_BY_PEER` / `STORED_BY_PEER`)
  4. Relayed onward (`FORWARDED`)
  5. Received by a local gateway (`RECEIVED_BY_GATEWAY`)
  6. Confirmed by an authorized responder (`ACKNOWLEDGED_BY_RESPONDER` — not yet built)
- NEVER state or imply that help is on the way or emergency services were contacted when a report is saved locally or stored by a peer.
- NEVER claim universal Android compatibility, iOS app availability, continuous background relay guarantees, or encryption/authentication that is not implemented and verified.
- Target users are ordinary people under stress. Release UI must be calm, clear, accessible, and usable without USB debugging, ADB, Android Studio, or a laptop.
- Authoritative product references: `.kiro/steering/product.md`, `.kiro/specs/afternet/requirements.md`.

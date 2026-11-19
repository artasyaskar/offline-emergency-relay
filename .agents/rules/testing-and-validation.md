# Testing & Validation Rules

- Always use truthful verification tiers in code comments, `.kiro/specs/`, and user reports:
  - `IMPLEMENTED`: compiles (`:app:assembleDebug` / `:protocol:compileKotlin`)
  - `AUTOMATED_TESTED`: verified by passing unit, Room, or Compose UI tests
  - `PHYSICALLY_VALIDATED`: verified on real Android hardware with sanitized evidence in `docs/validation/`
  - Software simulations (e.g., 3-node A→B→C routing tests) MUST be explicitly labeled `SOFTWARE SIMULATION` and never called physical multi-hop validation.
- Required test layers:
  1. Protocol JVM tests (`scripts/run-protocol-tests.ps1` / `:protocol:test`) for codecs, framing, digests, validation, routing policy, and `OutgoingConnectionPolicy`.
  2. Database tests for Room migrations, transaction rollback, deduplication, conflict rejection, and delivery-state integrity.
  3. Android & Compose UI tests for navigation, SOS offline save, form validation, permission denial, unavailable location/Bluetooth, cancel flow, small screens (320dp), and large font scaling.
  4. Rendered UI visual inspection (Compose screenshots / previews or emulator captures) to verify actual layout, spacing, contrast, and typography.
- Never promote a feature to `PHYSICALLY_VALIDATED` without dated sanitized logs/records under `docs/validation/`.

# Privacy, Security & Source-Control Safety

- Treat emergency reports and optional coordinates as sensitive user data.
- Location is strictly opt-in per SOS report, never required to save a report, and never broadcast in BLE advertisements.
- Exclude Room databases and SharedPreferences from OS cloud backup and device transfer (`backup_rules.xml`, `data_extraction_rules.xml`).
- Never log full emergency descriptions, raw coordinates, device serials, or private Bluetooth address mappings in unrestricted release logs.
- Be completely honest about current security boundaries (documented in `docs/SECURITY_THREAT_MODEL.md`):
  - SHA-256 checks payload integrity against corruption; it does NOT authenticate sender identity.
  - Local SQLite database is currently unencrypted at rest.
  - BLE GATT characteristics currently carry plaintext JSON over the link.
  - Never claim E2E encryption, digital signatures, or encrypted storage until implemented and validated.
- Source-control safety:
  - NEVER commit keystores (`*.jks`, `*.keystore`, `*.p12`, `*.pfx`), signing passwords/properties, `.env*`, `local.properties`, `*.db*`, `*.apk`, raw unredacted logs (`continuous-*.txt`), or personal notes (`updated_chatgpt_recommendations.txt`).
  - NEVER rewrite Git history or push to remote repositories without explicit user approval.
  - Keep unredacted device captures and address mappings outside the repository.

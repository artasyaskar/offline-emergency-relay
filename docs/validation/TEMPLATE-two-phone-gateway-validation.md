# Physical Validation Record — Two-Phone BLE + Offline LAN Gateway (Template)

> Copy this template into a dated folder such as `docs/validation/2026-11-XX-realme-itel-laptop-gateway/README.md` after running the live physical test. Redact all device serial numbers, Bluetooth MAC addresses, Wi-Fi passwords, and real personal details before committing.

- **Date:** `YYYY-MM-DD`
- **APK Tested:** `app-release.apk` (`com.afternet`, `versionCode = 3`, `versionName = 0.3.0-beta`)
- **Signed APK SHA-256:** `<paste output of Get-FileHash app-release.apk -Algorithm SHA256>`
- **apksigner verify:** `PASS / FAIL`
- **Test Data Policy:** Synthetic emergency reports ONLY (`[SYNTHETIC DEMO]`)

## Devices & Network

| Role | Device Model | Android Version | Notes |
|---|---|---|---|
| Phone A (Origin) | realme Note 50 | Android 15 (SDK 35) | Mobile data OFF, internet OFF |
| Phone B (Carrier) | itel A50C | Android 14 | Mobile data OFF, isolated Wi-Fi to laptop |
| Phone C (Optional 2nd Hop) | `<N/A or SEGO Note 70 / Samsung A21s>` | `<SDK>` | Leave `N/A` if two-phone test only |
| Laptop Gateway | Windows 11 laptop | Python 3.11 / FastAPI | Bound to `0.0.0.0:8765`, Private LAN Wi-Fi (`192.168.x.x`), WAN disconnected |

## Step-by-Step Observed Results

| # | Step | Result (`PASS`/`FAIL`/`NOT_RUN`) | Observed Evidence / Notes |
|---|---|---|---|
| 1 | Signed release APK installs directly via Files app (no ADB/USB) | | |
| 2 | Debug diagnostics & fault toggles absent in release build | | |
| 3 | Phone A creates synthetic SOS offline (`Saved on this device`) | | Message ID prefix: `________` |
| 4 | Phone A → Phone B native BLE transfer, Room persist, `ACK STORED` | | Phone A state: `Stored by nearby peer` |
| 5 | Phone A Bluetooth disabled; Phone B retains carried report across reopen | | |
| 6 | *(Optional 3-phone only)* Phone B → Phone C BLE forward (`INVENTORY` → `INVENTORY_REQUEST` → `MESSAGE` → `ACK STORED`) | `NOT_RUN` | |
| 7 | Laptop starts `run_gateway.ps1` on isolated Wi-Fi (`0.0.0.0:8765`); dashboard opens at `127.0.0.1:8765` | | |
| 8 | Carrier phone taps **Test** on `http://192.168.x.x:8765` → **Gateway Online** | | |
| 9 | Carrier phone taps **Sync Reports** → gateway returns `STORED`, phone records `RECEIVED_BY_GATEWAY` | | |
| 10 | Re-syncing creates `0` duplicates (`0` pending / `DUPLICATE_STORED`) | | |
| 11 | Laptop dashboard displays real synthetic report as `RECEIVED_BY_GATEWAY` (NOT rescued) with offline coordinate panel | | Screenshot: `02-gateway-received-synthetic.png` |
| 12 | Explicit responder acknowledgement (with `AFTERNET_RESPONDER_TOKEN` if enabled) sets `ACKNOWLEDGED_BY_RESPONDER` | | Screenshot: `03-gateway-responder-ack-synthetic.png` |
| 13 | Gateway restart preserves SQLite incident & responder acknowledgement | | |

## Honest Scope Statement

- Two-phone physical BLE + offline local-LAN laptop gateway integration: `<PASS / PENDING>`
- Three-phone physical `A → B → C` BLE forwarding: `<NOT_RUN (verified via automated software simulation only) / PASS>`

# Feature Specification: Android Product Application

**Domain:** `.kiro/specs/android-application/`  
**Master spec:** [../afternet/requirements.md](../afternet/requirements.md)  
**Status vocabulary:** `NOT_STARTED` | `IN_PROGRESS` | `IMPLEMENTED` | `AUTOMATED_TESTED` | `PHYSICALLY_VALIDATED` | `BLOCKED` | `DEFERRED`

## Scope

Transforms the existing working Android offline SOS + BLE prototype into a calm, accessible, responsive emergency-response product without replacing the native BLE transport or Room persistence layer.

## Requirements & Design Decisions

1. **Design System (`com.afternet.ui.theme`, `com.afternet.ui.components`):**
   - Brand palette: Deep Navy `#0D1B2A`, Deep Teal `#087F78`, Soft Mint `#74D3C3`, Warm White `#F4F6F5`, Primary Text `#172536`, Secondary Text `#667587`, Emergency Red `#D9485F` (SOS & critical states only), Warning Amber `#D99A32`.
   - Full Light and Dark themes + semantic color tokens (`success`, `warning`, `critical`, `info`, `disabled`, `unavailable`, `neutral`).
   - Bundled offline fonts in `res/font/` with license files in `assets/licenses/`: Manrope (headings), Inter (body/UI), Roboto Mono (IDs/timestamps/telemetry).
   - Restrained 3D-inspired layered surfaces (subtle top highlight, crisp border, controlled elevation) respecting OS reduced-motion settings.
2. **Navigation & Layout:**
   - Top-level destinations: Home, Reports, Nearby, Settings (`NavigationBar` on compact phones, `NavigationRail` on medium/expanded widths & landscape).
   - Persistent, unmistakable SOS creation entry point.
   - Onboarding on first launch (contextual permissions only; never asks for Bluetooth/Location up front; explains offline-first limits honestly).
3. **Functional Screens Connected to Real Room & BLE State:**
   - **Home:** Real Bluetooth/BLE/peer status, real Room counts, status clarity legend, tactile SOS CTA, recent real incidents. Zero fabricated peers or statistics.
   - **Navigation & Alerts:** Top-level destinations Home, Reports, Nearby, Settings (`NavigationBar` / `NavigationRail`). One-time auto-permission prompt + automatic `RelayService` startup when Bluetooth is enabled (`autoRelayEnabled`), plus Settings switches for Auto-Start BLE Relay and 3 kHz Alert Sound. `IncomingSosAlertNotifier` dispatches high-priority lock-screen notifications (`afternet_sos_alerts_v2` with bundled `res/raw/sos_alert_3khz.wav` on `USAGE_ALARM`), haptics, in-app top alert banner, and deep-link tap (`singleTop`) on new critical P1–P4 SOS reports, while keeping P5 Safe Check-Ins quiet.
   - **SOS Creation:** 7 product categories (`Medical`, `Fire`, `Rescue`, `Flood`, `Violence`, `Infrastructure`, `Other` — legacy v1 categories still accepted for backward compatibility), priority 1–5, UTF-8 byte-counted description, optional affected people count, optional multi-provider location (`LastKnownLocation` trying `FUSED_PROVIDER` -> `NETWORK_PROVIDER` -> `GPS_PROVIDER` + honest indoor guidance, never blocking save), confirmation step + double-tap guard, transactional Room save before non-blocking BLE `pumpAll()`.
   - **Reports:** Filterable by origin (All / Created here / From peers) and status (Awaiting transfer / Stored by peers / Expired & Cancelled), backed by `ReportRepository.reports`.
   - **Incident Details:** Full honest status, origin, metadata, optional location + accuracy + capture time, per-peer `peer_delivery` records, monospace message ID, honest cancel confirmation.
   - **Nearby & Relay:** User-friendly BLE discovery toggle, live peer node visual (real links only), friendly connection health, permission guidance, honest foreground-only disclosure.
   - **Settings & Privacy:** Relay preferences, permission status, theme selector, retention info, honest privacy & unencrypted-storage disclosure, About/Version, and `BuildConfig.DEBUG`-gated Developer Diagnostics.
4. **Accessibility & Localization:**
   - Min 48dp touch targets, TalkBack semantics, usable at 320dp compact width and large font scale, `android:supportsRtl="true"`, English + reviewed Urdu (`res/values-ur/strings.xml`).

## Linked Tasks

| ID | Task | Status | Evidence |
|---|---|---|---|
| APP-1 | Brand tokens, Light/Dark themes, semantic colors, offline Manrope/Inter/Roboto Mono fonts + licenses | `AUTOMATED_TESTED` | `com.afternet.ui.theme.*`, `res/font/`, `assets/licenses/` |
| APP-2 | Reusable restrained-depth components & adaptive navigation shell | `AUTOMATED_TESTED` | `com.afternet.ui.components.*`, `MainActivity.kt` |
| APP-3 | Onboarding screen with honest offline/permission disclosures | `AUTOMATED_TESTED` | `OnboardingScreen.kt`, `01-onboarding-light.png` |
| APP-4 | Home dashboard connected to real Room + BLE flows | `AUTOMATED_TESTED` | `HomeScreen.kt`, `02-home-light.png`, `03-home-dark-empty.png` |
| APP-5 | SOS creation screen (7 categories, `[SAFE CHECK-IN]` preset, `+ Attach Medical ID`, affected people, full-row location toggle + capture timestamp, confirmation, Room commit -> BLE pump) | `AUTOMATED_TESTED` | `CreateSosScreen.kt`, `ReportRepository.kt`, `04-create-sos-light.png` |
| APP-6 | Reports history, Incident detail (`QrCodeCanvas` + resource tags), Nearby & Relay (RSSI + LAN discovery + `AirGapPacketImporter` + advisories), Rescue Beacon, Incoming 3 kHz Alert & Heads-Up Notifier (`IncomingSosAlertNotifier`), & Settings (`ICE Card` + Auto-Relay/Alert toggles) | `AUTOMATED_TESTED` | `ReportsScreen.kt`, `ReportDetailScreen.kt`, `NearbyScreen.kt`, `SettingsScreen.kt`, `IncomingSosAlertNotifier.kt`, `res/raw/sos_alert_3khz.wav` |
| APP-7 | Debug-only gating for Developer Diagnostics & fault controls (`BuildConfig.DEBUG`) | `AUTOMATED_TESTED` | `SettingsScreen.kt`, `MainActivity.kt`, `:app:assembleRelease` |
| APP-8 | English + Urdu RTL string resources & accessibility audit | `AUTOMATED_TESTED` | `res/values/strings.xml`, `res/values-ur/strings.xml`, `08-home-320dp-largefont.png`, `09-home-urdu-rtl.png` |
| APP-9 | Automated Compose UI + Room + Lifecycle + Alert + Simulation tests + rendered screenshot inspection | `AUTOMATED_TESTED` | `AfternetUiAndScreenshotTest` (`11`), `ReportRepositoryRoomTest` (`10`), `ThreeNodeRoutingSimulationTest` (`8`), `UiStateFormattersTest` (`5`), `LocalGatewayClientTest` (`4`), `BleRadioLifecyclePolicyTest` (`4`), `IncomingSosAlertPolicyTest` (`4`), `SurvivalFeaturesTest` (`3`) — `49 / 49` passing |

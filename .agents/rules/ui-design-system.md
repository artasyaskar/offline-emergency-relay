# AFTERNET Product Design System Rules

- Visual identity: calm, trustworthy, authoritative emergency-response instrument with a restrained 3D-inspired layered surface aesthetic (subtle top highlight rims, crisp hairline borders, controlled shadow depth). Avoid neon glows, heavy glassmorphism, cluttered cards, or generic AI dashboard aesthetics.
- Brand colour tokens (`com.afternet.ui.theme.Color.kt`):
  - Deep Navy `#0D1B2A`, Deep Teal `#087F78`, Soft Mint `#74D3C3`, Warm White `#F4F6F5`
  - Primary Text `#172536`, Secondary Text `#667587`
  - Emergency Red `#D9485F` (RESERVED strictly for primary SOS actions and genuinely critical/error states)
  - Warning Amber `#D99A32`
- Provide full Light and Dark themes plus semantic tokens (`success`, `warning`, `critical`, `info`, `disabled`, `unavailable`, `neutral`).
- Typography (`com.afternet.ui.theme.Type.kt`), bundled offline in `res/font/` with license files in `assets/licenses/`:
  - Headings: Manrope
  - Body & UI labels: Inter
  - Technical IDs, timestamps, coordinates, telemetry: Roboto Mono
- Navigation: clear top-level destinations (**Home**, **Reports**, **Nearby**, **Settings**) via `NavigationBar` on phones and `NavigationRail` on wider/landscape layouts, with SOS creation always immediately reachable.
- Accessibility & localization: minimum 48dp touch targets, WCAG-compliant contrast, TalkBack semantics (`heading`, `role`, `contentDescription`, full-row toggleables), reduced-motion compliance, usable down to 320dp width and large font scaling, English + Urdu RTL (`res/values-ur/strings.xml`).
- Keep raw GATT jargon out of user-facing screens; reserve it for debug-only Developer Diagnostics.

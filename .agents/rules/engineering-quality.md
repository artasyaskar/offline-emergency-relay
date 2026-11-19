# Engineering Quality Standards

- Preserve the existing working protocol (`protocol/`), native BLE transport (`NativeBleTransport`), and Room persistence (`ReportRepository`). Extend cleanly rather than rewriting or duplicating logic.
- Maintain clear package boundaries and single responsibility: UI composables must not reach into raw GATT callbacks or bypass `ReportRepository`.
- Keep functions small, strongly typed, and explicit about failure modes. Never silently swallow exceptions or leave non-functional placeholder buttons in product screens.
- Use Kotlin Coroutines and Flow properly with lifecycle-aware collection (`collectAsStateWithLifecycle` / `LocalLifecycleOwner` from `lifecycle-runtime-compose`). Never block the main thread with I/O or Room calls.
- Avoid hidden global mutable state that breaks process restart recovery. Authoritative state belongs in Room or explicit local preferences.
- Never hardcode manufacturer or device-model conditionals. Derive behavior from runtime capabilities and negotiated protocol fields.
- Gate all developer fault-injection controls and raw BLE diagnostics strictly behind `BuildConfig.DEBUG`.
- Every screen must handle loading, empty, success, and error states honestly using real application state.
- Never claim a build or test succeeded without executing it and reading its actual output.

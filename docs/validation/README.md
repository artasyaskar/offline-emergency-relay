# Validation evidence

This folder holds physical-device test records. A feature is marked **Physically validated** only when a dated record here shows the result.

## Record format

Create one file per test session, named `YYYY-MM-DD-<short-description>.md`, with:

1. **Devices:** model, Android version, Bluetooth and Google Play services version if known, APK version (`versionName` and commit).
2. **Protocol steps:** one row per step with the observed result. Steps come from `AFTERNET_PROTOCOL.md` section 3.3 (link establishment), plus any later message steps.
3. **Measured capabilities:** the values shown on the diagnostics screen, for each device.
4. **Failures:** what was observed and the reason shown in the app.
5. **Conclusion:** only what the rows above support.

Do not record estimates or expected results as observations. Leave a step blank when it was not run.

## Status

No validation sessions have been recorded yet.

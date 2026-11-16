# AFTERNET product guidance

AFTERNET is an offline emergency communication application for Android. Phones create emergency reports and pass them to nearby phones over Bluetooth Low Energy, without internet. A laptop gateway on a local network is planned.

## What the product must do

- Save an emergency report on the phone before any transmission is attempted.
- Keep the original report unchanged. Only the delivery state of each copy changes.
- Send an acknowledgement only after the receiving phone has committed the report to its local database.
- Prevent duplicate records for the same message ID. A repeated ID with different content is rejected, not merged.
- Survive restarts, interrupted transfers and dropped links, without claiming delivery that did not happen.

## What the product must never claim

- Help has been dispatched or a responder has been informed. Only an authorised responder acknowledgement can say that, and that path is not built yet.
- Universal Android compatibility. Compatibility is claimed per tested device pair, with the validation record linked.
- iOS support. iOS is designed (`docs/IOS_INTEROPERABILITY.md`) and not built.
- Background operation guarantees. The current heartbeat runs only while the app process is active.
- Encryption or privacy protection that has not been implemented and validated.

## Users

Ordinary people in an emergency with a phone, not necessarily technical. The release application must not need a laptop, USB cable, ADB or Android Studio. Developer tools (fault injection, test reports, MTU experiments) exist only in debug builds.

## Visual and interaction direction

Calm, trustworthy and professional. Restrained, layered surfaces, a controlled shadow scale, no heavy 3D rendering. Emergency red is used only for critical SOS actions and genuinely critical states. Text contrast meets accessibility guidance. Animations respect reduced-motion settings and must not be required to use a critical function.

## Status vocabulary

Use the labels from `docs/AFTERNET_PROTOCOL.md`. Keep physical validation separate from automated tests. A task is "validated" only with evidence under `docs/validation/`.

# CashTracker AppCore integration

Ported from HatchTracker release 1.1.7, commit f4a12344a3b161493c33f8f06779e51e0c9204ff.

- Public release policy: appcore-2026 Firestore `simpleReleases/cashtracker_android_production`, same v2 schema, optional release only. The APK must use CashTracker package and current installed signing certificate, expected bytes and SHA-256; only own GitHub release assets or CashTracker central AppCore release asset are accepted.
- Local foreground checks and six-hour best-effort periodic check; optional automatic download while the app is active, Wi-Fi/unmetered by default. Android requires user confirmation for APK installation.
- Push is opt-in and only enabled in a build provisioned with its own Firebase app registration in appcore-2026. Supply ignored app/google-services.json and build with -PcashtrackerAppCore=true. AppCore administrators must provision the CashTracker project and appropriate release read, anonymous registration, token write/delete and topic sending rules; never reuse another project's registration. Topics: appcore_v2_cashtracker_android_all, appcore_v2_cashtracker_android_v<build>, appcore_v2_cashtracker_android_updates. Registry: registeredDevices/cashtracker/items/<uid>, cashtrackerPushSubscriptions/<uid>. No financial/customer data transmitted.
- Server-side publishing, rules, push delivery, and permanent signing credentials are prerequisites; do not claim these are active solely from client build. Release builds need the same permanent key as the installed production APK. Debug builds are not production update targets.

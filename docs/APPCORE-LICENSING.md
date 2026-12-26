# CashTracker Licensing SDK checkpoint — not an enabled trial build

Base: v1.0.9 / feat/permanent-deletion / 3f551654d5bf5d6a0ac03f2ebd2955cde832c513.
This branch adds SDK source only; existing application UI, release version, signing, build settings, backups and business data are unchanged. The production app is not locked.

## Implemented
- LeaseGate: pure Java ES256 signature verification with pinned key IDs supplied by host, exact app/Google Firebase UID/device-key SHA-256/version binding; signed challenge ID checked on fresh response. Calculates deadline using monotonic request-start anchor; fails closed on reboot, unavailable boot counter, monotonic rollback, expiry, wrong binding and tampered signature.
- AndroidLeaseSupport: JSONObject parser, Settings.Global.BOOT_COUNT + elapsedRealtime, AtomicFile under noBackupFilesDir; HMAC integrity envelope with a non-exportable Android Keystore key. No user-adjustable wall clock, no re-anchoring from stored license. This cannot defend a fully compromised/rooted OS on its own.
- AndroidDeviceKey: persistent hardware-backed P-256 key, original attestation chain and fresh ephemeral hardware attestation and proof on each request. SHA-256(challenge) for initial challenge, SHA-256(challenge + ":" + deviceId) for fresh attestation; raw ES256 signatures. The server MUST validate both chains, app/package/signer/version/boot, original key and fresh challenge binding, Play Integrity and revocation. Fresh challenge proof cannot completely eliminate sophisticated relays.
- LicenseApi: challenge/activation/renewal HTTPS client, no redirects, no token persistence, verified lease accepted before storage; requires actual Firebase Google UID and tokens provided by host. No endpoint enablement or public verification keys committed.

## Verification
The pure JVM LeaseGate and standalone self-test were compiled locally using JDK ToolProvider with Java 17 source/target and run successfully. Eleven checks passed. No Android SDK or Gradle toolchain was available, so Android adapters and APK build have not yet been compiled or exercised. The pure test uses a deterministic parser and real ECDSA signatures, not Android JSONObject parsing.

## Next before integration
1. Provision and verify AppCore isolated Worker, Firestore policy, hardware attestation verifier and signer key ID/public keys. Never add a permissive verifier.
2. Compile on Android API 26-36. Test hardware KeyStore availability, sideloaded Play Integrity, raw/DER certificate checks, reinstallation, reboot, rollback and device reset. Test Android JSONObject strict parsing. Explicitly review all SDK APIs for minSdk 26.
3. Connect the verified named GoogleAccountSession using actual Firebase UID (not the local email-derived account ID); initialize App Check early. Implement renewal UI, lifecycle timer, sign-out invalidation, app gate and safe distributed gates over business operations and WorkManager. On license expiry preserve data, allow renew/update only, never delete a user's data. Finish already-started atomic writes safely but prevent new work.
4. Enable R8 on protected release, verify signed APK, run full end-to-end test and only then release. No official APK or production deployment in this checkpoint.

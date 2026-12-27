# CashTracker 1.1.0 — staged automatic trial integration
Candidate build code 13. Source-only; do not release or change the installed APK
until the user completes their feedback collection and the full Android build,
signing continuity and real-device tests succeed.

AppCore's optional automatic trial is requested only for an unbound code-free
activation. The existing Google/App Check, hardware attestation, signature, exact
account/device/build binding and monotonic expiration gate are unchanged. No trial
or permanent access is inferred locally; the two new flags are read from a
properly signed lease and are used only for presentation. Old server versions
simply ignore the opt-in field. Existing code activation and renewal, including
the stored license-ID hint on upgrade, retain priority.

Display the existing login-check dialog with the eligible trial success text and
actual remaining duration only after acceptance of the signed automatic trial.
The remaining date is based on the existing monotonic clock, not device wall
time. The dialog closes automatically; recheck the same verified account epoch
and active local lease before proceeding. In Settings, a signed permanent full
license displays "دائم" / "بدون انتهاء" while the short offline lease and
authoritative cancellation handling remain unchanged.

The automatic trial option is OFF by default in the separate AppCore candidate.
Do not publish either component or create real trial entitlements during local
tests. Cancelled/expired trials still need normal paid activation; financial data
and account-scoped local storage are never cleared by the trial changes.

Tests: existing pure JVM gate/status/policy tests plus signed flags and the
opt-in restrictions. Full Android compile/device verification is a separate
release gate; no APK has been built here.

# CashTracker smart storage
Adapted from HatchTracker 1.1.7 account-bound Drive authorization, immutable revision, recovery and baseline protocol. No change to HatchTracker or AppCore. CashTracker uses the Credential Manager Google identity for explicit selection separate from Firebase anonymous AppCore auth; When configured, named Firebase Auth validates the account independently of anonymous AppCore. The Android OAuth registration must match the installed signing fingerprint.

- Settings: Account, Storage & sync, Backup & restore. Tap representative header to open account.
- Saved collections, customers, receipts and invoice photos synchronize to the selected account via drive.file. Active draft and representative preferences stay locally per device. Drive revisions are immutable and checksummed; divergent histories stop without overwriting. Open a new sheet before pulling a change to the currently open saved sheet.
- No additional sync password by default. Optional encrypted revisions use the existing AES-GCM/PBKDF2 archive crypto; password is encrypted locally with Android Keystore. Old revisions are not rewritten. An encrypted history cannot silently downgrade. Manual portable backups preserve the current optional-encryption setting.
- WorkManager checks every 15 minutes subject to Android constraints, queues a delayed sync after saved edits, and can create daily private local backups (last seven). Explicit consent before sending business records to the selected Google account. Recovery snapshots stay local; not a substitute for exported backups.
- Firebase project/configuration is unchanged; CI optionally consumes CASHTRACKER_FIREBASE_JSON and existing permanent signing credentials CASHTRACKER_KEYSTORE_BASE64, CASHTRACKER_STORE_PASSWORD, CASHTRACKER_KEY_ALIAS, CASHTRACKER_KEY_PASSWORD. If signing credentials are unavailable the workflow produces an unsigned release and SDK signing tools. A trusted local signer may inject the authorized CashTracker-only Firebase client asset, align and sign with the existing permanent key. Never publish signing material or client configuration to GitHub. Google OAuth and actual Drive operations require device/account validation.

### Optional PDF archive
PDF export is a separate, off-by-default, per-link consent under Storage and
Sync. It processes saved sheets from the exact successful data-sync snapshot,
never the active draft. Automatic data sync updates the managed PDF when
enabled; when automatic data sync is disabled, the manual Sync Now action
also updates the archive. Reports go to the private `CashTracker PDF` folder
under the selected and verified Google account, not into the backup or
revision payload. PDFs are readable, not password-encrypted, regardless of
data encryption. Receipt inclusion requires a second opt-in. A stable sheet
ID, source hash, and Drive checksum identify the managed report; unchanged
reports are skipped, existing reports are updated by file ID, and Drive
pre-generated IDs are journaled before creation to handle ambiguous retries.
Manual exports are separate. Conflicting or externally modified managed
reports are not overwritten or deleted. Old reports are not automatically
deleted. Disabling the option/unlinking stops further PDF uploads; existing
files remain in Drive. At most ten changed reports are processed each sync,
and pending reports continue on subsequent syncs. A PDF failure cannot undo
or alter a successful financial-data sync.

# Daily sales — isolated development branch
Baseline: CashTracker 1.0.9 (build 10), commit 3f551654d5bf5d6a0ac03f2ebd2955cde832c513.
No changes to official distribution, package/signature, AppCore or existing financial ledger.
- Optional 86-item company catalog; no inferred pack counts; corrected popcorn Argentina/Brazil 20 kg.
- Pulses and spices accept quarters; rice, flour, sugar and large sacks accept only whole quantities.
- Store integers representing quarters, never floating point. Edit the whole quantity directly in the row; a compact strip selects quarter/half/three quarters when permitted. Reject decimal input.
- Daily totals per rep, date, and product, independent of customer collections and remittances.
- Planned: local persistence, catalog management and safe import, historic snapshots, sales-only reporting, A4 company-style print, backup/sync compatibility, Android UI tests.
- The company template is opt-in; other users are not required to use it.

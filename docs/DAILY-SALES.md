# Daily sales — isolated development branch
Baseline: CashTracker 1.0.9 (build 10), commit 3f551654d5bf5d6a0ac03f2ebd2955cde832c513.
No changes to official distribution, package/signature, AppCore or existing financial ledger.
- Optional 86-item company catalog; no inferred pack counts; corrected popcorn Argentina/Brazil 20 kg.
- Pulses and spices accept quarters; rice, flour, sugar and large sacks accept only whole quantities.
- Store integers representing quarters, never floating point. Edit the whole quantity directly in the row; a compact strip selects quarter/half/three quarters when permitted. Reject decimal input.
- Daily totals per rep, date, and product, independent of customer collections and remittances.
- Planned: local persistence, catalog management and safe import, historic snapshots, sales-only reporting, A4 company-style print, backup/sync compatibility, Android UI tests.
- The company template is opt-in; other users are not required to use it.

## Implemented branch integration
- Home action opens native daily-sales workspace without adding a sixth crowded bottom tab.
- Inline whole-number field, compact fraction strip, search and category filter; daily rows auto-save in atomic per-representative/date records. Saved row identities and units are snapshots.
- Optional company preset; catalog CRUD and bounded CSV/XLSX import requiring an explicit category. Template pack counts remain blank.
- Historic details, per-unit product totals, separate A4 sales PDF and preview via Android printing. The existing collection PDF is unchanged.
- Sales backup entries are path/JSON validated and old remote archives missing existing sales cannot silently erase them.
- Source/JVM quantity harness passed; Android compilation, UI and storage regression are checked in the branch-specific validation workflow. No official release or publication.


## Home card and simplified catalog
- Dedicated home card shows the selected representative's daily count and opens the sales workspace. No duplicate bottom navigation.
- Pack configuration is not entered, imported or printed as a value; the original column stays blank. Only the agreed sales unit and amount are used.

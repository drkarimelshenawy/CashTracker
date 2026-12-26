# Permanent deletion

The payment and invoice controls commit deletion immediately, including saved data, the active draft and attachment directories. Deleting a whole sheet requires two confirmations and resets its active editor. Reports derive their totals from remaining rows.

The only durable deletion metadata is `deleted-ids.json` (opaque sheet, invoice and payment IDs plus affected sheet IDs for managed PDF invalidation). No monetary or receipt data is stored in this file. Local automatic backups and sync recovery ZIPs are rewritten in place; exported backups are filtered on restore when deletion markers are known. Markers are included in subsequent backups and synced snapshots.

When data sync succeeds, obsolete managed Drive revision ancestors and affected automatic PDF files are permanently deleted (not trashed). The current confirmed snapshot is preserved. Historical managed sync snapshots that predate a deletion are no longer available. Manual Drive backup/PDF exports, externally saved files, sent/printed reports, and copies outside the app's authorization remain user-controlled. Old app versions or fresh devices that have not received the markers cannot enforce them; update all clients and sync before relying on deletion across devices. Conflicting cloud revisions are not silently overwritten; cleanup remains pending until a successful sync. Offline deletion is local until a successful sync. No signing, Firebase, version or package configuration is changed.

Tests: `PermanentDeletionTest` and `PermanentDeletionStorageTest` cover identity markers, monetary totals, retained records, attachment removal, local backups, drafts and old-backup restores. Run JVM tests and instrumentation on an Android-equipped environment before releasing.

# CashTracker 1.1.0 — invoice image workflow

Native Android adaptation of Sona3's `js/extracted/features/images/images.js`
(commit `9fa7927da1937aa35ec41f0e6d881cf33d8cfce9`). Reuses document-crop
behavior (rectangular/independent corners, perspective correction, magnifying
lens, rotate, enhance, preview, confirm); does not import Sona3's browser UI,
server, credentials, dependencies, or storage.

Both invoice attachment entry points (draft collection entry and saved invoice
details), including camera and gallery, now require the same local editor. The
original can be accepted as-is. Existing attachments have compact thumbnails,
a full-screen zoomable viewer, re-crop, replace from camera/gallery, and
confirmed image-only deletion. Re-cropping starts from the currently stored
image; to recover cropped-out edges choose the original file again. Financial
invoice, payment, remittance, account and licensing policies are unchanged.
Payment PDF/receipt and signature flows remain distinct.

Image input is copied to the account-scoped temporary cache (25 MiB limit);
preview decoding honors EXIF and has a bounded pixel count. Crop uses the
Android projective transform, optionally improves contrast, and saves a JPEG
only after confirmation. Cancel or decode/write failure keeps the stored
attachment unchanged; canceled cache copies are cleaned, with stale copies
swept later. There is no upload to an additional service.

Saved replacement is validated and stored before retiring the old attachment.
The existing deletion ledger now supports optional exact invoice-photo paths;
new markers are scoped by invoice owner and content hash, without retaining
image contents. Existing legacy markers remain valid. Local backups and sync
validation/restore remove marked paths, never the customer's payments or
invoice. Draft image deletions remain draft-only. A previously removed
identical file cannot silently return through a stale backup; to deliberately
attach that image again, apply the editor and save a newly encoded copy.
Older builds do not understand the new optional photo marker, so final release
testing must verify older client conflicts and migration.

Tests: local pure geometry tests, marker parsing/union/path rejection and
instrumentation tests for true bitmap crop, invalid replacement, valid
replacement, stale backup restore, deletion, draft promotion, and license
revocation. Actual touch/camera/gallery tests on Android devices are a release
gate. No production build or APK distribution is part of this source batch.

# T-119 — "Share → Upload to Picfort", and phone photos without a date taken

**Status:** in-progress  
**Component:** Android (`:app` backup, `:feature:timeline`)  
**Origin:** owner request (2026-12-01)  
**Depends on:** T-006 (backup), T-064 (home address)

## Summary

1. **Share → "Upload to Picfort"**: select photos or videos in a file manager or gallery, Share,
   pick Picfort; they go to the signed-in user's Immich, also when they are not in the backed-up
   folders. A toast confirms, a notification shows progress and the result.
2. **Phone photos without a date taken** (no EXIF `DateTimeOriginal`, e.g. a Photoshop export
   or a downloaded file): MediaStore leaves `DATE_TAKEN` empty and the timeline used to skip
   them. Now they show under the file's `DATE_MODIFIED`.

## Design

- `ShareUploadActivity` (translucent, no UI; `SEND`/`SEND_MULTIPLE`, `image/*`, `video/*`):
  read access to shared URIs ends with the activity, so `SharedFiles` copies them into
  `cacheDir/share-upload/<uuid>/` with a `batch.json` (name, mime, size, dates).
- `ShareUploadWorker` (expedited, network constraint, `dataSync` foreground notification):
  `ShareUploader` = SHA-1 → `bulk-upload-check` → `POST /api/assets` (the backup's
  `uploadFields`, home address when reachable). Already in Immich = skipped (in trash: says so);
  network / 5xx → retry up to 6 runs, keeping the copies; copies deleted when it ends.
- `LocalImagesProvider`: no `DATE_TAKEN IS NOT NULL` filter; `effectiveDateTaken` falls back to
  `DATE_MODIFIED`; sorted in Kotlin.
- Immich dates such files itself: with no EXIF date it may use XMP `CreateDate` (a template's
  date), which Picfort does not change.

## Acceptance criteria

- [x] Share 1 photo → in Immich, notification "Uploaded 1" (emulator, `am start` SEND).
- [ ] Several photos from a real file manager (`SEND_MULTIPLE`): `am start` can't pass a URI list; check on the owner's phone.
- [x] Sharing the same photo again → "1 already in Immich", no duplicate.
- [x] Only a PDF → nothing uploaded, activity closes (toast not captured).
- [ ] A PDF inside a multi-file selection is skipped (unit-tested `isShareableMime`; device check with the item above).
- [ ] (not checked on a device) Logged out → toast "Log in to Picfort first".
- [x] A phone photo without EXIF date shows on the timeline under its file date.
- Known limit: a mixed photo + video selection whose sender reports `*/*` doesn't list Picfort.

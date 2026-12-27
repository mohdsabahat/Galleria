# Progress

**Updated:** 2026-12-27

## Current state
- `main` = spikes + M1.2 grid + M1.3 dock and the approved M2–M6 screen designs (merged locally, no remote yet).
- Branch `feature/m1.4-live-updates`, **not committed**, installed on the phone and tested over adb: live updates (D-32), open/close animation (D-33), draggable date label (D-34), `strings.xml` (D-35). Release APK 2.29 MB; 1 janky frame in 3,230 while flinging.

## To check by hand
Feel of the open/close animation and of the date label; new photo from the camera; delete from another gallery.

## Next step
Owner's approval, then commit and merge. Open question: what to change in the bottom bar. After that: drag to close (rest of M2.1).

## Not in the UI yet
The handoff's "Later" list (trash, albums, hidden folder, subject lift, clean-up). The map is a plain grid with pins until M3.2.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

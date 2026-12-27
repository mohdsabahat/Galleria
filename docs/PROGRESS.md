# Progress

**Updated:** 2026-12-27

## Current state
- `main` = M1 complete, M2.2, glass dock, Collections tab, trash preview, privacy check, video playback, approved M2–M6 screen designs (local, no remote yet).
- Branch `feature/videos-share-close`, **not committed**, installed on the phone: D-49 to D-55. Release APK 2.48 MB.

## To check by hand
Video sound while zooming, drag down to close, clean copy of a real camera photo and video, "Edit in" with your editor.

## Next step
Owner's approval, then commit and merge. Owner to choose a logo (T1) and the name (T2); then the adaptive icon. After that: M2.3 exact copies.

## Not in the UI yet
The handoff's "Later" list (hidden folder, subject lift, clean-up). The map is a plain grid with pins until M3.2.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

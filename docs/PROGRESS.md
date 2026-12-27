# Progress

**Updated:** 2026-12-27

## Current state
- `main` = M1 complete, M2.2 actions and trash, glass dock, approved M2–M6 screen designs (local, no remote yet).
- Branch `feature/collections-tab`, **not committed**, installed on the phone: D-41 to D-48. Release APK 2.38 MB; with glass at 3 columns 1 janky frame in 2,040.

## To check by hand
Collections (memories picked well?), dock edges at rest, bubbles, hold and glide in the trash, privacy check on a real camera photo, a video with sound.

## Next step
Owner's approval, then commit and merge. After that: M2.3 exact copies, or videos in the library grid.

## Not in the UI yet
The handoff's "Later" list (hidden folder, subject lift, clean-up). The map is a plain grid with pins until M3.2.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

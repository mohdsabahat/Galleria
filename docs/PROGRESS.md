# Progress

**Updated:** 2026-12-27

## Current state
- `main` = spikes, M1 complete (grid, dock, live updates) and the approved M2–M6 screen designs (local, no remote yet).
- Branch `feature/m2.2-actions-trash-glass-dock`, **not committed**, installed on the phone with the glass dock switched on: glass dock (D-36), bubbles (D-37), viewer actions and trash (D-38 to D-40), GitHub link in About. Release APK 2.33 MB.

## To check by hand
Look and feel of the glass dock while scrolling (dark and light); bubbles; delete, Undo and Trash; remove location on a real camera photo.

## Next step
Owner's approval, then commit and merge. Decide: Collections tab (see ROADMAP) and Solid or Glass as the default. After that: M2.3 exact copies, or drag to close (rest of M2.1).

## Not in the UI yet
The handoff's "Later" list (albums, hidden folder, subject lift, clean-up). The map is a plain grid with pins until M3.2.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

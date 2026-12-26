# Progress

**Updated:** 2026-12-26

## Current state
- Spikes done and decided (D-15, D-16, D-19, D-21). `main` = grid spike + LiteRT + face benchmark. APK 2.1 MB.
- **M1.2 grid is built on branch `feature/m1.2-grid`, not merged.** Installed on your phone for review.

## Your review of M1.2 (on the phone)
Open the app and check: header overlay (Library + month, settings button), edge-to-edge square tiles with thin gaps, newest at the bottom, month label updates while scrolling, fast-scroll handle on the right edge (drag it for the date bubble), **pinch zoom feel (2 to 6 columns)**.
Tell Claude Code what feels off (e.g. "pinch too sticky", "snap too slow", "crossfade visible"). Then it merges to `main`.
Known: settings button does nothing yet; images only (no videos); only "all photos" access handled; a re-flow frame can take ~65 ms.

## Next step
After approval: merge M1.2, then M1.3 (dock, you pick tab style A or B), M1.4 (live-update animation), design approval gate.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

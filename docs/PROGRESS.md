# Progress

**Updated:** 2026-12-26

## Current state
- `main` = spikes + M1.2 grid (merged locally, no remote yet).
- Branch `feature/m1.3-dock-ui`, **not merged**, installed on the phone:
  - Pinch zoom: tiles flow between column counts instead of crossfading (D-24).
  - M1.3 dock, styles A and B. Switch in Settings > Dock style.
  - UI of every M2–M6 screen with sample data (D-25). Works: navigation, sideways swipe between tabs, viewer swiping and strip, details, Appearance, dock style, grouping switch. Everything else says "Design only, not built yet".

## Your review (on the phone)
1. Pinch: does the flow feel right? Knobs: `STIFFNESS`, `RUBBER`, the 0.12 s projection in `GalleryView.kt`.
2. Dock: A or B?
3. Each screen: what to change before it gets real functionality.

## Not verified yet
Speed of the final build with the dock: the phone locked before the benchmarks. Run `tools/bench-scroll.sh 3 0` and `6 0` with the phone unlocked before merging. The pinch alone (before the dock) measured 1 janky frame of 516, worst about 25 ms.

## Next step
After approval: merge, remove the losing dock style, move screen text to `strings.xml`, then M1.4 (live updates) and M2.1 (viewer: zoom, photo grows from its tile, drag to close).

## Not in the UI yet
The handoff's "Later" list (trash, albums, hidden folder, subject lift, clean-up) and M1.4, which is an animation rather than a screen. The map is a plain grid with pins until M3.2.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

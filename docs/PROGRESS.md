# Progress

**Updated:** 2026-12-26

## Current state
- `main` = spikes + M1.2 grid (merged locally, no remote yet).
- Branch `feature/m1.3-dock-ui`, **not merged**, installed on the phone:
  - Pinch zoom: tiles flow between column counts instead of crossfading (D-24).
  - M1.3 dock, style A (D-27). UI of every M2–M6 screen with sample data (D-25).
  - Review round 1 done (D-27 to D-31): draggable bubble map, viewer zoom, new pinch detector, one header gradient, compact model list, settings gear on every tab, viewer crash fixed (RejectedExecutionException when closing while it still scrolled).

## Your review (on the phone)
1. Pinch in the library again: it now reacts with fingers close together.
2. Dragging the bubble map against swiping between tabs.
3. Zoom in the viewer.

## Next step
After approval: merge, move screen text to `strings.xml`, then M1.4 (live updates) and the rest of M2.1 (photo grows from its tile, drag to close).

## Not in the UI yet
The handoff's "Later" list (trash, albums, hidden folder, subject lift, clean-up) and M1.4, which is an animation rather than a screen. The map is a plain grid with pins until M3.2.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

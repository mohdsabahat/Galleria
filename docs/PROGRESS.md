# Progress

**Updated:** 2026-12-26

## Current state
- Spikes done and decided: M0.1 grid speed (D-15), M0.2 face stack (D-16, merged to `main`), face grouping v3 (D-19). M0.3 text/labels measured and deferred (D-21).
- `main` = grid spike + LiteRT + face benchmark code. APK 2.1 MB.
- Branch `archive/m0.3-text-ocr-labels` is kept for reference, never merged.
- No GitHub remote yet.

## Next step
Ask Claude Code: "Do task M1.2 in docs/ROADMAP.md" (the real grid: continuous, bottom-anchored, pinch zoom 2-6, header overlay).
Then M1.3 (dock, you pick tab style A or B on the phone), M1.4 (live-update animation), then the design approval gate.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.
- Optional: review `clusters_v3.html` (face grouping).

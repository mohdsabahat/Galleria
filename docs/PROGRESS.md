# Progress

**Updated:** 2026-12-26

## Current state
- Spikes done: M0.1 grid speed (D-15), M0.2 face stack (D-16), face grouping v3 (D-19), M0.3 text/labels (D-20).
- The app on `main` is still the grid spike. Spike branches (not merged): `spike/m0.2-faces`, `spike/m0.3-text`.
- No GitHub remote yet.

## Decision needed (D-20)
ML Kit text + labels work well but cost ~15 MB of APK; the open ImageNet label model was unusable on personal photos.
Pick: (a) accept ~15 MB APK, Latin text + labels only (recommended), or (b) run M0.4 to try smaller open options.

## Next step
1. Answer the D-20 size question.
2. Then M1.2 (real grid), M1.3 (dock), M1.4 (live updates animation).
3. Review `clusters_v3.html` (face grouping) whenever convenient.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

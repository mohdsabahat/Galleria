# Progress

**Updated:** 2026-12-26

## Current state
- M0.1 grid speed: pass (D-15). M0.2 face stack: pass with caveats (D-16). The app on `main` is still the grid spike.
- LiteRT + FaceBench code lives only on branch `spike/m0.2-faces`; `main` has the tools in `tools/faces/`.
- No GitHub remote yet.

## Next step
1. You: open the face contact sheet (path in chat) and say if the clusters look right; approve or reject D-16.
2. Then ask Claude Code: "Do task M0.3 in docs/ROADMAP.md" (text and label models without Play services).
3. Then M1.2 (real grid), M1.3 (dock), M1.4 (live updates animation).

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.

# Progress

**Updated:** 2026-12-26

## Current state
- Repo, docs, Android scaffold, CI workflow committed on `main` (no GitHub remote yet).
- M0.1 grid speed spike done and passing (D-15). The app currently *is* the spike: a 10k-photo grid.

## Next step
Ask Claude Code: "Do task M0.2 in docs/ROADMAP.md" (face stack without Play services: detector + EdgeFace on LiteRT, size and quality). Needs ~500 photos with faces on the phone.

## To do on your side
- Create a GitHub repo, `git remote add origin ...`, push `main`.
- For releases, add repo secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (see D-14). Without them CI still builds but skips the release.
- Keep a backup of the keystore: losing it means uninstalling the app to update.

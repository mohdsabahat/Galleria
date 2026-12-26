# Decisions
Format: ID · decision · why. Append new ones; mark old ones *superseded*.

- **D-01** Kotlin + Views + RecyclerView, no Rust · simplest path to fast grid, small APK.
- **D-02** Sideload only, no Play Store · store needs a fee; drops Play declarations, Play-policy work and Play-services APIs.
- **D-03** *Confirmed 2026-12-26:* no Google Play services. Face detect/match, text, labels run on bundled LiteRT (TFLite) with open models, downloaded as data (SHA-256 checked). ML Kit **bundled** variants are the fallback if a spike fails · replaces handoff's "ML Kit via Play services". Size cost to be measured in spike M0.2.
- **D-04** EdgeFace-XS weights are non-commercial · fine for personal use; replace before any distribution/sale.
- **D-05** *Approved:* People get an optional **relation to the owner** (see ROADMAP F1) · unlocks relation search/filters/albums.
- **D-06** minSdk 29; Android 10 delete falls back to confirm-and-delete · system trash needs 11.
- **D-07** Models/data downloads: data only, never code; GitHub Release hosted · no code-injection risk.
- **D-08** Name "Memoria" tentative (exists on Play) · irrelevant while sideloaded, still keep it in one string.
- **D-09** Logo/icon: simple adaptive icon, **no splash screen** beyond the system one · avoids a slow-feeling launch.
- **D-10** Test device is Redmi Note 13 Pro only (arm64) · release build ships arm64-v8a only to keep native libs small.
- **D-11** Package `dev.sabahat.photos`, single module `app`, plain `Activity` + framework Material theme for now · no AppCompat/Material libs until needed.
- **D-12** One arm64-v8a APK only, no per-ABI split APKs · the only target is a Redmi Note 13 Pro; splits add CI/release complexity for no gain. Revisit via `splits.abi` if another device is ever needed.
- **D-13** ML Kit's own models can't be downloaded from GitHub (its downloads go through Play services). Instead download **open-source equivalents** as data files: GitHub Release primary, VPS mirror as fallback, both SHA-256 pinned in the app · no Play services, small APK.
- **D-14** CI (`.github/workflows/build.yml`): builds every push/PR; publishes a GitHub Release **only on push to main** and only if secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` exist. A stable release key is required so updates install over older versions.
- **D-15** M0.1 grid spike result (Redmi Note 13 Pro, Android 16, 120 Hz, 7,630 real photos cycled to 10k, release build, adb flings): 1 janky frame in ~4,000 at 2, 3 and 6 columns, median frame 5–12 ms. Tiles with no image yet while flinging: ≤1% at 2–3 columns, ~33% at 6 columns (they show their average colour, never blank grey). Approach: `loadThumbnail` + newest-first priority queue + cancel on recycle + preload 4 rows + stored average colour. Caveats: MediaProvider's own thumbnail cache was warm; pinch zoom not tested; adb flings are harsher than a thumb. Re-run with `tools/bench-scroll.sh`.

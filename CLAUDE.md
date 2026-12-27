# Galleria

Tiny, fast, offline Android photo gallery (faces, places, text search). Personal app, sideloaded, one developer. Full spec: `handoff.md`.

## Rules
1. Build one screen at a time; show real-device screenshots and wait for approval.
2. Scrolling speed and APK size beat decoration. Never trade them.
3. Ask before adding a feature, a library >200 KB, or any network call.
4. **No Google Play services / Play Store dependencies.** Use bundled or open-source libs only.
5. The native screens on `main` are the approved design (2026-12-27); `design/prototype.html` is for behaviour only.
6. App name lives in one string resource; package ID must not contain the name.
7. Any file the app saves goes to `Pictures/<app name>` through `AppFolder.save` (`data/CleanCopy.kt`), never anywhere else.
8. Every merge to main raises `versionName` in `app/build.gradle.kts` (minor for a feature, patch for a fix). `tools/check-version.sh` checks it, before a push and in CI. Each version also gets a section in `CHANGELOG.md`, in plain words for users (`tools/changelog.sh` checks it in CI).

## Stack
Kotlin, Android Views + RecyclerView, MediaStore, minSdk 29. No Rust.

## Build
`./gradlew assembleDebug` / `assembleRelease` (JDK 17+, SDK at `local.properties`). Test device: Redmi Note 13 Pro only.

## Docs (read only what the task needs)
- `docs/PROGRESS.md` — current state + next step (update after every task)
- `docs/ROADMAP.md` — task list with status
- `docs/DECISIONS.md` — decisions and why (append, don't rewrite)
- `docs/ARCHITECTURE.md`, `docs/UIUX.md` — structure and design rules

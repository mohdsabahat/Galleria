# Architecture
Single Gradle module `app` to start; split only when it hurts.

## Layers
- **ui/** Activities/Fragments, RecyclerView adapters, custom views (dock, bubbles). No logic beyond display.
- **domain/** Plain Kotlin: use cases, search parser (AND matching), face grouping, duplicate detection.
- **data/** MediaStore reader, Room DB (index: avg colour, hash, faces, places, text, labels, people+relations), thumbnail cache, backup file, model downloader.
- **ml/** LiteRT runners behind interfaces (`FaceDetector`, `FaceEmbedder`, `TextReader`, `Labeler`) so models are swappable.

## Screens
`AppShell` holds four tabs side by side (Library, Collections, People, Search), the dock, and a stack of pushed `Screen`s. `PageScreen` = scrolling settings-style page, `PhotoListScreen` = grid of some photos, `Sheet` = bottom sheet, `Kit.kt` = shared pieces. Insets come through `Screen.onInsets`.

## Rules
- Photos identified by MediaStore ID in-app, by content fingerprint in backups.
- Saved files: only through `AppFolder` (Pictures/<app name>, D-51). Files for other apps: `cacheDir/clean` through the FileProvider.
- Thumbnails: `loadThumbnail` once, disk cache, decode off main thread, cancel off-screen.
- Indexing: `data/Indexer` (one thread, held by the visible app or `IndexJob` while charging), results in `data/IndexDb`; pausable, waits while the screen is touched.
- Dependencies: minimal; each >200 KB needs approval (DECISIONS).
- No network except one-time model downloads (hosted on GitHub Release, SHA-256 verified).

# Progress

**Updated:** 2026-12-27

## Current state
- `main` = M1, M2.1, M2.2, glass dock, Collections tab, videos in the grid, clean copy, approved M2–M6 screen designs (pushed to GitHub).
- Merged and installed on the phone: name and icon (D-56, D-57), M2.3 exact copies (D-58). Release APK 2.49 MB.
- Tested on the phone with own test files: pill, list, view and back, delete, Undo, favourite moves, files differing only in location are refused, clean copy lands in `Pictures/Galleria`. Whole library (8,700 items) searched in under 6 s. Scrolling: 1 janky frame of 2,130 at 3 columns, 1 of 2,184 at 6.

## M4.1 people (approved, merged)
- Grouping, review questions, names, move / remove faces, cover photo. On the phone: move, look-alike offer, Not this person and a regroup keeping them.

## M3.1 indexer (approved, merged)
- Settings > Storage shows progress, faces and Pause; Developer mode loads or deletes the models. On the phone: models installed by cable, about 180 ms per file, 8,731 files.
- Checked: face results match `tools/faces` (33 of 36 faces paired, median similarity 0.977, lowest 0.69); location read from a made-up test photo; pause; the charging job when forced.
- Not checked: the charging job starting by itself on HyperOS; a video with a location; Load file through the file picker; light theme.
- No photo among the 42 checked carries GPS: check that the camera saves location before M3.2.

## To check by hand
Themed icon, copies of a video, the look of the copies list in the light theme, Developer mode > Load file.

## Next step
0.5.0 is merged and on the phone: search (D-72), the Collections "Photos" row, join score 0.6 (D-74), people in photo details. Next is the owner's choice: the F1 leftovers, M6.1 backup, or M3.2 places. See "Missing" and "Ideas" in ROADMAP.md.
Not checked: tapping a face in photo details, the search filter sheets, recent-search removal, light theme, large text.
Phone data backed up 2026-12-27 to `%USERPROFILE%\Galleria-backups\` (outside the repo; take `index.db` with its `-wal`, D-69).

## GitHub
`main` pushed to github.com/mohdsabahat/Galleria; the build passes. No release yet: the signing secrets are not set (D-14).

## Not in the UI yet
The handoff's "Later" list (hidden folder, subject lift, clean-up). The map is a plain grid with pins until M3.2.

## To do on your side
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.
- Turn on the camera's location tag.

# Progress

**Updated:** 2026-12-31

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
**0.9.1 is approved and merged to main** (2026-12-31, D-98): debug and release build (2.7 MB). Checked on the phone in the test copy (debug): Unknown faces, assigning one to a new and to an existing person, the hint for a name in use, scrolling an album of 810 (1 janky frame of 2,776, 99% within 13 ms), no crash.
Not checked: "Show faces" speed with many faces, sharpness of lists by eye, places newest first, order on a person's page across different days (only in SQL, on a backup), screen reader, light theme.
Logo: "Dusk frame" (D-97); not yet seen on the phone's home screen. README and banner are in.
**0.10.0 is approved and merged to main** (2026-12-31, D-99). Checked in the test copy: places of all controls (same as the dock), menu, details, swiping, strip, hiding, drag to close, video, choosing photos and its menu, the viewer in the trash, people search; no crash.
Not checked: light theme, large text, solid look before Android 13, screen reader, pinned apps in the menu, a photo with a place in the pill, sending from the menu.
**0.10.1 is approved and merged to main** (2026-12-31, D-102, D-103). Checked in the test copy with 2,646 real faces: a round of questions (8 + 3 faces moved, left-out faces and "no" remembered, 37 more joined by themselves), the cross, the menu, Unknown faces (scrolling: 1 janky frame of 1,814), groups joining by themselves while those placed by hand or told apart stay, matching again (5 s; all 17 corrections and the names hold), the update question, asking again after 14 days and the suggestion with an old version number; no crash.
Not checked: how right the 37 are, matching again on the whole library, light theme, large text, screen reader.
Next: promo kit in `tools/promo`.

**0.6.0 and 0.7.0 are approved and merged to main** (2026-12-28).
Not checked: deleting and favouriting several, a pinch while choosing, the content of several clean copies, screen reader, large text, a day with only "This week in".
**0.7.0** on `feature/0.7.0`: Clean up section with Large videos (D-85) is approved and committed. **Backup and restore (M6.1, D-86) is approved** and committed.
Checked on the phone with a second copy of the app (`-PtestCopy`, D-87; removed again): 27 named people, 7,598 photos and 8,014 faces came back the same, in debug and release builds; the file (7.9 MB) also opened with an independent Python reader; 500 photos missing; favourites; wrong password, cut, newer and foreign files are refused. Saving and restoring take about 30 s each at most.
Not checked: a real second phone, saving to Drive, a restore while photos are being indexed, a favourite video, the look of the pages (no screenshots), light theme, large text.
Videos in albums and memories (D-88) are in it. Album and month counts match a separate count from MediaStore.
**0.8.0 is approved** (2026-12-28): YuNet face finder (M4.4, D-89) and the filter All / Photos / Videos (D-90). Tested in a second copy of the app on 1,892 photos read again plus the rest as they were (the owner: enough, do not read them all), then grouped: all 25 names kept, finds of named people on those photos 785 -> 1,331 with 21 lost, all 167 moves and 11 answers hold. Debug build: 0.55 s per photo, 1.4 s for a while on a warm phone, grouping 8,775 faces 50 s, memory at most 370 MB while reading.
Done since: model on the `models` branch and downloaded by tapping the card in People; a format 1 backup restored into an empty copy gives the same faces per person, then photos are read again with names kept; filter All / Photos / Videos (D-90) in a memory and a mixed album, absent in an album of photos only.
A backup leaves out photos in the trash, and with them the corrections made on them (1 of 167 moves, 1 of 11 answers here).
Not checked: grouping a library read again completely, speed in a release build.
**0.9.0** (place names, search by place, Settings in four groups, D-92 to D-94) is on top of 0.8.0 and merged to main with it (2026-12-28, owner). Checked in the test copy: the download, 17 places for 516 photos, the filter inside a place, Clear cache, About, eight searches against separate counts. Also in a release build: a place, its filter, the place line in photo details. Installed over the real app on the phone by mistake on 2026-12-28 (updated in place, data kept). Not checked: light theme, large text.
If a release build fails on a locked `classes.dex`, the Gradle process holds it: build again later, or into another folder.
Not checked: tapping a face in photo details, the search filter sheets, recent-search removal, light theme, large text.
Phone data backed up 2026-12-27 to `%USERPROFILE%\Galleria-backups\` (outside the repo; take `index.db` with its `-wal`, D-69).

## GitHub
`main` pushed to github.com/mohdsabahat/Galleria; the build passes. Releases work (v0.9.0 is the latest, 2026-12-31).

## Not in the UI yet
The handoff's "Later" list (hidden folder, subject lift, clean-up). The map is a plain grid with pins until M3.2.

## To do on your side
- For releases, add secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` (D-14). Back up the keystore.
- Turn on the camera's location tag.

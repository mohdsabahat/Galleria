# Roadmap
Status: ☐ todo · ◐ doing · ☑ done · ⏸ blocked/later. Update status in this file only.
Every milestone must pass: <5 MB APK target, a11y (48 dp, labels, large text), light/dark, small phone + tablet, works offline.

## M0 Spikes (can change the plan)
- ☑ M0.1 Grid speed: 10k photos, no dropped frames or empty tiles — PASS on Redmi Note 13 Pro (see DECISIONS D-15)
- ☑ M0.2 Face stack without Play services — PASS (D-16, grouping tuned in D-18). Spike code on branch `spike/m0.2-faces`
- ☑ M0.3 Text/label models: measured, **deferred (D-21)**. Spike code kept on branch `archive/m0.3-text-ocr-labels`
- ⏸ M0.4 (deferred) open alternatives: Tesseract or PaddleOCR for text; MobileCLIP-style zero-shot tags (downloaded model; also enables "dog jumping" search later)

## M1 Foundation
- ☑ M1.1 Project scaffold, themes (light/dark), string for name (builds; release APK 88 KB)
- ☑ M1.2 Grid: continuous, bottom-anchored, pinch 2–6 (tiles flow, D-24), header overlay. Merged. Only if still needed: a capped (≤64 MB, cache dir) small-thumbnail cache for blank tiles at 5–6 columns
- ☑ M1.4 Live updates: MediaStore observer, new photos grow in and tiles flow to their places (D-32). Tested and approved. Merged
- ☑ M1.3 Floating dock (360 dp max), style A; B in Developer mode (D-27). Merged
- ☑ **Design approval gate**: M2–M6 screens approved (D-25); small changes to come from the owner

## M2 Viewer
- ☑ M2.1 Viewer, strip, zoom, open/close from the tile (D-33), drag to close (D-53). Approved, merged
- ☑ M2.2 Actions, delete with Undo, Trash screen (D-38 to D-40). Approved, merged
- ☑ M2.3 Exact copies (size, then SHA-256) with thumbnail+location list, and all copies in Settings > Storage (D-58). Approved, merged
- ⏸ M2.4 (later, owner's idea) **Similar photos**: the same photo in different sizes or quality (WhatsApp copy next to the original). A list of its own, never mixed with exact copies: it is a guess, so the owner compares and picks; suggest the largest. Compare small picture fingerprints, made during indexing (after M3.1)

## Dock and tabs
- ☑ Glass dock look and decorated People bubbles (D-36, D-37). Approved, merged
- ☑ Collections tab, dock hairline, trash preview and selecting, bubbles by relation, privacy check, video playback (D-41 to D-46). Approved, merged
- ☑ Videos in the library grid, clean copy, save folder, video auto-hide and zoom (D-49 to D-54). Approved, merged

- ☑ Choosing photos in Library and Collections, month range, "On this day" (D-75 to D-77), 0.6.0. Approved, merged

- ☑ Clean up section with Large videos (D-85), 0.7.0. Approved, merged
- ☑ Videos in albums and memories (D-88), 0.7.0. Approved, merged

- ☑ Filter All / Photos / Videos in lists with both (D-90), 0.8.0. Approved

## M3 Indexing & Places
- ☑ M3.1 Background, pausable indexer (D-62, D-63). Approved, merged
- ☑ Place names by a one-time download, places by town, search by place (D-80, D-92, D-93), 0.9.0
- ⏸ M3.2 Places: offline map, place groups (the real map stays deferred)

## M4 People
- ☑ M4.1 Face grouping + review (yes/no, remembered), move/remove faces, cover photo, D-67, D-68 (approved, 0.3.0)
- ☑ M4.2 Bubbles/grid views, person page, Solo/+1/+2/Group chips; delete, show faces (0.4.0, D-71). Approved, merged
- ☑ M4.3 False faces (D-73): join score 0.6 (D-74) and people in photo details (0.5.0). Approved, merged. Weak faces are still detected
- ◐ **F1 Relations** (approved; done: a relation per person incl. "Me", People sorted by closeness, search "my sister" / "family". Left: family filter, relation headings in People, "just me + partner", auto albums, birthdays): mark yourself as "Me"; set each person's relation (partner, child, parent, sibling, relative, friend, colleague, other). Enables: search "my sister", "family" filter/chips, relation-grouped People view, "just me + partner" photos, auto smart albums (Family, Friends), age/birthday reminders later.

- ☑ M4.4 Better face finder: YuNet (D-79), 0.8.0. Approved

## M5 Search
- ☑ M5.1 Search UI + chips, AND matching, multi-name people (D-72, 0.5.0). Approved, merged
- ⏸ M5.2 Text and things search (deferred, D-21)

- ☑ M5.3 "not" in search (D-78), 0.6.0. Approved, merged

## M6 Backup & Dev mode
- ☑ M6.1 Encrypted versioned backup/restore, relations included (D-86), 0.7.0. Approved, merged
- ☐ M6.2 Developer mode for face model

## M7 Polish
- ☐ M7.1 A11y, tablet layout, predictive back, motion tuning vs iPhone

## Tasks (unscheduled)
- Test device: Redmi Note 13 Pro only
- ☑ T1 **Logo + adaptive app icon**: "Last row" (D-57). Approved, merged (no animated splash; system splash with icon only)
- ☑ T2 Final app name: Galleria (D-56)
- ☐ T3 Check India map borders before any public share

## Missing (handoff or approved, not built)
- Search: text and things in photos (D-21); "Selfies" and "Nature"; album names; "or"; a custom date range; "only these people"
- Places: offline map and place groups (M3.2)
- People: F1 leftovers (family filter, relation headings, "just me + partner", family and friends albums, birthdays); false faces (D-73, D-74)
- Developer mode for the face model (M6.2)
- Similar photos (M2.4); handoff "Later": hidden folder, subject lift, clean-up; copy text from a photo (D-21)
- Polish (M7.1): large text, tablet layout, predictive back

## Next, in this order
Approved by the owner on 2026-12-31. The design of the viewer, menus and logo is settled first.
0. ☑ **Design** (`design/viewer-options.html`): "One dock", glass menus (D-96) and the "Dusk frame" logo (D-97)
1. ☑ **0.9.1 fixes** (D-98). Approved, merged
   - Faces that belong to nobody ("Not this person", or never grouped) show as "Unknown" in photo details; tap to assign one
   - Newest first, from the top left, in people and places too (memories stay in story order)
   - Load tiles ahead of scrolling in every list, not only in Library; faster "Show faces"
   - Hint when a name is already used by somebody else (same names stay allowed)
   - `HeaderOverlay`: a comment swallowed `.singleLine()` and the heading mark for screen readers
   - README and the new logo went out with this version
2. ☑ **0.10.0** New viewer look, glass menus, glass selection bar (D-99); find a person by name (owner). Approved, merged
   - ☑ **0.10.1 Better matching (D-100, D-102) and "Suggest updates" (D-103)**. Approved, merged: ask "Is this Sam?" for near misses; when a face is alike to two groups, ask whether those are one person; compare clear leftover faces too; "Match faces again" button; a page in People with all Unknown faces
   - ☐ **Three app icons** (owner, D-101): morning, dusk, night, chosen in Settings > Appearance; switching by itself by season or festival to be decided
3. ☐ **0.11.0** Fast-scroll bar and a sort menu (newest, oldest, largest, smallest) in lists, not in Library; "only these people" in search
4. ☐ **0.12.0** Hand-over mode; share with faces blurred
5. ☐ Later: locked album (hidden completely, not blurred), hide a person
6. ☐ "What's new" after an update, from the changelog (D-83)
7. ☐ Lift a person out of a photo (D-81): first check the model's licence
8. ☐ Promo kit in `tools/promo`, after 0.10.0 so it shows the final look; made-up photos only. One idea: the sky of the logo goes from morning to night (owner). **Must be easy to make new videos from**: one short text file per video (scenes, words, look, tall or wide), one command renders it. The same scenes give store pictures and the feature graphic. Message: light, fast, private

## Ideas (not approved; ask before building)
- Monuments (owner asked): name the sight a photo was taken at, from its position and the monuments, mosques, forts and temples in GeoNames. Only for photos with a position
- SFace instead of EdgeFace (D-95), if the app is ever sold or spread widely
- Two folders with the same name and the same parent name still look alike in Albums ("Camera (DCIM)" twice): show more of the path
- Clean-up, more for the Clean up section (D-85): blurry shots, near-duplicates from bursts and forwards (the picture fingerprint is already saved), old screenshots
- Locked album behind fingerprint: its photos leave Library, search, People and memories
- One person through the years; birthday and "on this day" home-screen widget
- Trips: albums made from dates and places (after M3.2)
- Share with faces blurred
- Galleria as the picker when another app asks for a photo, with search inside it
- Access for AI agents and other apps: (a) Android intent or content provider "search", callable by automation apps; (b) Android AppFunctions (Android 16+), callable only by agents holding a restricted system permission; (c) an MCP server in Developer mode, off by default, read-only, with a token, reached from the PC by `adb forward`. Photos and names are private: nothing listens unless turned on

- **Pseudo location tagging** (owner's idea, approved as a version of its own; the owner accepts that other apps can read the place): give new camera photos without a place an approximate one, from the phone's own rough position, only when the photo is minutes old. **Written into the photo's own metadata so it persists** (owner), and kept in the index too, marked as approximate in both. Off until turned on; the app's texts do not explain how the place is found (owner). To settle before building: Android asks before an app changes a camera photo (one question per batch, or the "manage media" access once); a place in the photo can be read by other apps with media location access and by whoever gets the original, so "Share without location" matters more; write to a copy first and never lose the original. First try the cheaper way: borrow the place of a located photo taken shortly before or after
- Suggest photos to lock with an on-device NSFW model: only after the locked album exists

Privacy and faces (researched 2026-12-27, in the order recommended):
- Hand-over mode: pick photos, hand over the phone; only those can be swiped
- Blur everyone except the people you choose, on a shared copy (needs the better face finder, D-79)
- Lift a person out of a photo: touch, cut out, share or save (D-81)
- Peek mode against looks from the side: blurred until touched; optional front-camera warning (D-82)
- Check before sharing: "also shows Sam and 2 unnamed people"
- Hide a person from memories, the slideshow and People
- App lock by fingerprint, and a blank preview in recent apps

Other:
- Fewer false faces: look again at each weak find, cut out and enlarged, and drop it if the detector no longer sees a face (untested; measure with tools/faces first)

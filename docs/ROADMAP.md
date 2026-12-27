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

## M3 Indexing & Places
- ☑ M3.1 Background, pausable indexer (D-62, D-63). Approved, merged
- ⏸ M3.2 Places: offline map, place groups (deferred by the owner; a drawn map-like background for now)

## M4 People
- ☑ M4.1 Face grouping + review (yes/no, remembered), move/remove faces, cover photo, D-67, D-68 (approved, 0.3.0)
- ◐ M4.2 Bubbles/grid views, person page, Solo/+1/+2/Group chips; delete, show faces (0.4.0, D-71): built, waiting for approval
- ☐ **F1 Relations** (approved): mark yourself as "Me"; set each person's relation (partner, child, parent, sibling, relative, friend, colleague, other). Enables: search "my sister", "family" filter/chips, relation-grouped People view, "just me + partner" photos, auto smart albums (Family, Friends), age/birthday reminders later.

## M5 Search
- ☐ M5.1 Search UI + chips, AND matching, multi-name people
- ⏸ M5.2 Text and things search (deferred, D-21)

## M6 Backup & Dev mode
- ☐ M6.1 Encrypted versioned backup/restore (include relations)
- ☐ M6.2 Developer mode for face model

## M7 Polish
- ☐ M7.1 A11y, tablet layout, predictive back, motion tuning vs iPhone

## Tasks (unscheduled)
- Test device: Redmi Note 13 Pro only
- ☑ T1 **Logo + adaptive app icon**: "Last row" (D-57). Approved, merged (no animated splash; system splash with icon only)
- ☑ T2 Final app name: Galleria (D-56)
- ☐ T3 Check India map borders before any public share

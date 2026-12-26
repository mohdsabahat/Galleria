# Memoria gallery: handoff for Claude Code

Dec 26, 2026 · @Mohd Sabahat

## Start here

Build Memoria, a very small, fast, offline Android photo gallery with face, place and text search. It is a personal app first, built by one person.

**Rules for Claude Code**

1. The visual design is not approved. Use the prototype for behaviour only, and this document where the two differ.
2. Build one screen at a time. Show screenshots from a real device and wait for approval before the next.
3. Never trade scrolling speed or app size for decoration.
4. Ask before adding a feature, a library over 200 KB, or a network call.
5. The name Memoria is tentative. Keep it in one string resource and use a package ID without the name.

**Files that go with this document**

| File | Use it for |
| --- | --- |
| design/reference.png | Owner’s mock. Copy the Places structure and the People bubbles. Do not copy its purple colours, sparkles, hearts or handwriting. |
| design/prototype.html | Gestures, viewer, search logic and copy detection. Open in a phone-sized browser. |

## Scope

| First release | Later |
| --- | --- |
| Grid with pinch zoom, newest at the bottom | Trash and Restore screens |
| Viewer with actions and thumbnail strip | Albums |
| People, with face grouping and review | Hidden folder |
| Places with offline map | Lift subject and remove background (long press) |
| Search: people, places, dates, types, text, things | Meaning-based search such as “dog jumping” |
| Exact-copy detection | Near-duplicate and blurry cleanup |
| Backup and restore | Automatic Drive backup, stories, widget |
| Screenshots, selfies, videos, nature groups |  |
| Developer mode for the face model |  |
| Light and dark themes |  |

## Design spec

Photos fill the screen edge to edge and are the only colour.

### Header: an overlay, not a bar

Content scrolls under a top dark gradient. Heading on the left, settings or menu button on the right, both in white. No solid header. Keep the status bar readable.

### Grid

- Square tiles, no rounded corners, 1.5 dp gaps, no side margins.
- One continuous grid. No month rows in the middle of it.
- Lay out from the bottom, so the newest row is always full and any short row sits at the very top.
- Show the month in the header overlay, and on a date bubble while fast scrolling.
- Columns: 3 by default on phones. Pinch from 2 to 6; add columns on wide screens.

Apple Photos also uses [square tiles with very thin gaps](https://github.com/pislagz/apple-photos-app/issues/207) and puts the [newest at the bottom](https://appleinsider.com/inside/ios-26/tips/inside-photos-in-ios-26-macos-26----refinements-in-apples-image-and-video-management-tool).

### Bottom dock

- Keep the floating dock: Library, People, Places, then a separate Search button.
- Width is the screen minus 32 dp, **never more than 360 dp**, centred. On wider phones and tablets it must not reach the edges.
- Replace the soft grey selected box. Build both options and let the owner pick on a device: (A) a solid capsule in the text colour with inverted icon and label; (B) no capsule, filled icon and bold label, others outlined and dimmed.

Android’s guidance moves to a [side rail on large screens](https://developer.android.com/develop/adaptive-apps/guides/build-adaptive-navigation). The owner prefers a capped dock; keep the dock.

### People

A switch in the header flips between two views and remembers the choice.

| View | Layout |
| --- | --- |
| Bubbles | Packed circles like a word cloud. Most photographed person largest and central. Diameter grows with the square root of the photo count, from 64 to 168 dp. Scrolls vertically when there are many. |
| Grid | Small portrait cards, 3 per row on phones, about 120 dp at most, with name and count. |

Tapping a person opens all their photos with filter chips. Hide a chip that has no photos.

| Chip | Faces in the photo |
| --- | --- |
| All | Any |
| Solo | Only this person |
| +1 | This person and 1 other |
| +2 | This person and 2 others |
| Group | 4 or more in total |

Unnamed faces count. Ignore tiny background faces; tune that size on real photos. A missed face can put a photo under the wrong chip.

### Places

Follow the Places screen in reference.png, in neutral colours.

1. Header overlay with heading and settings.
2. Map on top, about a third of the height, with a pin per place.
3. A floating card on the map for the selected place: thumbnail, name, photo count, arrow.
4. “Place Groups”: 3 per row, photo with name and count at the bottom.
5. **No “See all”.** All groups are on this screen; swipe to scroll through them. Sideways swipe still changes tabs.

The map is a simple offline outline of countries and states, drawn by the app. No streets, map provider or network.

### Viewer

- The photo grows from its tile. One tap hides top bar, actions and strip; the next brings them back.
- Swipe the photo or thumbnail strip to move. Swipe down to close, up for details, double tap to zoom.
- Actions: Share, Favourite, Edit in, Open with, Delete. In details: wallpaper, print, copy text, remove location, pin an app.
- When identical files exist, a pill opens the list of locations, keeps one and offers to delete the rest. [should show thumbnail with location. and clivking on it should view it, and closing the view should return to this menu (hich shows duplicate photo kist) only ]

### Search

Take the structure from reference.png: large search field with clear button, filter chips (People, Places, Dates, Tags), removable recent searches, suggestion thumbnails. Show what was understood as chips. Every term must match, so “sabi and annie” returns photos with both. People can have several names.

### Settings

Appearance (System, Light, Dark), Backup, Face grouping on or off, Developer mode, Storage, About.

### Colour

| Role | Light | Dark |
| --- | --- | --- |
| Background | #FFFFFF | #000000 |
| Surface | #F2F2F2 | #161616 |
| Text and selected state | #111111 | #F2F2F2 |
| Secondary text | #5E5E5E | #A0A0A0 |
| Delete only | #B3261E | #FF6B5E |

Follow the system theme by default. The viewer is black in both. No brand hue, no gradients on controls; the header scrim is the one gradient.

### Motion

Use springs that can be interrupted and that carry finger speed. Start with SpringAnimation, damping ratio 1.0, stiffness about 320 (a 0.35 s feel). Apple’s default is [0.5 s with no bounce](<https://developer.apple.com/documentation/swiftui/animation/interpolatingspring(duration:bounce:initialvelocity:).md>). Edges rubber-band and predictive back is supported. The owner wants iPhone-like motion: compare slow-motion recordings with an iPhone and tune.

## Known UI issues in the prototype

Do not copy any of these. The prototype is left unchanged on purpose.

| Issue | What to build instead |
| --- | --- |
| Solid header bar | Dark overlay with heading left, button right |
| Grid looks plain and broken up by month rows and short rows | Continuous square grid filled from the bottom |
| Selected tab is a weak grey box | Option A or B above |
| Dock stretches across wide screens | 360 dp maximum, centred |
| People cards are far too large | Small grid cards, plus bubble view |
| No Solo, +1, +2, Group filters | Filter chips on the person page |
| Places differs from the owner’s mock | Structure from reference.png |
| Search and Settings look unfinished | Spec above, approved on device |
| “My photos” button | Demo only; the app reads the phone’s library |
| Faces, text search, object search, videos | Missing or simulated in the prototype |

## Technical spec

Kotlin with Android Views and RecyclerView. Rust is not used.

| Area | Decision |
| --- | --- |
| Android version | Propose minSdk 29; system Trash needs Android 11, so Android 10 gets a confirm-and-delete fallback |
| Photos | MediaStore. Handle full and “selected photos only” access |
| Face detection | ML Kit through Google Play services |
| Face matching | EdgeFace-XS int8 on LiteRT in Play services (2.8 MB) |
| Things and text | ML Kit image labelling and text recognition |
| Location | ACCESS\_MEDIA\_LOCATION for photo GPS; offline town list from [GeoNames](https://www.geonames.org/) with attribution |
| Editors and viewers | Android share, edit and view intents; act as default gallery |

### Scrolling speed (highest priority)

1. Store an average colour per photo so no tile is empty.
2. Make each thumbnail once and cache it on disk, using [loadThumbnail](https://developer.android.com/social-and-messaging/guides/media-thumbnails?hl=en).
3. No decoding on the main thread. Cancel off-screen work and preload ahead.
4. No live blur.
5. Run all indexing in the background, pausable, so it never competes with scrolling.

### Faces

- Grouping is opt-in and stays on the phone.
- Ask yes or no only for uncertain matches. Remember “no” so the pair is never merged again.
- Tune the match threshold from answers; do not retrain the model.
- [EdgeFace weights are non-commercial](https://huggingface.co/Idiap/EdgeFace-XS-GAMMA/blame/main/README.md). Replace them before any sale.

### Model download and developer mode

- Host the model on a GitHub Release. Download data only, never code.
- Verify SHA-256 before loading.
- Developer mode: URL, checksum, load from file, delete, and stats (size, load time, time per face, faces indexed, threshold).
- A new model means re-scanning every face.

### Exact copies and delete

Compare file size first, then SHA-256 for equal sizes only. Send deletions to Android’s system trash and let Android confirm.

### Backup

One encrypted, versioned file saved through the Android file picker, to the phone or Drive. It holds names, face data, review answers, favourites, renamed places, settings, pinned apps and the model ID. No photos. Match photos on restore by content fingerprint, not MediaStore ID.

## Build order

Steps 1 and 2 are tests that can change the plan.

1. **Grid speed spike.** 10,000 photos on the oldest phone available. Pass: no visible dropped frames or empty tiles.
2. **Face model spike.** Convert EdgeFace-XS to TFLite and test int8 grouping on 500 real photos. This conversion has not been tried.
3. Grid, header overlay, dock and themes. Get design approval.
4. Viewer, actions, delete, exact copies.
5. Indexing, then Places.
6. People: grouping, review, bubbles, filters.
7. Search.
8. Backup and developer mode.
9. Accessibility, tablet layout, predictive back, polish.

**Every step must pass**

- App download under 5 MB (a target, not yet proven).
- Screen reader labels, 48 dp touch targets, large text.
- Light, dark, a small phone and a tablet.
- Works with the network off, apart from the one-time model downloads.

## Open items

- The final name. A [Memoria photo gallery](https://apkcombo.com/memoria-photo-gallery/com.memoria.photos.gallery/) already exists on Google Play.
- Selected tab style: A or B.
- Map data: check that India’s borders follow the official depiction before any public release.
- A public release also needs Google Play’s [photo access declaration](https://support.google.com/googleplay/android-developer/answer/14115180).

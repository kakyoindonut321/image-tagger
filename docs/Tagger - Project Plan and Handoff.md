# Tagger – Project Plan and Handoff

*Updated December 17, 2026, after milestones 1 to 4 were built and tested on the owner's phone. App name is not decided; "Tagger" is a placeholder.*

*Companion file: **"Tagger - Build Log and Code Context.md"** holds what was measured, what the code looks like now, and the gotchas found. Read both.*

## 1. How to use this document (read first)

You are a new Claude instance. Your job is to guide the owner through building this Android app, step by step. You write the code; the owner makes the decisions.

Rules of engagement:

- **The owner decides, you build.** Ask before making any choice that is not already settled below. Settled decisions are in sections 3 to 9; do not reopen them unless they cause a real problem, and say so if they do.
- **The owner does not know Kotlin or native Android.** They know Flutter. Explain decisions in plain terms and give exact, copy-pasteable steps (files to create, where to paste, what to click). Never assume Android Studio knowledge.
- **Build in small milestones** (section 11). After each milestone the owner runs the app on their phone and reports back before you continue. **When something breaks, fix it stage by stage**, one problem at a time, not all at once.
- **Do not write the whole app at once.**
- If something here conflicts with what the owner tells you now, the owner wins; note the change.
- **Ask the owner to attach the current `MainActivity.kt` (and `build.gradle.kts` Module: app) at the start of the new chat.** The code is the source of truth; the companion file only summarizes it. Do not rewrite code from memory of the summary.
- **Be honest about uncertainty.** The owner values it. Say "this is a hypothesis" when it is one. Library versions and API names are often from memory; say so and ask for the build error if a sync or build fails.
- **Edit format that has worked well:** numbered steps; "add these imports"; "replace the whole X function" for anything larger than a line or two; one-line find/replace for small edits; then a short "Test it" list and "What I need back".
- **The owner tests on the release build variant.** Debug builds of Compose scroll jankily and are misleading for speed. (Release is signed with the debug key; see the companion file.)
- **For crashes, ask for the Logcat output:** filter `package:mine level:error`, reproduce, and copy the `FATAL EXCEPTION` block plus the lines under it. This solved the one crash so far in minutes.

## 2. What the app is

A personal Android app for tagging images and videos, in the form of a very fast, read-only file manager.

- The owner browses folders and media like a file manager.
- They create their own tags (for example `blue_sky`, `family`, `brother`, `with_animal`, `trees`, `house`, `friend`, `emily_friend`, `basketball`).
- They apply tags to one or many files, either from a detailed viewer or from a multi-select in the folder grid.
- Later they filter a folder by tags (`friend tree`, `-family`, `friend|family`) and can still sort the filtered result.
- Tags are stored in small data files inside the folders, never inside the media files. Uninstalling or wiping the app loses nothing.
- It is for one person on one phone: **OPPO CPH2711, Android 17**. It is sideloaded and never published, so Play Store policy does not matter.

## 3. Platform decisions (settled)

- **Fully native: Kotlin with Jetpack Compose.** The owner accepts not being familiar with it.
- **Permission: All files access (`MANAGE_EXTERNAL_STORAGE`)**, not SAF. **Verified working on the owner's Android 17 phone in milestone 1** (opens the per-app settings page with the "Allow access to manage all files" toggle).
- **Root folder:** the owner picks one folder (in-app folder picker, plain paths) as the app's root and navigates inside it. The app does not go above the root. The app always reopens at the root.
- **Read-only for media:** the app never modifies, moves, renames or deletes media. The only files it ever writes are its own `.tags.json` files (section 6).
- **Libraries chosen:** Coil 3 (thumbnails, with GIF and video-frame add-ons), Telephoto (zoom, huge images), Media3 ExoPlayer (video). **MediaStore was tested and permanently rejected** (see section 8).

## 4. Browsing behavior (settled; items marked ✅ are built)

- ✅ Folders and files appear **in the same grid**, folders first, then files. Sorting applies within each group. Folders are A to Z; they flip only when sorting by name descending.
- ✅ **Only folders, images and videos are shown.** Other file types (PDF, text, etc.) are hidden on purpose (owner decision). **Any name starting with a dot is hidden**, which covers `.tags.json`, its backup, and junk like `.thumbnails`.
- ✅ Folder tiles show a folder icon, name and item count. The count is **approximate** (counts every non-hidden item inside, including files the grid hides). The owner allowed making it exact later.
- ✅ **Media types:** jpg, jpeg, jfif, png, gif, webp, heic, heif, bmp, avif; mp4, mkv, webm, mov, 3gp, avi, m4v.
- ✅ **Sort options:** name, date modified (filesystem date), size, type; ascending and descending. No EXIF dates.
- ✅ **Sort is remembered per folder** (owner clarified this; the plan originally said global). Each folder path stores its own sort; a folder never sorted defaults to Name ascending; new folders do not inherit. Survives app restart.
- ✅ Changing the sort scrolls to the top. Entering a folder starts at the top. **Going up (Back or breadcrumb) restores the scroll position** (kept in memory only, lost on app restart). Reload keeps position. Back at the root closes the app.
- ✅ Breadcrumb: tappable, scrolls sideways, current folder in white, parents in blue.
- ✅ Custom fast scrollbar (appears while scrolling, draggable). The owner needs it.
- ✅ **GIF and animated WebP tiles animate in the grid** (happened by accident; the owner likes it and wants to keep it). They may play slow when a folder holds dozens of big GIFs; the owner accepts that. Tiles pause while the viewer is open.
- ✅ Video tiles show a small play mark. Video thumbnails load slower than in File Manager+; the owner accepts this and prefers to keep the implementation simple.
- **Filter is session-only:** stays while navigating between folders but resets when the app is closed. (Not built yet.)
- **Temporary UI:** the top row currently has plain Root, Reload and Sort buttons plus a debug stats line ("N items | sort | list X ms | read info Y ms"). The planned three-dot menu (sort, include subfolders, select all, tag manager, settings) replaces them later. Keep the stats line until the performance pass.

## 5. Tag rules and search (settled; nothing built yet)

### Tag names

- **Lowercase only.** The input field converts typing to lowercase automatically.
- No spaces, no `|`, no leading `-`.
- Suggested allowed characters: `a-z`, `0-9`, `_`, and `-` but not at the start. **Still to confirm with the owner: are non-English letters needed?**
- `untagged` is a **reserved word** (built-in filter for files with no tags).
- No colors or grouping for now.

### Search syntax

- Space means AND: `friend tree`. `-family` means exclude. `friend|family` means OR.
- Combined: `friend|family tree -brother` = (friend or family) and tree, and not brother.
- `untagged` = no tags at all.
- **Scope:** current folder only by default; an **include subfolders** option extends it, reading each subfolder's tag file on demand and streaming results.
- **Autocomplete** like imageboard sites: dropdown with the file count per tag in this folder. `-fam` still suggests `family`. Known words become chips; unknown words show in a warning color.

### Selecting and applying tags

- **Selection mode:** long-press a tile to enter; tapping then selects instead of opening. The owner can exit voluntarily.
- **"Select between"** button selects everything between two chosen items. Also **Select all**.
- Selection survives changing sort or filter and clears when leaving the folder.
- **Mixed state works like Word's bold:** partial (dashed) state when only some selected files have a tag. Tap applies to all; tap again removes from all.
- **No "suggested tags" logic.** The owner rejected it. Instead: tag search with autocomplete and an optional **All tags panel**, both usable without leaving tagging mode.
- Tiles show a small badge with the number of tags on that file.

## 6. Data storage (settled; not built yet)

Tag data lives in files next to the media. The cache (section 8) is separate and disposable.

### Files

- **Root `.tags.json`** (in the chosen root folder): the master tag list, plus that folder's own file entries.
- **Folder `.tags.json`** (in any folder that has tagged files): tag IDs per filename, plus a small copy of the `id → name` pairs it uses. No tags in a folder means no file.
- Tags are tied to **filenames**. The owner accepts that renaming or moving a file outside the app orphans its tags and does not want re-matching. The app **warns** about orphaned entries with a small banner at the top of the folder that can be tapped to review.

### Suggested format (version 1)

Root:

```json
{
  "version": 1,
  "nextId": 31,
  "tags": [
    { "id": 12, "name": "friend" },
    { "id": 15, "name": "tree" },
    { "id": 9, "name": "old_name", "deleted": true }
  ],
  "files": { "alex.jpg": [12, 15] }
}
```

Subfolder:

```json
{
  "version": 1,
  "names": { "12": "friend", "15": "tree" },
  "files": { "bob.jpg": [12], "charlie.jpg": [12, 15] }
}
```

### Sync rules

- **Rename a tag:** only the root changes. Each folder's `names` copy refreshes quietly next time that folder is opened. No scan.
- **Delete a tag:** the root keeps the ID with `"deleted": true`. When a folder is opened, the app strips that ID from its entries. No scan.
- **Why deleted markers:** without them, "tag deleted" and "root file lost" look identical.
- **Root file missing:** detect it, show the tags found in the current folder's `names` copy, and offer to rebuild the root from folders visited. Set `nextId` to the highest ID seen plus one.
- **Not chosen:** a global list of which folders contain tag files.
- **Edge case to decide when reached:** a folder references an ID absent from an existing root (for example an old root was restored). Suggest asking the owner whether to import it.

### Safe saving

- Write to a temporary file in the same folder, then swap it into place. Keep one backup copy of the previous version (hidden in-app; any name starting with a dot is already hidden).

## 7. Viewer (settled; items marked ✅ are built)

- ✅ Opens in **full focus: image only**, black background, system bars hidden (swipe from the edge shows them briefly). One tap toggles a thin top bar (back icon, file name, "3 / 120").
- ⬜ **Tag button and tag sheet (milestone 6):** the top bar gets a tag button; the sheet **resizes the image above it** rather than covering it. Contents: applied tags as chips (tap to remove), tag search with autocomplete (can create a tag on the fly), optional All tags panel. Default to a collapsed strip of chips.
- ✅ **Swipe left and right** through the current list as sorted (and later filtered). Neighbors are pre-loaded.
- ✅ **Zoom:** pinch, double tap, pan, huge images decoded by region (Telephoto). Zoom hands the swipe to the pager at the image's edge. Owner: "flawless", better than File Manager+.
- ✅ **GIF / animated WebP** animate in the viewer at normal speed; only the page on screen animates.
- ✅ **Videos:** the viewer shows the video's thumbnail with a play button. Play opens a **playback-only screen with no tagging**. Controls (icons, not text): loop, previous, play/pause, next, seek bar with time. Previous and next jump to the previous or next **video** (skipping images). Loop setting carries to the next video. Back returns to the thumbnail view on the last video played. Videos can still be tagged from the thumbnail view and from selection mode.
- ✅ **Rotation** keeps the screen, folder, viewer and playing video (activity handles configuration changes itself).
- **Selection sheet (milestone 6):** in the grid, tagging opens a compact sheet about a third of the screen high, draggable up to the full tag list.

## 8. Performance requirements and findings (core goal)

The app must be **incredibly optimized**; the benchmark is **File Manager+**. A folder of **2,000 files must feel instant** (hard minimum); typical worst case about 4,000; extreme about 10,000.

**What measurement showed (release/debug, owner's phone):** reading a directory costs about **0.25 to 0.35 ms per file**, and no method is faster (`listFiles`, `list`, NIO stream, `list + Os.stat` all similar; NIO with attributes is worst). Real folder of 4,110 images: list about 1.2 to 1.4 s, read-info about 0.1 s. 2,000 files: roughly 0.3 to 0.7 s. 10,000: about 2.3 to 3.5 s. **So the 2,000-file "instant" requirement is not met on first visit of a folder.** MediaStore returned 0 of 4,110 files and was rejected (also hides unindexed files, which is unacceptable for a tagging app).

**Chosen strategy (milestone 9):** cache each folder's listing in app-private storage, show it immediately, refresh in the background and update only on change. First visit stays about 1.5 s at 4,000 files (shows "Loading..."); repeat visits become instant. Possible extra: quietly pre-read subfolders in the background; leave until the owner has lived with the app.

- Only render what is on screen; stable keys in the grid (✅).
- Thumbnails: decoded at tile size (128 dp), memory cache 25% (✅). Coil does not write a disk cache for local files; the owner saw no difference on relaunch. Evaluate a disk thumbnail cache in milestone 9, plus tag counts and the subfolder-search index.
- Test explicitly with 2,000, 4,000 and 10,000 files. The owner deleted the old empty-file test folders. For stress tests, offer a generator that makes real decodable images.
- **The cache is disposable and lives in app-private storage.** Tag files remain the only source of truth.

## 9. UI design summary

Dark theme only. Three phone mockups exist (folder screen, selection with tag sheet, viewer with tag panel), drawn before the viewer became full-focus: https://claude.ai/artifact/MHnwkjKGuv4Qituo3w7gXh (a new chat may not be able to open it; an exported HTML of about 360 KB exists, ask the owner for it only if you need it).

- **Folder screen:** top bar with folder name and breadcrumb, sort and three-dot buttons; a filter bar with autocomplete dropdown and chips; a status line like "126 of 1,842 shown · name A-Z"; the grid.
- **Selection mode:** top bar shows the selected count, "Select between", and "Select all"; the grid stays visible; the tag sheet sits at the bottom with chips, search, and an All tags button.
- **Not drawn, left to you:** tag manager (create, rename, delete, with file counts, lives in settings); first-run screen (currently a simple permission screen); settings; orphan warning banner; "global tag file missing" recovery notice.

## 10. Not decided yet

- App name and icon.
- Whether non-English letters are allowed in tag names (ask before building validation, milestone 6 at the latest; ask earlier if the storage layer needs to know).
- Behavior for the restored-old-root edge case (section 6).
- Whether to make folder item counts exact (owner said do what is best).

Decided since the original plan: Coil for thumbnails, Telephoto for zoom, Media3 ExoPlayer for video, per-folder sort, hiding non-media files.

## 11. Build order and status

1. ✅ **Base app** (permission, root picker, fast listing, timing). Done and measured.
2. ✅ **Grid with thumbnails**, sort options, per-folder remembered sort, fast scrollbar.
3. ✅ **Navigation**: enter folders, breadcrumb, back, scroll restore.
4. ✅ **Viewer**: full focus, zoom, swipe, huge images, GIFs, video thumbnail + playback screen with icon controls. All tests passed.
5. ⬜ **Tag storage layer** ← **next.** Read and write `.tags.json`, safe saving with backup, the root file, no UI polish.
6. ⬜ **Applying tags.** Selection mode with range select, the selection tag sheet, the viewer tag sheet, tag search, All tags panel, tile badges.
7. ⬜ **Filtering.** Query parser, autocomplete, session-only filter, include subfolders with streamed results.
8. ⬜ **Tag manager and integrity.** Rename and delete with the sync rules, orphan warning, missing-root recovery.
9. ⬜ **Performance pass.** Listing cache with background refresh, thumbnail and tag-count caches, stress tests at 2,000, 4,000, 10,000 files, tuning.

## 12. Known gaps to remember

- A video keeps playing if the owner switches to another app (should pause); no auto-advance when a video ends.
- If Android kills the app in the background, it restarts at the root (accepted).
- Folder item count is approximate; debug stats line still on screen.
- The grid reloads a folder fully on every visit (milestone 9 fixes this).
- GIF tiles flash blank when returning from the viewer (they re-start after pausing).

## 13. Start of the next chat

1. Read this document and the companion file.
2. Ask the owner to attach the current `MainActivity.kt` and `build.gradle.kts`.
3. Confirm briefly that the decisions here still stand.
4. Before milestone 5, check whether the owner has an answer on non-English tag letters; otherwise proceed and ask at milestone 6.
5. Begin milestone 5, in small parts, testing between each.

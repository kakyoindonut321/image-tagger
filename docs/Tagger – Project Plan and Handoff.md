# Tagger – Project Plan and Handoff

*Prepared December 16, 2026, from a long design conversation between the owner and Claude. App name is not decided; "Tagger" is a placeholder.*

## 1. How to use this document (read first)

You are a new Claude instance. Your job is to guide the owner through building this Android app, step by step. You write the code; the owner makes the decisions.

Rules of engagement:

- **The owner decides, you build.** Ask before making any choice that is not already settled below. Settled decisions are in sections 3 to 9; do not reopen them unless they cause a real problem, and say so if they do.
- **The owner does not know Kotlin or native Android.** They know Flutter. Explain decisions in plain terms and give exact, copy-pasteable steps (files to create, where to paste, what to click). Never assume Android Studio knowledge.
- **Build in small milestones** (section 11). After each milestone the owner runs the app on their phone and reports back before you continue.
- **Do not write the whole app at once.** Do not skip the base app (milestone 1).
- If something here conflicts with what the owner tells you now, the owner wins; note the change.

## 2. What the app is

A personal Android app for tagging images and videos, in the form of a very fast, read-only file manager.

- The owner browses folders and media like a file manager.
- They create their own tags (for example `blue_sky`, `family`, `brother`, `with_animal`, `trees`, `house`, `friend`, `emily_friend`, `basketball`).
- They apply tags to one or many files, either from a detailed viewer or from a multi-select in the folder grid.
- Later they filter a folder by tags (`friend tree`, `-family`, `friend|family`) and can still sort the filtered result.
- Tags are stored in small data files inside the folders, never inside the media files. Uninstalling or wiping the app loses nothing.
- It is for one person on one phone: **Android 17**. It is sideloaded and never published, so Play Store policy does not matter.

## 3. Platform decisions (settled)

- **Fully native: Kotlin with Jetpack Compose.** Flutter was considered and dropped because grids of thousands of thumbnails and a zoomable viewer are simpler and faster natively. The owner accepts not being familiar with it.
- **Permission: All files access (`MANAGE_EXTERNAL_STORAGE`)**, not the Storage Access Framework (SAF). The owner granted this approach: it gives plain file paths and far better speed. The user enables it once through the system settings screen "Allow access to manage all files".
  - A search suggested nothing in Android 17 requires a different filesystem architecture. Still, **verify on the owner's phone in milestone 1** before building further.
- **Root folder:** the owner picks one folder as the app's root and then navigates normally inside it like a file manager. The app does not go above the root.
- **Read-only for media:** the app never modifies, moves, renames or deletes media. The only files it ever writes are its own `.tags.json` files (section 6).

## 4. Browsing behavior (settled)

- Folders and files appear **in the same grid**, with **folders always first**, then files. Sorting applies within each group (folders A to Z, then files in the chosen order).
- Folder tiles show a folder icon, name and item count (a preview thumbnail is not required).
- **Media types:** all common image and video formats, including GIF, HEIC, WebP (animated too), and similar. Not just JPEG and MP4.
- **Sort options:** name, date modified (filesystem date), size, type. **No EXIF or photo metadata dates.** Ascending and descending.
- **Sort is persisted** across app restarts, like File Manager+.
- **Filter is session-only:** it stays while navigating between folders but resets to "no filter" when the app is closed (not just backgrounded).
- `.tags.json` and its backup are **hidden inside the app** (never shown as tiles). Other file managers will still see them.
- The three-dot menu holds: sort, include subfolders (for search), select all, tag manager, settings.

## 5. Tag rules and search (settled)

### Tag names

- **Lowercase only.** No capital letters at all (the owner chose this over case-insensitive matching to keep things simple). The input field should convert typing to lowercase automatically.
- No spaces (the space is the search separator), no `|` (OR), no leading `-` (exclusion).
- Suggested allowed characters: `a-z`, `0-9`, `_`, and `-` but not at the start. **Confirm with the owner whether non-English letters are needed** before implementing validation.
- `untagged` is a **reserved word**: it is a built-in filter for files with no tags, so a tag cannot have that name.
- No colors or grouping for now.

### Search syntax

- Space means AND: `friend tree` = has both.
- `-family` means exclude.
- `friend|family` means OR.
- Combined: `friend|family tree -brother` = (friend or family) and tree, and not brother.
- `untagged` = no tags at all.
- **Scope:** the current folder only by default. A separate option, **include subfolders**, extends it. Subfolder search reads each subfolder's tag file on demand and shows results as they are found.
- **Autocomplete** like imageboard sites: while typing the current word, a dropdown suggests tags, each with the number of files in this folder that have it. `-fam` still suggests `family`. Known words become chips; unknown words show in a warning color so typos are caught.

### Selecting and applying tags

- **Selection mode:** long-press a tile to enter. While in selection mode, tapping selects instead of opening. The owner can exit voluntarily.
- Select a first item, then a distant one, and a **"Select between" button** selects everything between them. There is also **Select all**.
- Selection survives changing sort or filter and clears when leaving the folder.
- **Mixed state works like Word's bold:** when some selected files have a tag and others do not, the tag shows a partial (dashed) state. Tapping it applies it to all; tapping again removes it from all.
- **No "suggested tags" logic.** The owner explicitly rejected that. To avoid forgetting tags, they get (a) a tag search with autocomplete and (b) an optional **All tags panel**, both usable without leaving tagging mode.
- Tiles show a small badge with the number of tags on that file.

## 6. Data storage (settled)

Tag data lives in files next to the media, so it is independent of the app. The cache (section 8) is separate and disposable.

### Files

- **Root `.tags.json`** (in the chosen root folder): the master tag list, plus that folder's own file entries.
- **Folder `.tags.json`** (in any folder that has tagged files): which tag IDs each filename has, plus a small copy of the `id → name` pairs it uses. If a folder has no tags, no file exists.
- Tags are tied to **filenames**. The owner explicitly accepts that renaming or moving a file outside the app orphans its tags, and does not want the app to try to re-match files. A tag could even attach to a different file that later takes the same name; that is accepted.
- The app **warns** about orphaned entries (entries whose file no longer exists) with a small banner at the top of the folder that can be tapped to review.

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

### Sync rules (the owner's ID idea, with deleted markers)

- **Rename a tag:** only the root changes. Each folder's `names` copy is refreshed quietly the next time that folder is opened. No scan.
- **Delete a tag:** the root keeps the ID with `"deleted": true`. When a folder is opened, the app strips that ID from its entries. No scan.
- **Why deleted markers:** without them, "tag deleted" and "root file lost" look identical.
- **Root file missing:** the app detects no root exists, shows the tags found in the current folder's `names` copy, and can rebuild the root from folders visited. Set `nextId` to the highest ID seen plus one.
- **Not chosen:** a global list of which folders contain tag files. Checking for a `.tags.json` in each subfolder is cheap, and the extra state would be fragile.
- **Edge case to decide when reached:** a folder references an ID that is absent from an existing root (for example an old root was restored). Suggest asking the owner whether to import it.

### Safe saving

- Write to a temporary file in the same folder, then swap it into place, so a crash or a full disk cannot leave a half-written file.
- Keep one backup copy of the previous version (also hidden in-app).

## 7. Viewer (settled)

- Opens in **full focus: image only**, no bars and no tag sheet. The app must also work as a plain viewing app.
- One tap shows a thin top bar and a tag button at the bottom. The tag button opens the tag sheet, which **resizes the image above it** rather than covering it. Closing the sheet returns to full focus.
- The sheet contains: applied tags as chips (tap to remove), a tag search box with autocomplete (it can create a new tag on the fly), and the optional All tags panel. Whether the sheet starts expanded or collapsed was left to the designer's judgment; default to a collapsed strip of chips.
- **Swipe left and right** moves through the current list **as filtered and sorted**. If the list is `[c, e, a, b, d]` and the owner opens `a`, its neighbors are `e` and `b`.
- **Zoom and quality:** pinch zoom, double tap, and efficient handling of huge images (decode only the visible region at the current zoom level, not the full bitmap).
- **Videos:** the viewer shows the thumbnail with a play icon, like File Manager+. Tapping play opens a **playback-only screen with no tagging**. Back returns to the thumbnail view. Basic controls: play and pause, seek bar, loop. Videos can still be tagged from the thumbnail view and from selection mode.
- **Selection sheet:** in the grid, tagging opens a compact sheet about a third of the screen high that can be dragged up to the full tag list and back down.

## 8. Performance requirements (core goal)

The app must be **incredibly optimized**. The benchmark is the app **File Manager+**.

- A folder of **2,000 files must feel instant** (this is the hard minimum). Typical worst case is about 4,000; the extreme is about 10,000. Beyond that, some slowness is acceptable.
- List a folder in one bulk pass with plain file paths and sort in memory.
- Only render what is on screen; use stable keys in the grid.
- Thumbnails: decode at tile size only, with memory and disk caching, and cancel work when scrolling fast. The same for video frames.
- Test explicitly with 2,000, 4,000 and 10,000 files.
- **The cache is disposable and lives in the app's private storage:** thumbnails, tag counts, and an index for subfolder search. It rebuilds itself if missing or stale. Tag files remain the only source of truth.

## 9. UI design summary

Dark theme only for now. Three phone mockups exist (folder screen, selection with tag sheet, viewer with tag panel). They were drawn before the viewer changed to open in full focus. They live here: https://claude.ai/artifact/MHnwkjKGuv4Qituo3w7gXh (the new chat may not be able to open it; the descriptions below are enough, owner note: if you wanted detailed mockup, it exists as an exported HTML but you need to ask me for it if you want because it’s like 360kb).

- **Folder screen:** top bar with folder name and breadcrumb, sort and three-dot buttons; a filter bar with autocomplete dropdown and chips below it; a status line like "126 of 1,842 shown · name A-Z"; the grid.
- **Selection mode:** top bar shows the selected count, "Select between", and "Select all"; the grid stays visible; the tag sheet sits at the bottom with chips, search, and an All tags button.
- **Other screens (not drawn, left to you):** tag manager (create, rename, delete, with file counts) lives in settings; first-run screen explains and requests all-files access and root folder selection; sort menu; settings; orphan warning banner; "global tag file missing" recovery notice.

## 10. Not decided yet

- App name and icon.
- Whether non-English letters are allowed in tag names.
- Exact thumbnail and image-loading library (a library such as Coil, or custom code); choose based on measured performance.
- Exact video player (ExoPlayer or Media3 is the expected choice).
- Behavior for the restored-old-root edge case (section 6).

## 11. Suggested build order

Build one milestone at a time; the owner tests on their phone between steps.

1. **Base app (also confirms Android 17).** Set up the project. Ask for All files access. Let the owner pick a root folder. List a large folder quickly and show names only. Measure how long listing 2,000 and 10,000 files takes. This is the foundation of the real app, not a throwaway.
2. **Grid with thumbnails.** Folders first, thumbnails, the sort options, and the persisted sort.
3. **Navigation.** Enter subfolders, breadcrumb, back behavior, and a restore of position where reasonable.
4. **Viewer.** Full focus image viewer, zoom, swipe through the current list, huge image handling. Then videos: thumbnail with play icon and the playback screen.
5. **Tag storage layer.** Read and write `.tags.json`, safe saving with backup, the root file, no UI polish.
6. **Applying tags.** Selection mode with range select, the selection tag sheet, the viewer tag sheet, tag search, All tags panel, tile badges.
7. **Filtering.** The query parser (AND, exclusion, OR, `untagged`), autocomplete, session-only filter, include subfolders with streamed results.
8. **Tag manager and integrity.** Rename and delete with the sync rules, orphan warning, missing-root recovery.
9. **Performance pass.** Cache for tag counts and thumbnails, stress tests at 2,000, 4,000 and 10,000 files, tuning.

At the start of the new chat, read this whole document, confirm with the owner that the decisions in it are still right, ask any items in section 10 that are needed for milestone 1, and then begin milestone 1.

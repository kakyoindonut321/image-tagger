# Tagger – Project Plan and Handoff

*Updated December 19, 2026, after milestones 1 to 7 were built and tested on the owner's phone. App name is not decided; "Tagger" is a placeholder.*

*Companion file: **"Tagger - Build Log and Code Context.md"** holds the code map, the exact APIs of the tag, query and scan layers, measurements and gotchas. Read both. **Next job: milestone 8 (feature polishing).** Section 12 is the briefing for it.*

**The milestone numbers changed in the last chat.** The new **milestone 8 = Feature polishing** (fixes, UI compaction, new features). The old milestone 8 (tag manager and integrity) is now **milestone 9**. The old milestone 9 (performance pass) is now **milestone 10**. Older notes that say "milestone 8" or "milestone 9" mean the old numbers; section 11 has the current list.

## 1. How to use this document (read first)

You are a new Claude instance. Your job is to guide the owner through building this Android app, step by step. You write the code; the owner makes the decisions.

Rules of engagement:

- **The owner decides, you build.** Ask before making any choice that is not already settled below. Settled decisions are in sections 3 to 9; do not reopen them unless they cause a real problem, and say so if they do. Section 12 lists proposals for milestone 8; those are **proposals, not decisions**.
- **The owner does not know Kotlin or native Android.** They know Flutter. Explain decisions in plain terms and give exact, copy-pasteable steps. Never assume Android Studio knowledge.
- **Build in small stages.** After each stage the owner runs the app on their phone and reports back before you continue. **When something breaks, fix it stage by stage**, one problem at a time. Do not write a whole feature at once.
- **For anything big, design first, code second.** Before the filter's include-subfolders stage, the owner was shown a short design, measurements and a list of questions with defaults, and answered them. That worked well; repeat it for the sidebar, multiple roots and filename search.
- If something here conflicts with what the owner tells you now, the owner wins; note the change.
- **Ask for source files only when you need them.** Do not request everything by default. Section 14 says which files each part of milestone 8 needs. The attached code is the source of truth; the companion file only summarizes it. Do not rewrite code from memory of the summary.
- **Be honest about uncertainty.** The owner values it. Say "this is a hypothesis" when it is one. Library versions and API names are often from memory; ask for the build error if a build fails. (In milestone 7 every Compose API written from memory compiled, but one edit instruction broke the build; see the lesson below.)
- **Edit format that works for this owner:**
  - Numbered steps, then a short "Test it" list, then "What I need back". The owner often answers "all passed" or "fine, I'll report if there is a problem". That is normal; keep test lists short and do not nag for details.
  - For **new files**: give the whole file to paste, with every import.
  - For **changes inside a big function**: give the **whole replacement block**, or a **find-and-replace with a unique searchable line** ("press Ctrl+F, search for `FastScrollbar(gridState)`") plus a **before/after block that includes the lines around it**. Never describe a location only structurally ("the last thing inside the Column after the Box"); that confused the owner badly.
  - Prefer replacing whole files for small files (`SubScan.kt`, `TagFilterUi.kt`, `TagSuggest.kt`, `TagQuery.kt`, `PullReload.kt`, `TagStore.kt`) over patching them.
  - **Lesson from milestone 7:** one edit told the owner to replace a single doc-comment line (`/** Puts the dropdown ... */`) that sat directly above `private object BelowAnchor`. Replacing that line also removed the object below it and the build failed. When an anchor line is a comment that belongs to the declaration under it, include the whole declaration in the before/after block, or give the whole file.
- **The owner tests on the release build variant.** Debug builds of Compose scroll jankily and are misleading for speed. **Android Studio silently switches the variant back to debug when the project is reopened.** Remind the owner to check Build → Select Build Variant before judging speed. (The release type has `optimization { enable = false }`; see the companion file.)
- **For crashes, ask for the Logcat output:** filter `package:mine level:error`, reproduce, and copy the `FATAL EXCEPTION` block plus the lines under it.
- **The owner asks "what is standard practice?" for unfamiliar topics.** Answer with the usual practice, say what costs what, and recommend one option.
- **Owner wants fewer, smaller UI elements** and a clean look; they say so repeatedly ("don't want it taking space", "not too big"). Default to compact.

## 2. What the app is

A personal Android app for tagging images and videos, in the form of a very fast, read-only file manager.

- The owner browses folders and media like a file manager.
- They create their own tags (for example `blue_sky`, `family`, `brother`, `with_animal`, `trees`, `house`, `friend`, `emily_friend`, `basketball`).
- They apply tags to one or many files from a viewer or from a multi-select in the folder grid. **(Built.)**
- They filter by tags with an imageboard-style query line (`friend tree`, `-family`, `friend|family`), optionally across all subfolders, and still sort the result. **(Built in milestone 7.)**
- Tags are stored in small data files inside the folders, never inside the media files. Uninstalling or wiping the app loses nothing.
- One person, one phone: **OPPO CPH2711, Android 17**. Sideloaded, never published.
- **Coming in milestone 8:** several separate "working folders" (roots) with separate tag lists, a left sidebar, a settings screen, filename search inside the filter field, and folder cover thumbnails.

## 3. Platform decisions (settled)

- **Fully native: Kotlin with Jetpack Compose.**
- **Permission: All files access (`MANAGE_EXTERNAL_STORAGE`)**, not SAF. Verified on the phone.
- **Read-only for media:** the app never modifies, moves, renames or deletes media. The only files it writes are its own `.tags.json` files (plus their `.bak`/`.tmp`).
- **Libraries:** Coil 3 (thumbnails, GIF and video-frame add-ons), Telephoto (zoom), Media3 ExoPlayer (video), Material 3 (including its pull-to-refresh). MediaStore was tested and permanently rejected.
- **Root folder (today, one root):** the owner picks one folder with an in-app picker (plain paths) and navigates inside it; the app never goes above it and always reopens at the root. Changing the root asks for confirmation (warning dialog). A new root without a `.tags.json` starts with an empty tag list and creates the file when the first tag is made.
- **Root folder (new rules decided for milestone 8, see section 12.4):** several roots; a root cannot contain another root; the phone's main storage root cannot be a root (at most its immediate subfolder level, like `DCIM` or `Download`; whether deeper folders are allowed is **to be confirmed**).

## 4. Browsing behavior (settled; ✅ = built)

- ✅ Folders and files appear **in the same grid**, folders first.
- ✅ **Only folders, images and videos are shown.** Any name starting with a dot is hidden (covers `.tags.json`, `.tags.json.bak`, `.tags.json.tmp`).
- ✅ Folder tiles: icon, name, item count. The count is **approximate** (every non-hidden item, including hidden-type files). Counts are cached in memory per run, rechecked by folder modified time, cleared by reload and on each fresh app start.
- ✅ **Media types:** jpg, jpeg, jfif, png, gif, webp, heic, heif, bmp, avif; mp4, mkv, webm, mov, 3gp, avi, m4v.
- ✅ **Sort options:** name, date modified (filesystem), size, type; ascending and descending. No EXIF dates. Per-folder, remembered by path. **Defaults:** a folder never sorted before starts at **Name A–Z**. Choosing a key in the Sort menu uses that key's default direction: **Name ascending, Date newest first, Size biggest first, Type descending** (the owner said they do not care about Type). Re-choosing the key that is already selected keeps the current direction. The Ascending/Descending menu items flip it.
- ✅ **Folders are sorted too:** by name when sorting by name; by the **folder's own modified date** when sorting by date; **always A–Z for size and type**. Folders always stay clumped above the files.
- ✅ Sort change scrolls to top; entering a folder starts at top; going up restores the position (memory only).
- ✅ **Reload = pull down at the top of the grid** (like a browser). The pull must be long (140 dp) before letting go reloads. The old Reload button is gone. Reload keeps the scroll position, clears folder counts, and rescans subfolders if that mode is on.
- ✅ Breadcrumb, custom fast scrollbar, animated GIF/WebP tiles (paused while the viewer is open), video tiles with a ▶ mark.
- ✅ **Tag badge** on file tiles (bottom-right, 🏷 plus the number of live tags). Folders get no badge.
- ✅ **Selection mode:** long-press a file to start; tap selects/unselects; folder taps are ignored while selecting. Top bar: ✕, "N selected", **Between**, **All/None**. Between selects everything from the first to the last selected file in grid order (needs 2+ selected). Selection is keyed by each file's `rel` path; it survives sort, scroll, reload, filter and rotation; it clears when leaving the folder; Back or ✕ leaves selection mode. Staying in selection mode with 0 selected is intended. Select all, Between and the viewer follow the filtered list.
- ✅ **Filter resets when you enter or leave a folder** (text, focus, keyboard, and the subfolder mode). This replaced the older "filter stays while navigating" idea at the owner's request.
- ✅ Tapping a file or opening the viewer drops the filter field's focus (keyboard and dropdown disappear).

## 5. Tag rules and search

### Tag names (settled; enforced in code by `validateTagName`)

- **Lowercase only.** The input field lowercases as you type. **Nothing else is auto-corrected:** a name that breaks a rule is rejected with a short message, and the owner fixes it. (No helpful rewriting, for example no space→underscore.)
- Allowed: letters and digits **in any script**, plus `_`, `.`, `'`, and `-` (never first).
- Not allowed: whitespace, `|`, a leading `-`, any other punctuation, the reserved word `untagged`, duplicates.
- **Why no escaping is needed:** the query only uses space, `|` and a leading `-` as syntax, and tag names can never contain them. **Useful for milestone 8:** the characters `@`, `:` and `"` are also impossible in tag names, so they can safely carry a filename-search syntax without clashing with tags.
- **Creating a tag is deliberate:** the green `+ create "name"` button only. The keyboard's Done key adds an existing tag but never creates one.
- No colors or grouping for now.

### The filter (✅ built in milestone 7)

- Plain typed text in one field, like an imageboard search; **no chips**.
- Space = AND (`friend tree`). `-family` = exclude. `friend|family` = OR. Combined: `friend|family tree -brother` = (friend or family) and tree and not brother. `untagged` = no live tags; `-untagged` = at least one.
- `-` inside an OR group (`a|-b`) is **rejected with a message** ("use -a -b instead"). Other syntax errors (lone `-`, `--a`, `-a|b`, `a||b`) are also messages. While the text has an error, the grid keeps the last valid result.
- Unknown tag names: a required unknown tag matches nothing; an excluded unknown tag excludes nothing; deleted tags count as unknown. Unknown words show **orange** inside the field (the word being typed stays white while it still has suggestions).
- **Suggestion dropdown** (not chips): it follows the word under the cursor, not only the last word. Tags starting with what you typed come first, then tags containing it, ties by file count in this folder, then name; at most 6 rows with counts; tags already used elsewhere in the query are left out; a leading `-` is ignored for matching. Picking a row replaces that word and adds a space if it was at the end. Done/ tapping away closes it.
- **Live filtering:** the grid updates on every keystroke and scrolls to the top on a new query. The owner tried it and chose to keep it. A "run with a button / Done key" mode was discussed and parked.
- While a filter is active, **folders stay visible and unfiltered** (current-folder mode). Status line reads "N of M files shown".
- **Include subfolders:** a 40 dp square button with a folder-tree icon sits to the right of the field, shown only in folders that contain subfolders. Tapping it (on or off) opens a short confirmation ("Search inside subfolders?" / "Turn off subfolder search?", title and two buttons only). The scan starts **only after confirming**, streams results about every 0.3 s with a progress text in the status line, and is cancelled by turning the mode off, leaving the folder, or reloading (reload rescans). The mode applies to the grid only while the filter text is non-empty. In this mode the grid shows only matching files (no folders), tiles get a small semi-transparent `../parentfolder` label at the top-left (none for files directly in the folder), the viewer's top bar shows the folder path under the file name, and dropdown counts are hidden. Depth limit 15; dot-folders skipped.
- Tag edits made while results are on screen update the results immediately (files can drop out of the filter).

### Applying tags (✅ built)

- ✅ **Viewer tag sheet** and ✅ **selection tag sheet**, both with: chips of current tags, a search field with suggestions (existing tags not already fully applied, with per-folder file counts), the green create button, and an **All tags panel** listing every tag alphabetically with folder counts and state marks.
- ✅ **Mixed state (like Word's bold):** solid blue = all targeted files have the tag, dashed `x/total` = some, plain = none. **The old check-mark glyph was removed** at the owner's request (it shifted chips); the dashed `x/total` chip stays. Tapping solid removes from all; tapping dashed or plain adds to all.
- ✅ Bulk apply writes each folder's tag file **once** per batch. With subfolder results, files are grouped by folder and each folder is saved once.
- The owner rejected "suggested tags" logic. The owner is comfortable with the tagging UI and may ask for theme-level tweaks (colors, shapes), not flow changes.

## 6. Data storage (✅ built; format version 1)

Tag data lives in files next to the media. The cache (milestone 10) is separate and disposable.

- **Root `.tags.json`** (in the root folder): master tag list plus that folder's own file entries.
- **Folder `.tags.json`** (any folder with tagged files): tag IDs per filename plus a small `id → name` copy. A folder with no tagged files has **no** file (it is deleted, with its backup).
- Tags are tied to **filenames**. Renaming or moving a file outside the app orphans its tags; no re-matching. The app should **warn** about orphans with a small banner (milestone 9).

Format:

```json
{ "version": 1, "nextId": 31,
  "tags": [ { "id": 12, "name": "friend" }, { "id": 9, "name": "old_name", "deleted": true } ],
  "files": { "alex.jpg": [12, 15] } }
```
Subfolder: `{ "version": 1, "names": { "12": "friend" }, "files": { "bob.jpg": [12] } }`

### Sync rules (✅ implemented in `TagRepo.openFolder`)

- **Rename:** only the root changes; a folder's `names` copy refreshes next time that folder is opened.
- **Delete:** the root keeps the ID with `"deleted": true` (IDs are never reused; the list of deleted entries only grows; a "purge" action could be added in milestone 9). The root's own entries are cleaned immediately; every other folder is cleaned when opened. **The subfolder scan opens every scanned folder, so it also cleans them.**
- **Unknown IDs** (a folder references an ID absent from the root): left untouched, stored names kept. **Behavior still undecided** (section 10).
- **Safe saving (✅):** write `.tags.json.tmp`, force to disk, re-read and parse it, copy the old file to `.tags.json.bak`, move the temp over the real file. A damaged main file falls back to the backup; **both damaged or a file from a newer version = "Broken": saving is switched off for that file and nothing is overwritten.**
- **Folder date kept (✅, best effort):** saving tag files changes a folder's modified date; the writer restores it with `setLastModified`. If folders ever jump when sorting by date after tagging, look here.
- **Known risk (milestone 9):** if the root file is lost while folder files remain, new tag IDs would start at 1 again and could clash with IDs in those folders. Planned fix: detect a missing root, show the names found in folder copies, offer to rebuild the root, set `nextId` to the highest ID seen plus one.
- **New risk to design for in milestone 8 (multiple roots):** the root file format and the folder file format differ (`tags`/`nextId` vs `names`). If the owner picks a folder as a root that already holds a *folder-format* `.tags.json` (for example because it used to be a subfolder of another root), `readRoot` would read its file entries but find no tag list, and the ids would mean nothing. The add-root flow should detect this (file has `names` but no `tags`) and warn or offer to start fresh. The same applies in reverse if a former root ends up inside another root. The "no nesting" rule prevents the second case only while it is enforced.

## 7. Viewer (settled; ✅ = built)

- ✅ Full focus: black, system bars hidden (swipe from the edge shows them briefly). **The top bar is now visible when the viewer opens**; one tap hides or shows it. The bar has: back icon, file name (with the folder path in small gray text under it for subfolder results), tag icon, "3 / 120".
- ✅ **Tag button and sheet:** the sheet sits under the image and **shrinks the image** rather than covering it; it rises above the keyboard (`imePadding`).
- ✅ Swipe left/right through the current list as sorted and filtered; neighbors preloaded. Zoom (pinch, double tap, pan, huge images by region). GIF/animated WebP animate on the visible page only.
- ✅ **Videos:** the viewer shows a thumbnail with a round play button. Play opens a playback-only screen with icon controls (loop, previous, play/pause, next, seek bar). Previous/next jump to the previous/next **video**. Videos can be tagged from the thumbnail view and from selection mode.
- ✅ Rotation keeps everything (activity handles configuration changes itself).
- Back order: player → tag sheet → viewer.
- The viewer is an **overlay on top of the still-composed folder screen**, not a navigation route. That is why the folder screen must release the filter field's focus when the viewer opens.

## 8. Performance requirements and findings (core goal)

The app must be **incredibly optimized**; the benchmark is **File Manager+**. A folder of **2,000 files must feel instant** (hard minimum); typical worst case about 4,000; extreme about 10,000.

Measured on the phone:

- Reading a directory costs about **0.25–0.35 ms per file** in one folder; no method is faster. 4,110 files ≈ 1.1–1.4 s; 10,000 ≈ 2.3–3.5 s. **"Instant at 2,000 files" is not met on the first visit of a folder**; accepted for now.
- **Filter matching** over the biggest folder (4,110 files) took **about 3.5 ms**. Typing in a filter stays smooth.
- **Subfolder scan (walk through every subfolder, same reading as the grid):** a mid-sized tree (61 folders, 1,804 files) took about **1.0–1.3 s**; a 4,110-file single folder took about 1.1–1.4 s; the owner's **whole root (507 folders, 98,429 files, 3 levels deep) took 42–60 s**, and the second run was not faster. The owner agreed that searching the whole root is impractical and not worth optimizing now. The scan is cancellable and shows progress.
- An idea for milestone 10: an app-private index of "which folders have a `.tags.json`" would let tag-positive queries across a huge tree skip most folders (it needs rebuild handling because it can go stale).

**Chosen strategy (milestone 10):** cache each folder's listing in app-private storage, show it immediately, refresh in the background, update only on change. Also evaluate a disk thumbnail cache, tag-count and subfolder-search caches, and try enabling R8 optimization for the release build. Test explicitly with 2,000, 4,000 and 10,000 files.

Done so far: only on-screen tiles are rendered with stable keys; thumbnails decoded at tile size with a 25% memory cache; folder counts cached; tag saves are batched; select-all and bulk tag are instant at the owner's largest folder.

## 9. UI design summary

Dark theme only. Old mockups (a loose guide only; the real screens exist now): https://claude.ai/artifact/MHnwkjKGuv4Qituo3w7gXh (a new chat may not be able to open it).

**Current folder screen, top to bottom** (this is what milestone 8's UI compaction will rework):

1. Breadcrumb row (14 sp names, 8 dp vertical padding per item, scrolls horizontally).
2. Status line (12 sp): "N items" or "N of M files shown", scan progress, sort name and direction, and a **debug timing text** (`list x ms | read info y ms`) kept on purpose for the performance pass.
3. Selection bar (only while selecting).
4. Button row (scrolls horizontally): **Root**, **Tags** (temporary debug dialog, the only rename/delete UI until milestone 9), **Sort** (dropdown: four keys, Ascending, Descending).
5. Filter row: the filter field (about 40 dp) and, when the folder has subfolders, the 40 dp folder-tree square.
6. Divider, then the grid (pull-to-reload), then the selection tag sheet when selecting.

**Target direction (owner):** less clutter, more compact, more room for the grid: smaller type, less padding, remove or relocate elements. The older plan had a three-dot menu (sort, include subfolders, select all, tag manager, settings); the new left sidebar and settings screen may replace or share that job. **The owner has detailed lists for this and will supply them at the start of milestone 8.**

**Not designed yet, left to you:** tag manager (create/rename/delete with file counts), first-run screen, settings screen, sidebar contents and look, orphan warning banner, "root file missing" recovery notice, cover thumbnails on folder tiles.

## 10. Not decided yet

- App name and icon.
- Behavior for **unknown tag IDs** in a folder file (for example an old root was restored): suggestion is to ask the owner whether to import them. Decide in milestone 9 at the latest.
- Whether to make folder item counts exact (owner said do what is best).
- Everything in section 12 marked "Questions" (filename search syntax, sidebar gesture, root rules, cover rules, settings content).

Settled in milestone 7 (do not reopen): plain-text filter with suggestion dropdown and no chips; live per-keystroke filtering; `-` inside OR is an error; folders stay visible during a current-folder filter; the subfolder mode's warning, confirm-to-scan, reset-on-leave, depth limit, no counts, labels and viewer path; filter reset on folder change; pull-down reload with a long pull; sort default directions; viewer bar visible on open; check-mark glyph removed from the All tags panel.

## 11. Build order and status

1. ✅ Base app (permission, root picker, fast listing, timing).
2. ✅ Grid with thumbnails, sort options, per-folder remembered sort, fast scrollbar.
3. ✅ Navigation: enter folders, breadcrumb, back, scroll restore.
4. ✅ Viewer: full focus, zoom, swipe, huge images, GIFs, video thumbnail + playback screen.
5. ✅ Tag storage layer (files, safe saving, repo, per-folder sync, rename/delete logic).
6. ✅ Applying tags: tile badges, viewer tag sheet, selection mode with Between/All, selection tag sheet with mixed state, All tags panel.
7. ✅ **Filtering:** query parser and matcher, filter bar with suggestion dropdown and orange unknown words, session filter, include subfolders with streamed results, multi-folder tagging, tile labels, viewer path, pull-down reload, cleanup of the temporary test screens.
8. ⬜ **Feature polishing** ← **next.** (a) miscellaneous fixes, (b) UI compaction, (c) filename search in the filter field, (d) folder cover thumbnails, (e) left sidebar, (f) settings screen, (g) multiple roots.
9. ⬜ **Tag manager and integrity.** Real rename/delete screens with file counts, orphan warning banner, missing-root recovery, unknown-ID decision, optional purge of deleted tags. (The Tags debug button and `TagDebug.kt` go away here.)
10. ⬜ **Performance pass.** Listing cache with background refresh, thumbnail and tag-count caches, subfolder index idea, stress tests at 2,000, 4,000, 10,000 files, try R8 optimization.

## 12. Milestone 8 briefing (feature polishing)

Order and size are for you and the owner to agree. A reasonable proposal is below. **Start by asking the owner for their lists of fixes and UI changes**, because they affect where the sidebar and settings entries go.

### 12.1 Miscellaneous fixes and UI compaction (owner's lists)

- The owner has detailed lists of fixes (bugs, small changes to earlier decisions) and UI optimization (smaller typography, less padding, remove or move elements). **Ask them to paste both lists, then sort the items into small stages** and propose an order. Do not guess the contents.
- Items already known (from section 13 and this chat), to merge with their lists: the filter field keeps focus (cursor and dropdown) after the keyboard is closed with Back until you change folder or open the viewer, and the owner's idea of dropping focus on other interactions **only when the keyboard is already closed** was offered but not built; the crowded top area (section 9); the debug timing text in the status line; the temporary Tags button.
- Screen-space idea to keep in mind: with the sidebar holding Root/roots and settings, the button row could shrink to Sort (and Tags until milestone 9).

### 12.2 Filename search inside the filter field (new feature)

**Owner's proposed design:** a special term inside the normal query, for example `family field_trip @name:"IMG_2026_"`, meaning "the file name contains this text" (a `%LIKE%` search: the input may be the whole name or only part of it). The owner is open to a better design.

**Facts that matter:**

- `@`, `:` and `"` cannot appear in tag names, so they are free syntax. But the current parser splits the text on whitespace (`parseQuery`) and so does `scanParts` (used by suggestions and orange coloring); a quoted value with a space (`@name:"my trip"`) needs a quote-aware split in **both**. Suggestions and orange coloring must skip name terms.
- Matching today works only on tag ids: `CompiledQuery.matches(ids: List<Int>)`. Name search needs the file name too, so the matcher gets a name parameter. Callers: `Browser` (current folder, uses `Entry.name`), `matchScanned` in `SubScan.kt` (uses `Entry.name`), and the temporary pieces are gone. Matching a substring over 98,000 names is cheap compared with the scan itself.
- Name terms must combine with tags (AND with everything else) and probably support exclusion (`-@name:"x"`). Whether OR is allowed (`@name:"a"|family`) is a question.
- `ParsedQuery.isEmpty` / `filterActive` decide when the filter is on; a query with only a name term must count as active (it also enables the subfolder mode).

**Proposals (not decisions):** (1) case-insensitive matching; (2) accept the owner's `@name:"..."` form, and also allow the quotes to be left out when the text has no spaces (`@name:IMG_2026_`), because the `@key:value` shape leaves room for later terms such as `@type:video`; (3) match against the file name only, not the folder path; (4) while typing `@`, show a small hint in the dropdown area instead of tag suggestions; (5) show an error message for an unclosed quote.

**Questions for the owner:** exact syntax; case sensitivity; whether to match the file name only or also the path; whether exclusion and OR are wanted; whether a bare `@` shortcut is wanted besides `@name:`; whether a name search should work without any tag (it should be allowed).

### 12.3 Left sidebar (new feature)

- Opens when you **swipe right**, hidden by default. It will hold the **list of roots** (switching between them, adding one), and an entry to the **settings screen**. Further contents are for the owner to say.
- **Technical risk to raise early:** on Android 17 with gesture navigation, a swipe from the very left screen edge is the system Back gesture. The folder screen also has horizontally scrolling rows (breadcrumb, button row) that fight a swipe-right drawer gesture. Material's `ModalNavigationDrawer` opens on a swipe from anywhere. Test on the phone and be ready to propose a fallback (a small always-visible handle or button; the owner prefers hidden-by-default).
- Back must close the sidebar before it does anything else (Back handlers declared later win in this app; see the companion file).
- The viewer overlay sits on top of the folder screen, so the sidebar does not need to exist inside it.

### 12.4 Multiple roots (new feature, biggest change)

**Owner's reasoning:** separate "working folders" with different tag sets (for example `camera` and `video_game_art`), so that tags such as `super_mario sonic` never mix with `family brother`. **This already fits the storage design**: every root has its own master tag list in its own `.tags.json`, and the app creates one `TagRepo` per root. The work is mostly UI, a list of roots in preferences, and switching.

**Rules decided by the owner:**

- Roots must be **totally separate**: no root may contain another root (check both directions, by path with a separator, so `/a/photo` and `/a/photo2` are not nested).
- The phone's **main storage root cannot be a root**. It must be **at most the immediate subfolder** of it (like `DCIM` or `Download`). *To confirm:* deeper folders (for example `DCIM/Camera`) are allowed? Reading "at max the immediate subfolder" as "the topmost allowed level is the immediate subfolder".
- More details to be added by the owner.

**Facts that matter:**

- Today's code keeps one root in `SharedPreferences("tagger")`, key `root`, and `App` creates `TagRepo(File(rootPath))` with `remember(rootPath)`. `Browser(root, ...)` resets `current` with `remember(root)` but most of its other state is not keyed by root, so a root switch must be tested carefully. Sort preferences are keyed by folder path and keep working. Positions (`positions` map) are per `Browser` instance.
- `FolderPicker` starts at `Environment.getExternalStorageDirectory()` (called `top`) and currently **lets the owner choose that top folder itself** (the "Use this folder" button is always there). That must be blocked, and the picker needs messages for rejected choices (nested, top-level storage).
- The existing "Change root folder?" warning dialog and the **Root** button exist because there was only one root; with multiple roots they probably become "switch root" and "add root", and the warning may no longer be needed. **Ask.**
- Section 6's new risk: adding a root whose folder already contains a folder-format `.tags.json`.
- Memory: keep a repo only for the active root, or keep several loaded? Switching speed vs memory is a small design question.

**Questions for the owner:** which root opens at app start (proposal: the last one used); how to remove a root from the list (proposal: it only forgets the entry, never deletes anything; the tag files stay); names/labels for roots (proposal: the folder name, with the path shown in small text); whether SD cards or USB storage (`/storage/XXXX-XXXX`) matter (the "main storage root" rule only mentions the phone's storage); what happens to the open folder state when switching roots (proposal: each root reopens at its own root folder, as the app always does today).

### 12.5 Settings screen (new feature)

- A separate screen reached from the sidebar. **Contents unknown**; the owner will add details. Do not invent a long list.
- Things already mentioned that could live there later (not decided): "don't ask again" for the subfolder warning (the owner imagined this once an options menu exists), the pull-to-reload distance (a constant today, 140 dp, in `PullReload.kt`).
- Needs a place to store values: `SharedPreferences("tagger")` is already used for roots and sorts.

### 12.6 Folder cover thumbnails (new feature)

- A folder shows a thumbnail on its tile if it contains a file named exactly **`cover.jpg`**. If more than one such file exists, pick a sensible rule (owner: "try making a sensible solution").
- **Facts to check:** on the phone's main storage the file system is probably case-insensitive, so two files that differ only in letter case cannot exist side by side in one folder there. That is a **hypothesis**; test it before designing the "multiple files" rule. Cases that can really occur: `cover.jpg` plus `cover.png`/`cover.jpeg` (different extensions), or case variants on another volume. A proposal: exact `cover.jpg` wins; otherwise do nothing (the owner said "specifically cover.jpg"), and mention the other names only if the owner wants them.
- Folder tiles currently show a 📁 icon, the name and the item count (`FolderTile` in `MainActivity.kt`, count cached by `FolderCounts`). A cover check costs one file-exists check per visible folder tile; it should be cached like the counts and cleared by reload. The thumbnail uses Coil at tile size like file tiles.
- **Questions:** how the name and count are drawn over the cover (proposal: semi-transparent label at the bottom, like the tile badges); whether `cover.jpg` is still shown as an ordinary tile inside its own folder (it is an image, so it is by default); what happens in subfolder-results mode (no folder tiles are shown there).

### 12.7 Suggested order (propose, do not impose)

1. Take the owner's lists; sort into stages; do the **fixes** first.
2. **UI compaction** (so later features land in a clean layout).
3. **Filename search** (self-contained, extends the query files).
4. **Folder covers** (self-contained, touches `FolderTile`).
5. **Sidebar shell** with a settings entry and an empty or minimal settings screen.
6. **Multiple roots** (uses the sidebar; do a design pass and measure nothing risky first).
7. Fill the **settings screen** as the owner decides.

## 13. Known gaps to remember

- **Filter field focus:** after closing the keyboard with Back, the field keeps focus (blinking cursor, dropdown) until you change folder or open the viewer. A "drop focus on other interaction when the keyboard is already closed" fix was offered and not built.
- **Leftover temporary code (milestone 9 removes it):** the **Tags debug button and `TagDebug.kt`** (currently the only UI for renaming and deleting tags) and the debug timing text in the status line (kept for milestone 10). The milestone 7 test dialogs (query test, walk test) and commented-out old code were removed; verify that the self-test functions (`runTagSelfTest` in `TagStore.kt`, `runQuerySelfTest` in `TagQuery.kt`) are gone from the attached files.
- The tag sheets' "files per tag" numbers always describe the **current folder**, even while subfolder results are shown.
- A video keeps playing if the owner switches to another app (should pause); no auto-advance at video end.
- GIF tiles flash blank when returning from the viewer.
- First visit to a big folder shows plain "Loading..." text; the grid reloads a folder fully on every visit (milestone 10).
- A whole-root subfolder scan takes 42–60 s (accepted; cancellable).
- The scan keeps all scanned entries in memory (fine up to the measured 98,000; unmeasured memory).
- Process death restarts at the root (accepted).
- Creating a tag from a sheet is two writes (create, then apply); if the second fails the tag exists unapplied (harmless, message shown).
- The list of deleted tags in the root file only grows.
- Odd characters in media filenames: `#` is fixed in the viewer; `%`, `?`, `&`, `+` were never tested in the viewer (the tag files store names as plain JSON keys, and the storage self-test passed with them).
- Old preference keys `sortKey` and `ascending` are probably unused leftovers.

## 14. Start of the next chat

1. Read this document and the companion file.
2. Confirm briefly that the decisions here still stand, and mention the renumbered milestones.
3. Ask the owner to paste their **lists of fixes and UI changes**. Agree the order of milestone 8's parts (section 12.7).
4. **Ask for source files only for the part you are about to do.** Guide:
   - Fixes and UI compaction: `MainActivity.kt` (the `Browser` function), plus `TagFilterUi.kt`, `TagUi.kt` or `SubScan.kt` if the item touches them.
   - Filename search: `TagQuery.kt`, `TagSuggest.kt`, `TagFilterUi.kt`, `SubScan.kt`, and `MainActivity.kt` (the `Browser` function).
   - Folder covers: `MainActivity.kt` (`FolderTile`, `FolderCounts`, the grid item code in `Browser`).
   - Sidebar, settings, multiple roots: `MainActivity.kt` (`App`, `FolderPicker`, `Browser`) and `TagRepo.kt` (how a repo is created and loaded); `TagStore.kt` for the root/folder file formats.
   - `build.gradle.kts (Module: app)` only if a dependency is needed.
5. For anything big (sidebar, multiple roots, filename search syntax): read the relevant code, present a short design with questions and defaults, and wait for the owner's answers before writing code.
6. Build in small stages, each tested on the phone before the next.

# Tagger – Project Plan and Handoff

*Updated December 20, 2026, after milestone 8 parts (a) to (e) and (g) (stages 1 and 3) were built and tested on the owner's phone. App name is not decided; "Tagger" is a placeholder.*

*Companion file: **"Tagger - Build Log and Code Context.md"** holds the code map, the exact APIs of the tag, query, scan, root and sidebar layers, measurements and gotchas. Read both. **Next job: finish milestone 8:** stage 2 of (g) multiple roots (the deep scan when adding a root; ask the owner first, section 10), then (f) the contents of the settings screen. Section 12 is the briefing.*

**Milestone numbers (changed two chats ago):** milestone 8 = Feature polishing, milestone 9 = Tag manager and integrity, milestone 10 = Performance pass. Older notes that use "milestone 8" or "9" with the old meaning are obsolete; section 11 has the current list.

## 1. How to use this document (read first)

You are a new Claude instance. Your job is to guide the owner through building this Android app, step by step. You write the code; the owner makes the decisions.

Rules of engagement:

- **The owner decides, you build.** Ask before making any choice that is not already settled below. Settled decisions are in sections 3 to 9; do not reopen them unless they cause a real problem, and say so if they do. Section 12 says what is done and what is still open in milestone 8; anything there marked "proposal" or "question" is **not decided**.
- **The owner does not know Kotlin or native Android.** They know Flutter. Explain decisions in plain terms and give exact, copy-pasteable steps. Never assume Android Studio knowledge.
- **Build in small stages.** After each stage the owner runs the app on their phone and reports back before you continue. **When something breaks, fix it stage by stage**, one problem at a time. Do not write a whole feature at once.
- **For anything big, design first, code second.** Before the filter's include-subfolders stage, the owner was shown a short design, measurements and a list of questions with defaults, and answered them. That worked well for the subfolder mode, filename search, folder tile images, the sidebar and multiple roots; keep doing it. The owner usually answers a design with "defaults" or with the numbers he wants changed.
- If something here conflicts with what the owner tells you now, the owner wins; note the change.
- **Ask for source files only when you need them.** Do not request everything by default. Section 14 says which files each remaining part needs. **Uploaded files may appear in your context only as a path under `/mnt/user-data/uploads`; read them with the view or bash tool.** The attached code is the source of truth; the companion file only summarizes it. Do not rewrite code from memory of the summary.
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
- **Material text has a 24 sp default line height** that stays even when `fontSize` is small. When the owner complains about "too much space between lines", set `lineHeight` explicitly (the folder-tile strip uses 12 sp).

## 2. What the app is

A personal Android app for tagging images and videos, in the form of a very fast, read-only file manager.

- The owner browses folders and media like a file manager.
- They create their own tags (for example `blue_sky`, `family`, `brother`, `with_animal`, `trees`, `house`, `friend`, `emily_friend`, `basketball`).
- They apply tags to one or many files from a viewer or from a multi-select in the folder grid. **(Built.)**
- They filter by tags with an imageboard-style query line (`friend tree`, `-family`, `friend|family`), optionally across all subfolders, and still sort the result. **(Built in milestone 7.)**
- Tags are stored in small data files inside the folders, never inside the media files. Uninstalling or wiping the app loses nothing.
- One person, one phone: **OPPO CPH2711, Android 17**. Sideloaded, never published.
- **Built in milestone 8:** several separate "working folders" (roots) with separate tag lists, a left sidebar (roots list plus a Settings button), a settings screen (an empty full-screen shell; contents still to come), filename search inside the filter field (`@name:`), and folder tile images (`cover.jpg`, otherwise the newest image or video).

## 3. Platform decisions (settled)

- **Fully native: Kotlin with Jetpack Compose.**
- **Permission: All files access (`MANAGE_EXTERNAL_STORAGE`)**, not SAF. Verified on the phone.
- **Read-only for media:** the app never modifies, moves, renames or deletes media. The only files it writes are its own `.tags.json` files (plus their `.bak`/`.tmp`).
- **Libraries:** Coil 3 (thumbnails, GIF and video-frame add-ons), Telephoto (zoom), Media3 ExoPlayer (video), Material 3 (including its pull-to-refresh). MediaStore was tested and permanently rejected.
- **Roots (built in milestone 8g):** the app keeps a **list of roots** (working folders). Each root has its own master tag list in its own `.tags.json`, and one root is open at a time; the app never goes above it. At start it opens the **last used root** (if that folder is gone, the first root that still exists; if none, the picker). The list is edited in the sidebar: **+ Add root** (the picker opens over the folder screen), tap a root to switch, long-press to remove. A switch rebuilds the whole folder screen for the new root (`key(rootPath)`), so it opens at that root's top folder with filter, selection and scan reset. A new root without a `.tags.json` starts with an empty tag list and creates the file when the first tag is made. The old single "Change root" button and its warning dialog are gone (tags live in the folders, so switching loses nothing).
- **Root rules (built; `rootProblem` in `Roots.kt`):** the phone's main storage itself cannot be a root; only folders inside the main storage are supported (no SD cards or USB for now); `Android/data` and `Android/obb` and everything below them are refused (my reading of the owner's "Android forbidden"); **no nesting** in either direction, compared case-insensitively with a path separator, with the messages "Already a root", "Inside root: X" and "Contains root: X"; a folder whose `.tags.json` is subfolder-style (has `names`, no `tags`) is refused with a message. Deeper folders such as `DCIM/Camera` are allowed. **Removing a root only forgets its entry in the list**; no folder or tag file is touched, and the open root cannot be removed. **Still to build (stage 2):** refuse a folder that has root-style tag data somewhere inside it (section 12.2).

## 4. Browsing behavior (settled; ✅ = built)

- ✅ Folders and files appear **in the same grid**, folders first.
- ✅ **Only folders, images and videos are shown.** Any name starting with a dot is hidden (covers `.tags.json`, `.tags.json.bak`, `.tags.json.tmp`).
- ✅ **Folder tiles:** a tile shows a picture when it can: **`cover.jpg` first** (name matched ignoring case), otherwise **the newest image or video of that folder by file modified date**, otherwise the plain 📁 icon (empty folders, folders with only subfolders or non-media files). With a picture, a semi-transparent strip at the bottom holds the name (10 sp, one line) and the item count (9 sp). The count is **approximate** (every non-hidden item, including hidden-type files). **Cover problems are shown, not guessed:** an amber `⚠` pill at the top-left says `N covers` (several matches; no cover is chosen), `empty cover`, or `bad cover` (not a real file, or cannot be decoded); the newest media is then used instead. `cover.jpg` is still an ordinary tile inside its own folder. A broken newest-file image just falls back to the plain tile. Folder info (count, image, problem) is cached in memory per run, rechecked by the folder's modified time, cleared by reload and on each fresh app start. **Planned:** a settings toggle for the newest-media preview (it hides only that preview; `cover.jpg` keeps working; when off, file dates are not read).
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
- ✅ **Header and sidebar:** the header is one row: the breadcrumb (scrolls horizontally) and a ⋮ button; the selection bar replaces the whole row while selecting. The ⋮ menu holds the stats text, the sort keys, Ascending/Descending and three temporary entries (section 9). **Sidebar:** swipe right from anywhere on the folder screen (off while selecting, and while the viewer, the settings screen or the root picker is open); Back, a swipe left or a tap on the dimmed area closes it.

## 5. Tag rules and search

### Tag names (settled; enforced in code by `validateTagName`)

- **Lowercase only.** The input field lowercases as you type. **Nothing else is auto-corrected:** a name that breaks a rule is rejected with a short message, and the owner fixes it. (No helpful rewriting, for example no space→underscore.)
- Allowed: letters and digits **in any script**, plus `_`, `.`, `'`, and `-` (never first).
- Not allowed: whitespace, `|`, a leading `-`, any other punctuation, the reserved word `untagged`, duplicates.
- **Why no escaping is needed:** the query only uses space, `|`, a leading `-` and the `@key:value` shape as syntax, and tag names can never contain them (`@`, `:` and `"` are also impossible in tag names), so tags and name searches never clash.
- **Creating a tag is deliberate:** the green `+ create "name"` button only. The keyboard's Done key adds an existing tag but never creates one.
- No colors or grouping for now.

### The filter (✅ built in milestone 7; filename search added in milestone 8c)

- Plain typed text in one field, like an imageboard search; **no chips**.
- Space = AND (`friend tree`). `-family` = exclude. `friend|family` = OR. Combined: `friend|family tree -brother` = (friend or family) and tree and not brother. `untagged` = no live tags; `-untagged` = at least one.
- `-` inside an OR group (`a|-b`) is **rejected with a message** ("use -a -b instead"). Other syntax errors (lone `-`, `--a`, `-a|b`, `a||b`) are also messages. While the text has an error, the grid keeps the last valid result.
- Unknown tag names: a required unknown tag matches nothing; an excluded unknown tag excludes nothing; deleted tags count as unknown. Unknown words show **orange** inside the field (the word being typed stays white while it still has suggestions).
- **Suggestion dropdown** (not chips): it follows the word under the cursor, not only the last word. Tags starting with what you typed come first, then tags containing it, ties by file count in this folder, then name; at most 6 rows with counts; tags already used elsewhere in the query are left out; a leading `-` is ignored for matching. Picking a row replaces that word and adds a space if it was at the end. Done/ tapping away closes it.
- **Live filtering:** the grid updates on every keystroke and scrolls to the top on a new query. The owner tried it and chose to keep it. A "run with a button / Done key" mode was discussed and parked.
- While a filter is active, **folders stay visible and unfiltered** (current-folder mode). Status line reads "N of M files shown".
- **Include subfolders:** a 40 dp square button with a folder-tree icon sits to the right of the field, shown only in folders that contain subfolders. Tapping it (on or off) opens a short confirmation ("Search inside subfolders?" / "Turn off subfolder search?", title and two buttons only). The scan starts **only after confirming**, streams results about every 0.3 s with a progress text in the status line, and is cancelled by turning the mode off, leaving the folder, or reloading (reload rescans). The mode applies to the grid only while the filter text is non-empty. In this mode the grid shows only matching files (no folders), tiles get a small semi-transparent `../parentfolder` label at the top-left (none for files directly in the folder), the viewer's top bar shows the folder path under the file name, and dropdown counts are hidden. Depth limit 15; dot-folders skipped.
- Tag edits made while results are on screen update the results immediately (files can drop out of the filter).
- ✅ **Filename search (built in milestone 8c):** a term `@name:text` means "the file name contains this text" (case-insensitive, file name only, not the path). Quotes are needed only when the text has spaces: `@name:"my trip"`. `-@name:x` excludes. It combines with tags by AND (`friend @name:img`) and works alone with no tag (the query then counts as an active filter and also enables the subfolder mode). **Not allowed, each with a message while the grid keeps the last valid result:** OR with `@` (`family|@name:x`, `@name:a|b`), a bare `@text` shortcut, a missing colon, an unknown key, an unclosed quote, an empty value. Inside the field a valid `@` term is light blue and a broken one orange; suggestions skip `@` terms. **Extensible by design:** every `@key:value` search is one entry in the `QUERY_FIELDS` table in `TagQuery.kt` (`QueryField(key) { value, file -> Boolean }`; the test receives the whole `Entry`). Adding a field such as `@type:video` is one line there, and the parser, matcher, coloring and error messages pick it up. The owner liked this; no more fields are planned.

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
- **Root file versus folder file (multiple roots, handled in milestone 8g):** the root file format and the folder file format differ (`tags`/`nextId` vs `names`). Adding a root now **refuses** a folder whose `.tags.json` is folder-format (a message; nothing is touched). **Finding from reading `TagRepo.openFolder` (hypothesis, not run):** a *subfolder* that holds an old *root-style* file (a former root, or a folder once made a root by accident) is read as a folder file. Ids start at 1 in every root, so they usually match real tags with other names, and the empty stored `names` makes the app think the names changed, so **opening that folder rewrites the file in folder format**, dropping the old tag list and leaving entries that point at the wrong tags. The `.bak` keeps the previous version until the next save. The owner's root was checked with the nested-root tool (section 12.1): **nothing found**. Milestone 9 should detect a root-style file in a non-root folder instead of converting it.

## 7. Viewer (settled; ✅ = built)

- ✅ Full focus: black, the status bar always hidden. **The top bar is visible when the viewer opens**; one **tap** hides or shows it, and the **navigation bar follows it** (shown with the bar, hidden without). The bar has: back icon, file name (with the folder path in small gray text under it for subfolder results), tag icon, "3 / 120". The tag sheet and the player controls sit above the navigation bar. The owner confirmed it works. Possible cosmetic leftovers, not reported as problems: the image area may shift a little when the navigation bar toggles, and the strip behind the navigation bar may be dark gray instead of black.
- ✅ **Tag button and sheet:** the sheet sits under the image and **shrinks the image** rather than covering it; it rises above the keyboard (`imePadding`).
- ✅ Swipe left/right through the current list as sorted and filtered; neighbors preloaded. Zoom (pinch, double tap, pan, huge images by region). GIF/animated WebP animate on the visible page only.
- ✅ **Videos:** the viewer shows a thumbnail with a round play button. Play opens a playback-only screen with icon controls (loop, previous, play/pause, next, seek bar). One tap toggles the controls (back button and bottom bar; visible at start). Previous/next jump to the previous/next **video**. Videos can be tagged from the thumbnail view and from selection mode.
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
- **Folder tile images (milestone 8d):** one `listFiles()` per visible folder tile, off the main thread, two at a time, cached by the folder's modified time. A folder without a good `cover.jpg` also reads every media file's date to find the newest, which is slower for big folders (hypothesis from the listing measurements: about 1 s for 4,000 files, on the first appearance of that tile only). The owner tested it, accepts the cost, and wants a settings toggle to skip it.
- **Nested-root check:** walks every folder (listing only), the same cost as the subfolder scan (about 40 to 60 s for the owner's whole root); cancellable; read only.
- **Storage wear (asked by the owner):** none of this writes. Thumbnails and folder info live in memory only; the app writes only its `.tags.json` files. Reading does not meaningfully wear flash (general knowledge; avoiding access-time writes on the OPPO was not verified).

**Chosen strategy (milestone 10):** cache each folder's listing in app-private storage, show it immediately, refresh in the background, update only on change. Also evaluate a disk thumbnail cache, tag-count and subfolder-search caches, and try enabling R8 optimization for the release build. Test explicitly with 2,000, 4,000 and 10,000 files.

Done so far: only on-screen tiles are rendered with stable keys; thumbnails decoded at tile size with a 25% memory cache; folder counts cached; tag saves are batched; select-all and bulk tag are instant at the owner's largest folder.

## 9. UI design summary

Dark theme only. Old mockups (a loose guide only; the real screens exist now): https://claude.ai/artifact/MHnwkjKGuv4Qituo3w7gXh (a new chat may not be able to open it).

**Current folder screen, top to bottom:**

1. **Header row:** the breadcrumb (14 sp names, scrolls horizontally, weight 1) and the **⋮ button**. While selecting, the selection bar (✕, "N selected", Between, All/None) replaces it.
2. **Filter row:** the filter field (34 dp tall, `COMPACT_FIELD_HEIGHT`, 13 sp) and, in folders with subfolders, the 34 dp folder-tree square. The filter is a permanent row (a collapsible filter was considered and dropped for now; the owner may revisit it).
3. Divider (4 dp padding above), then the grid (pull-to-reload), then the selection tag sheet when selecting.

**The ⋮ menu (explicitly temporary, may look cluttered):** the stats text (item or filter count, scan progress, the listing timing), the four sort keys with ✓, Ascending/Descending, then **Sidebar (temporary)** (opens the sidebar; the swipe also works), **Tags (debug)** (the temporary tag manager) and **Nested root check (temporary)**. "Change root" is gone.

**Sidebar** (260 dp, dark `0xFF1E1E1E`, a Material `ModalNavigationDrawer` in `App`): the **Roots** list (folder name 15 sp, path small gray, the open root highlighted light blue, a missing folder grayed with "missing | path", not tappable but removable), **+ Add root**, and a **Settings** button at the bottom. Tap a root to switch; long-press to remove it from the list (a dialog says only the entry is forgotten). **The sidebar stays small on purpose: it holds only the roots and the one Settings button.**

**Settings screen (owner's explicit design rule):** its **own full screen** (back arrow, title), not a menu entry, a sheet or something perched in the sidebar, because it will hold many future preferences. Every preference lives there. It sits on top of the folder screen like the viewer, so the folder, scroll position and filter are still there on return. **Empty for now** ("Nothing here yet."). Planned contents are in section 12.3.

**Swipe note:** the owner tested the sidebar swipe (it works from anywhere on the folder screen), has a small worry about UX side effects he cannot foresee, and accepted the trade-off. If it ever bothers him, a "sidebar swipe on/off" row on the settings screen is a one-line change (offered, not built). He did not report details about the system Back gesture at the screen edge or about swiping on the breadcrumb row.

**Not designed yet, left to you:** the real tag manager (milestone 9: create, rename, delete with file counts), a first-run screen, the settings contents, the orphan warning banner and the "root file missing" recovery notice.

## 10. Not decided yet

- App name and icon.
- Behavior for **unknown tag IDs** in a folder file (for example an old root was restored): suggestion is to ask the owner whether to import them. Decide in milestone 9 at the latest. (A related case, a root-style file in a non-root folder, is in section 6.)
- Whether to make folder item counts exact (owner said do what is best).
- **Stage 2 of multiple roots:** should "no nesting" also refuse a folder that has root-style tag data *anywhere inside it* (option **b**, my default; it uses the nested-root scan and costs one walk when adding), or compare only with the roots already in the list (option **a**, already built)? The owner has **not answered**. Ask first.
- The settings screen contents (section 12.3).
- Whether the "Sidebar (temporary)" ⋮ entry stays now that the swipe is accepted.

Settled in milestone 7 (do not reopen): plain-text filter with suggestion dropdown and no chips; live per-keystroke filtering; `-` inside OR is an error; folders stay visible during a current-folder filter; the subfolder mode's warning, confirm-to-scan, reset-on-leave, depth limit, no counts, labels and viewer path; filter reset on folder change; pull-down reload with a long pull; sort default directions; viewer bar visible on open; check-mark glyph removed from the All tags panel.

Settled in milestone 8 (do not reopen): the one-row header with the ⋮ menu; the permanent filter row (collapsible filter dropped); the viewer and the video player UI toggle with a tap; the filename-search syntax (section 5, including no OR with `@` and no bare `@`); folder tile images (`cover.jpg` first, then the newest media; cover problems flagged with a pill, never guessed; `cover.jpg` stays a normal tile in its folder); the sidebar (260 dp, swipe from anywhere, off while selecting, roots list plus Add root plus one Settings button); **settings is its own full screen**; the multiple-roots rules and the meaning of removal (section 3); the newest-media preview gets a settings toggle that leaves `cover.jpg` alone.

## 11. Build order and status

1. ✅ Base app (permission, root picker, fast listing, timing).
2. ✅ Grid with thumbnails, sort options, per-folder remembered sort, fast scrollbar.
3. ✅ Navigation: enter folders, breadcrumb, back, scroll restore.
4. ✅ Viewer: full focus, zoom, swipe, huge images, GIFs, video thumbnail + playback screen.
5. ✅ Tag storage layer (files, safe saving, repo, per-folder sync, rename/delete logic).
6. ✅ Applying tags: tile badges, viewer tag sheet, selection mode with Between/All, selection tag sheet with mixed state, All tags panel.
7. ✅ **Filtering:** query parser and matcher, filter bar with suggestion dropdown and orange unknown words, session filter, include subfolders with streamed results, multi-folder tagging, tile labels, viewer path, pull-down reload, cleanup of the temporary test screens.
8. 🟨 **Feature polishing** (in progress). (a) fixes ✅, (b) UI compaction ✅, (c) filename search ✅, (d) folder tile images ✅, (e) left sidebar ✅, (f) settings screen: empty shell ✅, **contents ⬜**, (g) multiple roots: stage 1 (roots list, add, switch, rules) ✅ and stage 3 (remove) ✅, **stage 2 (deep scan when adding a root) ⬜** ← **next.**
9. ⬜ **Tag manager and integrity.** Real rename/delete screens with file counts, orphan warning banner, missing-root recovery, unknown-ID decision, a guard against converting a root-style file in a non-root folder (section 6), optional purge of deleted tags. (The Tags debug button and `TagDebug.kt` go away here, and so does the temporary nested-root check unless it is reused.)
10. ⬜ **Performance pass.** Listing cache with background refresh, thumbnail and tag-count caches, subfolder index idea, stress tests at 2,000, 4,000, 10,000 files, try R8 optimization.

## 12. Milestone 8 status and what is left

### 12.1 Done (all tested on the owner's phone, release build)

- **(a) fixes and (b) UI compaction (earlier chat).** One-row header with a ⋮ menu (section 9); smaller chips, pills and fields (`COMPACT_FIELD_HEIGHT = 34.dp`); the tag sheets lost the drag handle ("All tags"/"Fewer" only); the video player UI and the viewer bar both toggle with one tap; the viewer's navigation bar follows the bar; the temporary tag manager (`TagDebugDialog`: one field that searches and creates, a list of all tags with counts for the current folder, **RE** rename, **DEL** delete with a confirmation). The collapsible filter was dropped.
- **(c) filename search.** Section 5. Built in stages (parser and matcher, including both callers of `matches`; then suggestions and coloring).
- **(d) folder tile images.** Section 4. The owner gets `cover.jpg` files by his own means and handles edge cases himself, but wants them **shown, not silently resolved**, hence the amber pill. Hypotheses never verified: whether two files that differ only in letter case can coexist on the phone's storage (probably not; matching ignores case, so a lone `Cover.JPG` counts); whether a replaced `cover.jpg` keeps showing the old picture after a pull-down reload (the folder date does not change, so only a reload rechecks; Coil's cache was not tested for staleness).
- **(e) sidebar and the settings shell.** Section 9.
- **(g) multiple roots, stages 1 and 3.** Section 3. `App` keeps `roots` and the open `rootPath`, builds one `TagRepo` for the open root, and wraps `Browser` in `key(rootPath)`. Tested with a throwaway empty root: separate tag lists, restart opens the last root, add/cancel/remove work, and the folder and its tag file stay after removal. The nine design answers were "yes" or the stated defaults: deeper folders allowed, main storage only, no nesting, refuse a folder-style `.tags.json`, removal only forgets the entry, "Change root" removed, last used root at start with fallback, a root opens at its top folder, labels are the folder name plus a small path.
- **Nested-root check (temporary safety tool, `RootCheck.kt`, ⋮ menu).** Added because the owner suspected he had once made subfolders of his root into roots by accident. It walks the open root and lists folders whose `.tags.json` **or `.tags.json.bak`** is root-style ("tag file" = still root-style; "backup only" = the main file was already converted). Read only. **Result on the owner's root: nothing found.** It is the building block for stage 2.

### 12.2 Left: multiple roots, stage 2 (deep scan when adding a root)

- **Goal:** when a root is added, refuse a folder that contains root-style tag data deeper inside (such files are converted when opened inside another root, section 6). The owner's words: "you can't choose any folder above any folder who already contains a working root data."
- **Proposal (option b, my default; the owner has not answered):** after "Use this folder" and before the root is added, run `findNestedRoots(candidate, ...)` with a progress dialog; if it finds anything, show the list and refuse, and the owner cleans up by hand (as with covers). Cost: one folder walk per add, up to about 40 to 60 s on a huge tree, cancellable. **Option a:** compare only with the roots already in the list (already built). **Ask which one first.**
- Also fix the small **missing-root preference gap** (section 13).

### 12.3 Left: settings screen contents (f)

- The screen exists and is empty. **Do not invent a long list;** the owner supplies the contents. It must stay its own full screen.
- **Already agreed:** a **toggle for the newest-media folder preview.** It hides only that preview (`cover.jpg` keeps working); when off, the app skips reading file dates, so folders list faster. `FolderCounts.info` needs the flag, and its cache must be cleared or keyed when the toggle changes.
- Mentioned earlier, not decided: "don't ask again" for the subfolder warning; the pull-to-reload distance (a 140 dp constant in `PullReload.kt`); a sidebar swipe on/off row (offered); moving the ⋮ menu's stats and debug entries.
- Values live in `SharedPreferences("tagger")` (keys in the companion file). A small helper object is worth adding once there is more than one value. Present a short design (rows, wording) and wait for answers before coding.

### 12.4 Small cleanups to offer

The ⋮ menu's stats text and the "No files match" message (cosmetic; the owner said they can wait), whether the "Sidebar (temporary)" entry stays, and removing `RootCheck.kt` with its menu entry once stage 2 no longer needs it (milestone 9 cleanup at the latest).

## 13. Known gaps to remember

- **Filter field focus:** after closing the keyboard with Back, the field keeps focus (blinking cursor, dropdown) until you change folder or open the viewer. A "drop focus on other interaction when the keyboard is already closed" fix was offered and not built.
- **Leftover temporary code:** the **Tags (debug)** tag manager (`TagDebug.kt`, the only UI for renaming and deleting tags until milestone 9), the **Sidebar (temporary)** and **Nested root check (temporary)** ⋮ entries (`RootCheck.kt`), and the listing timing text in the ⋮ menu (kept for milestone 10). The old self-test functions (`runTagSelfTest`, `runQuerySelfTest`) are gone.
- **Missing-root preference gap (read from the code, not tested):** if the saved last-used root's folder is gone, `RootList.startRoot` falls back to another root, but the `root` preference still points to the missing one, and `RootList.load` adds that value back into the list. So removing that missing root from the list may bring it back at the next launch. Small fix: when removing a root that equals the `root` preference, clear or reassign it.
- If every root is missing, the first-run picker shows (no Cancel) and stale entries cannot be removed from there; nothing handles the open root's folder disappearing while the app runs.
- The tag sheets' and the tag manager's "files per tag" numbers always describe the **current folder**, even while subfolder results are shown, so delete cannot say "N files affected" (a whole-root count is for milestone 9).
- A root-style tag file inside a non-root folder gets converted when that folder is opened (section 6; milestone 9).
- A video keeps playing if the owner switches to another app (should pause); no auto-advance at video end.
- GIF tiles flash blank when returning from the viewer.
- First visit to a big folder shows plain "Loading..." text; the grid reloads a folder fully on every visit (milestone 10).
- A whole-root subfolder scan (and the nested-root walk) takes 42–60 s (accepted; cancellable). The scan keeps all scanned entries in memory (fine up to the measured 98,000; unmeasured memory).
- Folder tile images: folders without a good cover read every media file's date; a replaced `cover.jpg` needs a pull-down reload; folders with only subfolders show 📁.
- Viewer cosmetics (section 7) and the unreported details of the sidebar swipe (section 9).
- Process death restarts at the last used root's top folder (accepted).
- Creating a tag from a sheet is two writes (create, then apply); if the second fails the tag exists unapplied (harmless, message shown).
- The list of deleted tags in the root file only grows.
- Odd characters in media filenames: `#` is fixed in the viewer; `%`, `?`, `&`, `+` were never tested in the viewer (the tag files store names as plain JSON keys, and the storage self-test passed with them).
- Old preference keys `sortKey` and `ascending` are probably unused leftovers.
- The comment above `LaunchedEffect(activeQuery, subActive)` in `Browser` still says "After a folder or sort change..." (cosmetic).
- `TagStore.kt` and `TagRepo.kt` have **not changed since milestone 7**. The owner's tag data is real (he keeps backups of his `.tags.json` files); flag any change to those two files, and test deletes with throwaway tags and roots.

## 14. Start of the next chat

1. Read this document and the companion file. **Uploaded source files may not be in your context as text; read them from `/mnt/user-data/uploads` with the view or bash tool.**
2. Confirm briefly that the decisions here still stand, and say that the next job is stage 2 of multiple roots, then the settings contents.
3. **Ask the owner option a or b for stage 2** (section 10) before writing code. Ask for the settings contents only when you reach (f); present a short design first.
4. **Ask for source files only for the part you are about to do.** Guide:
   - Stage 2 (deep scan when adding a root): `Roots.kt`, `RootCheck.kt`, `Sidebar.kt`, and `MainActivity.kt` (`App`, `FolderPicker`).
   - The missing-root preference fix: `Roots.kt` and `App` in `MainActivity.kt`.
   - Settings contents: `Sidebar.kt` (`SettingsScreen`); `MainActivity.kt` (`FolderCounts`, `FolderTile`) for the folder preview toggle; `PullReload.kt` if the pull distance moves.
   - `build.gradle.kts (Module: app)` only if a dependency is needed.
5. For anything big, read the relevant code, present a short design with questions and defaults, and wait for the owner's answers before writing code.
6. Build in small stages, each tested on the phone before the next. Use throwaway roots and tags for tests.

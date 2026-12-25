# Tagger – Build Log and Code Context (after milestone 7)

*For the next Claude. Read together with "Tagger - Project Plan and Handoff.md". Only unresolved or still-useful information is here. The attached source files are the source of truth if they differ from this summary. Names of functions and parameters come from the code written in this project; **check them against the attached files before using them.** `MainActivity.kt` was re-read for this document (1,919 lines). The other files (`TagStore.kt`, `TagRepo.kt`, `TagUi.kt`, `TagDebug.kt`, `TagQuery.kt`, `TagSuggest.kt`, `TagFilterUi.kt`, `SubScan.kt`, `PullReload.kt`) are described from the code written and edited in this project, not re-read at the end, so treat their details as "very likely correct" and verify when you need them.*

## 1. Project setup

- Android Studio "Quail 3" 2026.1.3. Package `com.example.tagger`. Min SDK 30, compile SDK 37 (`release(37)`), target SDK 37. Kotlin DSL. Empty Activity with Compose.
- Phone: OPPO CPH2711, Android 17. The owner tests on the **release** build variant (Build → Select Build Variant). The release block in `build.gradle.kts (Module: app)` is:
  ```
  release {
      optimization { enable = false }
      signingConfig = signingConfigs.getByName("debug")
  }
  ```
  `optimization { enable = false }` means the "release" build is **not** shrunk or optimized by R8 (safe with Media3 and Coil). Enabling it is a milestone 10 experiment; keep it off while comparing timings. **Android Studio resets the variant to debug when the project is reopened**; always ask which variant before judging speed.
- **Files (all in package `com.example.tagger`):**
  - `MainActivity.kt` — activity, data/sort, `App`, `FolderPicker`, `Browser`, tiles, scrollbar, `Viewer`, player, icons (1,919 lines).
  - `TagStore.kt` — tag data model and JSON files (UI-free). **Verify** that the old `runTagSelfTest` function was removed in the cleanup.
  - `TagRepo.kt` — in-memory tag state and all tag changes (what the UI talks to).
  - `TagUi.kt` — all real tagging composables.
  - `TagDebug.kt` — **temporary** debug dialog (`TagDebugDialog`), still called from `Browser` through the **Tags** button; the only UI for renaming and deleting tags until milestone 9.
  - `TagQuery.kt` — filter query parser, compiler, matcher (pure logic). Verify `runQuerySelfTest` is gone.
  - `TagSuggest.kt` — suggestion logic for the filter field (pure logic).
  - `TagFilterUi.kt` — the `FilterBar` composable.
  - `SubScan.kt` — include-subfolders scan, matching, tile label helper, the subfolder switch and its dialog.
  - `PullReload.kt` — pull-down-to-reload wrapper.
  - Deleted in the cleanup: `WalkTest.kt`, `TagQueryDebug.kt`.
- **Manifest:** `<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" />` above `<application`; on `.MainActivity`: `android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|uiMode"` (rotation keeps all state).
- **Dependencies (typed from memory, sync succeeded; none added since milestone 6):**
  ```
  io.coil-kt.coil3:coil-compose:3.2.0
  io.coil-kt.coil3:coil-video:3.2.0
  io.coil-kt.coil3:coil-gif:3.2.0
  me.saket.telephoto:zoomable-image-coil3:0.16.0
  androidx.media3:media3-exoplayer:1.8.0
  androidx.media3:media3-ui:1.8.0
  ```
  Material 3 comes from the Compose BOM; its `pullToRefresh` modifier and `PullToRefreshDefaults.Indicator` compiled without extra dependencies (the wrapper file opts in with `@OptIn(ExperimentalMaterial3Api::class)`). JSON uses Android's built-in `org.json`. Opt-in annotations used: `combinedClickable` (`ExperimentalFoundationApi`), `FlowRow` (`ExperimentalLayoutApi`).
- **SharedPreferences("tagger"):** `root` (root folder path), `sort:<folder path>` (value like `DATE|desc`). Probably unused leftovers: `sortKey`, `ascending`. **Milestone 8 (multiple roots) needs new keys** for the list of roots and the active root.

## 2. Tag layer

### TagStore.kt (pure storage, no UI)

- Constants: `TAGS_FILE = ".tags.json"`, `TAGS_BAK = ".tags.json.bak"`, `TAGS_TMP = ".tags.json.tmp"`, `TAGS_VERSION = 1`.
- Model (immutable): `Tag(id: Int, name: String, deleted: Boolean = false)`; `TagCatalog(nextId, tags)` with `active`, `byId(id)`, `byName(name)` (**live tags only**), `withNewTag(name)`; `RootFile(catalog, files: Map<String, List<Int>>)`; `FolderFile(names: Map<Int, String>, files: Map<String, List<Int>>)`; `sealed class ReadResult<out T> { Missing, Loaded(value, fromBackup), Broken(message) }`.
- `object TagFiles`: `readRoot(dir)`, `readFolder(dir)`, `writeRoot(dir, RootFile): String?`, `writeFolder(dir, FolderFile): String?` (null = success). `writeFolder` with no tagged files **deletes** the folder's tag file and backup. Never use it for the root.
- Reading: main file, else backup, else `Broken`. A file with `"version"` > 1 = Broken. `nextId` is forced to at least highest id + 1. `parseRoot` tolerates missing fields (a **folder-format file read as a root gives an empty tag list**; see the handoff, section 6).
- Writing (`writeSafely`): write `.tmp`, `fd.sync()`, re-read and parse, copy current file to `.bak`, move temp over main (`ATOMIC_MOVE`, fallback plain replace). Wrapped in **`keepFolderDate(dir) { ... }`**, which restores the folder's modified time afterwards (best effort; worked in the owner's tests, including with subfolder tagging).

### TagRepo.kt (one instance per root, created in `App`: `remember(rootPath) { TagRepo(File(rootPath!!)) }`, loaded with `LaunchedEffect(repo) { repo.load() }`)

- `fun validateTagName(name, catalog): String?` (top level): checks in this order: empty; whitespace; contains `|`; starts with `-`; any code point not (letter/digit, `_`, `.`, `'`, `-`); not equal to its lowercase; equals `untagged`; already exists. Returns a short message or null.
- Observable state (Compose `mutableStateOf`): `catalog`, `status`, `lastSync` (debug text), `version` (an Int that goes up on **every** change; screens subscribe by reading it, and `remember(repo.version, ...)` is the pattern used to recompute derived data).
- All changes run inside one `Mutex` (`lock.withLock`), file work in `Dispatchers.IO`, state updated back on the calling (**main**) context. Lambdas passed to `withLock` that use `return@withLock` need an explicit return type on the enclosing function.
- **Threading rule (important):** the repo's private maps (`folderFiles`, `folderNames`, ...) are plain `HashMap`s mutated on the main context. **Always call repo functions from the main context.** The subfolder scan therefore runs on the main context and moves only the folder listing to IO.
- Private memory: `folderFiles: HashMap<folder path, Map<fileName, List<Int>>>` (the root's own entries live here too; **a folder with no tag file is stored as an empty map once opened**), `folderNames`, `brokenFolders`, `rootBroken`.
- Loading: `load()`, `ensureLoaded(dir)` (debug dialog only), and **`openFolder(dir, force)`**: reads the folder's file if not read (or `force`), then applies the sync rules (strip deleted ids, refresh the `names` copy, write only when something changed). `Browser` calls it for the current folder; **the subfolder scan calls it for every scanned folder.**
- Reading (all subscribe to `version`): `tagsOf(dir, fileName)` (raw ids), `activeTagsOf(dir, fileName)` (live tags), `tagCounts(dir): Map<Int, Int>`, `tagCountsFor(dir, fileNames)`, `isFolderBroken(dir)`, **`filesWithTags(dir): Map<String, List<Int>>`** (all tagged files of a folder with raw ids; the returned map is never modified, safe to read anywhere).
- **Rel-path versions (added in milestone 7)**, for results spanning folders; `rel` is a path from a base folder like `trip/day2/001.jpg` (just the name for files directly in the base): `tagsOfRel(base, rel)`, `activeTagsOfRel(base, rel)`, `tagCountsForRel(base, rels)`, and the suspend functions `toggleTagRel(base, rel, tagId, only)` and `setTagOnRels(base, rels, tagId, present)` (groups files by folder; one save per folder; returns the first error message). A subfolder's tags are known only after `openFolder` was called for it.
- Changing (all `suspend`, null on success or a message): `createTag(name)`, `renameTag(id, newName)`, `deleteTag(id)`, `toggleTag(dir, fileName, tagId, only: Boolean? = null)` (`only = true` ensure present, `false` ensure absent, `null` flip), `setTagOnFiles(dir, fileNames, tagId, present)` (one save for the batch). Writes use `writeRoot` when `dir` is the root, otherwise `writeFolder` with names regenerated from the catalog.

### TagUi.kt (all real tagging screens)

- `TagChip`, `MixedTagChip(name, count, total, onClick)`, `SuggestionPill`, `Modifier.dragToToggle`, `DragHandle`, `AllTagsChip(name, folderCount, targetCount, total, onClick)` (**no check-mark glyph any more**; solid blue = all, dashed with `x/total` = some), `AllTagsPanel(repo, dir, targetCounts, total, onTap)`.
- `TagSearch(repo, dir, excludeIds, resetKey, apply)`: the typed field with suggestions and the green `+ create "name"` pill; add-oriented. It uses `repo.tagCounts(dir)`, so its folder counts describe the **base folder only**.
- `ViewerTagSheet(repo, dir, fileName, onClose)`: **`fileName` now holds the rel path** (the parameter name is a leftover) and the sheet uses `activeTagsOfRel` and `toggleTagRel`.
- `SelectionBar(count, allSelected, canBetween, onClose, onBetween, onToggleAll)`.
- `SelectionTagSheet(repo, dir, names)`: **`names` are rel paths** relative to `dir` (the base folder); it uses `tagCountsForRel` and `setTagOnRels`. Max height 33% of the screen, 60% expanded; `imePadding()`.

## 3. Query, suggestion and scan layer (new in milestone 7)

### TagQuery.kt (pure, no UI, no disk)

- `const val UNTAGGED = "untagged"`.
- `QueryClause(negated: Boolean, terms: List<String>)` (a negated clause has exactly one term), `ParsedQuery(clauses, errors)` with `isEmpty` and `hasErrors`.
- `parseQuery(text)`: splits on whitespace (**not quote-aware; filename search will need that**); a token starting with `-` is a negated clause; otherwise it splits on `|` into an OR clause. Errors (messages in the list): lone `-`; `--a`; `-a|b`; empty part around `|`; `-` inside an OR group.
- `CompiledClause(negated, ids: IntArray, untagged: Boolean)`, `CompiledQuery(clauses, live: Set<Int>, unknownNames)` with **`matches(ids: List<Int>): Boolean`** (raw ids of a file; only tag ids are considered, so filename search must extend this signature), and `compileQuery(parsed, catalog)` (names → ids via `catalog.byName`, which only finds live tags; unknown names are collected in `unknownNames`).
- Semantics: empty query matches everything; a required unknown tag matches nothing; an excluded unknown tag excludes nothing; `untagged` is true when a file has no live id.

### TagSuggest.kt (pure)

- `TextPart(start, end)`, `scanParts(text)` (the tag-name parts of the text, excluding a leading `-` and the `|` separators), `Suggestion(name, count: Int?)`, `SuggestionSet(start, end, items)`.
- `suggestFor(text, cursor, catalog, counts: Map<Int, Int>?, max): SuggestionSet?`: works on the part the cursor is in or touches; matches the text before the cursor; startsWith first, then contains; ties by count (when given), then name; excludes tags used elsewhere in the query; includes `untagged` (never with a count). `counts == null` hides counts (used in subfolder mode).
- `applySuggestion(text, set, name): Pair<String, Int>`: replaces the part, adds a trailing space when the part was at the end, moves the cursor past an existing space, adds nothing before a `|`.

### TagFilterUi.kt

- `FilterBar(text, errors, catalog, counts: Map<Int, Int>?, onChange)`: a compact field (`BasicTextField`, about 40 dp tall, rounded dark box, ✕ clear button) holding its own `TextFieldValue` so it knows the cursor; lowercases input; `autoCorrectEnabled = false`; Done clears focus. A **non-focusable `Popup`** (so the keyboard and cursor stay) with `BelowAnchor` (a `PopupPositionProvider` placing it under the field) shows up to 6 suggestions, only while the field is focused. Unknown words are painted orange (`0xFFFFB74D`) by a `VisualTransformation` (`colorUnknown`); the part currently being suggested is left white. Only the first syntax error is shown, as an orange line under the field.
- Gotcha: the file defines `BelowAnchor` right after `colorUnknown`; edits that replace the doc comment above it removed it once and broke the build.

### SubScan.kt

- `SUB_MAX_DEPTH = 15`, `ScannedFolder(dir: File, entries: List<Entry>)` (entries have `rel` set), `ScanState(folders, folderCount, fileCount, done)` with `ScanState.EMPTY` (done = true).
- `suspend fun scanSubfolders(base, repo, publish: (ScanState) -> Unit)`: iterative walk with a stack; for each folder: `withContext(IO) { loadFolder(dir) }`, then `repo.openFolder(dir, false)` on the main context; directories are queued (depth limit), media files become entries with `rel = prefix + name`; publishes a snapshot about every 300 ms and once at the end; checks for cancellation each folder.
- `matchScanned(folders, repo, query): List<Entry>`: per folder `repo.filesWithTags(dir)` and `query.matches(tags[e.name] ?: emptyList())`.
- `parentLabel(rel): String?` → `"../parentfolder"` or null for a file directly in the base folder.
- `SubfoldersSwitch(checked, onClick)`: 40 dp rounded square (`0xFF2A2A2A` off, `0xFF3B82F6` on) with a folder-tree icon drawn in a `Canvas` (a parent folder block, a branch, two child blocks).
- `SubfoldersDialog(turningOn, onConfirm, onCancel)`: title and two buttons only ("Search inside subfolders?" / "Start scan", "Turn off subfolder search?" / "Turn off", "Cancel").

### PullReload.kt

- `PullReload(refreshing, onRefresh, modifier, content: BoxScope.() -> Unit)`: a `Box` with Material 3's `Modifier.pullToRefresh(...)` and `PullToRefreshDefaults.Indicator`, threshold `PULL_DISTANCE = 140.dp` (private constant at the top of the file).

## 4. MainActivity.kt code map (current)

**MainActivity**: `hasAccess` from `Environment.isExternalStorageManager()`, refreshed in `onResume`. `onCreate` calls `FolderCounts.clear()`. `setContent`: Coil `setSingletonImageLoaderFactory` (adds `VideoFrameDecoder.Factory()`, memory cache 25% of RAM), dark `MaterialTheme`, content inside `systemBarsPadding()`. No `enableEdgeToEdge()`; on Android 17 the window does **not** resize for the keyboard, which is why sheets use `imePadding()`.

**Data**: `IMAGE_EXT`, `VIDEO_EXT` (public top-level sets); `enum SortKey { NAME, DATE, SIZE, TYPE }` (with `label`); `data class Entry(name, isDir, isVideo, ext, size, modified, rel = name)` (**`rel` is the unique identity** used as grid key and in the selection); `Listing(entries, stats)`; `loadFolder(dir)` (one `listFiles()`, skips dot-names, keeps media files and directories; `stats` text is the debug timing shown in the status line); `sortEntries(list, key, asc)` (folders first; folders sort by name for NAME, by their date for DATE, A–Z for SIZE/TYPE; files by key with name tiebreak, reversed when descending); `readSort(prefs, path)` (default Name ascending).

**App(hasAccess, onRequestAccess)**: state `rootPath` (from pref `root`), `pickingRoot`, `viewer: ViewerRequest?`, `confirmRootChange`. Branches: `PermissionScreen`; `FolderPicker` (when no root or `pickingRoot`); otherwise creates `repo = remember(rootPath) { TagRepo(File(rootPath!!)) }`, `repo.load()`, and a `Box` containing `Browser(root, prefs, repo, viewerOpen, onOpen, onChangeRoot)`, the `Viewer` overlay (a `Box` child over the still-composed Browser, not a nav route) and the "Change root folder?" `AlertDialog`. **This is the place milestone 8 will rework for multiple roots and the sidebar.**

**FolderPicker(start, canCancel, onChosen, onCancel)**: lists subfolders of `dir` (dot-folders hidden), has "Use this folder", "Up" and optional "Cancel"; `top = Environment.getExternalStorageDirectory()`; **it allows choosing `top` itself**, which the new root rules forbid.

**Browser(root, prefs, repo, viewerOpen, onOpen, onChangeRoot)** (lines ~561–1141) — state, in declaration order:
- `rootFile`, `current` (`remember(root)`), `listing`, `reload` (Int), `sortMenu`, `sortVersion`, `(sortKey, ascending)` from `readSort` (`remember(current, sortVersion)`), `onSort(k, a)` (writes pref `sort:<path>`), `gridState`, `positions` (saved scroll per folder), `pendingRestore`, `loading`.
- `selecting`, `selected: Set<String>` (rel paths) — both `remember(current)`; `showTagDebug` (temporary).
- **Filter:** `filterText`, `activeQuery` (last error-free `ParsedQuery`) — both `remember(current)`; `focusManager` with `LaunchedEffect(current)` and `LaunchedEffect(viewerOpen)` that call `clearFocus()`.
- **Reload:** `refreshing`, `reloadNow()` (clears `FolderCounts`, saves `pendingRestore`, `refreshing = true`, `reload++`), `LaunchedEffect(loading)` ends the spinner.
- `onFilterChange(t)` (lowercases, parses, accepts only error-free queries into `activeQuery`).
- **Subfolder mode:** `subMode`, `subAsk`, `scan` — all `remember(current)`.
- `goTo(target, restore)`, `thumbPx` (128 dp), `atRoot`, folder-Back `BackHandler(enabled = !atRoot)`.
- Effects: `LaunchedEffect(current, reload)` loads the listing (`loading` true/false); `LaunchedEffect(current)` → `repo.openFolder(current, false)`; `LaunchedEffect(reload)` → forced reopen when `reload > 0`; **`LaunchedEffect(current, subMode, reload)` runs `scanSubfolders`** (publishes into `scan`; cancelled automatically when keys change).
- Derived lists: `sorted` (listing + sort) → `allMedia` (files only) → `tagFiles = repo.filesWithTags(current)`, `folderCounts` (`repo.tagCounts(current)`), `filterActive = !activeQuery.isEmpty`, `filterErrors`, `compiledQuery`, `subActive = subMode && filterActive`, `subMedia` (sorted matches of the scan), **`media`** (what the viewer, Select all and Between use: subMedia, or allMedia, or allMedia filtered), **`shown`** (what the grid draws: media only in subfolder mode; folders + filtered files otherwise), `hasSubfolders`, `scanText`, `selectedNames` (selected rels present in `media`), `selectedCount`, `allSelected`, `toggleSelected`, `selectBetween`.
- Selection `BackHandler(enabled = selecting)` is declared after the folder Back handler so it wins (later-declared handlers have priority; the viewer overlay is composed after Browser, so it wins over both).
- Scroll effects: `LaunchedEffect(activeQuery, subActive)` scrolls to the top (when not loading); `LaunchedEffect(sorted, loading)` restores `pendingRestore` or scrolls to the top.
- **UI order:** breadcrumb row → status `Text` → `SelectionBar` (while selecting) → horizontally scrolling button `Row` (Root / Tags / Sort with its `DropdownMenu`) → `TagDebugDialog` when `showTagDebug` → `SubfoldersDialog` when `subAsk` → filter `Row` (`Box(weight 1f) { FilterBar }` + `SubfoldersSwitch` when `hasSubfolders || subMode`) → `HorizontalDivider` → `PullReload(weight 1f) { LazyVerticalGrid; FastScrollbar; "No files match" text }` → `SelectionTagSheet(repo, current, selectedNames)` while selecting.
- Grid: `GridCells.Adaptive(110.dp)`, items keyed by `it.rel`, `contentType` 0 folder / 1 file. Folder tile tap is ignored while selecting. File tile: tap toggles when selecting, else opens `ViewerRequest(current, media, index)`; long-press starts selection. `tagCount = repo.activeTagsOfRel(current, e.rel).size`; `folderLabel = if (subActive) parentLabel(e.rel) else null`.

**Tiles**: `FolderTile(dir, reloadKey, onClick)` (square, `0xFF2A2A2A` background, 📁 text glyph 32 sp, name 12 sp up to 2 lines, count 11 sp gray; count via `produceState`; **no cover image yet**). `object FolderCounts`: `ConcurrentHashMap` path → (mtime, count), `Semaphore(2)`, `cached`, `clear`, `count`. `MediaTile(file, isVideo, px, paused, tagCount, selecting, selected, onLongClick, onClick, folderLabel: String? = null)`: Coil `AsyncImage` (128 dp, crop); videos wait 150 ms before loading; image not composed when `paused`; ▶ glyph (text) bottom-left for videos; 🏷 badge bottom-right; the folder label at the top-left (semi-transparent `0x66000000`, 10 sp, one line with ellipsis, shifted right while selecting so the select circle does not cover it); blue tint and check circle when selecting. Uses `combinedClickable`.

**FastScrollbar(state)**: custom `BoxScope` extension, fades after about 800 ms, drag uses `scrollToItem`.

**Viewer(req, repo, onClose)**: `HorizontalPager` (`beyondViewportPageCount = 1`, `key = rel`) inside a `Column`; the pager box has `weight(1f)` so the tag sheet shrinks it. `showBars` **starts true**. System bars hidden via `WindowInsetsControllerCompat`, restored on dispose. Top bar: back, a `Column` with the file name and (for items whose `rel` contains `/`) the folder path in small gray text, tag icon, "n / total". `playingIdx: Int?` shows `PlayerScreen` full-screen over everything. `ViewerRequest(dir, items: List<Entry>, start)`; `dir` is the **base folder** and files are opened as `File(req.dir, e.rel)`. `ImagePage`, `VideoPage`, `PlayerScreen` (new `ExoPlayer` per file, own controls), helpers `nextVideo`, `prevVideo`, `formatTime`.

**Icons** are drawn in Canvas: `enum Ic { PLAY, PAUSE, NEXT, PREV, LOOP, BACK, TAG, CLOSE }`, `DrawScope.drawIcon(kind, color)` (the `when` must be exhaustive, so a new `Ic` entry needs a branch), `IconBtn(kind, onClick, modifier, tint, enabled, boxSize = 48, iconSize = 24)`. The folder-tree icon of the subfolder switch is drawn separately inside `SubScan.kt`.

## 5. Gotchas and fixes worth keeping

1. **Filenames with `#` crashed the viewer** (Telephoto cut the path at `#`). Always give Coil/Telephoto `Uri.fromFile(file)` in the viewer. The grid passes a `File` and is fine. `%`, `?`, `&`, `+` were never tested in the viewer.
2. **GIF animation in the grid is automatic** (`coil-gif` registers its decoder). Do not "fix" it.
3. **Viewer GIF speed:** tiles pause while the viewer is open (`paused`); in `ImagePage` only the active page uses `AnimatedImageDecoder.Factory()`, neighbors use `BitmapFactoryDecoder.Factory()`.
4. **Coil memory cache froze GIFs** because the key ignored the decoder; fixed with `memoryCacheKey("anim:…"/"still:…")`. Side effect: every image loads twice. Harmless; revisit in milestone 10.
5. **Rotation** needs the manifest `configChanges` line. Process death still restarts at root (accepted).
6. **Debug builds are janky**; judge speed only on release.
7. Sort change jumping to the middle was fixed by always scrolling to the top after a sort or folder change.
8. Video frame decoding cannot be cancelled; the 150 ms delay in `MediaTile` is the mitigation.
9. **Keyboard and sheets (Android 17):** without `imePadding()` a sheet stayed behind the keyboard.
10. **Folder counts recomputed on every scroll** until the `FolderCounts` cache was added. Reload must clear the cache **and** `FolderTile` must be keyed on `reload`.
11. **Folder dates move when tag files are written**; `keepFolderDate` compensates.
12. A `when` over an enum used as a statement must be exhaustive; `lock.withLock { ... return@withLock ... }` needs an explicit return type on the enclosing function.
13. **Focus and the viewer overlay:** the folder screen stays composed under the viewer, so a focused text field keeps its keyboard, cursor and dropdown. `Browser` calls `focusManager.clearFocus()` when the viewer opens and when `current` changes.
14. **Filter dropdown must be a non-focusable `Popup`** (`PopupProperties(focusable = false)`); a normal Material dropdown steals focus and closes the keyboard.
15. **`remember(current)` is the pattern for per-folder state** (selection, filter, subfolder mode). Anything that must reset on a root switch (milestone 8) needs `remember(root)` or a key, because most `Browser` state is not keyed by root.
16. **Subfolder scan threading:** repo calls on the main context, folder listing on IO (see section 2).
17. **A pull-to-reload spinner must not follow `loading`** (loading is also true when entering a folder); it uses its own `refreshing` flag ended by `LaunchedEffect(loading)`.
18. **Replacing a doc-comment line as an edit anchor can delete the declaration below it** (happened with `BelowAnchor`). Include the whole declaration or give the whole file.
19. Compose APIs written from memory in milestone 7 that compiled: `Popup` with a custom `PopupPositionProvider`, `TextFieldValue` handling, `VisualTransformation { }` lambda, `KeyboardOptions(autoCorrectEnabled = false)`, `Modifier.pullToRefresh(isRefreshing, state, threshold, onRefresh)`, `PullToRefreshDefaults.Indicator(state, isRefreshing, threshold, modifier)`.

## 6. Measurements (for the performance pass)

- Listing cost is about 0.3 ms per file on this phone, cold and warm runs similar. 2,000 files ≈ 0.3–0.7 s; 4,000 ≈ 1.2–1.4 s; 10,000 ≈ 2.3–3.5 s. A real 4,110-image folder: list ≈ 1.1–1.4 s, read info ≈ 0.1 s.
- No listing method won (`listFiles`, `list`, NIO, `list` + `Os.stat`); MediaStore returned 0 files and was rejected.
- **Subfolder walk (same reading as the grid):** 507 folders / 98,429 files (owner's whole root, deepest level 3): 60.4 s, then 42.1 s. 61 folders / 1,804 files: 0.94 s, then 1.30 s. 1 folder / 4,110 files: 1.15 s, then 1.38 s. Roughly 0.4–0.6 ms per file across many folders.
- **Filter matching** over 4,110 files: about 3.5 ms on average.
- Thumbnails: decoded at 128 dp, Coil memory cache only; no visible problem on relaunch. The owner finds video thumbnails slower than File Manager+ but wants simplicity.
- Select all plus bulk tag in the owner's biggest folder is instant.
- Plan for milestone 10: listing cache in app-private storage, instant display, background refresh; possibly an index of folders that contain tag files; try R8 optimization.

## 7. Owner preferences and decisions made so far

- Only folders, images, videos shown; dot-names hidden.
- Sort per folder; default Name ascending; new folders do not inherit; app always opens at the root. Choosing Date/Size/Type starts descending (Name ascending); Type does not matter to the owner.
- Wants a scrollbar (built), animated GIF tiles, **icons not text** for player controls, rotation that keeps state, filenames with `#` and other characters working, and **never having to rename files**.
- Tag names: any-script letters allowed; strict rules with messages, **no autocorrect except lowercase**; tags created only with the green button.
- Selection: Between = first-to-last selected; folders cannot be selected; stay in selection mode at 0 selected.
- Root change must ask and warn first (built; may change with multiple roots).
- Tagging UI as built is accepted; at most theme-level visual tweaks later.
- Filter: imageboard-style plain text; suggestions only (no chips); live per keystroke is fine; `-` in OR groups is an error; folders stay visible while filtering one folder.
- **Include subfolders is a deliberate commitment, not a casual toggle:** small icon-only switch, hidden in folders without subfolders, a warning before switching on or off, never starts a scan until confirmed, resets when you leave the folder, applies only while the filter is non-empty.
- Prefers fixing issues one stage at a time, honest "hypothesis" labels, knowing "standard practice". Reports "all passed" briefly and says problems later; no checklist needed for every minor test.
- Wants compact, uncluttered UI; the top area is crowded and is to be reworked in milestone 8.
- Milestone 8 additions in the owner's words: filename search integrated in the filter field (`[family field_trip @name:"IMG_2026_"]` style, substring match); a hidden left sidebar opened by swiping right (roots list, link to settings); several roots with separate tag sets (no nesting, never the main storage root, at most its immediate subfolder level such as `DCIM` or `Download`); a settings screen (contents unknown yet); a folder cover thumbnail when a folder contains `cover.jpg` (rule for several such files to be designed).

## 8. Preparing milestone 8

Facts that matter for each part (see section 12 of the plan for the briefing):

- **Fixes and UI compaction:** the top-of-screen stack is listed in `Browser`'s "UI order" above; nothing in it is final. The status line text is built in one expression (item count / filtered count / scan text / sort / `listing.stats`). `FilterBar` is about 40 dp tall; the subfolder switch is 40 dp wide and tall; the breadcrumb items have 8 dp vertical padding.
- **Filename search:** change `parseQuery`/`scanParts` to be quote-aware; extend `CompiledQuery.matches` with the file name; update the two callers (`Browser` for the current folder, `matchScanned` for subfolder results); make suggestions and orange coloring ignore name terms; decide how `filterActive` treats a name-only query.
- **Cover thumbnails:** `FolderTile` receives only the folder `File`; the grid item code in `Browser` builds it. Counts are cached in `FolderCounts`; a cover check could be cached the same way.
- **Sidebar:** the `Browser` already has horizontally scrolling rows and a `LazyVerticalGrid`; Back handling relies on declaration order; the viewer overlay is composed after `Browser` in `App`.
- **Multiple roots:** `App` holds the single `rootPath` and builds one `TagRepo` per root path; `Browser` takes `root`, `repo` and `onChangeRoot`; `FolderPicker` needs the new rules; per-root state keys (see gotcha 15); a new preference structure for the list of roots and the active root.
- **Settings:** needs a screen (probably a new composable and a small piece of navigation state in `App`, like `viewer` and `pickingRoot`) and preference storage.

## 9. Known gaps

- Filter field keeps focus after the keyboard is closed with Back until you change folder or open the viewer (offered fix not built).
- Video keeps playing when the app goes to the background; no auto-advance at video end.
- Temporary: **Tags** button, `TagDebug.kt` and the status line's timing text remain until milestones 9 and 10.
- The tag sheets' "files per tag" counts describe the base folder only, also in subfolder mode.
- GIF tiles blank briefly when returning from the viewer.
- First visit to a large folder shows plain "Loading..." text.
- No orphan banner, no missing-root recovery, no UI for rename/delete except the debug dialog (milestone 9).
- The grid's small ▶ on video tiles is still a text glyph (the viewer's play button is drawn and centered).
- The scan holds all entries of the tree in memory and the whole-root scan takes 42–60 s.
- The comment above `LaunchedEffect(activeQuery, subActive)` in `Browser` still says "After a folder or sort change..." (cosmetic).

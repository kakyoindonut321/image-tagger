# Tagger – Build Log and Code Context (after milestone 8, parts a to e and g)

*For the next Claude. Read together with "Tagger - Project Plan and Handoff.md". Only unresolved or still-useful information is here. The attached source files are the source of truth if they differ from this summary. Names of functions and parameters come from the code written in this project; **check them against the attached files before using them.** This update was written from the code written in the last two chats. **The final `MainActivity.kt` was not re-read after the latest edits** (the owner's last full upload predates the folder tile, sidebar and roots edits), so treat its details as "very likely correct" and verify when you need them. `TagStore.kt` and `TagRepo.kt` were read again in this chat and are unchanged since milestone 7. **Uploaded files may not be in your context as text; read them from `/mnt/user-data/uploads` with the view or bash tool.***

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
  - `MainActivity.kt` — activity, data/sort, `App` (roots, sidebar, settings overlay, add-root picker), `FolderPicker`, `Browser`, `FolderCounts`/`FolderTile`, `MediaTile`, scrollbar, `Viewer`, player, icons.
  - `TagStore.kt` — tag data model and JSON files (UI-free). **Verify** that the old `runTagSelfTest` function was removed in the cleanup.
  - `TagRepo.kt` — in-memory tag state and all tag changes (what the UI talks to).
  - `TagUi.kt` — all real tagging composables, plus `COMPACT_FIELD_HEIGHT`.
  - `TagDebug.kt` — **temporary tag manager** (`TagDebugDialog`), still called from `Browser` through the ⋮ menu entry **Tags (debug)**; the only UI for renaming and deleting tags until milestone 9.
  - `TagQuery.kt` — filter query parser (quote-aware tokens), the `QUERY_FIELDS` table for `@key:value` searches, compiler, matcher (pure logic).
  - `TagSuggest.kt` — suggestion logic for the filter field (pure logic).
  - `TagFilterUi.kt` — the `FilterBar` composable.
  - `SubScan.kt` — include-subfolders scan, matching, tile label helper, the subfolder switch and its dialog.
  - `PullReload.kt` — pull-down-to-reload wrapper.
  - `Sidebar.kt` — the sidebar content (roots list) and `SettingsScreen` (empty full-screen shell).
  - `Roots.kt` — the list of roots in preferences and the rules for adding one.
  - `RootCheck.kt` — **temporary** nested-root check (read only).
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
  Material 3 comes from the Compose BOM; its `pullToRefresh` modifier and `PullToRefreshDefaults.Indicator` compiled without extra dependencies (the wrapper file opts in with `@OptIn(ExperimentalMaterial3Api::class)`). `ModalNavigationDrawer` and `ModalDrawerSheet` (the sidebar) also compiled without extra dependencies. JSON uses Android's built-in `org.json`. Opt-in annotations used: `combinedClickable` (`ExperimentalFoundationApi`), `FlowRow` (`ExperimentalLayoutApi`).
- **SharedPreferences("tagger"):** `root` (the **open / last used** root path), `roots` (JSON array of root paths; an install that has only `root` gets it as the first list entry on load), `sort:<folder path>` (value like `DATE|desc`). Probably unused leftovers: `sortKey`, `ascending`. **Settings values will need new keys.**

## 2. Tag layer

*`TagStore.kt` and `TagRepo.kt` are unchanged since milestone 7 (the owner's tag data is real; flag any change).*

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

### TagUi.kt (all real tagging screens; whole file replaced in milestone 8b)

- `val COMPACT_FIELD_HEIGHT = 34.dp` (top level; shared by the tag search field, the filter field, the subfolder switch and the temporary tag manager's fields). `TagChip`, `MixedTagChip(name, count, total, onClick)`, `SuggestionPill`, `SheetTextButton(text, onClick)` (replaces Material `TextButton` in the sheet headers; `SelectionBar` still uses Material `TextButton`), `AllTagsChip(name, folderCount, targetCount, total, onClick)` (**no check-mark glyph**; solid blue = all, dashed with `x/total` = some), `AllTagsPanel(repo, dir, targetCounts, total, onTap)`. **`DragHandle` and `Modifier.dragToToggle` were removed**; the sheets use "All tags"/"Fewer" only. Chips and pills are smaller (12 sp text, 3 dp vertical padding, 12 dp corners).
- `TagSearch(repo, dir, excludeIds, resetKey, apply)`: the typed field (a `BasicTextField` in a rounded 34 dp box, 13 sp) with suggestions and the green `+ create "name"` pill; add-oriented. It uses `repo.tagCounts(dir)`, so its folder counts describe the **base folder only**.
- `ViewerTagSheet(repo, dir, fileName, onClose)`: **`fileName` now holds the rel path** (the parameter name is a leftover) and the sheet uses `activeTagsOfRel` and `toggleTagRel`.
- `SelectionBar(count, allSelected, canBetween, onClose, onBetween, onToggleAll)`.
- `SelectionTagSheet(repo, dir, names)`: **`names` are rel paths** relative to `dir` (the base folder); it uses `tagCountsForRel` and `setTagOnRels`. Max height 33% of the screen, 60% expanded; `imePadding()`.

### TagDebug.kt (temporary tag manager, milestone 8b)

- `TagDebugDialog(repo, dir, onClose)`: a large `Dialog` (94% wide, 80% high, `imePadding`). A title with the tag count, the two status lines (`repo.status`, `repo.lastSync`), **one field that searches and creates** (green `+ create "name"` pill with `validateTagName` messages), and a `LazyColumn` of all active tags alphabetically. Each row: name (weight 1, ellipsis), count (fixed 40 dp, right-aligned, **current folder only**), **RE** (inline rename with a field plus Save/Cancel, validated live) and **DEL** (a plain "Delete this tag?" dialog with the tag name). Private helpers `CompactField` and `RowAction`. The old debug tests and the raw-file viewer are gone. Replaced by the real tag manager in milestone 9.

## 3. Query, suggestion, scan, root and sidebar layers

### TagQuery.kt (pure, no UI, no disk; whole file replaced in milestone 8c)

- `const val UNTAGGED = "untagged"`.
- **Search fields:** `class QueryField(key, test: (value: String, file: Entry) -> Boolean)` and `val QUERY_FIELDS: Map<String, QueryField>` (today one entry: `name` = `file.name.contains(value, ignoreCase = true)`). **Adding a `@key:value` search = one line in this list.**
- **`tokenize(text): List<QueryToken(start, end)>`**: the one quote-aware splitter (a space inside `"..."` does not split). `parseQuery`, `scanParts` and the coloring all use it.
- `QueryClause(negated, terms, field: String? = null)` (a negated clause has exactly one term; for an `@` search `field` is the key and `terms[0]` the value), `ParsedQuery(clauses, errors)` with `isEmpty` and `hasErrors`.
- `parseQuery(text)`: a token starting with `-` is negated; a token starting with `@` (or `-@`) goes to `parseFieldTerm`; otherwise it splits on `|` into an OR clause. Errors (messages in the list): lone `-`; `--a`; `-a|b`; empty part around `|`; `-` inside an OR group; `@` inside an OR group or mixed into a tag word; and for `@` terms: no colon, unknown key (the message lists the available keys), unclosed quote, closing quote not at the end, quote not right after the colon, `|` inside the value, empty value.
- `CompiledClause(negated, ids, untagged, field: QueryField? = null, value = "")`, `CompiledQuery(clauses, live, unknownNames)` with **`matches(ids: List<Int>, file: Entry): Boolean`** (the file is used only by `@` clauses), and `compileQuery(parsed, catalog)` (tag names → ids via `catalog.byName`, which only finds live tags; unknown tag names go to `unknownNames`; an `@` clause compiles to its `QueryField` and value).
- Semantics: an empty query matches everything; a required unknown tag matches nothing; an excluded unknown tag excludes nothing; `untagged` is true when a file has no live id; **a name-only query is a normal active filter** (`filterActive` in `Browser` is `!activeQuery.isEmpty`, which needed no change). Callers of `matches`: `Browser` (current folder, `compiledQuery.matches(tagFiles[it.name] ?: emptyList(), it)`) and `matchScanned` in `SubScan.kt`.

### TagSuggest.kt (pure)

- `TextPart(start, end)`, `scanParts(text)` (the tag-name parts of the text, excluding a leading `-`, the `|` separators and **every `@` term**; built on `tokenize`), `Suggestion(name, count: Int?)`, `SuggestionSet(start, end, items)`.
- `suggestFor(text, cursor, catalog, counts: Map<Int, Int>?, max): SuggestionSet?`: works on the part the cursor is in or touches; matches the text before the cursor; startsWith first, then contains; ties by count (when given), then name; excludes tags used elsewhere in the query; includes `untagged` (never with a count). `counts == null` hides counts (used in subfolder mode).
- `applySuggestion(text, set, name): Pair<String, Int>`: replaces the part, adds a trailing space when the part was at the end, moves the cursor past an existing space, adds nothing before a `|`.

### TagFilterUi.kt

- `FilterBar(text, errors, catalog, counts: Map<Int, Int>?, onChange)`: a compact field (`BasicTextField`, `COMPACT_FIELD_HEIGHT` = 34 dp, 13 sp, rounded dark box, ✕ clear button) holding its own `TextFieldValue` so it knows the cursor; lowercases input; `autoCorrectEnabled = false`; Done clears focus; placeholder `filter: friend tree -family  a|b  @name:img`. A **non-focusable `Popup`** (so the keyboard and cursor stay) with `BelowAnchor` (a `PopupPositionProvider` placing it under the field) shows up to 6 suggestions (rows with 8 dp vertical padding), only while the field is focused. `colorUnknown` paints unknown tag words orange (`WARN` = `0xFFFFB74D`; the part currently being suggested stays white) and **`@key:value` terms light blue (`FIELD_COLOR` = `0xFF8AB4F8`) when the key exists, orange when it does not**. Only the first syntax error is shown, as an orange line under the field.
- Gotcha: the file defines `BelowAnchor` right after `colorUnknown`; edits that replace the doc comment above it removed it once and broke the build.

### SubScan.kt

- `SUB_MAX_DEPTH = 15`, `ScannedFolder(dir: File, entries: List<Entry>)` (entries have `rel` set), `ScanState(folders, folderCount, fileCount, done)` with `ScanState.EMPTY` (done = true).
- `suspend fun scanSubfolders(base, repo, publish: (ScanState) -> Unit)`: iterative walk with a stack; for each folder: `withContext(IO) { loadFolder(dir) }`, then `repo.openFolder(dir, false)` on the main context; directories are queued (depth limit), media files become entries with `rel = prefix + name`; publishes a snapshot about every 300 ms and once at the end; checks for cancellation each folder.
- `matchScanned(folders, repo, query): List<Entry>`: per folder `repo.filesWithTags(dir)` and `query.matches(tags[e.name] ?: emptyList(), e)`.
- `parentLabel(rel): String?` → `"../parentfolder"` or null for a file directly in the base folder.
- `SubfoldersSwitch(checked, onClick)`: a `COMPACT_FIELD_HEIGHT` rounded square (`0xFF2A2A2A` off, `0xFF3B82F6` on) with a 20 dp folder-tree icon drawn in a `Canvas`.
- `SubfoldersDialog(turningOn, onConfirm, onCancel)`: title and two buttons only ("Search inside subfolders?" / "Start scan", "Turn off subfolder search?" / "Turn off", "Cancel").

### PullReload.kt

- `PullReload(refreshing, onRefresh, modifier, content: BoxScope.() -> Unit)`: a `Box` with Material 3's `Modifier.pullToRefresh(...)` and `PullToRefreshDefaults.Indicator`, threshold `PULL_DISTANCE = 140.dp` (private constant at the top of the file).

### Roots.kt (milestone 8g)

- `object RootList`: `load(prefs): List<String>` (JSON array under `roots`; adds the old `root` value if it is not in the list), `add(prefs, list, path): List<String>`, `remove(prefs, list, path): List<String>` (only edits the saved list; touches no file or folder), `startRoot(prefs, roots): String?` (the `root` preference if it is in the list and its folder exists, else the first root whose folder exists, else null).
- `rootProblem(candidate: File, existing: List<String>, top: File): String?`: the message saying why a folder cannot be a root, or null. Order of checks: equals the main storage; not inside the main storage; `Android/data` or `Android/obb` and below; against each existing root (equal, inside, contains; **case-insensitive, with a "/" separator** so `/a/photo` and `/a/photo2` are separate); a subfolder-style `.tags.json` in the candidate (private `tagFileStyle`: "root" when the JSON has `tags` or `nextId`, "folder" when it has `names`). It reads only the main file, not the `.bak`.

### Sidebar.kt (milestones 8e and 8g)

- `SidebarContent(roots, active, open, onSwitch, onRemove, onAdd, onSettings)`: the roots list (tap = switch, long-press = remove question, via `combinedClickable` with `@OptIn(ExperimentalFoundationApi::class)`; the open root highlighted `0x333B82F6`), `+ Add root`, a divider and the `Settings` button. `remember(roots, open)` rechecks which folders no longer exist whenever the sidebar opens; a missing root is grayed, shows "missing | path" and cannot be opened (long-press still removes it).
- `SettingsScreen(onClose)`: the full-screen settings page (`BackHandler`, a back arrow `IconBtn(Ic.BACK)`, a title, a touch-catching `pointerInput` so nothing underneath reacts, the placeholder "Nothing here yet."). **All future preferences go here.**

### RootCheck.kt (temporary safety tool, milestone 8g)

- `findNestedRoots(base, publish: (folders: Int, found: List<NestedRoot>, done: Boolean) -> Unit)`: iterative walk like the subfolder scan (dot-folders skipped, `SUB_MAX_DEPTH`, per-folder disk work on IO via `withContext`, cancellable); for every folder except `base` it checks whether `.tags.json` (else `.tags.json.bak`) is root-style. `NestedRoot(rel, where, tags, files)` with `where` = "tag file" or "backup only". `RootCheckDialog(root, onClose)` shows progress and results; closing it cancels the walk. Read only. Meant to be reused for stage 2 and removed afterwards.

## 4. MainActivity.kt code map (last full read plus the edits of the last two chats)

**MainActivity**: `hasAccess` from `Environment.isExternalStorageManager()`, refreshed in `onResume`. `onCreate` calls `FolderCounts.clear()`. `setContent`: Coil `setSingletonImageLoaderFactory` (adds `VideoFrameDecoder.Factory()`, memory cache 25% of RAM), dark `MaterialTheme`, content inside `systemBarsPadding()`. No `enableEdgeToEdge()`; on Android 17 the window does **not** resize for the keyboard, which is why sheets use `imePadding()`.

**Data**: `IMAGE_EXT`, `VIDEO_EXT` (public top-level sets); `enum SortKey { NAME, DATE, SIZE, TYPE }` (with `label`); `data class Entry(name, isDir, isVideo, ext, size, modified, rel = name)` (**`rel` is the unique identity** used as grid key and in the selection); `Listing(entries, stats)`; `loadFolder(dir)` (one `listFiles()`, skips dot-names, keeps media files and directories; `stats` text is the debug timing shown in the status line); `sortEntries(list, key, asc)` (folders first; folders sort by name for NAME, by their date for DATE, A–Z for SIZE/TYPE; files by key with name tiebreak, reversed when descending); `readSort(prefs, path)` (default Name ascending).

**App(hasAccess, onRequestAccess)**: state `roots` (`RootList.load`), `rootPath` (`RootList.startRoot`, null = none usable), `pickingRoot`, `removeAsk: String?`, `viewer: ViewerRequest?`, `settingsOpen`, `selecting` (reported by `Browser`), `drawerState`, `scope`, `top` (main storage path). `openRoot(path)` writes pref `root`, sets `rootPath`, clears `selecting` and closes the drawer; `addRoot(path)` = `RootList.add` + `openRoot` + close the picker. Branches: `PermissionScreen`; `rootPath == null` → a full-screen `FolderPicker` (no Cancel); otherwise it builds `repo = remember(rootPath) { TagRepo(File(rootPath!!)) }`, `repo.load()`, and a `Box` with: a `ModalNavigationDrawer` (260 dp `ModalDrawerSheet`, container `0xFF1E1E1E`, `gesturesEnabled = viewer == null && !settingsOpen && !pickingRoot && (!selecting || drawerState.isOpen)`) whose content is **`key(rootPath!!) { Browser(...) }`** (a new root = a brand-new folder screen); a `BackHandler(enabled = drawerState.isOpen)` that closes the sidebar (declared after the drawer so it wins); the `Viewer` overlay; the `SettingsScreen` overlay when `settingsOpen`; the remove-root dialogs when `removeAsk != null` ("Can't remove the open root", or "Remove "name" from the list?" saying that only the entry is forgotten); and the **add-root picker as an overlay** (`BackHandler { pickingRoot = false }` plus a `Box` with a background and a touch-catching `pointerInput` holding `FolderPicker`). The old "Change root folder?" dialog and `confirmRootChange` are gone.

**FolderPicker(start, existingRoots, canCancel, onChosen, onCancel)**: lists the subfolders of `dir` (dot-folders hidden), shows the path and **`rootProblem(dir, existingRoots, top)`** (`top = Environment.getExternalStorageDirectory()`) as an amber 12 sp message; "Use this folder" is **disabled while there is a problem**; plus "Up" (not at `top`) and an optional "Cancel". Its `BackHandler(enabled = !atTop)` goes up a folder.

**Browser(root, prefs, repo, viewerOpen, onOpen, onOpenSidebar, onSelecting)** — state, in declaration order (the old `onChangeRoot` parameter is gone):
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
- **UI order:** header `Row` (hidden while selecting: the breadcrumb `Row` with `weight(1f)` and horizontal scroll, then the ⋮ `IconBtn(Ic.MORE)` with its `DropdownMenu`; the state variable is still named `sortMenu` and means "menu open") → `SelectionBar` (while selecting) → `TagDebugDialog` when `showTagDebug` → `RootCheckDialog(rootFile)` when `showRootCheck` → `SubfoldersDialog` when `subAsk` → filter `Row` (`Box(weight 1f) { FilterBar }` + `SubfoldersSwitch` when `hasSubfolders || subMode`) → `HorizontalDivider` (`padding(top = 4.dp)`) → `PullReload(weight 1f) { LazyVerticalGrid; FastScrollbar; "No files match" text }` → `SelectionTagSheet(repo, current, selectedNames)` while selecting.
- **The ⋮ menu holds:** a stats `Column` (`countText`, `scanText`, `listing.stats` as gray text), a divider, the sort keys with ✓, Ascending/Descending, a divider, **Sidebar (temporary)** (calls `onOpenSidebar`), **Tags (debug)**, **Nested root check (temporary)**. It is a popup, so a running scan keeps updating its text.
- `LaunchedEffect(selecting) { onSelecting(selecting) }` tells `App` (the sidebar swipe is off while selecting); `showRootCheck` is a plain state flag like `showTagDebug`; the folder tile call is `FolderTile(file, reloadKey = reload, px = thumbPx, onClick = ...)`.
- Grid: `GridCells.Adaptive(110.dp)`, items keyed by `it.rel`, `contentType` 0 folder / 1 file. Folder tile tap is ignored while selecting. File tile: tap toggles when selecting, else opens `ViewerRequest(current, media, index)`; long-press starts selection. `tagCount = repo.activeTagsOfRel(current, e.rel).size`; `folderLabel = if (subActive) parentLabel(e.rel) else null`.

**Tiles**: `FolderTile(dir, reloadKey, px, onClick)` (square, `0xFF2A2A2A`): `produceState` gets a `FolderInfo` from `FolderCounts` (the cached value first; a 100 ms delay when there is none). With an image it draws a Coil `AsyncImage` (crop, size `px`, `Scale.FILL`) plus a bottom strip (`0x99000000`; name 10 sp / `lineHeight` 12 sp, one line; count 9 sp / `lineHeight` 12 sp); without one it draws the 📁 glyph (32 sp), the name (12 sp, 2 lines) and the count (11 sp gray). A `failed` flag (set by `onError`, reset by reload) drops back to the plain tile, and a failed **cover** also shows the `bad cover` pill; videos wait 150 ms before loading; the amber `⚠ problem` pill sits top-left. **`FolderInfo(count, image: File?, isCover, isVideo, problem: String?)`**; `const val COVER_NAME = "cover.jpg"`; **`object FolderCounts`**: a `ConcurrentHashMap` of path → (mtime, `FolderInfo`), `Semaphore(2)`, `cached(dir)`, `clear()`, `info(dir)` (one `dir.listFiles()` pass: counts non-dot items, collects names equal to `cover.jpg` ignoring case, collects media files by extension; cover problems: several → `"N covers"`, not a file → `"bad cover"`, size 0 → `"empty cover"`; with no good cover it takes the media file with the biggest `lastModified()` as the image and marks it a video by extension). `MediaTile(file, isVideo, px, paused, tagCount, selecting, selected, onLongClick, onClick, folderLabel: String? = null)`: unchanged (Coil `AsyncImage` 128 dp crop; videos wait 150 ms before loading; image not composed when `paused`; ▶ text glyph bottom-left; 🏷 badge bottom-right; the folder label top-left, semi-transparent `0x66000000`, 10 sp, one line, shifted right while selecting; blue tint and check circle when selecting; `combinedClickable`).

**FastScrollbar(state)**: custom `BoxScope` extension, fades after about 800 ms, drag uses `scrollToItem`.

**Viewer(req, repo, onClose)**: `HorizontalPager` (`beyondViewportPageCount = 1`, `key = rel`) inside a `Column`; the pager box has `weight(1f)` so the tag sheet shrinks it. `showBars` **starts true**. The status bar is hidden via `WindowInsetsControllerCompat` (restored on dispose); the **navigation bar follows `showBars`** (`LaunchedEffect(showBars)`). Top bar: back, a `Column` with the file name and (for items whose `rel` contains `/`) the folder path in small gray text, tag icon, "n / total". `playingIdx: Int?` shows `PlayerScreen` full-screen over everything. `ViewerRequest(dir, items: List<Entry>, start)`; `dir` is the **base folder** and files are opened as `File(req.dir, e.rel)`. `ImagePage`, `VideoPage`, `PlayerScreen` (new `ExoPlayer` per file, own controls; one tap toggles `showUi`, the back button and bottom controls, visible at start), helpers `nextVideo`, `prevVideo`, `formatTime`.

**Icons** are drawn in Canvas: `enum Ic { PLAY, PAUSE, NEXT, PREV, LOOP, BACK, TAG, CLOSE, MORE }` (`MORE` = three dots), `DrawScope.drawIcon(kind, color)` (the `when` must be exhaustive, so a new `Ic` entry needs a branch), `IconBtn(kind, onClick, modifier, tint, enabled, boxSize = 48, iconSize = 24)`. The folder-tree icon of the subfolder switch is drawn separately inside `SubScan.kt`.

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
15. **`remember(current)` is the pattern for per-folder state** (selection, filter, subfolder mode). Per-root state is handled by **`key(rootPath!!)` around `Browser` in `App`**: a root switch recreates the whole folder screen, so nothing inside `Browser` needs a root key. State that lives in `App` (viewer, settings flag, `selecting`) is reset by hand in `openRoot` where needed.
16. **Subfolder scan threading:** repo calls on the main context, folder listing on IO (see section 2).
17. **A pull-to-reload spinner must not follow `loading`** (loading is also true when entering a folder); it uses its own `refreshing` flag ended by `LaunchedEffect(loading)`.
18. **Replacing a doc-comment line as an edit anchor can delete the declaration below it** (happened with `BelowAnchor`). Include the whole declaration or give the whole file.
19. Compose APIs written from memory in milestone 7 that compiled: `Popup` with a custom `PopupPositionProvider`, `TextFieldValue` handling, `VisualTransformation { }` lambda, `KeyboardOptions(autoCorrectEnabled = false)`, `Modifier.pullToRefresh(isRefreshing, state, threshold, onRefresh)`, `PullToRefreshDefaults.Indicator(state, isRefreshing, threshold, modifier)`.
20. **Material text keeps a 24 sp default line height** even with a small `fontSize`. Set `lineHeight` explicitly for compact text (folder strip 12 sp, sidebar 14 to 20 sp); this was the cause of "too much space between lines".
21. **Quote-aware splitting lives in one place:** `tokenize` in `TagQuery.kt`. `parseQuery`, `scanParts` and `colorUnknown` all use it; a second splitter would make suggestions and coloring disagree with the parser.
22. **Back handlers in `App`:** later-declared wins. The sidebar's handler is declared after the drawer; the add-root picker's `BackHandler { pickingRoot = false }` is declared before the `FolderPicker`'s own handler (which goes up a folder first, and only exists when not at the top).
23. **The Material `ModalNavigationDrawer` swipe works from anywhere** on the folder screen; `gesturesEnabled` turns it off while a photo, settings, the picker or a selection is on top. The viewer is outside the drawer content, so it also covers the sheet.
24. **Opening a subfolder that holds an old root-style tag file converts it** (read from `TagRepo.openFolder`, not run; plan section 6). Do not change the repo for this without the owner's approval; his data is real.
25. **Folder tile image:** the media list for the newest-file preview comes from the same `listFiles()` pass as the count; file dates are read only for folders without a good cover.

## 6. Measurements (for the performance pass)

- Listing cost is about 0.3 ms per file on this phone, cold and warm runs similar. 2,000 files ≈ 0.3–0.7 s; 4,000 ≈ 1.2–1.4 s; 10,000 ≈ 2.3–3.5 s. A real 4,110-image folder: list ≈ 1.1–1.4 s, read info ≈ 0.1 s.
- No listing method won (`listFiles`, `list`, NIO, `list` + `Os.stat`); MediaStore returned 0 files and was rejected.
- **Subfolder walk (same reading as the grid):** 507 folders / 98,429 files (owner's whole root, deepest level 3): 60.4 s, then 42.1 s. 61 folders / 1,804 files: 0.94 s, then 1.30 s. 1 folder / 4,110 files: 1.15 s, then 1.38 s. Roughly 0.4–0.6 ms per file across many folders.
- **Filter matching** over 4,110 files: about 3.5 ms on average.
- Thumbnails: decoded at 128 dp, Coil memory cache only; no visible problem on relaunch. The owner finds video thumbnails slower than File Manager+ but wants simplicity.
- Select all plus bulk tag in the owner's biggest folder is instant.
- Plan for milestone 10: listing cache in app-private storage, instant display, background refresh; possibly an index of folders that contain tag files; try R8 optimization.
- **Folder tile info (8d):** one `listFiles()` per visible folder tile, plus one `lastModified()` per media file when the folder has no good cover (hypothesis: about 1 s for 4,000 files, first appearance only). The owner tested it and accepts the speed; it runs two at a time off the main thread and is cached by the folder's modified time.
- **Nested-root walk:** the same cost as the subfolder scan (about 40 to 60 s for the owner's whole root); it lists folders and does two cheap `isFile` checks per folder.
- Nothing in the app writes except the `.tags.json` files, so storage wear is not a concern; thumbnails and folder info are memory only.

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
- Milestone 8 (built unless noted): filename search integrated in the filter field (substring match, `@name:` form); a hidden left sidebar opened by swiping right (roots list, link to settings); several roots with separate tag sets (no nesting, never the main storage root); a settings screen **as its own full screen** (contents still to come); folder tile images (`cover.jpg`, then the newest media).
- He answers a design with "defaults" or the numbers to change, and reports "all passed". He does not mind slow scans if they are reasonable, and keeps the folder preview after asking whether it wears storage (it does not: reading only), but wants a **toggle in the settings screen**.
- He handles `cover.jpg` edge cases himself but wants the app to **show** them (the pill) rather than hide them; he wanted the nested-root check to find and delete accidental sub-roots by hand.
- He liked making search fields extensible (`QUERY_FIELDS`) but plans no more. He wanted OR kept simple (no OR with `@`) and one clear syntax (no bare `@`).
- He accepted the sidebar swipe trade-off (small worry about unknown UX side effects). His tag data is real and backed up.

## 8. Preparing what is left of milestone 8

- **Stage 2 of multiple roots (deep scan when adding):** the building block exists (`findNestedRoots` in `RootCheck.kt`). The add flow is `FolderPicker` → `onChosen` → `addRoot` in `App` (the overlay picker and the first-run picker both call it). To insert the scan, `onChosen` would first show a progress dialog (like `RootCheckDialog`) and call `addRoot` only when nothing was found. Needs `MainActivity.kt` (`App`, `FolderPicker`), `Roots.kt`, `RootCheck.kt`. **Ask the owner option a or b first** (plan, sections 10 and 12.2).
- **Missing-root preference gap:** a small fix in `Roots.kt` and `App` (see known gaps).
- **Settings contents:** `SettingsScreen` in `Sidebar.kt` is the place; preferences go in `SharedPreferences("tagger")`. The folder preview toggle touches `FolderCounts.info` and `FolderTile` in `MainActivity.kt`, and the cache must be cleared when it changes. The pull distance is a private constant in `PullReload.kt` (`PULL_DISTANCE = 140.dp`).
- Milestones 9 and 10 preparations are unchanged (plan, sections 11 and 13).

## 9. Known gaps

- Filter field keeps focus after the keyboard is closed with Back until you change folder or open the viewer (offered fix not built).
- Video keeps playing when the app goes to the background; no auto-advance at video end.
- Temporary: the **Tags (debug)** tag manager (`TagDebug.kt`), **Sidebar (temporary)** and **Nested root check (temporary)** in the ⋮ menu, and the stats text in the ⋮ menu (listing timing, kept for milestone 10).
- The tag sheets' and the tag manager's "files per tag" counts describe the base folder only (so delete cannot say "N files affected"; a whole-root count is for milestone 9).
- **Missing-root preference gap (read from the code, not tested):** if the saved last-used root's folder is gone, `RootList.startRoot` falls back to another root but the `root` preference still points to the missing one, and `RootList.load` adds that value back into the list, so removing that missing root may not stick. Fix: when removing a root that equals the `root` preference, clear or reassign it.
- If every root is missing, the first-run picker shows (no Cancel) and stale entries cannot be removed from there; nothing handles the open root's folder disappearing while the app runs.
- GIF tiles blank briefly when returning from the viewer.
- First visit to a large folder shows plain "Loading..." text.
- No orphan banner, no missing-root recovery, no real tag manager (milestone 9).
- The grid's small ▶ on video tiles is still a text glyph.
- The scan holds all entries of the tree in memory, and the whole-root scan takes 42–60 s.
- Folder tile images: dates are read for folders without a good cover; a replaced `cover.jpg` needs a pull-down reload; folders with only subfolders show 📁.
- Viewer cosmetic: the image area may shift a little when the navigation bar toggles; the strip behind it may be dark gray instead of black (not reported as a problem).
- Sidebar swipe: the owner reported it works; details of the system Back gesture at the edge and of the breadcrumb row were not reported.
- The comment above `LaunchedEffect(activeQuery, subActive)` in `Browser` still says "After a folder or sort change..." (cosmetic).

# Tagger – Build Log and Code Context (after milestone 6)

*For the next Claude. Read together with "Tagger - Project Plan and Handoff.md". Only unresolved or still-useful information is here. The attached source files are the source of truth if they differ from this summary. Names of functions and parameters below come from the code written in this project; check them against the attached files before using them.*

## 1. Project setup

- Android Studio "Quail 3" 2026.1.3. Package `com.example.tagger`. Min SDK 30. Kotlin DSL. Empty Activity with Compose.
- Phone: OPPO CPH2711, Android 17. The owner tests on the **release** build variant (Build → Select Build Variant). It needs this inside `buildTypes { release { ... } }` of `build.gradle.kts (Module: app)`:
  `signingConfig = signingConfigs.getByName("debug")`
  **Android Studio resets the variant to debug when the project is reopened**; always ask which variant before judging speed.
- **Files (all in package `com.example.tagger`):**
  - `MainActivity.kt` — activity, data/sort, `App`, `Browser`, tiles, scrollbar, `Viewer`, player, icons. Large (well over 1,500 lines).
  - `TagStore.kt` — tag data model and JSON files (UI-free). Probably still contains the temporary `runTagSelfTest` function at the end (not confirmed after the owner's edits).
  - `TagRepo.kt` — the in-memory tag state and all tag changes (what the UI talks to).
  - `TagUi.kt` — all real tagging composables.
  - `TagDebug.kt` — **temporary** debug dialog (`TagDebugDialog`), still in the project and still called from `Browser` through a "Tags" button. It is currently the only UI for **renaming and deleting** tags.
- **Manifest:** `<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" />` above `<application`; on `.MainActivity`: `android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|uiMode"` (rotation keeps all state).
- **Dependencies (versions typed from memory, sync succeeded):**
  ```
  io.coil-kt.coil3:coil-compose:3.2.0
  io.coil-kt.coil3:coil-video:3.2.0
  io.coil-kt.coil3:coil-gif:3.2.0
  me.saket.telephoto:zoomable-image-coil3:0.16.0
  androidx.media3:media3-exoplayer:1.8.0
  androidx.media3:media3-ui:1.8.0
  ```
  JSON uses Android's built-in `org.json` (no Gradle plugin). Compose pieces used that may need opt-in annotations: `combinedClickable` (`@OptIn(ExperimentalFoundationApi)`), `FlowRow` (`@OptIn(ExperimentalLayoutApi)`).
- **SharedPreferences("tagger"):** `root` (root folder path), `sort:<folder path>` (value like `DATE|desc`). Old keys `sortKey` and `ascending` are unused leftovers.

## 2. Tag layer (new in milestones 5 and 6)

### TagStore.kt (pure storage, no UI)

- Constants: `TAGS_FILE = ".tags.json"`, `TAGS_BAK = ".tags.json.bak"`, `TAGS_TMP = ".tags.json.tmp"`, `TAGS_VERSION = 1`.
- Model (immutable):
  - `Tag(id: Int, name: String, deleted: Boolean = false)`
  - `TagCatalog(nextId: Int = 1, tags: List<Tag>)` with `active`, `byId(id)`, `byName(name)` (live tags only), `withNewTag(name): Pair<TagCatalog, Tag>` (no validation).
  - `RootFile(catalog, files: Map<String, List<Int>>)`, `FolderFile(names: Map<Int, String>, files: Map<String, List<Int>>)`.
  - `sealed class ReadResult<out T> { Missing, Loaded(value, fromBackup), Broken(message) }`.
- `object TagFiles`: `readRoot(dir)`, `readFolder(dir)`, `writeRoot(dir, RootFile): String?`, `writeFolder(dir, FolderFile): String?` (null = success, otherwise an error message). `writeFolder` with no tagged files **deletes** the folder's tag file and backup. Never use it for the root.
- Reading: main file, else backup, else `Broken`. File with `"version"` > 1 = Broken. `nextId` is forced to at least (highest id + 1). org.json is tolerant of missing fields.
- Writing (`writeSafely`): write `.tmp`, `fd.sync()`, re-read and parse it, copy current file to `.bak`, move temp over main (`ATOMIC_MOVE`, fallback plain `REPLACE_EXISTING`). Any failure deletes the temp and leaves the old file. Wrapped in **`keepFolderDate(dir) { ... }`**, which restores the folder's modified time afterwards with `setLastModified` (best effort; it worked in the owner's test, hypothesis that it holds everywhere). `writeSafely` = `keepFolderDate` around `writeSafelyInner`.
- The self-test passed twice on the phone's real storage, including odd filenames (`#`, `é`, `%`, quotes, `&`, `+`, `?`) as JSON keys.

### TagRepo.kt (one instance per root, created in `App`: `remember(rootPath) { TagRepo(File(rootPath!!)) }`, loaded with `LaunchedEffect(repo) { repo.load() }`)

- `fun validateTagName(name, catalog): String?` (top level): checks in this order: empty; any whitespace; contains `|`; starts with `-`; any code point not (letter/digit via `Character.isLetterOrDigit`, `_`, `.`, `'`, `-`); not equal to its lowercase; equals `untagged`; already exists. Returns a short message or null.
- Observable state (Compose `mutableStateOf`, read from screens): `catalog`, `status` (debug text), `lastSync` (debug text), `version` (Int that goes up on **every** change; screens subscribe by reading it, and `remember(repo.version, ...)` is the pattern used to recompute derived data).
- All changes run inside one `Mutex` (`lock.withLock`), file work in `Dispatchers.IO`, state updated back on the calling (main) context. Lambdas passed to `withLock` that use `return@withLock` need an explicit `: Unit` return type on the function.
- Private memory: `folderFiles: HashMap<folder path, Map<fileName, List<Int>>>` (root's own entries live here too), `folderNames` (the on-disk `id → name` copy per subfolder), `brokenFolders`, `rootBroken`.
- Loading: `load()`, `ensureLoaded(dir)` (only used by the debug dialog), and **`openFolder(dir, force)`**: reads the folder's file if not read (or `force`, used by Reload), then applies the sync rules (strip deleted ids, refresh the `names` copy, writing only when something changed; unknown ids are left alone and their stored names kept). `Browser` calls it from `LaunchedEffect(current)` and `LaunchedEffect(reload)`.
- Reading (all subscribe to `version`): `tagsOf(dir, fileName): List<Int>` (raw ids, may include deleted or unknown ones), `activeTagsOf(dir, fileName): List<Tag>` (live tags only), `tagCounts(dir): Map<Int, Int>` (files per tag id in the folder), `tagCountsFor(dir, fileNames): Map<Int, Int>` (for a subset), `isFolderBroken(dir)`.
- Changing (all `suspend`, return null on success or a message): `createTag(name)`, `renameTag(id, newName)`, `deleteTag(id)` (marks deleted, strips the root's own entries now, other folders on next open), `toggleTag(dir, fileName, tagId, only: Boolean? = null)` (`only = true` ensure present, `false` ensure absent, `null` flip), `setTagOnFiles(dir, fileNames, tagId, present)` (one save for the whole batch). Writes use `writeRoot` when `dir` is the root, otherwise `writeFolder` with names regenerated from the catalog (falling back to stored names for unknown ids).
- **Not yet built, needed for filtering:** a bulk accessor of "all files and their live tag ids in this folder" (the map is private; `tagsOf` per file works but is called per tile). Add one rather than looping `tagsOf` over thousands of files.

### TagUi.kt (all real tagging screens)

- `TagChip(name, onClick)`, `MixedTagChip(name, count, total, onClick)` (solid or dashed with `count/total`), `SuggestionPill(text, color, onClick)`, `Modifier.dragToToggle(onExpand, onCollapse)`, `DragHandle()`, `AllTagsChip(name, folderCount, targetCount, total, onClick)`, `AllTagsPanel(repo, dir, targetCounts, total, onTap)` (alphabetical FlowRow of every live tag).
- `TagSearch(repo, dir, excludeIds, resetKey, apply: suspend (tagId) -> String?)`: the typed field with suggestions (matches not in `excludeIds`, prefix first, then by folder count, max 12, shown in one scrolling row so the sheet height does not jump), a green `+ create "name"` pill when the name is new and valid, orange rule message when invalid, lowercase-only typing, Done key adds only an existing exact match. Shared by both sheets. It is **add-oriented**; the filter field in milestone 7 is a different component.
- `ViewerTagSheet(repo, dir, fileName, onClose)`: header with drag handle, "Tags (n)", **All tags/Fewer**, **Close**; collapsed shows removable chips, expanded shows `AllTagsPanel` (tap flips the tag on this file); `TagSearch` at the bottom; max height 55% of the screen; `imePadding()`.
- `SelectionBar(count, allSelected, canBetween, onClose, onBetween, onToggleAll)`: ✕, "N selected", Between, All/None.
- `SelectionTagSheet(repo, dir, names)`: "Tagging N files", **All tags/Fewer**, mixed chips (collapsed) or `AllTagsPanel` (expanded), message line, `TagSearch` (excluding tags that all selected files already have). Max height 33% of the screen, 60% when expanded; `imePadding()`.

## 3. MainActivity.kt code map (current)

**MainActivity**: `hasAccess` from `Environment.isExternalStorageManager()`, refreshed in `onResume`. `onCreate` calls `FolderCounts.clear()` (fresh start recounts folders). `setContent`: Coil `setSingletonImageLoaderFactory` (adds `VideoFrameDecoder.Factory()`, memory cache 25% of RAM), dark `MaterialTheme`, content inside `systemBarsPadding()`. No `enableEdgeToEdge()` call, but on Android 17 the window does **not** resize for the keyboard, which is why the sheets use `imePadding()`.

**Data**: `IMAGE_EXT`, `VIDEO_EXT`; `enum SortKey { NAME, DATE, SIZE, TYPE }`; `data class Entry(name, isDir, isVideo, ext, size, modified)` (name only, no folder); `Listing(entries, stats)`; `loadFolder(dir)` (one `listFiles()`, skips dot-names, keeps media files and directories); `sortEntries(list, key, asc)` (folders first; **folders sort by name for NAME, by their modified date for DATE, A–Z for SIZE/TYPE**; files by key with name tiebreak, reversed when descending); `readSort(prefs, path)`.

**App(hasAccess, onRequestAccess)**: shows `PermissionScreen`, `FolderPicker`, or the main branch with `repo`, `Browser`, the `Viewer` overlay (a `Box` over the still-composed Browser, not a nav route) and the root-change confirmation `AlertDialog` (`confirmRootChange` state; the picker opens only after confirming).

**Browser(root, prefs, repo, viewerOpen, onOpen, onChangeRoot)**:
- State: `current: File`, `listing`, `reload`, `sortMenu`, `sortVersion`, `gridState`, `positions` (saved scroll per folder), `pendingRestore`, `loading`, **`selecting` and `selected: Set<String>` both `remember(current)`** (clear when the folder changes), `showTagDebug` (temporary).
- `goTo(target, restore)`, folder-Back `BackHandler(enabled = !atRoot)`, **selection `BackHandler(enabled = selecting)` declared later so it wins** (later-declared handlers have priority; the viewer overlay is composed after Browser, so it wins over both).
- `sorted` (remembered from `listing`, key, asc) → `media = sorted.filter { !it.isDir }` (feeds viewer, Select all, Between) → `selectedNames` (selected names that exist in `media`, in grid order) → `selectedCount`, `allSelected`, helpers `toggleSelected(name)` and `selectBetween()` (fills from the first to last selected index in `media`).
- UI order: breadcrumb → status/debug text → `SelectionBar` (only while selecting) → temporary button Row (Root / Reload / Tags / Sort dropdown) → `TagDebugDialog` when `showTagDebug` → divider → `Box(weight 1f) { LazyVerticalGrid(...); FastScrollbar }` → `SelectionTagSheet` (only while selecting).
- Reload button: `FolderCounts.clear()`, sets `pendingRestore`, `reload++`.
- Grid items keyed by `it.name`, `contentType` 0 folder / 1 file. Folder tap ignored while selecting. File tile: tap toggles when selecting else opens `ViewerRequest(current, media, index)`; long-press starts selection (or toggles when already selecting). `tagCount = repo.activeTagsOf(current, e.name).size`.

**Tiles**: `FolderTile(dir, reloadKey, onClick)` (count via `produceState` keyed on `dir, reloadKey`; shows `FolderCounts.cached` immediately; 100 ms delay before counting if not cached). `object FolderCounts`: `ConcurrentHashMap` path → (mtime, count), `Semaphore(2)`, `cached`, `clear`, `count`. `MediaTile(file, isVideo, px, paused, tagCount, selecting, selected, onLongClick, onClick)`: Coil `AsyncImage` (size 128 dp, FILL, crop); videos wait 150 ms before loading; image not composed when `paused`; ▶ glyph (text) for videos bottom-left; 🏷 badge bottom-right; blue tint and check circle when selecting. Uses `combinedClickable`.

**FastScrollbar(state)**: custom `BoxScope` extension, fades after about 800 ms, drag uses `scrollToItem`.

**Viewer(req, repo, onClose)**: `HorizontalPager` (`beyondViewportPageCount = 1`, `key = item name`) inside a `Column`; the pager box has `weight(1f)` so the tag sheet shrinks it. System bars hidden via `WindowInsetsControllerCompat`, restored on dispose. Top bar (tap toggles) has back, name, **tag icon** (toggles `showTags`), "n / total". `playingIdx: Int?` shows `PlayerScreen` full-screen over everything. `ViewerRequest(dir, items: List<Entry>, start)`; **one folder only**. `ImagePage`, `VideoPage` (thumbnail at 1600, Fit, round play button drawn with `drawIcon(Ic.PLAY)` in a 36 dp Canvas with `.offset(x = 2.dp, y = 0.dp)`), `PlayerScreen` (new `ExoPlayer` per file, own controls, `loop` remembered and carried over), helpers `nextVideo`, `prevVideo`, `formatTime`.

**Icons** are drawn in Canvas: `enum Ic { PLAY, PAUSE, NEXT, PREV, LOOP, BACK, TAG, CLOSE }`, `DrawScope.drawIcon(kind, color)` (the `when` must be exhaustive, so a new `Ic` entry needs a branch), `IconBtn(kind, onClick, modifier, tint, enabled, boxSize = 48, iconSize = 24)`.

**Leftovers in the file:** the commented-out old `sortEntries`, old `FolderTile`, test-report button and dialog; `showTagDebug`/Tags button/`TagDebugDialog` call; the debug stats line.

## 4. Gotchas and fixes worth keeping

1. **Filenames with `#` crashed the viewer** (Telephoto cut the path at `#`). Always give Coil/Telephoto `Uri.fromFile(file)` in the viewer. Grid passes a `File` and is fine. `%`, `?`, `&`, `+` in media names were never tested in the viewer.
2. **GIF animation in the grid is automatic** (`coil-gif` registers its decoder). Do not "fix" it; the owner wants animated tiles.
3. **Viewer GIF speed:** tiles pause while the viewer is open (`paused`); in `ImagePage` only the active page uses `AnimatedImageDecoder.Factory()`, neighbors use `BitmapFactoryDecoder.Factory()`.
4. **Coil memory cache froze GIFs** because the key ignored the decoder; fixed with `memoryCacheKey("anim:…"/"still:…")`. Side effect: every image loads twice (neighbor, then active). Harmless; revisit in milestone 9.
5. **Rotation** reset the app until the manifest `configChanges` line was added. Process death still restarts at root (accepted).
6. **Debug builds are janky**; judge speed only on release. (A "slow" report in this chat turned out to be a debug build.)
7. Sort change jumping to the middle was fixed by always scrolling to the top after sort or folder change (`LaunchedEffect(sorted, loading)`).
8. Video frame decoding cannot be cancelled; the 150 ms delay in `MediaTile` is the mitigation.
9. **Keyboard and sheets (Android 17):** without `imePadding()` the sheet stayed behind the keyboard.
10. **Folder counts recomputed on every scroll** until the `FolderCounts` cache was added (tiles leaving the lazy grid lose `produceState`). Reload must clear the cache **and** `FolderTile` must be keyed on `reload`, or visible tiles keep stale numbers.
11. **Folder dates move when tag files are written**; `keepFolderDate` compensates (best effort).
12. A `when` over an enum used as a statement must be exhaustive; `lock.withLock { ... return@withLock ... }` needs an explicit `Unit`/`String?` type on the enclosing function.

## 5. Measurements (for the performance pass)

- Listing cost is about 0.3 ms per file on this phone; cold and warm runs similar. 2,000 files ≈ 0.3–0.7 s; 4,000 ≈ 1.2–1.4 s; 10,000 ≈ 2.3–3.5 s. A real 4,110-image folder: list ≈ 1.2–1.4 s, read info ≈ 0.1 s.
- No listing method won (`listFiles`, `list`, NIO, `list` + `Os.stat`); MediaStore returned 0 files and was rejected.
- Plan: listing cache in app-private storage, instant display, background refresh (milestone 9). The 2,000-file "instant" requirement is not met on a first visit; the owner accepted this for now.
- Thumbnails: decoded at 128 dp, Coil memory cache only; no visible problem on relaunch. The owner finds video thumbnails slower than File Manager+ but wants simplicity.
- Select all plus bulk tag in the owner's biggest folder is instant.

## 6. Owner preferences and decisions made so far

- Only folders, images, videos shown; dot-names hidden.
- Sort per folder; default Name ascending; new folders do not inherit; app always opens at root. Folders sort by date too (size and type keep folders A–Z).
- Wants a scrollbar (built), animated GIF tiles, **icons not text** for player controls, rotation that keeps state, filenames with `#` and other characters working, and **never having to rename files**.
- Tag names: any-script letters allowed; strict rules with messages, **no autocorrect except lowercase**; tags created only with the green button. Wants an imageboard-like query line later.
- Selection: Between = first-to-last selected; folders cannot be selected; stay in selection mode at 0 selected.
- Root change must ask and warn first (built).
- Tagging UI as built is accepted; at most theme-level visual tweaks later. Top button-row layout problems are a "later problem".
- Prefers fixing issues one stage at a time and honest "hypothesis" labels; likes to know "standard practice".
- All tests of milestones 5 and 6, the folder-sort change and the play-button fix passed. Owner's stated worry: edge cases later, especially around folder dates.

## 7. Preparing milestone 7 (filtering)

Facts that matter (see also section 12 of the plan):
- `Browser.media` is the list that should become the **filtered** list; the viewer, Select all and Between already read from it.
- Filter state belongs in `Browser` (above `current`), session-only. The status line should become "N of M shown".
- Tag ids for a file: `repo.tagsOf(dir, name)` filtered by `repo.catalog.byId(id)?.deleted == false`; a folder-wide bulk accessor does not exist yet (add one to `TagRepo`).
- Query evaluation must be a pure in-memory function; precompute live tag-id sets per file and recompute only when `repo.version`, the listing or the query changes.
- Because tag names cannot contain space, `|` or a leading `-`, the parser needs no escaping. `untagged` means no live tags. Open parser question: whether `-name` may appear inside an OR group (`a|-b`).
- **Include subfolders** needs entries that know their folder: `Entry` has no folder, grid keys and selection use `name`, `ViewerRequest` has one `dir`, and `repo` tag calls take a `dir` plus file names. Plan this change before coding it.
- Subfolder tag files can be read on demand with `TagFiles.readFolder(dir)`; remember folder files hold ids that must be checked against the root catalog (deleted ids are stripped only when a folder is opened).
- Suggestion data for autocomplete: `repo.tagCounts(dir)` gives per-folder counts; `SuggestionPill` can be reused for the dropdown items.

## 8. Known gaps

- Video keeps playing when the app goes to the background; no auto-advance at video end.
- Debug stats line, temporary Root/Reload/Tags/Sort buttons (Sort wraps its text), the debug dialog and commented-out code remain until the three-dot menu and the tag manager exist.
- GIF tiles blank briefly when returning from the viewer.
- First visit to a large folder shows plain "Loading..." text.
- No orphan banner, no missing-root recovery, no UI for rename/delete except the debug dialog (milestone 8).
- The grid's small ▶ on video tiles is still a text glyph (the viewer's play button is drawn and centered).

# Tagger – Build Log and Code Context (after milestone 4)

*For the next Claude. Read together with "Tagger - Project Plan and Handoff.md". Only unresolved or still-useful information is here. The attached `MainActivity.kt` is the source of truth if it differs from this summary.*

## 1. Project setup

- Android Studio "Quail 3" 2026.1.3. Package `com.example.tagger`. Min SDK 30. Kotlin DSL. Empty Activity with Compose.
- Phone: OPPO CPH2711, Android 17. Owner tests on the **release** build variant (Build → Select Build Variant), which needs this inside `buildTypes { release { ... } }` of `build.gradle.kts (Module: app)`:
  `signingConfig = signingConfigs.getByName("debug")`
- **Everything is in one file, `MainActivity.kt`** (about 1,000 lines). No other Kotlin files yet. Consider splitting once tag storage is added (ask the owner first; new files are easy to explain: right-click package → New → Kotlin Class/File).
- **Manifest:**
  - `<uses-permission android:name="android.permission.MANAGE_EXTERNAL_STORAGE" />` above `<application`.
  - On `.MainActivity`: `android:configChanges="orientation|screenSize|smallestScreenSize|screenLayout|keyboardHidden|uiMode"` (makes rotation keep all state).
- **Dependencies (versions typed from memory, sync succeeded):**
  ```
  io.coil-kt.coil3:coil-compose:3.2.0
  io.coil-kt.coil3:coil-video:3.2.0
  io.coil-kt.coil3:coil-gif:3.2.0
  me.saket.telephoto:zoomable-image-coil3:0.16.0
  androidx.media3:media3-exoplayer:1.8.0
  androidx.media3:media3-ui:1.8.0
  ```
- Storage of settings: `SharedPreferences("tagger")`. Keys: `root` (root folder path), `sort:<folder path>` (value like `DATE|desc`). Old keys `sortKey` and `ascending` from milestone 2 are unused leftovers.

## 2. Code map (all in MainActivity.kt)

**MainActivity**: `hasAccess` state from `Environment.isExternalStorageManager()`, refreshed in `onResume`. In `setContent`: `setSingletonImageLoaderFactory` (adds `VideoFrameDecoder.Factory()`, memory cache 25% of RAM), dark `MaterialTheme`, content inside `systemBarsPadding()`. `openAllFilesSettings()` opens `ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION` with fallback to the general screen.

**Data**
- `IMAGE_EXT`, `VIDEO_EXT` sets (lists in the plan doc, section 4).
- `enum SortKey { NAME, DATE, SIZE, TYPE }` with `label`.
- `data class Entry(name, isDir, isVideo, ext, size, modified)`; `data class Listing(entries, stats)`.
- `loadFolder(dir)`: one `dir.listFiles()`, skips names starting with `.`, keeps image and video files plus directories (calls `isDirectory` only when the extension is not media), reads `length()` and `lastModified()`. Returns timing text for the debug stats line.
- `sortEntries(list, key, asc)`: folders first (name A–Z, reversed only for NAME descending), files by key with name as tiebreaker, reversed for descending. Sorting is in memory and instant.
- `readSort(prefs, path)`: returns `Pair<SortKey, Boolean>`; default `NAME to true`.

**Composables**
- `App(hasAccess, onRequestAccess)`: shows `PermissionScreen`, `FolderPicker` (in-app picker using plain `File` paths, starts at the storage root) or `Browser`. Holds `viewer: ViewerRequest?`; the viewer is an **overlay `Box` over the still-composed Browser**, not a navigation route. Passes `viewerOpen = viewer != null` to Browser.
- `Browser(root, prefs, viewerOpen, onOpen, onChangeRoot)`:
  - State: `current: File`, `listing`, `reload`, `sortMenu`, `sortVersion`, `gridState`, `positions: HashMap<String, IntArray>` (saved scroll per folder, memory only), `pendingRestore`, `loading`.
  - `goTo(target, restore)` saves the current folder's `[firstVisibleItemIndex, firstVisibleItemScrollOffset]`; `restore=true` (Back, breadcrumb) sets `pendingRestore` from `positions[target.path]`; `false` (entering) clears it.
  - `BackHandler(enabled = !atRoot) { goTo(parent, true) }`. At root, Back closes the app.
  - `LaunchedEffect(current, reload)` loads on `Dispatchers.IO` and flips `loading`.
  - `sorted = remember(listing, sortKey, ascending) { sortEntries(...) }`; `media = sorted.filter { !it.isDir }` feeds the viewer.
  - `LaunchedEffect(sorted, loading)`: when not loading, restore `pendingRestore` via `gridState.scrollToItem(i, offset)` or else `scrollToItem(0)`. (This is why sort change jumps to the top. Reload sets `pendingRestore` first to keep position.)
  - UI order: breadcrumb row (horizontally scrollable, auto-scrolled to end) → status text → buttons Root / Reload / Sort (dropdown with checkmarks, then Ascending/Descending) → divider → `Box(weight 1f) { LazyVerticalGrid(Adaptive(110.dp), items keyed by name, contentType 0 folder / 1 file); FastScrollbar(gridState) }`.
  - `thumbPx = 128.dp` in px.
- `FolderTile(dir, onClick)`: icon 📁, name, item count from `produceState` running `dir.list()` on IO (counts non-hidden entries, approximate).
- `MediaTile(file, isVideo, px, paused, onClick)`: Coil `AsyncImage` with `ImageRequest(data = file, size = px, scale FILL)`, crop. **Videos wait 150 ms (`delay`) before loading** so fast flings do not queue decodes. Image is not composed when `paused` (set for gif/webp while the viewer is open). Videos get a ▶ glyph bottom-left.
- `FastScrollbar(state)`: custom `BoxScope` extension; thumb shows while scrolling or dragging, fades after about 800 ms, drag uses `scrollToItem`.
- `ViewerRequest(dir, items: List<Entry>, start)`.
- `Viewer(req, onClose)`: `HorizontalPager` (`beyondViewportPageCount = 1`, `key = item name`). Hides system bars via `WindowInsetsControllerCompat` (transient on swipe), restores on dispose. `showBars` toggled by tapping any page; top bar = `IconBtn(Ic.BACK)`, name, "n / total". `playingIdx: Int?` selects the page shown in `PlayerScreen`. BackHandler closes the player first, then the viewer.
- `ImagePage(file, ext, active, onTap)`: **see gotchas**. Uses `ZoomableAsyncImage`.
- `VideoPage(file, onTap, onPlay)`: Coil thumbnail at size 1600, Fit, round play button.
- `PlayerScreen(file, hasPrev, hasNext, onPrev, onNext, onClose)`: new `ExoPlayer` per file (`remember(file)`, released on dispose), `PlayerView` with `useController = false` inside `AndroidView` (`update = { it.player = player }`). Own controls: `Slider` seek bar with scrub state, time text, icon row loop / prev / play-pause / next. `loop` is `remember`ed in PlayerScreen so it carries to the next video. Prev/next set `playingIdx` and call `pager.scrollToPage`. A full-screen `detectTapGestures {}` swallows taps so they do not reach the viewer below.
- Icons are **drawn in Canvas** (no icon library): `enum Ic { PLAY, PAUSE, NEXT, PREV, LOOP, BACK }`, `DrawScope.drawIcon(kind, color)`, `IconBtn(kind, onClick, modifier, tint, enabled, boxSize = 48, iconSize = 24)`. Helpers `nextVideo(items, from)` and `prevVideo(items, from)` return the next or previous index where `isVideo`, or null. `formatTime(ms)`.

## 3. Gotchas and fixes worth keeping

1. **Filenames with `#` crashed the viewer.** Telephoto turned the path string into a URL and cut it at `#` (`FileNotFoundException`). **Fix: always give Coil/Telephoto `Uri.fromFile(file)` in the viewer, never a raw path or string.** The grid passes a `File` and is fine. ExoPlayer already uses `Uri.fromFile`. Other odd characters (`%`, `?`, `&`, `+`) were not tested; the owner may want to test them.
2. **GIF animation in the grid is automatic**: `coil-gif` on the classpath registers its decoder everywhere. Do not "fix" this; the owner wants animated tiles.
3. **Viewer GIF speed:** many GIFs animating at once (the grid kept animating under the viewer, plus preloaded neighbors) made the viewer play ~3x slow. Fix: tiles pause while the viewer is open (`paused`), and in `ImagePage` only the active page uses `AnimatedImageDecoder.Factory()`; neighbors use `BitmapFactoryDecoder.Factory()` (still frame).
4. **Coil memory cache froze GIFs** because the cache key ignored the decoder. Fix: `memoryCacheKey(if (active) "anim:${file.path}" else "still:${file.path}")`. Current `ImagePage` request:
   ```kotlin
   val request = remember(file, active) {
       ImageRequest.Builder(ctx).data(Uri.fromFile(file)).apply {
           memoryCacheKey(if (active) "anim:${file.path}" else "still:${file.path}")
           if (ext == "gif" || ext == "webp") {
               decoderFactory(if (active) AnimatedImageDecoder.Factory() else BitmapFactoryDecoder.Factory())
           }
       }.build()
   }
   ```
   Side effect: every image gets two cache keys (loads twice, as neighbor then as active). Harmless; revisit in milestone 9.
5. **Rotation** originally reset to the root because the activity was rebuilt; fixed by the manifest `configChanges` line. Process death still restarts at root (accepted).
6. **Debug builds are janky for Compose scrolling**; judge speed only on release.
7. Sort change jumping to the middle was Compose keeping the previously visible item on screen; fixed by always scrolling to the top after sort or folder change.
8. Video frame loading cannot be cancelled mid-decode; the 150 ms delay in `MediaTile` is the mitigation. If it matters later, limit concurrent video decodes.

## 4. Measurements (for the performance pass)

- Listing cost is about 0.3 ms per file on this phone; cold and warm runs are similar. 2,000 files ≈ 0.3–0.7 s; 4,000 ≈ 1.2–1.4 s; 10,000 ≈ 2.3–3.5 s. 4,110-image real folder: list ≈ 1.2–1.4 s, read info ≈ 0.1 s.
- Method comparison (`listFiles`, `list`, NIO stream, `list` + `Os.stat`): no meaningful winner; NIO + attributes slowest. MediaStore: returned 0 files, rejected.
- Plan: listing cache in app-private storage, show instantly, background refresh (milestone 9). The 2,000-file "instant" requirement is not met on a first visit; the owner knows and accepted this for now ("fast enough, but I don't know after we add features").
- Thumbnails: decoded at 128 dp, Coil memory cache only. No visible problem on relaunch, so the disk cache is not urgent.
- The owner thinks video thumbnails are noticeably slower than File Manager+ but wants simplicity unless it starts to bother them.

## 5. Owner preferences and decisions made in this chat

- Only folders, images, videos shown; dot-names hidden.
- Sort is **per folder**, remembered by path; default Name ascending; new folders do not inherit; app always opens at root.
- Folder item count may be made exact whenever convenient.
- Sort change and folder entry go to top; going up restores position.
- Wants a scrollbar (built, approved).
- Wants to keep animated GIF tiles; accepts slow animation in crowded folders; the viewer must be normal speed (done).
- Wants **icons, not text**, for player controls; previous/next in the player; loop. Prev/next skip to videos only (Claude's choice, not objected to).
- Wants rotation to keep state (done).
- Hashtags (and other characters) in filenames must work; the app must never require renaming files.
- Prefers fixing issues one stage at a time; wants honest "hypothesis" labels.
- All milestone 4 tests passed: viewer, zoom (best-in-class per owner), huge images, GIF animation, swipe order after sorting, bars and back, rotation, video controls.

## 6. Preparing milestone 5 (tag storage layer)

Facts that matter for the design:
- `Entry.name` is the key used for grid items and viewer pages; tags are keyed by filename too, so they line up.
- `loadFolder` already hides every dot-name, so `.tags.json` and a backup such as `.tags.json.bak` (suggested name, not yet decided) need no extra filtering. Hidden files are skipped before extension checks.
- `Browser.current` and `rootFile` already exist; the root `.tags.json` lives in the folder stored under prefs key `root`. If the owner changes the root, decide how that interacts with an existing root file.
- JSON: Android has `org.json` built in, which avoids adding a Gradle plugin (suggestion, not decided; kotlinx.serialization is the alternative and needs a plugin).
- Safe save: write temp file in the same folder, copy old to backup, rename temp into place; handle failure without losing the old file.
- Load tag data off the main thread (`Dispatchers.IO`) when a folder opens, alongside `loadFolder`, so the grid does not wait. Tag files are small; one read per folder.
- Keep the storage layer UI-free and testable on its own; a tiny temporary debug screen or button for creating a tag and tagging a file is a good way for the owner to verify it before milestone 6 (remove it afterwards).
- Viewer integration will need: a tag button in the top bar, a bottom sheet that shrinks the pager area, and `ViewerRequest` possibly carrying tag state. The Viewer is an overlay inside `App`, so tag state should live above both Browser and Viewer.

Open questions for the owner: non-English letters in tag names (needed for validation); behavior when a folder references an unknown tag ID.

## 7. Known gaps

- Video keeps playing when the app goes to the background; no auto-advance at video end.
- Debug stats line and temporary Root / Reload / Sort buttons remain until the three-dot menu is built.
- GIF tiles blank briefly when returning from the viewer.
- First visit to a large folder shows plain "Loading..." text.

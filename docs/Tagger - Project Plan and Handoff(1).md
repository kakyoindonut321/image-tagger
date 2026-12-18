# Tagger – Project Plan and Handoff

*Updated December 18, 2026, after milestones 1 to 6 were built and tested on the owner's phone. App name is not decided; "Tagger" is a placeholder.*

*Companion file: **"Tagger - Build Log and Code Context.md"** holds the code map, the exact APIs of the tag layer, measurements and gotchas. Read both. **Next job: milestone 7 (filtering).** Section 12 is the briefing for it.*

## 1. How to use this document (read first)

You are a new Claude instance. Your job is to guide the owner through building this Android app, step by step. You write the code; the owner makes the decisions.

Rules of engagement:

- **The owner decides, you build.** Ask before making any choice that is not already settled below. Settled decisions are in sections 3 to 9; do not reopen them unless they cause a real problem, and say so if they do.
- **The owner does not know Kotlin or native Android.** They know Flutter. Explain decisions in plain terms and give exact, copy-pasteable steps. Never assume Android Studio knowledge.
- **Build in small milestones and stages** (section 11). After each stage the owner runs the app on their phone and reports back before you continue. **When something breaks, fix it stage by stage**, one problem at a time.
- **Do not write the whole app at once.**
- If something here conflicts with what the owner tells you now, the owner wins; note the change.
- **At the start of the new chat, ask the owner to attach the current source files** (list in section 14). The code is the source of truth; the companion file only summarizes it. Do not rewrite code from memory of the summary.
- **Be honest about uncertainty.** The owner values it. Say "this is a hypothesis" when it is one. Library versions and API names are often from memory; ask for the build error if a build fails.
- **Edit format that works for this owner:**
  - Numbered steps, a short "Test it" list, then "What I need back".
  - For **new files**: give the whole file to paste.
  - For **changes inside a big function**: give the **whole replacement function**, or a **find-and-replace with a unique searchable line** ("press Ctrl+F, search for `FastScrollbar(gridState)`") plus a **before/after snippet that includes the lines around it**. Never describe a location only structurally ("the last thing inside the Column after the Box"). That wording confused the owner badly ("insanely confusing") and cost a round trip.
  - Prefer replacing whole files for the small files (`TagUi.kt`, `TagRepo.kt`, `TagStore.kt`) over patching them.
- **The owner tests on the release build variant.** Debug builds of Compose scroll jankily and are misleading for speed. **Android Studio silently switches the variant back to debug when the project is reopened**, which caused a false "it is slow" report. Remind the owner to check Build → Select Build Variant before judging speed.
- **For crashes, ask for the Logcat output:** filter `package:mine level:error`, reproduce, and copy the `FATAL EXCEPTION` block plus the lines under it.
- **The owner asks "what is standard practice?" for unfamiliar topics.** Answer with the usual practice, say what costs what, and recommend one option.

## 2. What the app is

A personal Android app for tagging images and videos, in the form of a very fast, read-only file manager.

- The owner browses folders and media like a file manager.
- They create their own tags (for example `blue_sky`, `family`, `brother`, `with_animal`, `trees`, `house`, `friend`, `emily_friend`, `basketball`).
- They apply tags to one or many files, from a viewer or from a multi-select in the folder grid. **(Built.)**
- Later they filter a folder by tags (`friend tree`, `-family`, `friend|family`) and can still sort the filtered result. **(Next.)**
- Tags are stored in small data files inside the folders, never inside the media files. Uninstalling or wiping the app loses nothing.
- One person, one phone: **OPPO CPH2711, Android 17**. Sideloaded, never published.

## 3. Platform decisions (settled)

- **Fully native: Kotlin with Jetpack Compose.**
- **Permission: All files access (`MANAGE_EXTERNAL_STORAGE`)**, not SAF. Verified on the phone.
- **Root folder:** the owner picks one folder (in-app picker, plain paths) and navigates inside it; the app never goes above it and always reopens at the root. **Changing the root asks for confirmation first** (a warning dialog; built). A new root without a `.tags.json` simply starts with an empty tag list and creates the file when the first tag is made.
- **Read-only for media:** the app never modifies, moves, renames or deletes media. The only files it writes are its own `.tags.json` files (plus their `.bak`/`.tmp`).
- **Libraries:** Coil 3 (thumbnails, GIF and video-frame add-ons), Telephoto (zoom), Media3 ExoPlayer (video). MediaStore was tested and permanently rejected.

## 4. Browsing behavior (settled; ✅ = built)

- ✅ Folders and files appear **in the same grid**, folders first.
- ✅ **Only folders, images and videos are shown.** Any name starting with a dot is hidden (covers `.tags.json`, `.tags.json.bak`, `.tags.json.tmp`).
- ✅ Folder tiles: icon, name, item count. The count is **approximate** (every non-hidden item, including hidden-type files). Counts are cached in memory per run, rechecked by folder modified time, cleared by Reload and on each fresh app start.
- ✅ **Media types:** jpg, jpeg, jfif, png, gif, webp, heic, heif, bmp, avif; mp4, mkv, webm, mov, 3gp, avi, m4v.
- ✅ **Sort options:** name, date modified (filesystem), size, type; ascending and descending. No EXIF dates. Per-folder, remembered by path; default Name ascending.
- ✅ **Folders are sorted too (decided this chat):** by name (asc/desc) when sorting by name; by the **folder's own modified date** when sorting by date; **always A–Z for size and type** (a folder has no real size; computing it is too slow). Folders always stay clumped above the files.
- ✅ Sort change scrolls to top; entering a folder starts at top; going up restores the position (memory only); Reload keeps position.
- ✅ Breadcrumb, custom fast scrollbar, animated GIF/WebP tiles (paused while viewer is open), video tiles with a ▶ mark.
- ✅ **Tag badge** on file tiles (bottom-right, 🏷 plus the number of live tags). Folders get no badge.
- ✅ **Selection mode:** long-press a file to start; tap selects/unselects; folder taps are ignored while selecting. Top bar: ✕, "N selected", **Between**, **All/None**. Between selects everything from the first to the last selected file in grid order (needs 2+ selected). Selection survives sort, scroll, Reload and rotation; clears when leaving the folder; Back or ✕ leaves selection mode. Staying in selection mode with 0 selected is intended.
- **Filter is session-only:** stays while navigating between folders but resets when the app is closed. (Not built.)
- **Temporary UI (still in the app):** the top row has plain Root / Reload / **Tags** (debug) / Sort buttons plus a debug stats line. The Sort button text wraps ("So/rt"); the owner knows and does not care yet. The planned three-dot menu (sort, include subfolders, select all, tag manager, settings) replaces them later.

## 5. Tag rules and search

### Tag names (settled; ✅ enforced in code by `validateTagName`)

- **Lowercase only.** The input field lowercases as you type. **Nothing else is auto-corrected:** a name that breaks a rule is rejected with a short message, and the owner fixes it. (The owner explicitly does not want helpful rewriting, for example no space→underscore conversion.)
- Allowed: letters and digits **in any script** (Chinese etc. cost nothing), plus `_`, `.`, `'`, and `-` (never first).
- Not allowed: whitespace, `|`, a leading `-`, any other punctuation, the reserved word `untagged`, duplicates.
- **Why no escaping is needed:** the query only uses space, `|` and a leading `-` as syntax, and tag names can never contain them, so the parser never has to guess. (Imageboards escape because their names can contain those characters.)
- **Creating a tag is deliberate:** the green `+ create "name"` button only. The keyboard's Done key adds an existing tag but never creates one (owner decision, to avoid accidental tags).
- No colors or grouping for now.

### Search syntax (settled; **not built, milestone 7**)

- Space means AND: `friend tree`. `-family` means exclude. `friend|family` means OR.
- Combined: `friend|family tree -brother` = (friend or family) and tree, and not brother.
- `untagged` = no live tags at all.
- **Scope:** current folder only by default; an **include subfolders** option extends it, reading each subfolder's tag file on demand and streaming results.
- **Autocomplete** like imageboard sites: dropdown with the file count per tag in this folder. `-fam` still suggests `family`. Known words become chips; unknown words show in a warning color.
- The owner wants the filter to **look like imageboard search** (plain typed text with spaces), not a conventional chip-picker UI.

### Applying tags (✅ built)

- ✅ **Viewer tag sheet** and ✅ **selection tag sheet**, both with: chips of current tags, a search field with suggestions (existing tags not already fully applied, with per-folder file counts), the green create button, and an **All tags panel** (button "All tags"/"Fewer", or swipe the header up/down) listing every tag alphabetically with folder counts and state marks.
- ✅ **Mixed state (like Word's bold):** solid = all targeted files have the tag, dashed `x/total` = some, plain = none. Tapping solid removes from all; tapping dashed or plain adds to all.
- ✅ Bulk apply writes the folder's tag file **once** per batch (select all + apply is instant in the owner's biggest folder).
- The owner rejected "suggested tags" logic. Tag search plus the All tags panel replaced it.
- The owner is **now comfortable with the current tagging UI** and withdrew an earlier wish for a redesign (an overhaul would be expensive). They may ask for **theme-level visual tweaks** later (colors, shapes), not a flow change.

## 6. Data storage (✅ built; format version 1)

Tag data lives in files next to the media. The cache (section 8) is separate and disposable.

- **Root `.tags.json`** (in the chosen root folder): master tag list plus that folder's own file entries.
- **Folder `.tags.json`** (any folder with tagged files): tag IDs per filename plus a small `id → name` copy. A folder with no tagged files has **no** file (it is deleted, with its backup).
- Tags are tied to **filenames**. Renaming or moving a file outside the app orphans its tags; no re-matching. The app should **warn** about orphans with a small banner (milestone 8).

Format:

```json
{ "version": 1, "nextId": 31,
  "tags": [ { "id": 12, "name": "friend" }, { "id": 9, "name": "old_name", "deleted": true } ],
  "files": { "alex.jpg": [12, 15] } }
```
Subfolder: `{ "version": 1, "names": { "12": "friend" }, "files": { "bob.jpg": [12] } }`

### Sync rules (✅ implemented in `TagRepo.openFolder`; tested through a temporary debug rename/delete)

- **Rename:** only the root changes; a folder's `names` copy refreshes next time that folder is opened.
- **Delete:** the root keeps the ID with `"deleted": true` (IDs are never reused; the list of deleted entries only grows, which the owner has seen and accepts; a "purge" action could be added in milestone 8). The root's own entries are cleaned immediately; every other folder is cleaned when opened.
- **Unknown IDs** (a folder references an ID absent from the root): left untouched, their stored names kept; counted in the debug text only. **Behavior still undecided** (section 10).
- **Safe saving (✅):** write `.tags.json.tmp`, force to disk, re-read and parse it, copy the old file to `.tags.json.bak`, move the temp over the real file (atomic move, with a plain-replace fallback). A damaged main file falls back to the backup; **both damaged or a file from a newer version = "Broken": saving is switched off for that file and nothing is overwritten.**
- **Folder date kept (✅, best effort):** saving tag files changes a folder's own modified date, which would make folders jump when sorting by date. The writer remembers the date and restores it with `setLastModified`. It worked in the owner's test; the owner worries about edge cases. If folders ever jump after tagging, this is the place to look.
- **Known risk (milestone 8):** if the root file is lost while folder files remain, new tag IDs would start at 1 again and could clash with IDs in those folders. Planned fix: detect a missing root, show the names found in folder copies, offer to rebuild the root, set `nextId` to the highest ID seen plus one.

## 7. Viewer (settled; ✅ = built)

- ✅ Full focus: black, system bars hidden (swipe from the edge shows them briefly). One tap toggles a thin top bar (back icon, file name, tag icon, "3 / 120").
- ✅ **Tag button and sheet:** the sheet sits under the image and **shrinks the image** rather than covering it; it rises above the keyboard (`imePadding`).
- ✅ Swipe left/right through the current list as sorted; neighbors preloaded. Zoom (pinch, double tap, pan, huge images by region; "flawless" per the owner). GIF/animated WebP animate at normal speed on the visible page only.
- ✅ **Videos:** the viewer shows a thumbnail with a round play button (drawn in Canvas, nudged 2 dp right to look centered; the owner can tune the `offset` values). Play opens a playback-only screen with icon controls (loop, previous, play/pause, next, seek bar). Previous/next jump to the previous/next **video**. Videos can be tagged from the thumbnail view and from selection mode.
- ✅ Rotation keeps everything (activity handles configuration changes itself).
- Back order: player → tag sheet → viewer.

## 8. Performance requirements and findings (core goal)

The app must be **incredibly optimized**; the benchmark is **File Manager+**. A folder of **2,000 files must feel instant** (hard minimum); typical worst case about 4,000; extreme about 10,000.

Measured (phone): reading a directory costs about **0.25–0.35 ms per file**; no method is faster. 4,110 files ≈ 1.2–1.4 s; 10,000 ≈ 2.3–3.5 s. **So "instant at 2,000 files" is not met on the first visit of a folder.** The owner knows and accepted this for now.

**Chosen strategy (milestone 9):** cache each folder's listing in app-private storage, show it immediately, refresh in the background, update only on change. Also evaluate a disk thumbnail cache, tag-count and subfolder-search caches. Test explicitly with 2,000, 4,000 and 10,000 files (offer a generator of real decodable images). The cache is disposable; tag files remain the only source of truth.

Done so far: only on-screen tiles are rendered with stable keys; thumbnails decoded at tile size with a 25% memory cache; folder counts cached; tag saves are batched; select-all and bulk tag are instant at the owner's largest folder. **Filtering must stay instant too** (see section 12).

## 9. UI design summary

Dark theme only. Old mockups: https://claude.ai/artifact/MHnwkjKGuv4Qituo3w7gXh (drawn before the viewer became full-focus; a new chat may not be able to open it). They are a loose guide only; the real screens now exist.

- **Folder screen target:** top bar with folder name and breadcrumb, sort and three-dot buttons; a **filter bar** with autocomplete dropdown and chips; a status line like "126 of 1,842 shown · name A-Z"; the grid.
- **Not designed yet, left to you:** tag manager (create/rename/delete with file counts, in settings), first-run screen, settings, orphan warning banner, "root file missing" recovery notice, filter bar.

## 10. Not decided yet

- App name and icon.
- Behavior for **unknown tag IDs** in a folder file (for example an old root was restored): suggestion is to ask the owner whether to import them. Decide at milestone 8 at the latest.
- Whether to make folder item counts exact (owner said do what is best).
- **Milestone 7 questions** (ask before building; section 12): what happens to folder tiles while a filter is active, whether `-` may be used inside an OR group, how the include-subfolders results are shown, and where the include-subfolders switch lives until the three-dot menu exists.

Settled since the original plan: Coil/Telephoto/Media3, per-folder sort, hiding non-media files, folder sorting rule, tag-name rule (any-script letters), no autocorrect, create-by-button only, root-change warning, between/all selection behavior, all tagging UI as built.

## 11. Build order and status

1. ✅ Base app (permission, root picker, fast listing, timing).
2. ✅ Grid with thumbnails, sort options, per-folder remembered sort, fast scrollbar.
3. ✅ Navigation: enter folders, breadcrumb, back, scroll restore.
4. ✅ Viewer: full focus, zoom, swipe, huge images, GIFs, video thumbnail + playback screen.
5. ✅ **Tag storage layer** (files, safe saving, repo, per-folder sync, rename/delete logic).
6. ✅ **Applying tags:** tile badges, viewer tag sheet, selection mode with Between/All, selection tag sheet with mixed state, All tags panel.
7. ⬜ **Filtering** ← **next.** Query parser, autocomplete, session-only filter, include subfolders with streamed results.
8. ⬜ **Tag manager and integrity.** Real rename/delete screens with file counts, orphan warning banner, missing-root recovery, unknown-ID decision, optional purge of deleted tags.
9. ⬜ **Performance pass.** Listing cache with background refresh, thumbnail and tag-count caches, stress tests at 2,000, 4,000, 10,000 files.

Also pending: a **cleanup pass** and the **three-dot menu** (see sections 12 and 13).

## 12. Milestone 7 briefing (filtering)

Facts from the code that matter (details in the companion file):

- The grid shows `sorted` (folders + files); `media` (files only, same order) feeds the viewer, Select all and Between. **Filtering should replace `media` with the filtered file list** so the viewer, Select all and Between follow the filter automatically ("selection survives changing sort or filter").
- Tags per file are available per folder in memory through `TagRepo` (`tagsOf`, `activeTagsOf`, `tagCounts`); `repo.version` changes on every tag change so filtered results can update live. Ids may include deleted or unknown ones; treat only live ids (`catalog.byId(id)?.deleted == false`) as tags.
- Filter state must live in `Browser` (it already survives folder navigation because `current` is state there) and reset on app close. Selection is keyed by `current`, so it clears when leaving a folder, as intended.
- **Include subfolders is an architecture change:** grid items, selection and tagging are currently keyed by **file name within one folder** (`Entry` has only a name; `ViewerRequest` has one `dir`; `repo.toggleTag/setTagOnFiles` take a `dir`). Results from several folders need entries that carry their own folder (or full path), path-based keys, and a viewer request with per-item folders. Plan this before writing code, and consider doing plain current-folder filtering first.
- Performance: evaluating a query over 10,000 files must feel instant. Build a small pure function `matches(parsedQuery, liveTagIds)`, evaluate in memory (off the main thread or memoized), never touch disk per keystroke.
- Query parsing is trivial because of the tag-name rules. Lowercase the filter field like the tag field; **no autocorrect** (the owner wants to type correctly and be told when wrong).
- Autocomplete: dropdown with per-folder file counts (`repo.tagCounts(dir)`), strips a leading `-` and works on the token being typed (split by space, then `|`). `TagSearch` in `TagUi.kt` is built for adding tags, not for queries; write a separate filter component (reusing `SuggestionPill` is fine).
- The old plan shows the filter bar above the grid with a status line "N of M shown". The temporary button row is crowded; building the **three-dot menu** (sort, include subfolders, select all, tag manager, settings) alongside the filter bar is likely sensible. Ask the owner.

**Suggested stages (propose, do not impose):**
1. Query parser and matcher as a pure, testable file; a tiny self-test or temporary debug input to verify it.
2. Filter bar UI in the folder screen applying to the current folder: status line, viewer, select all/between follow the filter; session-only.
3. Autocomplete dropdown, chips for known words, warning color for unknown words.
4. Include subfolders with streamed results (after the multi-folder entry design is agreed).

## 13. Known gaps to remember

- **Leftover temporary code** in the owner's project (see companion file): the **Tags debug button and `TagDebug.kt`** (currently the **only UI for renaming and deleting tags**, so removing it before milestone 8 removes that ability), the debug stats line, commented-out old code blocks in `MainActivity.kt`, and probably `runTagSelfTest` in `TagStore.kt`. Ask the owner when to clean these up.
- A video keeps playing if the owner switches to another app (should pause); no auto-advance at video end.
- GIF tiles flash blank when returning from the viewer.
- First visit to a big folder shows plain "Loading..." text; the grid reloads a folder fully on every visit (milestone 9).
- Process death restarts at the root (accepted).
- Creating a tag from a sheet is two writes (create, then apply); if the second fails the tag exists unapplied (harmless, message shown).
- The long list of deleted tags in the root file only grows.
- Odd characters in media filenames: `#` is fixed in the viewer; `%`, `?`, `&`, `+` were never tested in the viewer (the tag files store names as plain JSON keys, and the storage self-test passed with them).

## 14. Start of the next chat

1. Read this document and the companion file.
2. Ask the owner to attach the current **`MainActivity.kt`, `TagUi.kt`, `TagRepo.kt`, `TagStore.kt`** and `build.gradle.kts (Module: app)`. (`TagDebug.kt` is not needed.)
3. Confirm briefly that the decisions here still stand. Mention the leftover temporary code and ask whether to clean it now or keep the debug rename/delete until milestone 8.
4. Ask the milestone 7 questions in section 10/12, proposing a default for each, and agree the stages.
5. Begin milestone 7 in small parts, testing between each.

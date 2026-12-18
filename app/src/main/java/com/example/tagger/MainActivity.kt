package com.example.tagger

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll

import kotlinx.coroutines.sync.withPermit

import android.app.Activity
import android.content.SharedPreferences
import kotlinx.coroutines.delay

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.Settings

import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent

import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView

import coil3.ImageLoader
import coil3.compose.AsyncImage
import coil3.compose.setSingletonImageLoaderFactory
import coil3.decode.BitmapFactoryDecoder
import coil3.gif.AnimatedImageDecoder
import coil3.memory.MemoryCache
import coil3.request.ImageRequest
import coil3.size.Scale
import coil3.video.VideoFrameDecoder

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

import me.saket.telephoto.zoomable.coil3.ZoomableAsyncImage

import java.io.File
import kotlin.math.cos
import kotlin.math.sin


class MainActivity : ComponentActivity() {

    private var hasAccess by mutableStateOf(false)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FolderCounts.clear()

        hasAccess = Environment.isExternalStorageManager()

        setContent {
            // Thumbnail loader settings (Coil)
            setSingletonImageLoaderFactory { context ->
                ImageLoader.Builder(context)
                    .components {
                        add(VideoFrameDecoder.Factory())
                    }
                    .memoryCache {
                        MemoryCache.Builder()
                            .maxSizePercent(context, 0.25)
                            .build()
                    }
                    .build()
            }

            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .systemBarsPadding()
                    ) {
                        App(
                            hasAccess = hasAccess,
                            onRequestAccess = ::openAllFilesSettings
                        )
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hasAccess = Environment.isExternalStorageManager()
    }

    private fun openAllFilesSettings() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:$packageName")
                )
            )
        } catch (e: Exception) {
            startActivity(
                Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            )
        }
    }
}


// ---------- Data ----------

val IMAGE_EXT = setOf(
    "jpg", "jpeg", "jfif", "png", "gif",
    "webp", "heic", "heif", "bmp", "avif"
)

val VIDEO_EXT = setOf(
    "mp4", "mkv", "webm", "mov", "3gp", "avi", "m4v"
)


enum class SortKey(val label: String) {
    NAME("Name"),
    DATE("Date modified"),
    SIZE("Size"),
    TYPE("Type")
}


data class Entry(
    val name: String,
    val isDir: Boolean,
    val isVideo: Boolean,
    val ext: String,
    val size: Long,
    val modified: Long,
    // Path from the folder being browsed, e.g. "trip/day2/001.jpg". For files directly in
    // the folder it is just the name. It is the unique identity of an entry.
    val rel: String = name
)


data class Listing(
    val entries: List<Entry>,
    val stats: String
)


/** One bulk listing. Shows folders and image/video files only. Sorting happens elsewhere. */
fun loadFolder(dir: File): Listing {
    val t0 = System.nanoTime()

    val raw = dir.listFiles()
        ?: return Listing(emptyList(), "Cannot read this folder")

    val t1 = System.nanoTime()

    val list = ArrayList<Entry>(raw.size)

    for (f in raw) {
        val name = f.name

        if (name.startsWith(".")) continue

        val ext = name.substringAfterLast('.', "").lowercase()

        when {
            ext in IMAGE_EXT ->
                list.add(
                    Entry(
                        name,
                        false,
                        false,
                        ext,
                        f.length(),
                        f.lastModified()
                    )
                )

            ext in VIDEO_EXT ->
                list.add(
                    Entry(
                        name,
                        false,
                        true,
                        ext,
                        f.length(),
                        f.lastModified()
                    )
                )

            f.isDirectory ->
                list.add(
                    Entry(
                        name,
                        true,
                        false,
                        "",
                        0L,
                        f.lastModified()
                    )
                )
        }
    }

    val t2 = System.nanoTime()

    fun ms(a: Long, b: Long) = (b - a) / 1_000_000

    return Listing(
        list,
        "list ${ms(t0, t1)} ms | read info ${ms(t1, t2)} ms"
    )
}

/** Folders first, then files. Sort is done in memory so changing it is instant. */
fun sortEntries(
    list: List<Entry>,
    key: SortKey,
    asc: Boolean
): List<Entry> {

    val nameCmp = Comparator<Entry> { a, b ->
        a.name.compareTo(b.name, ignoreCase = true)
    }

    val fileCmp: Comparator<Entry> = when (key) {
        SortKey.NAME -> nameCmp
        SortKey.DATE -> compareBy<Entry> { it.modified }.then(nameCmp)
        SortKey.SIZE -> compareBy<Entry> { it.size }.then(nameCmp)
        SortKey.TYPE -> compareBy<Entry> { it.ext }.then(nameCmp)
    }

    // Folders: by name when sorting by name, by their own modified date when sorting by date.
    // Size and type have no meaning for a folder, so they stay A to Z.
    val folderCmp: Comparator<Entry> = when (key) {
        SortKey.NAME -> if (asc) nameCmp else nameCmp.reversed()
        SortKey.DATE -> {
            val byDate = compareBy<Entry> { it.modified }.then(nameCmp)
            if (asc) byDate else byDate.reversed()
        }
        else -> nameCmp
    }

    val folders = list
        .filter { it.isDir }
        .sortedWith(folderCmp)

    val files = list
        .filter { !it.isDir }
        .sortedWith(if (asc) fileCmp else fileCmp.reversed())

    return folders + files
}

//
///** Folders first, then files. Sort is done in memory so changing it is instant. */
//fun sortEntries(
//    list: List<Entry>,
//    key: SortKey,
//    asc: Boolean
//): List<Entry> {
//
//    val nameCmp = Comparator<Entry> { a, b ->
//        a.name.compareTo(b.name, ignoreCase = true)
//    }
//
//    val fileCmp: Comparator<Entry> = when (key) {
//        SortKey.NAME -> nameCmp
//        SortKey.DATE -> compareBy<Entry> { it.modified }.then(nameCmp)
//        SortKey.SIZE -> compareBy<Entry> { it.size }.then(nameCmp)
//        SortKey.TYPE -> compareBy<Entry> { it.ext }.then(nameCmp)
//    }
//
//    // Folders are always A to Z, except when sorting by name descending.
//    val folderCmp =
//        if (key == SortKey.NAME && !asc) nameCmp.reversed()
//        else nameCmp
//
//    val folders = list
//        .filter { it.isDir }
//        .sortedWith(folderCmp)
//
//    val files = list
//        .filter { !it.isDir }
//        .sortedWith(if (asc) fileCmp else fileCmp.reversed())
//
//    return folders + files
//}


// ---------- Screens ----------

@Composable
fun App(
    hasAccess: Boolean,
    onRequestAccess: () -> Unit
) {
    val ctx = LocalContext.current

    val prefs = remember {
        ctx.getSharedPreferences("tagger", Context.MODE_PRIVATE)
    }

    var rootPath by remember {
        mutableStateOf(prefs.getString("root", null))
    }

    var pickingRoot by remember {
        mutableStateOf(false)
    }

    var viewer by remember {
        mutableStateOf<ViewerRequest?>(null)
    }

    var confirmRootChange by remember {
        mutableStateOf(false)
    }

    when {
        !hasAccess -> PermissionScreen(onRequestAccess)

        rootPath == null || pickingRoot -> FolderPicker(
            start = rootPath ?: Environment.getExternalStorageDirectory().path,
            canCancel = rootPath != null,
            onChosen = {
                prefs.edit().putString("root", it).apply()
                rootPath = it
                pickingRoot = false
            },
            onCancel = {
                pickingRoot = false
            }
        )

        else -> {

            val repo = remember(rootPath) {
                TagRepo(File(rootPath!!))
            }

            LaunchedEffect(repo) {
                repo.load()
            }

            Box(Modifier.fillMaxSize()) {

                Browser(
                    root = rootPath!!,
                    prefs = prefs,
                    repo = repo,
                    viewerOpen = viewer != null,
                    onOpen = { viewer = it },
                    onChangeRoot = { confirmRootChange = true }
                )

                viewer?.let {
                    Viewer(
                        it,
                        repo,
                        onClose = { viewer = null }
                    )
                }

                if (confirmRootChange) {
                    AlertDialog(
                        onDismissRequest = { confirmRootChange = false },
                        title = { Text("Change root folder?") },
                        text = {
                            Text(
                                "Your tags are saved inside your folders, so nothing is lost. " +
                                        "But the app will use the tag list stored in the new root, " +
                                        "and your current tags will not show until you pick this root again.\n\n" +
                                        "Only continue if you really mean to switch."
                            )
                        },
                        confirmButton = {
                            TextButton(onClick = {
                                confirmRootChange = false
                                pickingRoot = true
                            }) { Text("Change root") }
                        },
                        dismissButton = {
                            TextButton(onClick = { confirmRootChange = false }) { Text("Cancel") }
                        }
                    )
                }
            }
        }
    }
}


/** Each folder remembers its own sort. Default: Name, ascending. */
fun readSort(
    prefs: SharedPreferences,
    path: String
): Pair<SortKey, Boolean> {

    val s = prefs.getString("sort:$path", null)
        ?: return SortKey.NAME to true

    val parts = s.split("|")

    val key = runCatching {
        SortKey.valueOf(parts[0])
    }.getOrDefault(SortKey.NAME)

    return key to (parts.getOrNull(1) != "desc")
}


@Composable
fun PermissionScreen(onRequest: () -> Unit) {

    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {

        Text(
            "Tagger needs All files access",
            fontSize = 22.sp
        )

        Spacer(Modifier.height(12.dp))

        Text(
            "This lets the app read your folders directly, which is much faster. " +
                    "It never changes your photos or videos. Tap the button, turn on " +
                    "\"Allow access to manage all files\", then come back."
        )

        Spacer(Modifier.height(24.dp))

        Button(onClick = onRequest) {
            Text("Open settings")
        }
    }
}


@Composable
fun FolderPicker(
    start: String,
    canCancel: Boolean,
    onChosen: (String) -> Unit,
    onCancel: () -> Unit
) {

    val top = remember {
        Environment.getExternalStorageDirectory()
    }

    var dir by remember {
        mutableStateOf(File(start))
    }

    val subs = remember(dir) {
        (dir.listFiles() ?: emptyArray())
            .filter {
                it.isDirectory && !it.name.startsWith(".")
            }
            .sortedBy {
                it.name.lowercase()
            }
    }

    val atTop = dir.path == top.path

    BackHandler(enabled = !atTop) {
        dir = dir.parentFile ?: top
    }

    Column(Modifier.fillMaxSize()) {

        Text(
            "Choose the root folder",
            fontSize = 20.sp,
            modifier = Modifier.padding(16.dp)
        )

        Text(
            dir.path,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            Button(onClick = {
                onChosen(dir.path)
            }) {
                Text("Use this folder")
            }

            if (!atTop) {
                OutlinedButton(
                    onClick = {
                        dir = dir.parentFile ?: top
                    }
                ) {
                    Text("Up")
                }
            }

            if (canCancel) {
                OutlinedButton(onClick = onCancel) {
                    Text("Cancel")
                }
            }
        }

        HorizontalDivider()

        LazyColumn(Modifier.weight(1f)) {

            items(subs, key = { it.path }) { f ->

                Text(
                    "\uD83D\uDCC1  ${f.name}",
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { dir = f }
                        .padding(16.dp)
                )
            }
        }
    }
}


@Composable
fun Browser(
    root: String,
    prefs: SharedPreferences,
    repo: TagRepo,
    viewerOpen: Boolean,
    onOpen: (ViewerRequest) -> Unit,
    onChangeRoot: () -> Unit
) {

    val rootFile = remember(root) {
        File(root)
    }

    var current by remember(root) {
        mutableStateOf(rootFile)
    }

    var listing by remember {
        mutableStateOf(Listing(emptyList(), "Loading..."))
    }

    var reload by remember {
        mutableIntStateOf(0)
    }

    var sortMenu by remember {
        mutableStateOf(false)
    }

    var sortVersion by remember {
        mutableIntStateOf(0)
    }

    val (sortKey, ascending) = remember(current, sortVersion) {
        readSort(prefs, current.path)
    }

    fun onSort(k: SortKey, a: Boolean) {
        prefs.edit()
            .putString(
                "sort:${current.path}",
                "${k.name}|${if (a) "asc" else "desc"}"
            )
            .apply()

        sortVersion++
    }

    val gridState = rememberLazyGridState()

    val positions = remember {
        HashMap<String, IntArray>()
    }

    var pendingRestore by remember {
        mutableStateOf<IntArray?>(null)
    }

    var loading by remember {
        mutableStateOf(true)
    }

    // Selection lives per folder: it clears when you move to another folder.
    var selecting by remember(current) {
        mutableStateOf(false)
    }

    var selected by remember(current) {
        mutableStateOf<Set<String>>(emptySet())
    }

    var showTagDebug by remember {
        mutableStateOf(false)
    }

    var showQueryTest by remember {
        mutableStateOf(false)
    }

    var showWalk by remember {
        mutableStateOf(false)
    }

    // Filter (session only). It resets whenever you enter or leave a folder.
    var filterText by remember(current) {
        mutableStateOf("")
    }

    // The last query that had no errors. This is what actually filters the grid.
    var activeQuery by remember(current) {
        mutableStateOf(ParsedQuery(emptyList(), emptyList()))
    }

    // Drop the field's focus (and so the keyboard and dropdown) when the folder changes
    // and when the viewer opens on top of this screen.
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current

    LaunchedEffect(current) {
        focusManager.clearFocus()
    }

    LaunchedEffect(viewerOpen) {
        if (viewerOpen) focusManager.clearFocus()
    }

    // Pull down at the top of the grid to reload (replaces the Reload button).
    var refreshing by remember { mutableStateOf(false) }

    fun reloadNow() {
        FolderCounts.clear()
        pendingRestore = intArrayOf(
            gridState.firstVisibleItemIndex,
            gridState.firstVisibleItemScrollOffset
        )
        refreshing = true
        reload++
    }

    // The spinner stops when the folder has finished loading.
    LaunchedEffect(loading) {
        if (!loading) refreshing = false
    }

    fun onFilterChange(t: String) {
        val text = t.lowercase()
        filterText = text
        val p = parseQuery(text)
        if (!p.hasErrors) activeQuery = p
    }

    // Include-subfolders mode. All three reset when you move to another folder.
    var subMode by remember(current) { mutableStateOf(false) }
    var subAsk by remember(current) { mutableStateOf(false) }   // warning dialog open
    var scan by remember(current) { mutableStateOf(ScanState.EMPTY) }

//    val scope = rememberCoroutineScope()

//    var testReport by remember {
//        mutableStateOf<String?>(null)
//    }

    /** Moves to another folder. restore = true when going up, false when entering. */
    fun goTo(target: File, restore: Boolean) {

        positions[current.path] = intArrayOf(
            gridState.firstVisibleItemIndex,
            gridState.firstVisibleItemScrollOffset
        )

        pendingRestore = if (restore) {
            positions[target.path]
        } else {
            null
        }

        current = target
    }

    val density = LocalDensity.current

    val thumbPx = remember(density) {
        with(density) {
            128.dp.roundToPx()
        }
    }

    val atRoot = current.path == rootFile.path

    BackHandler(enabled = !atRoot) {
        goTo(current.parentFile ?: rootFile, true)
    }

    LaunchedEffect(current, reload) {

        loading = true

        listing = Listing(emptyList(), "Loading...")

        listing = withContext(Dispatchers.IO) {
            loadFolder(current)
        }

        loading = false
    }

    LaunchedEffect(current) {
        repo.openFolder(current, force = false)
    }

    LaunchedEffect(reload) {
        if (reload > 0) repo.openFolder(current, force = true)
    }

    // Subfolder scan. Starts only after the person confirmed (subMode). It is cancelled
    // automatically when the mode is switched off, the folder changes, or Reload runs
    // (Reload rescans).
    LaunchedEffect(current, subMode, reload) {
        if (!subMode) {
            scan = ScanState.EMPTY
            return@LaunchedEffect
        }
        scan = ScanState(emptyList(), 0, 0, false)
        scanSubfolders(current, repo) { scan = it }
    }

    val sorted = remember(listing, sortKey, ascending) {
        sortEntries(listing.entries, sortKey, ascending)
    }

    // All media files of the folder, in grid order (before filtering).
    val allMedia = remember(sorted) {
        sorted.filter { !it.isDir }
    }

    val tagFiles = repo.filesWithTags(current)

    // Files per tag in this folder, for the filter's suggestion dropdown.
    val folderCounts = remember(repo.version, current) {
        repo.tagCounts(current)
    }

    val filterActive = !activeQuery.isEmpty

    val filterErrors = remember(filterText) {
        parseQuery(filterText).errors
    }

    val compiledQuery = remember(activeQuery, repo.catalog) {
        compileQuery(activeQuery, repo.catalog)
    }

    // Subfolder results are used only while the mode is on AND a filter is active.
    val subActive = subMode && filterActive

    val subMedia = remember(subActive, scan, compiledQuery, repo.version, sortKey, ascending) {
        if (!subActive) emptyList()
        else sortEntries(matchScanned(scan.folders, repo, compiledQuery), sortKey, ascending)
    }

    // The media list that the viewer, Select all and Between use. Follows the filter.
    val media = remember(allMedia, compiledQuery, tagFiles, filterActive, subActive, subMedia) {
        when {
            subActive -> subMedia
            !filterActive -> allMedia
            else -> allMedia.filter { compiledQuery.matches(tagFiles[it.name] ?: emptyList()) }
        }
    }

    // What the grid shows. With subfolders: only the matching files. Otherwise folders
    // (never filtered) first, then the matching files.
    val shown = remember(sorted, media, filterActive, subActive) {
        when {
            subActive -> media
            !filterActive -> sorted
            else -> sorted.filter { it.isDir } + media
        }
    }

    val hasSubfolders = remember(listing) { listing.entries.any { it.isDir } }

    val scanText = when {
        !subMode -> ""
        scan.done -> " | scanned ${scan.fileCount} files in ${scan.folderCount} folders"
        else -> " | scanning... ${scan.fileCount} files in ${scan.folderCount} folders"
    }

    // (still called selectedNames because the tag sheet uses it; the values are rel paths now)
    val selectedNames = remember(media, selected) {
        media.filter { it.rel in selected }.map { it.rel }
    }

    val selectedCount = selectedNames.size

    val allSelected = media.isNotEmpty() && selectedCount == media.size

    fun toggleSelected(name: String) {
        selected = if (name in selected) selected - name else selected + name
    }

    // Selects everything from the first to the last selected file, in grid order.
    fun selectBetween() {
        val idx = media.indices.filter { media[it].rel in selected }
        if (idx.size < 2) return
        selected = selected + media.subList(idx.first(), idx.last() + 1).map { it.rel }
    }

    // Back leaves selection mode first (declared after the folder Back, so it wins).
    BackHandler(enabled = selecting) {
        selecting = false
        selected = emptySet()
    }

    // After a folder or sort change: restore the saved position, or go to the top.
    // A new filter always starts at the top.
    LaunchedEffect(activeQuery, subActive) {
        if (!loading) gridState.scrollToItem(0)
    }

    // After a folder or sort change: restore the saved position, or go to the top.
    LaunchedEffect(sorted, loading) {

        if (loading) return@LaunchedEffect

        val p = pendingRestore

        if (p != null) {
            gridState.scrollToItem(p[0], p[1])
            pendingRestore = null
        } else {
            gridState.scrollToItem(0)
        }
    }

    Column(Modifier.fillMaxSize()) {

        val crumbs = remember(current, rootFile) {

            val list = ArrayList<File>()

            var f: File? = current

            while (f != null) {
                list.add(f)

                if (f.path == rootFile.path) break

                f = f.parentFile
            }

            list.reversed()
        }

        val crumbScroll = rememberScrollState()

        LaunchedEffect(crumbs) {
            withFrameNanos { }
            crumbScroll.scrollTo(crumbScroll.maxValue)
        }

        Row(
            Modifier
                .horizontalScroll(crumbScroll)
                .padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {

            crumbs.forEachIndexed { i, f ->

                if (i > 0) {
                    Text("\u203A", color = Color.Gray)
                }

                val last = f == crumbs.last()

                Text(
                    f.name,
                    fontSize = 14.sp,
                    maxLines = 1,
                    color = if (last) Color.White else Color(0xFF8AB4F8),
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(enabled = !last) {
                            goTo(f, true)
                        }
                        .padding(horizontal = 8.dp, vertical = 8.dp)
                )
            }
        }

        Text(
            (when {
                subActive -> "${media.size} of ${scan.fileCount} files shown (with subfolders)"
                filterActive -> "${media.size} of ${allMedia.size} files shown"
                else -> "${sorted.size} items"
            }) + scanText +
                    " | ${sortKey.label} ${if (ascending) "ascending" else "descending"}" +
                    " | ${listing.stats}",
            fontSize = 12.sp,
            modifier = Modifier.padding(
                horizontal = 16.dp,
                vertical = 4.dp
            )
        )

        if (selecting) {
            SelectionBar(
                count = selectedCount,
                allSelected = allSelected,
                canBetween = selectedCount >= 2,
                onClose = {
                    selecting = false
                    selected = emptySet()
                },
                onBetween = { selectBetween() },
                onToggleAll = {
                    selected = if (allSelected) emptySet() else media.map { it.rel }.toSet()
                }
            )
        }

        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {

            OutlinedButton(onClick = onChangeRoot) {
                Text("Root")
            }

//            OutlinedButton(onClick = {
//                FolderCounts.clear()
//                pendingRestore = intArrayOf(
//                    gridState.firstVisibleItemIndex,
//                    gridState.firstVisibleItemScrollOffset
//                )
//
//                reload++
//
//            }) {
//                Text("Reload")
//            }

            OutlinedButton(onClick = { showTagDebug = true }) {
                Text("Tags")
            }

            OutlinedButton(onClick = { showWalk = true }) {
                Text("Walk")
            }

//            OutlinedButton(onClick = { showQueryTest = true }) {
//                Text("Q")
//            }

//            OutlinedButton(onClick = {
//                scope.launch {
//                    testReport = withContext(Dispatchers.IO) {
//                        runTagSelfTest(rootFile)
//                    }
//                }
//            }) {
//                Text("Test")
//            }

            Box {

                OutlinedButton(
                    onClick = {
                        sortMenu = true
                    }
                ) {
                    Text("Sort")
                }

                DropdownMenu(
                    expanded = sortMenu,
                    onDismissRequest = {
                        sortMenu = false
                    }
                ) {

                    SortKey.entries.forEach { k ->

                        DropdownMenuItem(
                            text = {
                                Text(
                                    (if (k == sortKey) "\u2713  " else "      ") +
                                            k.label
                                )
                            },
                            onClick = {
                                onSort(k, if (k == sortKey) ascending else k == SortKey.NAME)
                                sortMenu = false
                            }
                        )
                    }

                    HorizontalDivider()

                    DropdownMenuItem(
                        text = {
                            Text(
                                (if (ascending) "\u2713  " else "      ") +
                                        "Ascending"
                            )
                        },
                        onClick = {
                            onSort(sortKey, true)
                            sortMenu = false
                        }
                    )

                    DropdownMenuItem(
                        text = {
                            Text(
                                (if (!ascending) "\u2713  " else "      ") +
                                        "Descending"
                            )
                        },
                        onClick = {
                            onSort(sortKey, false)
                            sortMenu = false
                        }
                    )
                }
            }
        }

//        testReport?.let { report ->
//            AlertDialog(
//                onDismissRequest = { testReport = null },
//                confirmButton = {
//                    TextButton(onClick = { testReport = null }) { Text("Close") }
//                },
//                title = { Text("Tag storage test") },
//                text = {
//                    Text(
//                        report,
//                        fontSize = 13.sp,
//                        modifier = Modifier.verticalScroll(rememberScrollState())
//                    )
//                }
//            )
//        }

        if (showTagDebug) {
            TagDebugDialog(repo, current, media) { showTagDebug = false }
        }

        if (showQueryTest) {
            QueryTestDialog(repo, current, media) { showQueryTest = false }
        }

        if (showWalk) {
            WalkTestDialog(current) { showWalk = false }
        }

        if (subAsk) {
            SubfoldersDialog(
                turningOn = !subMode,
                onConfirm = {
                    subAsk = false
                    subMode = !subMode
                },
                onCancel = { subAsk = false }
            )
        }

        Row(verticalAlignment = Alignment.Top) {
            Box(Modifier.weight(1f)) {
                FilterBar(
                    text = filterText,
                    errors = filterErrors,
                    catalog = repo.catalog,
                    counts = if (subMode) null else folderCounts,
                    onChange = { onFilterChange(it) }
                )
            }

            // Only folders that have subfolders get the switch.
            if (hasSubfolders || subMode) {
                SubfoldersSwitch(checked = subMode, onClick = { subAsk = true })
            }
        }

        HorizontalDivider(
            Modifier.padding(top = 6.dp)
        )

        PullReload(
            refreshing = refreshing,
            onRefresh = { reloadNow() },
            modifier = Modifier.weight(1f)
        ) {

            LazyVerticalGrid(
                columns = GridCells.Adaptive(110.dp),
                state = gridState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(2.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {

                items(
                    shown,
                    key = { it.rel },
                    contentType = { if (it.isDir) 0 else 1 }
                ) { e ->

                    val file = remember(current, e.rel) {
                        File(current, e.rel)
                    }

                    if (e.isDir) {

                        FolderTile(
                            file,
                            reloadKey = reload,
                            onClick = {
                                if (!selecting) goTo(file, false)
                            }
                        )

                    } else {

                        MediaTile(
                            file, e.isVideo, thumbPx,
                            paused = viewerOpen && (e.ext == "gif" || e.ext == "webp"),
                            tagCount = repo.activeTagsOfRel(current, e.rel).size,
                            folderLabel = if (subActive) parentLabel(e.rel) else null,
                            selecting = selecting,
                            selected = e.rel in selected,
                            onLongClick = {
                                if (!selecting) {
                                    selecting = true
                                    selected = selected + e.rel
                                } else {
                                    toggleSelected(e.rel)
                                }
                            },
                            onClick = {
                                if (selecting) {
                                    toggleSelected(e.rel)
                                } else {
                                    onOpen(ViewerRequest(current, media, media.indexOfFirst { it.rel == e.rel }))
                                }
                            }
                        )
                    }
                }
            }

            FastScrollbar(gridState)

            if (filterActive && shown.isEmpty()) {
                Text(
                    "No files match",
                    color = Color.Gray,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 32.dp)
                )
            }
        }

        if (selecting) {
            SelectionTagSheet(repo, current, selectedNames)
        }
    }
}


@Composable
fun BoxScope.FastScrollbar(state: LazyGridState) {

    val scope = rememberCoroutineScope()

    val density = LocalDensity.current

    val thumbPx = with(density) {
        56.dp.toPx()
    }

    var dragging by remember {
        mutableStateOf(false)
    }

    var dragFraction by remember {
        mutableFloatStateOf(0f)
    }

    val total = state.layoutInfo.totalItemsCount
    val visibleCount = state.layoutInfo.visibleItemsInfo.size

    if (visibleCount == 0 || total <= visibleCount) return

    val natural = (
            state.firstVisibleItemIndex.toFloat() /
                    (total - visibleCount)
            ).coerceIn(0f, 1f)

    val naturalNow by rememberUpdatedState(natural)

    val visible = dragging || state.isScrollInProgress

    val alpha by animateFloatAsState(
        targetValue = if (visible) 1f else 0f,
        animationSpec = tween(
            durationMillis = 300,
            delayMillis = if (visible) 0 else 800
        ),
        label = "scrollbarAlpha"
    )

    BoxWithConstraints(
        Modifier
            .align(Alignment.CenterEnd)
            .fillMaxHeight()
            .width(28.dp)
    ) {

        val range = (constraints.maxHeight - thumbPx)
            .coerceAtLeast(1f)

        val fraction = if (dragging) dragFraction else natural

        Box(
            Modifier
                .offset {
                    IntOffset(
                        0,
                        (fraction * range).toInt()
                    )
                }
                .width(28.dp)
                .height(56.dp)
                .alpha(alpha)
                .then(
                    if (alpha > 0.05f) {

                        Modifier.pointerInput(total) {

                            detectVerticalDragGestures(
                                onDragStart = {
                                    dragging = true
                                    dragFraction = naturalNow
                                },
                                onDragEnd = {
                                    dragging = false
                                },
                                onDragCancel = {
                                    dragging = false
                                },
                                onVerticalDrag = { change, amount ->

                                    change.consume()

                                    dragFraction = (
                                            dragFraction + amount / range
                                            ).coerceIn(0f, 1f)

                                    scope.launch {
                                        state.scrollToItem(
                                            (dragFraction * (total - 1)).toInt()
                                        )
                                    }
                                }
                            )
                        }

                    } else {
                        Modifier
                    }
                )
        ) {

            Box(
                Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 3.dp)
                    .width(6.dp)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(3.dp))
                    .background(Color(0xFFBBBBBB))
            )
        }
    }
}

/** Remembers each folder's item count while the app runs, so scrolling back is instant. */
object FolderCounts {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, Int>>()
    private val gate = kotlinx.coroutines.sync.Semaphore(2)

    fun cached(dir: File): Int? = cache[dir.path]?.second

    fun clear() = cache.clear()

    suspend fun count(dir: File): Int? = withContext(Dispatchers.IO) {
        val mtime = dir.lastModified()
        val hit = cache[dir.path]
        if (hit != null && hit.first == mtime) return@withContext hit.second

        gate.withPermit {
            val n = dir.list()?.count { !it.startsWith(".") }
            if (n != null) cache[dir.path] = mtime to n
            n
        }
    }
}

@Composable
fun FolderTile(
    dir: File,
    reloadKey: Int,
    onClick: () -> Unit
) {

    // Shows the remembered count immediately; recounts only if the folder changed.
    val count by produceState<Int?>(FolderCounts.cached(dir), dir, reloadKey) {
        if (value == null) delay(100)
        FolderCounts.count(dir)?.let { value = it }
    }

    Column(
        Modifier
            .aspectRatio(1f)
            .background(Color(0xFF2A2A2A))
            .clickable(onClick = onClick)
            .padding(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {

        Text(
            "\uD83D\uDCC1",
            fontSize = 32.sp
        )

        Text(
            dir.name,
            fontSize = 12.sp,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center
        )

        Text(
            count?.let { "$it items" } ?: "",
            fontSize = 11.sp,
            color = Color.Gray
        )
    }
}

//
//
//@Composable
//fun FolderTile(
//    dir: File,
//    onClick: () -> Unit
//) {
//
//    // Counts everything inside except hidden files. Loaded only when the tile is on screen.
//    val count by produceState<Int?>(null, dir) {
//
//        value = withContext(Dispatchers.IO) {
//            dir.list()?.count {
//                !it.startsWith(".")
//            }
//        }
//    }
//
//    Column(
//        Modifier
//            .aspectRatio(1f)
//            .background(Color(0xFF2A2A2A))
//            .clickable(onClick = onClick)
//            .padding(6.dp),
//        horizontalAlignment = Alignment.CenterHorizontally,
//        verticalArrangement = Arrangement.Center
//    ) {
//
//        Text(
//            "\uD83D\uDCC1",
//            fontSize = 32.sp
//        )
//
//        Text(
//            dir.name,
//            fontSize = 12.sp,
//            maxLines = 2,
//            overflow = TextOverflow.Ellipsis,
//            textAlign = TextAlign.Center
//        )
//
//        Text(
//            count?.let { "$it items" } ?: "",
//            fontSize = 11.sp,
//            color = Color.Gray
//        )
//    }
//}


@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaTile(
    file: File,
    isVideo: Boolean,
    px: Int,
    paused: Boolean,
    tagCount: Int,
    selecting: Boolean,
    selected: Boolean,
    onLongClick: () -> Unit,
    onClick: () -> Unit,
    folderLabel: String? = null
) {

    val ctx = LocalContext.current

    val request = remember(file, px) {
        ImageRequest.Builder(ctx)
            .data(file)
            .size(px)
            .scale(Scale.FILL)
            .build()
    }

    // Videos wait 150 ms before loading. Tiles that scroll past quickly never start.
    var ready by remember(file) {
        mutableStateOf(!isVideo)
    }

    if (isVideo) {

        LaunchedEffect(file) {
            delay(150)
            ready = true
        }
    }

    Box(
        Modifier
            .aspectRatio(1f)
            .background(Color(0xFF1E1E1E))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {

        if (ready && !paused) {

            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }

        if (isVideo) {

            Text(
                "\u25B6",
                fontSize = 18.sp,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(6.dp)
            )
        }

        if (folderLabel != null) {
            Row(
                Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(start = if (selecting) 34.dp else 4.dp, end = 4.dp, top = 4.dp)
            ) {
                Text(
                    folderLabel,
                    fontSize = 10.sp,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0x66000000))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }

        if (tagCount > 0) {

            Text(
                "\uD83C\uDFF7 $tagCount",
                fontSize = 11.sp,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(4.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xAA000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }

        if (selected) {

            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color(0x663B82F6))
            )
        }

        if (selecting) {

            Box(
                Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
                    .size(22.dp)
                    .clip(CircleShape)
                    .background(if (selected) Color(0xFF3B82F6) else Color(0x55000000))
                    .border(1.5.dp, Color.White, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                if (selected) {
                    Text("\u2713", fontSize = 13.sp, color = Color.White)
                }
            }
        }
    }
}


// ---------- Viewer ----------

data class ViewerRequest(
    val dir: File,
    val items: List<Entry>,
    val start: Int
)


@Composable
fun Viewer(req: ViewerRequest, repo: TagRepo, onClose: () -> Unit) {
    var playingIdx by remember { mutableStateOf<Int?>(null) }
    var showBars by remember { mutableStateOf(true) }
    var showTags by remember { mutableStateOf(false) }
    val pager = rememberPagerState(initialPage = req.start.coerceAtLeast(0)) { req.items.size }
    val scope = rememberCoroutineScope()

    // Full focus: hide the system bars while the viewer is open.
    val view = LocalView.current
    DisposableEffect(Unit) {
        val window = (view.context as Activity).window
        val c = WindowCompat.getInsetsController(window, view)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
        onDispose { c.show(WindowInsetsCompat.Type.systemBars()) }
    }

    // Back closes the player first, then the tag sheet, then the viewer.
    BackHandler {
        if (playingIdx != null) playingIdx = null
        else if (showTags) showTags = false
        else onClose()
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {

        Column(Modifier.fillMaxSize()) {

            // The image area. It gets shorter when the tag sheet is open.
            Box(Modifier.weight(1f).fillMaxWidth()) {

                HorizontalPager(
                    state = pager,
                    modifier = Modifier.fillMaxSize(),
                    beyondViewportPageCount = 1,
                    key = { req.items[it].rel }
                ) { page ->
                    val e = req.items[page]
                    val file = remember(e) { File(req.dir, e.rel) }
                    if (e.isVideo) {
                        VideoPage(file, onTap = { showBars = !showBars }, onPlay = { playingIdx = page })
                    } else {
                        ImagePage(file, e.ext, active = page == pager.currentPage, onTap = { showBars = !showBars })
                    }
                }

                if (showBars) {
                    Row(
                        Modifier
                            .align(Alignment.TopStart)
                            .fillMaxWidth()
                            .background(Color(0xCC000000))
                            .displayCutoutPadding()
                            .padding(horizontal = 4.dp, vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        IconBtn(Ic.BACK, onClick = onClose)
                        Column(Modifier.weight(1f)) {
                            val item = req.items[pager.currentPage]
                            Text(
                                item.name,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                fontSize = 14.sp
                            )
                            // Files from subfolders also show where they are, e.g. "trip/day2".
                            if (item.rel.contains('/')) {
                                Text(
                                    item.rel.substringBeforeLast('/'),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    fontSize = 11.sp,
                                    color = Color.Gray
                                )
                            }
                        }
                        IconBtn(
                            Ic.TAG,
                            onClick = { showTags = !showTags },
                            tint = if (showTags) Color(0xFF8AB4F8) else Color.White
                        )
                        Text(
                            "${pager.currentPage + 1} / ${req.items.size}",
                            fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 12.dp).horizontalScroll(rememberScrollState()),
                        )
                    }
                }
            }

            if (showTags) {
                ViewerTagSheet(
                    repo = repo,
                    dir = req.dir,
                    fileName = req.items[pager.currentPage].rel,
                    onClose = { showTags = false }
                )
            }
        }

        playingIdx?.let { idx ->
            PlayerScreen(
                file = File(req.dir, req.items[idx].rel),
                hasPrev = prevVideo(req.items, idx) != null,
                hasNext = nextVideo(req.items, idx) != null,
                onPrev = {
                    prevVideo(req.items, idx)?.let {
                        playingIdx = it
                        scope.launch { pager.scrollToPage(it) }
                    }
                },
                onNext = {
                    nextVideo(req.items, idx)?.let {
                        playingIdx = it
                        scope.launch { pager.scrollToPage(it) }
                    }
                },
                onClose = { playingIdx = null }
            )
        }
    }
}


@Composable
fun ImagePage(file: File, ext: String, active: Boolean, onTap: () -> Unit) {
    val ctx = LocalContext.current
    val request = remember(file, active) {
        ImageRequest.Builder(ctx).data(Uri.fromFile(file)).apply {
            memoryCacheKey(if (active) "anim:${file.path}" else "still:${file.path}")
            if (ext == "gif" || ext == "webp") {
                // Only the page on screen animates. Neighbours get a still frame.
                decoderFactory(
                    if (active) AnimatedImageDecoder.Factory() else BitmapFactoryDecoder.Factory()
                )
            }
        }.build()
    }
    ZoomableAsyncImage(
        model = request,
        contentDescription = null,
        modifier = Modifier.fillMaxSize(),
        onClick = { onTap() }
    )
}


@Composable
fun VideoPage(
    file: File,
    onTap: () -> Unit,
    onPlay: () -> Unit
) {

    val ctx = LocalContext.current

    val request = remember(file) {

        ImageRequest.Builder(ctx)
            .data(file)
            .size(1600)
            .build()
    }

    Box(
        Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTapGestures(
                    onTap = {
                        onTap()
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {

        AsyncImage(
            model = request,
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize()
        )

        Box(
            Modifier
                .size(72.dp)
                .clip(CircleShape)
                .background(Color(0x99000000))
                .clickable(onClick = onPlay),
            contentAlignment = Alignment.Center
        ) {

            Canvas(
                Modifier
                    .size(36.dp)
                    .offset(x = 2.dp, y = 0.dp)
            ) {
                drawIcon(Ic.PLAY, Color.White)
            }
        }
    }
}


fun formatTime(ms: Long): String {

    val s = ms / 1000

    return "%d:%02d".format(
        s / 60,
        s % 60
    )
}


@Composable
fun PlayerScreen(
    file: File,
    hasPrev: Boolean,
    hasNext: Boolean,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    onClose: () -> Unit
) {
    val ctx = LocalContext.current
    var loop by remember { mutableStateOf(false) }
    val player = remember(file) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    var isPlaying by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }

    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(player) {
        pos = 0L
        dur = 0L
        while (true) {
            if (!scrubbing) pos = player.currentPosition
            dur = player.duration.coerceAtLeast(0L)
            delay(250)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color.Black)
            .pointerInput(Unit) { detectTapGestures { } } // keeps taps from reaching the viewer below
    ) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply { useController = false }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize()
        )
        IconBtn(
            Ic.BACK,
            onClick = onClose,
            modifier = Modifier.align(Alignment.TopStart).displayCutoutPadding().padding(4.dp)
        )

        Column(
            Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .background(Color(0x99000000))
                .navigationBarsPadding()
                .padding(horizontal = 12.dp, vertical = 4.dp)
        ) {
            val shown = if (scrubbing) (scrubValue * dur).toLong() else pos
            Row(verticalAlignment = Alignment.CenterVertically) {
                Slider(
                    value = if (scrubbing) scrubValue
                    else if (dur > 0) (pos.toFloat() / dur).coerceIn(0f, 1f) else 0f,
                    onValueChange = { scrubbing = true; scrubValue = it },
                    onValueChangeFinished = {
                        player.seekTo((scrubValue * dur).toLong())
                        pos = (scrubValue * dur).toLong()
                        scrubbing = false
                    },
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${formatTime(shown)} / ${formatTime(dur)}",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconBtn(
                    Ic.LOOP,
                    onClick = {
                        loop = !loop
                        player.repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
                    },
                    tint = if (loop) Color(0xFF8AB4F8) else Color(0xFFAAAAAA)
                )
                Spacer(Modifier.width(12.dp))
                IconBtn(Ic.PREV, onClick = onPrev, enabled = hasPrev)
                Spacer(Modifier.width(12.dp))
                IconBtn(
                    if (isPlaying) Ic.PAUSE else Ic.PLAY,
                    onClick = {
                        if (player.playbackState == Player.STATE_ENDED) {
                            player.seekTo(0)
                            player.play()
                        } else if (player.isPlaying) player.pause() else player.play()
                    },
                    boxSize = 64,
                    iconSize = 36
                )
                Spacer(Modifier.width(12.dp))
                IconBtn(Ic.NEXT, onClick = onNext, enabled = hasNext)
            }
        }
    }
}


enum class Ic { PLAY, PAUSE, NEXT, PREV, LOOP, BACK, TAG, CLOSE }

fun DrawScope.drawIcon(kind: Ic, color: Color) {
    val w = size.width
    val h = size.height
    when (kind) {
        Ic.PLAY -> drawPath(Path().apply {
            moveTo(w * 0.25f, h * 0.15f); lineTo(w * 0.85f, h * 0.5f)
            lineTo(w * 0.25f, h * 0.85f); close()
        }, color)
        Ic.PAUSE -> {
            drawRect(color, Offset(w * 0.2f, h * 0.15f), Size(w * 0.2f, h * 0.7f))
            drawRect(color, Offset(w * 0.6f, h * 0.15f), Size(w * 0.2f, h * 0.7f))
        }
        Ic.NEXT -> {
            drawPath(Path().apply {
                moveTo(w * 0.12f, h * 0.2f); lineTo(w * 0.68f, h * 0.5f)
                lineTo(w * 0.12f, h * 0.8f); close()
            }, color)
            drawRect(color, Offset(w * 0.74f, h * 0.2f), Size(w * 0.14f, h * 0.6f))
        }
        Ic.PREV -> {
            drawPath(Path().apply {
                moveTo(w * 0.88f, h * 0.2f); lineTo(w * 0.32f, h * 0.5f)
                lineTo(w * 0.88f, h * 0.8f); close()
            }, color)
            drawRect(color, Offset(w * 0.12f, h * 0.2f), Size(w * 0.14f, h * 0.6f))
        }
        Ic.LOOP -> {
            val r = w * 0.35f
            drawArc(
                color, startAngle = -60f, sweepAngle = 300f, useCenter = false,
                topLeft = Offset(w / 2 - r, h / 2 - r), size = Size(r * 2, r * 2),
                style = Stroke(width = w * 0.1f, cap = StrokeCap.Round)
            )
            // arrowhead at the end of the arc (240 degrees)
            val a = Math.toRadians(240.0)
            val rx = cos(a).toFloat()
            val ry = sin(a).toFloat()
            val px = w / 2 + r * rx
            val py = h / 2 + r * ry
            val tx = -ry
            val ty = rx
            val s = w * 0.2f
            drawPath(Path().apply {
                moveTo(px + tx * s, py + ty * s)
                lineTo(px + rx * s * 0.9f, py + ry * s * 0.9f)
                lineTo(px - rx * s * 0.9f, py - ry * s * 0.9f)
                close()
            }, color)
        }
        Ic.BACK -> {
            val sw = w * 0.1f
            drawLine(color, Offset(w * 0.65f, h * 0.15f), Offset(w * 0.3f, h * 0.5f), sw, StrokeCap.Round)
            drawLine(color, Offset(w * 0.3f, h * 0.5f), Offset(w * 0.65f, h * 0.85f), sw, StrokeCap.Round)
        }
        Ic.TAG -> {
            drawPath(
                Path().apply {
                    moveTo(w * 0.14f, h * 0.14f)
                    lineTo(w * 0.56f, h * 0.14f)
                    lineTo(w * 0.88f, h * 0.46f)
                    lineTo(w * 0.46f, h * 0.88f)
                    lineTo(w * 0.14f, h * 0.56f)
                    close()
                },
                color,
                style = Stroke(width = w * 0.09f, join = StrokeJoin.Round)
            )
            drawCircle(color, radius = w * 0.06f, center = Offset(w * 0.32f, h * 0.32f))
        }
        Ic.CLOSE -> {
            val sw = w * 0.1f
            drawLine(color, Offset(w * 0.25f, h * 0.25f), Offset(w * 0.75f, h * 0.75f), sw, StrokeCap.Round)
            drawLine(color, Offset(w * 0.75f, h * 0.25f), Offset(w * 0.25f, h * 0.75f), sw, StrokeCap.Round)
        }
    }
}

@Composable
fun IconBtn(
    kind: Ic,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    tint: Color = Color.White,
    enabled: Boolean = true,
    boxSize: Int = 48,
    iconSize: Int = 24
) {
    Box(
        modifier
            .size(boxSize.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        val c = if (enabled) tint else Color(0xFF555555)
        Canvas(Modifier.size(iconSize.dp)) { drawIcon(kind, c) }
    }
}

fun nextVideo(items: List<Entry>, from: Int): Int? =
    (from + 1 until items.size).firstOrNull { items[it].isVideo }

fun prevVideo(items: List<Entry>, from: Int): Int? =
    (from - 1 downTo 0).firstOrNull { items[it].isVideo }
package com.example.tagger

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.verticalScroll

import kotlinx.coroutines.sync.withPermit

import android.app.Activity
import android.content.SharedPreferences
import kotlinx.coroutines.delay

import android.content.ClipData
import android.content.ClipboardManager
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
import androidx.compose.animation.core.Animatable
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
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView

import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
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

// ---------- Screens ----------

@Composable
fun App(
    hasAccess: Boolean,
    onRequestAccess: () -> Unit
) {
    val ctx = LocalContext.current

    val prefs = remember {
        ctx.getSharedPreferences("tagger", Context.MODE_PRIVATE).also { AppSettings.init(it) }
    }

    // The roots (working folders). An older install has a single "root": it becomes the first entry.
    var roots by remember {
        mutableStateOf(RootList.load(prefs))
    }

    // The root that is open. null = none usable, so the picker shows.
    var rootPath by remember {
        mutableStateOf(RootList.startRoot(prefs, roots))
    }

    var pickingRoot by remember {
        mutableStateOf(false)
    }

    // The folder chosen in a picker, while it is being checked for roots inside it.
    var checking by remember {
        mutableStateOf<String?>(null)
    }

    // The root whose "remove from list" question is open.
    var removeAsk by remember {
        mutableStateOf<String?>(null)
    }

    var viewer by remember {
        mutableStateOf<ViewerRequest?>(null)
    }

    // Sidebar and settings screen.
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()

    var settingsOpen by remember {
        mutableStateOf(false)
    }

    // Reported by Browser. The sidebar swipe is off while files are being selected.
    var selecting by remember {
        mutableStateOf(false)
    }

    val top = remember {
        Environment.getExternalStorageDirectory().path
    }

    // The folder whose own note is open.
    var folderNote by remember { mutableStateOf<File?>(null) }

    // "Source" in the viewer: the file whose folder the grid should jump to.
    var sourceFile by remember { mutableStateOf<File?>(null) }

    // The open root's folder has disappeared.
    var rootGone by remember { mutableStateOf(false) }
    // Goes up to rebuild everything for the same root after it comes back.
    var reopen by remember { mutableStateOf(0) }
    // Goes up every time you return to the app.
    var resumes by remember { mutableStateOf(0) }

    fun showRootGone() {
        rootGone = true
        viewer = null
        folderNote = null
        selecting = false
    }

    val access by rememberUpdatedState(hasAccess)
    val activity = ctx as ComponentActivity
    DisposableEffect(activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME && access) {
                resumes++
                val path = rootPath
                if (path != null && !File(path).isDirectory) showRootGone()
            }
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    /** Opens a root from the list (the folder screen is rebuilt for it). */
    fun openRoot(path: String) {
        prefs.edit().putString("root", path).apply()
        rootPath = path
        rootGone = false
        selecting = false
        if (drawerState.isOpen) scope.launch { drawerState.close() }
    }

    fun addRoot(path: String) {
        roots = RootList.add(prefs, roots, path)
        openRoot(path)
        pickingRoot = false
    }

    when {
        !hasAccess -> PermissionScreen(onRequestAccess)

        // First start, every saved root is gone, or "Switch root" after one disappeared.
        rootPath == null -> Column(Modifier.fillMaxSize()) {
            SavedRoots(
                roots = roots,
                onOpen = { openRoot(it) },
                onRemove = { roots = RootList.remove(prefs, roots, it) }
            )
            Box(Modifier.weight(1f)) {
                FolderPicker(
                    start = top,
                    existingRoots = roots,
                    canCancel = false,
                    onChosen = { checking = it },
                    onCancel = { }
                )
            }
        }

        rootGone -> RootGoneScreen(
            path = rootPath!!,
            onRetry = {
                if (File(rootPath!!).isDirectory) {
                    reopen++
                    rootGone = false
                }
            },
            onSwitch = {
                rootPath = null
                rootGone = false
            },
            onRemove = {
                roots = RootList.remove(prefs, roots, rootPath!!)
                rootPath = RootList.startRoot(prefs, roots)
                rootGone = false
            }
        )

        else -> {

            val repo = remember(rootPath, reopen) {
                TagRepo(File(rootPath!!))
            }

            LaunchedEffect(repo) {
                repo.load()
            }

            Box(Modifier.fillMaxSize()) {

                ModalNavigationDrawer(
                    drawerState = drawerState,
                    // Off while a photo, the settings screen, the picker or a selection is on top.
                    gesturesEnabled = viewer == null && folderNote == null && !settingsOpen && !pickingRoot &&
                            (!selecting || drawerState.isOpen),
                    drawerContent = {
                        ModalDrawerSheet(
                            modifier = Modifier.width(260.dp),
                            drawerContainerColor = Color(0xFF1E1E1E)
                        ) {
                            SidebarContent(
                                roots = roots,
                                active = rootPath!!,
                                open = drawerState.isOpen,
                                onSwitch = { openRoot(it) },
                                onRemove = { removeAsk = it },
                                onAdd = {
                                    scope.launch { drawerState.close() }
                                    pickingRoot = true
                                },
                                onSettings = {
                                    scope.launch { drawerState.close() }
                                    settingsOpen = true
                                }
                            )
                        }
                    }
                ) {
                    // key(): a different root gets a brand-new folder screen, so nothing of the
                    // old root (folder, filter, selection, scan) can leak into it.
                    key(rootPath!!, reopen) {
                        Browser(
                            root = rootPath!!,
                            prefs = prefs,
                            repo = repo,
                            viewerOpen = viewer != null,
                            onOpen = { viewer = it },
                            onOpenSidebar = { scope.launch { drawerState.open() } },
                            onSelecting = { selecting = it },
                            source = sourceFile,
                            onSourceDone = { sourceFile = null },
                            onFolderNote = { folderNote = it },
                            resumes = resumes,
                            onRootGone = { showRootGone() }
                        )
                    }
                }

                // Declared after the folder screen's Back handlers, so it wins: Back closes the
                // sidebar before it does anything else.
                BackHandler(enabled = drawerState.isOpen) {
                    scope.launch { drawerState.close() }
                }

                viewer?.let {
                    Viewer(
                        it,
                        repo,
                        onClose = { viewer = null },
                        onSource = { sourceFile = it; viewer = null }
                    )
                }

                folderNote?.let { folder ->
                    NoteEditor(folder, null, onClose = { folderNote = null })
                }

                if (settingsOpen) {
                    SettingsScreen(onClose = { settingsOpen = false })
                }

                removeAsk?.let { path ->
                    val name = File(path).name.ifEmpty { path }

                    if (path == rootPath) {
                        AlertDialog(
                            onDismissRequest = { removeAsk = null },
                            title = { Text("Can't remove the open root") },
                            text = { Text("Switch to another root first, then remove \"$name\".") },
                            confirmButton = {
                                TextButton(onClick = { removeAsk = null }) { Text("OK") }
                            }
                        )
                    } else {
                        AlertDialog(
                            onDismissRequest = { removeAsk = null },
                            title = { Text("Remove \"$name\" from the list?") },
                            text = {
                                Text(
                                    "Only the list entry is forgotten. The folder, your media and " +
                                            "its tag files stay exactly as they are. You can add it again later."
                                )
                            },
                            confirmButton = {
                                TextButton(onClick = {
                                    roots = RootList.remove(prefs, roots, path)
                                    removeAsk = null
                                }) { Text("Remove") }
                            },
                            dismissButton = {
                                TextButton(onClick = { removeAsk = null }) { Text("Cancel") }
                            }
                        )
                    }
                }

                // The picker for "Add root" sits over the folder screen, so cancelling
                // brings you back to exactly where you were.
                if (pickingRoot) {
                    // Declared before the picker's own Back handler: the picker goes up a
                    // folder first, and at its top level Back cancels.
                    BackHandler { pickingRoot = false }

                    Box(
                        Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.background)
                            .pointerInput(Unit) { detectTapGestures { } }
                    ) {
                        FolderPicker(
                            start = top,
                            existingRoots = roots,
                            canCancel = true,
                            onChosen = { checking = it },
                            onCancel = { pickingRoot = false }
                        )
                    }
                }
            }
        }
    }

    // Deep check of a chosen folder before it becomes a root.
    checking?.let { path ->
        AddRootCheckDialog(
            candidate = File(path),
            onPass = {
                checking = null
                addRoot(path)
            },
            onCancel = { checking = null }
        )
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


/** The saved roots, above the folder picker: open one, or forget one that is missing. */
@Composable
private fun SavedRoots(roots: List<String>, onOpen: (String) -> Unit, onRemove: (String) -> Unit) {
    if (roots.isEmpty()) return

    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(max = 220.dp)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text("Your roots", fontSize = 12.sp, color = Color.Gray)
        for (path in roots) {
            val exists = File(path).isDirectory
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(
                        File(path).name.ifEmpty { path },
                        fontSize = 14.sp,
                        lineHeight = 18.sp,
                        color = if (exists) Color.White else Color.Gray
                    )
                    Text(
                        if (exists) path else "missing | $path",
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = Color.Gray
                    )
                }
                TextButton(onClick = { if (exists) onOpen(path) else onRemove(path) }) {
                    Text(if (exists) "Open" else "Remove")
                }
            }
        }
        HorizontalDivider()
    }
}

/** Shown when the open root's folder is no longer there. */
@Composable
private fun RootGoneScreen(path: String, onRetry: () -> Unit, onSwitch: () -> Unit, onRemove: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.Center
    ) {
        Text("Folder not found", fontSize = 20.sp)
        Spacer(Modifier.height(8.dp))
        Text(path, fontSize = 13.sp, color = Color.Gray)
        Spacer(Modifier.height(16.dp))
        Button(onClick = onRetry) { Text("Retry") }
        OutlinedButton(onClick = onSwitch) { Text("Switch root") }
        TextButton(onClick = onRemove) { Text("Remove from list") }
    }
}


@Composable
fun FolderPicker(
    start: String,
    existingRoots: List<String>,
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

    // Why this folder cannot be a root (null = it can).
    val problem = remember(dir, existingRoots) {
        rootProblem(dir, existingRoots, top)
    }

    BackHandler(enabled = !atTop) {
        dir = dir.parentFile ?: top
    }

    Column(Modifier.fillMaxSize()) {

        Text(
            "Choose a root folder",
            fontSize = 20.sp,
            modifier = Modifier.padding(16.dp)
        )

        Text(
            dir.path,
            fontSize = 13.sp,
            modifier = Modifier.padding(horizontal = 16.dp)
        )

        if (problem != null) {
            Text(
                problem,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = Color(0xFFFFB74D),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 4.dp)
            )
        }

        Row(
            Modifier.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {

            Button(
                onClick = { onChosen(dir.path) },
                enabled = problem == null
            ) {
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
    onOpenSidebar: () -> Unit,
    onSelecting: (Boolean) -> Unit,
    source: File?,
    onSourceDone: () -> Unit,
    onFolderNote: (File) -> Unit,
    resumes: Int,
    onRootGone: () -> Unit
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

    // The folder that `listing` belongs to (it lags behind `current` while loading).
    var listingDir by remember { mutableStateOf<File?>(null) }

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

    var showTags by remember {
        mutableStateOf(false)
    }

    var showRootCheck by remember {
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

    // A tag picked with "Whole root" in the manager: applied once we are at the root.
    var pendingPick by remember { mutableStateOf<String?>(null) }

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

    val gridSize = AppSettings.gridSize

    // Large tiles are twice as wide, so their pictures are decoded bigger.
    val thumbPx = remember(density, gridSize) {
        with(density) {
            (if (gridSize == 2) 208.dp else 128.dp).roundToPx()
        }
    }

    val atRoot = current.path == rootFile.path

    BackHandler(enabled = !atRoot) {
        goTo(current.parentFile ?: rootFile, true)
    }

    // The folder can vanish (renamed or deleted elsewhere): go up to the nearest one left.
    LaunchedEffect(current, reload, resumes) {
        if (current.isDirectory) return@LaunchedEffect
        if (!rootFile.isDirectory) {
            onRootGone()
        } else {
            var dir = current.parentFile ?: rootFile
            while (dir.path != rootFile.path && !dir.isDirectory) {
                dir = dir.parentFile ?: rootFile
            }
            goTo(dir, true)
        }
    }

    LaunchedEffect(current, reload) {

        loading = true

        listing = Listing(emptyList(), "Loading...")

        listing = withContext(Dispatchers.IO) {
            loadFolder(current)
        }

        listingDir = current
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

    // Names of the files that have a note, read once per folder (again after a save or reload).
    val noteCache = remember(current, reload, NoteFiles.version) { HashMap<String, Set<String>>() }

    fun notedIn(folder: File): Set<String> = noteCache.getOrPut(folder.path) {
        NoteFiles.read(folder).getOrNull()?.files?.keys ?: emptySet()
    }

    fun hasNote(rel: String): Boolean {
        val file = File(current, rel)
        return file.name in notedIn(file.parentFile ?: return false)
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

    val subMedia = remember(subActive, scan, compiledQuery, repo.version, sortKey, ascending, NoteFiles.version) {
        if (!subActive) emptyList()
        else sortEntries(
            matchScanned(scan.folders, repo, compiledQuery) { notedIn(it) }, sortKey, ascending
        )
    }

    // The media list that the viewer, Select all and Between use. Follows the filter.
    val media = remember(allMedia, compiledQuery, tagFiles, filterActive, subActive, subMedia, noteCache) {
        when {
            subActive -> subMedia
            !filterActive -> allMedia
            else -> allMedia.filter {
                var ids = tagFiles[it.name] ?: emptyList()
                if (compiledQuery.usesNotes && it.name in notedIn(current)) ids = ids + NOTED_ID
                compiledQuery.matches(ids, it)
            }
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
        scan.done -> "Scanned ${scan.fileCount} files in ${scan.folderCount} folders"
        else -> "Scanning... ${scan.fileCount} files in ${scan.folderCount} folders"
    }

    val countText = when {
        subActive -> "${media.size} of ${scan.fileCount} files shown (with subfolders)"
        filterActive -> "${media.size} of ${allMedia.size} files shown"
        else -> "${sorted.size} items"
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

    // Selects everything between the last two selected files (in the order you selected them),
    // using their places in the grid. The last selected file stays the "last" one afterwards,
    // so the next Between continues from it.
    fun selectBetween() {
        val inGrid = media.map { it.rel }.toSet()
        val order = selected.filter { it in inGrid }
        if (order.size < 2) return

        val prev = order[order.size - 2]
        val last = order.last()
        val a = media.indexOfFirst { it.rel == prev }
        val b = media.indexOfFirst { it.rel == last }
        val range = media.subList(minOf(a, b), maxOf(a, b) + 1).map { it.rel }

        selected = ((selected - last) + range - last) + last
    }

    // Tells the sidebar whether we are selecting (its swipe is off while selecting).
    LaunchedEffect(selecting) { onSelecting(selecting) }

    // Back leaves selection mode first (declared after the folder Back, so it wins).
    BackHandler(enabled = selecting) {
        selecting = false
        selected = emptySet()
    }

    // A new filter always starts at the top.
    LaunchedEffect(activeQuery, subActive) {
        if (!loading) gridState.scrollToItem(0)
    }

    // When the list changes (folder, sort, filter, reload): restore the saved position, or go to the top.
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

    val hasFolderNote = remember(current, reload, NoteFiles.version) {
        NoteFiles.read(current).getOrNull()?.folder != null
    }

    // ---- Source: jump to a file in its own folder ----

    // The file that is flashing right now.
    var flashName by remember(current) { mutableStateOf<String?>(null) }

    LaunchedEffect(current, pendingPick) {
        val name = pendingPick ?: return@LaunchedEffect
        if (current.path != rootFile.path) return@LaunchedEffect
        subMode = true
        onFilterChange(name)
        pendingPick = null
    }

    // Step 1: go to the file's folder, without filter or subfolder mode.
    LaunchedEffect(source) {
        val dir = source?.parentFile ?: return@LaunchedEffect
        if (dir.path != current.path) {
            val leaving = current.path
            val wasFiltered = !activeQuery.isEmpty
            goTo(dir, false)
            // A scroll position inside filtered results means nothing later.
            if (wasFiltered) positions.remove(leaving)
        } else {
            filterText = ""
            activeQuery = ParsedQuery(emptyList(), emptyList())
            subMode = false
            subAsk = false
        }
    }

    // Step 2: once that folder is listed, scroll to the file. Declared after the other
    // scroll effects, so it wins over "go to the top".
    LaunchedEffect(source, listingDir, loading, filterActive) {
        val target = source ?: return@LaunchedEffect
        val dir = target.parentFile?.path
        if (loading || filterActive || current.path != dir || listingDir?.path != dir) {
            return@LaunchedEffect
        }
        val i = sorted.indexOfFirst { !it.isDir && it.name == target.name }
        if (i >= 0) {
            // A third of the way down the screen, not glued to the top edge.
            gridState.scrollToItem(i, -gridState.layoutInfo.viewportSize.height / 3)
            flashName = target.name
        }
        onSourceDone()
    }

    LaunchedEffect(flashName) {
        if (flashName != null) {
            delay(1800)
            flashName = null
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

        if (!selecting) {
            Row(verticalAlignment = Alignment.CenterVertically) {

                Row(
                    Modifier
                        .weight(1f)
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

                // Three-dot menu. (The variable is still called sortMenu; it now
                // means "the menu is open".)
                Box {

                    IconBtn(
                        Ic.MORE,
                        onClick = { sortMenu = true },
                        boxSize = 40,
                        iconSize = 22
                    )

                    DropdownMenu(
                        expanded = sortMenu,
                        onDismissRequest = { sortMenu = false }
                    ) {

                        // Stats (temporary, plain text)
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            Text(countText, fontSize = 12.sp, color = Color.Gray)
                            if (scanText.isNotEmpty()) {
                                Text(scanText, fontSize = 12.sp, color = Color.Gray)
                            }
                            Text(listing.stats, fontSize = 12.sp, color = Color.Gray)
                        }

                        HorizontalDivider()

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

                        HorizontalDivider()

                        DropdownMenuItem(
                            text = {
                                Text(if (hasFolderNote) "Folder note  \u2022" else "Folder note")
                            },
                            onClick = {
                                sortMenu = false
                                focusManager.clearFocus()
                                onFolderNote(current)
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Tags") },
                            onClick = {
                                sortMenu = false
                                showTags = true
                            }
                        )

                        DropdownMenuItem(
                            text = { Text("Nested root check (temporary)") },
                            onClick = {
                                sortMenu = false
                                showRootCheck = true
                            }
                        )
                    }
                }
            }
        }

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

        if (showTags) {
            TagManager(
                repo, current, rootFile,
                fileNames = listing.entries.filter { !it.isDir }.map { it.name },
                hasSubfolders = listing.entries.any { it.isDir },
                onPick = { name, range ->
                    showTags = false
                    if (range == 2 && current.path != rootFile.path) {
                        val leaving = current.path
                        val wasFiltered = !activeQuery.isEmpty
                        pendingPick = name
                        goTo(rootFile, false)
                        if (wasFiltered) positions.remove(leaving)
                    } else {
                        subMode = range != 0
                        onFilterChange(name)
                    }
                },
                onClose = { showTags = false }
            )
        }

        if (showRootCheck) {
            RootCheckDialog(rootFile) { showRootCheck = false }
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
                SubfoldersSwitch(
                    checked = subMode,
                    onClick = {
                        if (AppSettings.askSubfolders) subAsk = true
                        else subMode = !subMode
                    }
                )
            }
        }

        HorizontalDivider(
            Modifier.padding(top = 4.dp)
        )

        PullReload(
            refreshing = refreshing,
            onRefresh = { reloadNow() },
            modifier = Modifier.weight(1f)
        ) {

            LazyVerticalGrid(
                columns = when (gridSize) {
                    0 -> GridCells.Fixed(4)
                    2 -> GridCells.Fixed(2)
                    else -> GridCells.Adaptive(110.dp)
                },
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
                            px = thumbPx,
                            onClick = {
                                if (!selecting) goTo(file, false)
                            }
                        )

                    } else {

                        MediaTile(
                            file, e.isVideo, thumbPx,
                            paused = viewerOpen && (e.ext == "gif" || e.ext == "webp"),
                            tagCount = repo.activeTagsOfRel(current, e.rel).size,
                            marks = repo.activeTagsOfRel(current, e.rel)
                                .filter { it.id < 0 }
                                .map { it.id },
                            // Subfolder results: the folder path. Otherwise the name, if wanted.
                            caption = when {
                                subActive ->
                                    if ('/' in e.rel) e.rel.substringBeforeLast('/') else null
                                AppSettings.showFileNames -> e.name
                                else -> null
                            },
                            captionIsPath = subActive,
                            selecting = selecting,
                            selected = e.rel in selected,
                            flash = e.rel == flashName,
                            hasNote = hasNote(e.rel),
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
                    modifier = Modifier
                        .align(Alignment.TopCenter)
                        .padding(top = 32.dp)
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
/** The cover file name. Matching ignores letter case. */
const val COVER_NAME = "cover.jpg"

/**
 * What a folder tile needs. [image] = the file drawn on the tile: the cover when there is a
 * good one, otherwise the newest image or video of the folder, otherwise null (plain tile).
 * [problem] = a short warning about cover.jpg (shown as a small pill), or null.
 */
class FolderInfo(
    val count: Int,
    val image: File?,
    val isCover: Boolean,
    val isVideo: Boolean,
    val problem: String?
)

/**
 * Remembers each folder's item count and tile image while the app runs, so scrolling back is
 * instant. Rechecked when the folder's modified date changes; cleared by reload.
 */
object FolderCounts {
    private val cache = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, FolderInfo>>()
    private val gate = kotlinx.coroutines.sync.Semaphore(2)

    fun cached(dir: File): FolderInfo? = cache[dir.path]?.second

    fun clear() = cache.clear()

    suspend fun info(dir: File): FolderInfo? = withContext(Dispatchers.IO) {
        val preview = AppSettings.newestPreview
        val mtime = dir.lastModified()
        val hit = cache[dir.path]
        if (hit != null && hit.first == mtime) return@withContext hit.second

        gate.withPermit {
            val files = dir.listFiles()
            if (files == null) {
                null
            } else {
                var count = 0
                var coverCount = 0
                var coverFile: File? = null
                val media = ArrayList<File>()

                // Names only in this pass; no file is touched yet.
                for (f in files) {
                    val name = f.name
                    if (name.startsWith(".")) continue
                    count++
                    if (name.equals(COVER_NAME, ignoreCase = true)) {
                        coverCount++
                        coverFile = f
                        continue
                    }
                    val ext = name.substringAfterLast('.', "").lowercase()
                    if (preview && (ext in IMAGE_EXT || ext in VIDEO_EXT)) media.add(f)
                }

                var image: File? = null
                var isCover = false
                var isVideo = false
                var problem: String? = null

                val cf = coverFile
                when {
                    coverCount > 1 -> problem = "$coverCount covers"
                    cf != null -> when {
                        !cf.isFile -> problem = "bad cover"
                        cf.length() == 0L -> problem = "empty cover"
                        else -> {
                            image = cf
                            isCover = true
                        }
                    }
                }

                // No good cover: the newest image or video (this reads each file's date).
                if (image == null && media.isNotEmpty()) {
                    var newest: File? = null
                    var newestTime = Long.MIN_VALUE
                    for (f in media) {
                        val t = f.lastModified()
                        if (t > newestTime) {
                            newestTime = t
                            newest = f
                        }
                    }
                    image = newest
                    isVideo = newest != null &&
                            newest.name.substringAfterLast('.', "").lowercase() in VIDEO_EXT
                }

                val result = FolderInfo(count, image, isCover, isVideo, problem)
                cache[dir.path] = mtime to result
                result
            }
        }
    }
}

@Composable
fun FolderTile(
    dir: File,
    reloadKey: Int,
    px: Int,
    onClick: () -> Unit
) {

    // Shows the remembered info immediately; relists only if the folder changed.
    val info by produceState<FolderInfo?>(FolderCounts.cached(dir), dir, reloadKey, AppSettings.newestPreview) {        if (value == null) delay(100)
        FolderCounts.info(dir)?.let { value = it }
    }

    val ctx = LocalContext.current

    val image = info?.image
    val isVideo = info?.isVideo == true

    // Set when the image cannot be decoded. Reload tries again.
    var failed by remember(dir, image, reloadKey) { mutableStateOf(false) }

    // Videos wait 150 ms before loading, like the file tiles.
    var ready by remember(image) { mutableStateOf(!isVideo) }
    if (isVideo) {
        LaunchedEffect(image) {
            delay(150)
            ready = true
        }
    }

    val showImage = image != null && !failed

    // A broken cover.jpg is reported; a broken "newest file" just falls back to the plain tile.
    val problem: String? =
        if (failed && info?.isCover == true) "bad cover" else info?.problem

    val countText = info?.let { "${it.count} items" } ?: ""

    val hasNote by produceState(false, dir, reloadKey, NoteFiles.version) {
        value = withContext(Dispatchers.IO) { NoteFiles.read(dir).getOrNull()?.folder != null }
    }

    val request = remember(image, px) {
        image?.let {
            ImageRequest.Builder(ctx)
                .data(it)
                .size(px)
                .scale(Scale.FILL)
                .build()
        }
    }

    Box(
        Modifier
            .aspectRatio(1f)
            .background(Color(0xFF2A2A2A))
            .clickable(onClick = onClick)
    ) {

        if (showImage) {

            if (ready && request != null) {
                AsyncImage(
                    model = request,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                    onError = { failed = true }
                )
            }

            Column(
                Modifier
                    .align(Alignment.BottomStart)
                    .fillMaxWidth()
                    .background(Color(0x99000000))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(
                    dir.name,
                    fontSize = 10.sp,
                    lineHeight = 12.sp,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    countText,
                    fontSize = 9.sp,
                    lineHeight = 12.sp,
                    color = Color(0xFFCCCCCC)
                )
            }

        } else {

            Column(
                Modifier
                    .fillMaxSize()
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
                    countText,
                    fontSize = 11.sp,
                    color = Color.Gray
                )
            }
        }

        Row(
            Modifier
                .align(Alignment.TopStart)
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (hasNote) NoteBadge()
            if (problem != null) {
                Text(
                    "\u26A0 $problem",
                    fontSize = 10.sp,
                    color = Color(0xFFFFB74D),
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(Color(0xAA000000))
                        .padding(horizontal = 5.dp, vertical = 1.dp)
                )
            }
        }
    }
}

/** The small "this has a note" mark on a tile. */
@Composable
private fun NoteBadge(modifier: Modifier = Modifier) {
    Box(
        modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color(0xAA000000))
            .padding(3.dp)
    ) {
        Canvas(Modifier.size(12.dp)) { drawIcon(Ic.NOTE, Color.White) }
    }
}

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
    caption: String? = null,
    captionIsPath: Boolean = false,
    marks: List<Int> = emptyList(),
    flash: Boolean = false,
    hasNote: Boolean = false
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

    // The square picture, plus a caption under it when there is one (then it is a card).
    Column(
        Modifier
            .clip(RoundedCornerShape(if (caption != null) 6.dp else 0.dp))
            .background(Color(0xFF1E1E1E))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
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

            if (marks.isNotEmpty()) {

                // Color tags only (ids -1 to -8), most important first.
                val colorIds = marks.filter { it in -8..-1 }.sortedDescending()
                val outline = colorIds.firstOrNull()?.let { reservedColor(it) }

                if (outline != null) {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .border(3.dp, outline)
                    )
                }

                Row(
                    Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color(0xAA000000))
                        .padding(horizontal = 5.dp, vertical = 3.dp),
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    colorIds.forEach { id ->
                        Box(
                            Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(reservedColor(id))
                                .border(0.5.dp, Color(0x88FFFFFF), CircleShape)
                        )
                    }
                    if (-9 in marks) {
                        Text(
                            "\u2691",
                            fontSize = 11.sp,
                            lineHeight = 11.sp,
                            color = Color(0xFFBDBDBD)
                        )
                    }
                }
            }

            if (hasNote) {
                // Moves right while selecting, to leave room for the check circle.
                NoteBadge(
                    Modifier
                        .align(Alignment.TopStart)
                        .padding(start = if (selecting) 32.dp else 4.dp, top = 4.dp)
                )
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

            // Two soft white pulses after "Source".
            val glow = remember { Animatable(0f) }
            LaunchedEffect(flash) {
                if (flash) {
                    repeat(2) {
                        glow.animateTo(1f, tween(250))
                        glow.animateTo(0f, tween(550))
                    }
                } else {
                    glow.snapTo(0f)
                }
            }
            if (flash) {
                Box(
                    Modifier
                        .fillMaxSize()
                        .alpha(glow.value)
                        .background(Color(0x66FFFFFF))
                        .border(3.dp, Color.White)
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
        if (caption != null) TileCaption(caption, captionIsPath)
    }
}

/** At most two lines. A name is cut at the end; a path keeps its deepest folders. */
@Composable
private fun TileCaption(text: String, isPath: Boolean) {
    val (size, line) = when (AppSettings.gridSize) {
        0 -> 9.sp to 11.sp
        2 -> 12.sp to 15.sp
        else -> 10.sp to 13.sp
    }
    val style = LocalTextStyle.current.merge(TextStyle(fontSize = size, lineHeight = line))

    BoxWithConstraints(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 3.dp)
    ) {
        val measurer = rememberTextMeasurer()
        val width = constraints.maxWidth

        val shown = remember(text, isPath, width, style) {
            fun fits(t: String) = measurer.measure(
                t, style, constraints = Constraints(maxWidth = width)
            ).lineCount <= 2

            if (!isPath || fits(text)) text
            else {
                val parts = text.split('/')
                // Drop folders from the front; if the last one alone is too long, cut letters.
                (1 until parts.size).asSequence()
                    .map { "\u2026/" + parts.drop(it).joinToString("/") }
                    .firstOrNull { fits(it) }
                    ?: (parts.last().length downTo 1).asSequence()
                        .map { "\u2026" + parts.last().takeLast(it) }
                        .firstOrNull { fits(it) }
                    ?: text
            }
        }

        Text(
            shown,
            style = style,
            color = Color(0xFFDDDDDD),
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
    }
}


// ---------- Viewer ----------

data class ViewerRequest(
    val dir: File,
    val items: List<Entry>,
    val start: Int
)


@Composable
fun Viewer(
    req: ViewerRequest,
    repo: TagRepo,
    onClose: () -> Unit,
    onSource: (File) -> Unit
) {
    var playingIdx by remember { mutableStateOf<Int?>(null) }
    var showBars by remember { mutableStateOf(true) }
    var showTags by remember { mutableStateOf(false) }
    var showNote by remember { mutableStateOf(false) }
    val pager = rememberPagerState(initialPage = req.start.coerceAtLeast(0)) { req.items.size }
    val scope = rememberCoroutineScope()

    // temporary in case I change my mind
//    val view = LocalView.current
//    DisposableEffect(Unit) {
//        val window = (view.context as Activity).window
//        val c = WindowCompat.getInsetsController(window, view)
//        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
//        c.hide(WindowInsetsCompat.Type.systemBars())
//        onDispose { c.show(WindowInsetsCompat.Type.systemBars()) }
//    }

    // The status bar stays hidden. The navigation bar (your phone's bottom buttons)
    // is shown while the viewer UI is shown, and hidden when the UI is hidden.
    val view = LocalView.current
    val insets = remember(view) {
        WindowCompat.getInsetsController((view.context as Activity).window, view)
    }
    DisposableEffect(Unit) {
        insets.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        onDispose { insets.show(WindowInsetsCompat.Type.systemBars()) }
    }
    // The player always hides the navigation bar; the viewer follows its own UI toggle.
    LaunchedEffect(showBars, playingIdx) {
        insets.hide(WindowInsetsCompat.Type.statusBars())
        if (showBars && playingIdx == null) insets.show(WindowInsetsCompat.Type.navigationBars())
        else insets.hide(WindowInsetsCompat.Type.navigationBars())
    }

    // Back closes the player first, then the tag sheet, then the viewer.
    BackHandler {
        if (playingIdx != null) playingIdx = null
        else if (showTags) showTags = false
        else onClose()
    }

    Box(Modifier
        .fillMaxSize()
        .background(Color.Black)) {

        Column(Modifier.fillMaxSize()) {

            // The image area. It gets shorter when the tag sheet is open.
            Box(Modifier
                .weight(1f)
                .fillMaxWidth()) {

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
                        val ctx = LocalContext.current
                        val item = req.items[pager.currentPage]
                        // Tapping the name (or the path under it) copies the file name.
                        Column(
                            Modifier
                                .weight(1f)
                                .clickable {
                                    ctx.getSystemService(ClipboardManager::class.java)
                                        .setPrimaryClip(ClipData.newPlainText("File name", item.name))
                                }
                                .padding(vertical = 6.dp)
                        ) {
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
                        val noteFile = File(req.dir, item.rel)
                        val hasNote = remember(noteFile.path, NoteFiles.version) {
                            noteFile.parentFile?.let {
                                NoteFiles.read(it).getOrNull()?.get(noteFile.name)
                            } != null
                        }
                        IconBtn(
                            Ic.NOTE,
                            onClick = { showNote = true },
                            tint = if (hasNote) Color(0xFF8AB4F8) else Color.White
                        )
                        IconBtn(
                            Ic.TAG,
                            onClick = { showTags = !showTags },
                            tint = if (showTags) Color(0xFF8AB4F8) else Color.White
                        )
                        // Actions for this one file.
                        var menuOpen by remember { mutableStateOf(false) }
                        Box {
                            IconBtn(Ic.MORE, onClick = { menuOpen = true })
                            DropdownMenu(
                                expanded = menuOpen,
                                onDismissRequest = { menuOpen = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("Source") },
                                    onClick = {
                                        menuOpen = false
                                        onSource(File(req.dir, item.rel))
                                    }
                                )
                            }
                        }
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

        if (showNote) {
            val file = File(req.dir, req.items[pager.currentPage].rel)
            file.parentFile?.let { folder ->
                key(file.path) {
                    NoteEditor(folder, file.name, onClose = { showNote = false })
                }
            }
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
    var loop by remember { mutableStateOf(AppSettings.loopVideos) }
    val player = remember(file) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(file)))
            repeatMode = if (loop) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
            prepare()
            playWhenReady = true
        }
    }
    DisposableEffect(player) { onDispose { player.release() } }

    // Pause when you leave the app (another app, home screen, screen off).
    // It stays paused when you come back.
    val activity = ctx as ComponentActivity
    DisposableEffect(player, activity) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) player.pause()
        }
        activity.lifecycle.addObserver(observer)
        onDispose { activity.lifecycle.removeObserver(observer) }
    }

    var isPlaying by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var scrubbing by remember { mutableStateOf(false) }
    var scrubValue by remember { mutableFloatStateOf(0f) }

    // One tap on the video hides or shows the back button and the controls.
    var showUi by remember { mutableStateOf(true) }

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
            // Also keeps taps from reaching the viewer below.
            .pointerInput(Unit) { detectTapGestures { showUi = !showUi } }
    ) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply { useController = false }
            },
            update = { it.player = player },
            modifier = Modifier.fillMaxSize()
        )

        if (showUi) {
            IconBtn(
                Ic.BACK,
                onClick = onClose,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .displayCutoutPadding()
                    .padding(4.dp)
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
}


enum class Ic { PLAY, PAUSE, NEXT, PREV, LOOP, BACK, TAG, CLOSE, MORE, NOTE }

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
        Ic.NOTE -> {
            // A sheet of paper with three lines.
            val line = w * 0.09f
            drawRect(color, Offset(w * 0.2f, h * 0.1f), Size(w * 0.6f, h * 0.8f), style = Stroke(line))
            for (y in listOf(0.34f, 0.5f, 0.66f)) {
                drawLine(color, Offset(w * 0.32f, h * y), Offset(w * 0.68f, h * y), line)
            }
        }
        Ic.MORE -> {
            drawCircle(color, radius = w * 0.09f, center = Offset(w * 0.5f, h * 0.2f))
            drawCircle(color, radius = w * 0.09f, center = Offset(w * 0.5f, h * 0.5f))
            drawCircle(color, radius = w * 0.09f, center = Offset(w * 0.5f, h * 0.8f))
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

/** Outline and dot color of a built-in color tag (ids -1 to -8; see RESERVED_NAMES). */
fun reservedColor(id: Int): Color = when (id) {
    -1 -> Color(0xFFE53935)   // red
    -2 -> Color(0xFFFB8C00)   // orange
    -3 -> Color(0xFFFDD835)   // yellow
    -4 -> Color(0xFF9CCC3C)   // lime
    -5 -> Color(0xFF43A047)   // green
    -6 -> Color(0xFF8E24AA)   // purple
    -7 -> Color(0xFFEC407A)   // pink
    -8 -> Color.White         // white
    else -> Color.Gray
}
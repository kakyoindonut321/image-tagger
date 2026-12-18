package com.example.tagger

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File

// =====================================================================
// TagRepo (milestone 5, stage 2): the one object the rest of the app
// talks to for tags. It holds the tag list and the tags of every folder
// visited so far, and saves through TagFiles. It has no screens.
// One TagRepo exists per root folder; it lives in App.
// =====================================================================

/** Returns null if the name is allowed, otherwise a short message saying why not. */
fun validateTagName(name: String, catalog: TagCatalog): String? {
    if (name.isEmpty()) return "Type a name first"
    if (name.any { it.isWhitespace() }) return "No spaces allowed. Use _ instead"
    if (name.contains('|')) return "The | character is not allowed"
    if (name.startsWith("-")) return "A tag cannot start with -"

    val bad = name.codePoints().toArray().firstOrNull { cp ->
        !(Character.isLetterOrDigit(cp) ||
                cp == '_'.code || cp == '.'.code || cp == '\''.code || cp == '-'.code)
    }
    if (bad != null) return "The character ${String(Character.toChars(bad))} is not allowed"

    if (name != name.lowercase()) return "Use lowercase letters only"
    if (name == "untagged") return "\"untagged\" is a reserved word"
    if (catalog.byName(name) != null) return "That tag already exists"
    return null
}


class TagRepo(val rootDir: File) {

    /** The master tag list. Changes make the screen update. */
    var catalog by mutableStateOf(TagCatalog())
        private set

    /** One line describing how loading went. For the debug screen. */
    var status by mutableStateOf("Loading tags...")
        private set

    /** Goes up on every change, so screens that read tags know to redraw. */
    var version by mutableIntStateOf(0)
        private set

    private var rootBroken = false
    private val folderFiles = HashMap<String, Map<String, List<Int>>>()
    private val brokenFolders = HashSet<String>()

    // Only one change at a time, so two saves can never overlap.
    private val lock = Mutex()


    /** Reads the root .tags.json. Call once when the root is opened. */
    suspend fun load(): Unit = lock.withLock {
        val r = withContext(Dispatchers.IO) { TagFiles.readRoot(rootDir) }

        when (r) {
            is ReadResult.Missing -> {
                folderFiles[rootDir.path] = emptyMap()
                status = "No tag file in the root yet"
            }

            is ReadResult.Loaded -> {
                catalog = r.value.catalog
                folderFiles[rootDir.path] = r.value.files
                status = "Loaded ${catalog.active.size} tags" +
                        if (r.fromBackup) " (from BACKUP, main file was damaged)" else ""
            }

            is ReadResult.Broken -> {
                rootBroken = true
                folderFiles[rootDir.path] = emptyMap()
                status = "Root tag file is damaged. Saving is switched off. ${r.message}"
            }
        }
        version++
    }

    /** Reads a folder's tag file the first time it is needed. Safe to call again. */
    suspend fun ensureLoaded(dir: File): Unit = lock.withLock {
        val key = dir.path
        if (key == rootDir.path) return@withLock
        if (folderFiles.containsKey(key) || key in brokenFolders) return@withLock

        when (val r = withContext(Dispatchers.IO) { TagFiles.readFolder(dir) }) {
            is ReadResult.Missing -> folderFiles[key] = emptyMap()
            is ReadResult.Loaded -> folderFiles[key] = r.value.files
            is ReadResult.Broken -> brokenFolders.add(key)
        }
        version++
    }

    /** Tag ids on one file. Reading this inside a screen makes the screen update on changes. */
    fun tagsOf(dir: File, fileName: String): List<Int> {
        version // subscribe
        return folderFiles[dir.path]?.get(fileName) ?: emptyList()
    }

    fun isFolderBroken(dir: File): Boolean = dir.path in brokenFolders


    /** Creates a tag. Returns null on success, or a message to show. */
    suspend fun createTag(name: String): String? = lock.withLock {
        if (rootBroken) return@withLock "Root tag file is damaged. Saving is switched off"

        val problem = validateTagName(name, catalog)
        if (problem != null) return@withLock problem

        val newCatalog = catalog.withNewTag(name).first
        val rootFiles = folderFiles[rootDir.path] ?: emptyMap()

        val err = withContext(Dispatchers.IO) {
            TagFiles.writeRoot(rootDir, RootFile(newCatalog, rootFiles))
        }
        if (err != null) return@withLock "Could not save: $err"

        catalog = newCatalog
        version++
        null
    }

    /** Adds the tag to the file if missing, removes it if present. Returns null or a message. */
    suspend fun toggleTag(dir: File, fileName: String, tagId: Int): String? = lock.withLock {
        if (rootBroken) return@withLock "Root tag file is damaged. Saving is switched off"

        val key = dir.path
        if (key in brokenFolders) return@withLock "This folder's tag file is damaged. Saving is switched off here"

        val files = folderFiles[key] ?: return@withLock "This folder's tags are not loaded yet"

        val old = files[fileName] ?: emptyList()
        val updated = if (tagId in old) old - tagId else old + tagId
        val newFiles =
            if (updated.isEmpty()) files - fileName else files + (fileName to updated)

        val cat = catalog

        val err = withContext(Dispatchers.IO) {
            if (key == rootDir.path) {
                TagFiles.writeRoot(dir, RootFile(cat, newFiles))
            } else {
                // The folder keeps a small copy of "id -> name" for the tags it uses.
                val names = newFiles.values.flatten().toSet()
                    .mapNotNull { id -> cat.byId(id)?.let { id to it.name } }
                    .toMap()
                TagFiles.writeFolder(dir, FolderFile(names, newFiles))
            }
        }
        if (err != null) return@withLock "Could not save: $err"

        folderFiles[key] = newFiles
        version++
        null
    }
}

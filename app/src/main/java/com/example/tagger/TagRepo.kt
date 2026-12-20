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
// TagRepo (milestone 5, stage 3): the one object the rest of the app
// talks to for tags. It holds the tag list and the tags of every folder
// visited so far, saves through TagFiles, and keeps folders in sync with
// the master list when they are opened. It has no screens.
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
    if (isReservedName(name)) return "\"$name\" is a built-in tag"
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

    /** One line describing what the last folder open did (sync rules). For the debug screen. */
    var lastSync by mutableStateOf("")
        private set

    /** Goes up on every change, so screens that read tags know to redraw. */
    var version by mutableIntStateOf(0)
        private set

    private var rootBroken = false

    // Tags per file, for every folder visited so far (the root's entries too).
    private val folderFiles = HashMap<String, Map<String, List<Int>>>()

    // The "id -> name" copy each subfolder file currently holds on disk.
    private val folderNames = HashMap<String, Map<Int, String>>()

    private val brokenFolders = HashSet<String>()

    // Only one change at a time, so two saves can never overlap.
    private val lock = Mutex()


    // ---------- Loading ----------

    /** Reads the root .tags.json. Call once when the root is opened. */
    suspend fun load(): Unit = lock.withLock {
        loadRootInternal()
        version++
    }

    // Must be called while holding the lock.
    private suspend fun loadRootInternal() {
        val r = withContext(Dispatchers.IO) { TagFiles.readRoot(rootDir) }

        when (r) {
            is ReadResult.Missing -> {
                rootBroken = false
                catalog = TagCatalog()
                folderFiles[rootDir.path] = emptyMap()
                status = "No tag file in the root yet"
            }

            is ReadResult.Loaded -> {
                rootBroken = false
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
    }

    /** Reads a folder's tag file the first time it is needed. Safe to call again. */
    suspend fun ensureLoaded(dir: File): Unit = lock.withLock {
        val key = dir.path
        if (key == rootDir.path) return@withLock
        if (folderFiles.containsKey(key) || key in brokenFolders) return@withLock

        readFolderInternal(dir)
        version++
    }

    // Must be called while holding the lock. Returns false if the file is damaged.
    private suspend fun readFolderInternal(dir: File): Boolean {
        val key = dir.path
        brokenFolders.remove(key)

        return when (val r = withContext(Dispatchers.IO) { TagFiles.readFolder(dir) }) {
            is ReadResult.Missing -> {
                folderFiles[key] = emptyMap()
                folderNames[key] = emptyMap()
                true
            }

            is ReadResult.Loaded -> {
                folderFiles[key] = r.value.files
                folderNames[key] = r.value.names
                true
            }

            is ReadResult.Broken -> {
                brokenFolders.add(key)
                lastSync = "Damaged tag file in ${dir.name}: ${r.message}"
                false
            }
        }
    }


    // ---------- Opening a folder: load + sync rules ----------

    /**
     * Call whenever a folder is opened.
     * - Reads its tag file if not read yet, or always when [force] is true (Reload).
     * - Removes tag ids that were deleted in the master list.
     * - Refreshes the folder's "id -> name" copy if a tag was renamed.
     * It only writes to disk if something actually changed.
     * Ids the master list has never heard of are left untouched (decision for later).
     */
    suspend fun openFolder(dir: File, force: Boolean): Unit = lock.withLock {
        val key = dir.path
        val isRoot = key == rootDir.path

        if (isRoot) {
            if (force) loadRootInternal()
        } else if (force || !folderFiles.containsKey(key)) {
            if (!readFolderInternal(dir)) {
                version++
                return@withLock
            }
        }

        if (rootBroken || key in brokenFolders) {
            version++
            return@withLock
        }

        val files = folderFiles[key] ?: emptyMap()
        val stored = folderNames[key] ?: emptyMap()
        val cat = catalog

        val deletedIds = cat.tags.filter { it.deleted }.map { it.id }.toSet()

        var stripped = 0
        val cleanFiles = LinkedHashMap<String, List<Int>>()
        for ((name, ids) in files) {
            val kept = ids.filter { it !in deletedIds }
            stripped += ids.size - kept.size
            if (kept.isNotEmpty()) cleanFiles[name] = kept
        }

        val wantedNames = namesFor(cleanFiles, stored)
        val unknown = cleanFiles.values.flatten().toSet().count { cat.byId(it) == null }

        val namesChanged = !isRoot && cleanFiles.isNotEmpty() && wantedNames != stored

        if (stripped > 0 || namesChanged) {
            val err = withContext(Dispatchers.IO) {
                if (isRoot) TagFiles.writeRoot(dir, RootFile(cat, cleanFiles))
                else TagFiles.writeFolder(dir, FolderFile(wantedNames, cleanFiles))
            }

            if (err != null) {
                lastSync = "Opened ${dir.name}: could not save the sync. $err"
                version++
                return@withLock
            }

            folderFiles[key] = cleanFiles
            if (!isRoot) folderNames[key] = if (cleanFiles.isEmpty()) emptyMap() else wantedNames
        }

        lastSync = "Opened ${dir.name}: removed $stripped deleted tag marks, " +
                "names ${if (namesChanged) "refreshed" else "already right"}, " +
                "$unknown unknown id(s)"
        version++
    }


    // ---------- Reading tags ----------

    /** Tag ids on one file. Reading this inside a screen makes the screen update on changes. */
    fun tagsOf(dir: File, fileName: String): List<Int> {
        version // subscribe
        return folderFiles[dir.path]?.get(fileName) ?: emptyList()
    }

    /** How many files in this folder carry each tag id. Updates the screen on changes. */
    fun tagCounts(dir: File): Map<Int, Int> {
        version // subscribe
        val out = HashMap<Int, Int>()
        val files = folderFiles[dir.path] ?: return out
        for (ids in files.values) for (id in ids) out[id] = (out[id] ?: 0) + 1
        return out
    }

    /** The live (not deleted) tags on one file, with names. Updates the screen on changes. */
    fun activeTagsOf(dir: File, fileName: String): List<Tag> {
        val ids = tagsOf(dir, fileName)
        return ids.mapNotNull { catalog.byId(it) }.filter { !it.deleted }
    }

    /** For the given files: how many of them carry each tag id. Updates the screen on changes. */
    fun tagCountsFor(dir: File, fileNames: Collection<String>): Map<Int, Int> {
        version // subscribe
        val out = HashMap<Int, Int>()
        val files = folderFiles[dir.path] ?: return out
        for (n in fileNames) {
            val ids = files[n] ?: continue
            for (id in ids) out[id] = (out[id] ?: 0) + 1
        }
        return out
    }

    /**
     * Every tagged file of a folder: file name -> raw tag ids (may include deleted or
     * unknown ids). Updates the screen on changes. The map is never modified after it is
     * handed out (every change builds a new one), so reading it elsewhere is safe.
     */
    fun filesWithTags(dir: File): Map<String, List<Int>> {
        version // subscribe
        return folderFiles[dir.path] ?: emptyMap()
    }

    fun isFolderBroken(dir: File): Boolean = dir.path in brokenFolders


    // ---------- Files named by a path relative to a base folder ----------
    // Used when the grid shows files from several folders (include subfolders).
    // A "rel" is like "trip/day2/001.jpg", measured from [base]. For a file directly in
    // [base] it is just the file name, so these behave like the plain calls above.
    // A subfolder's tags are only known after openFolder() was called for it.

    fun tagsOfRel(base: File, rel: String): List<Int> {
        version // subscribe
        val f = File(base, rel)
        val parent = f.parent ?: return emptyList()
        return folderFiles[parent]?.get(f.name) ?: emptyList()
    }

    fun activeTagsOfRel(base: File, rel: String): List<Tag> {
        val ids = tagsOfRel(base, rel)
        return ids.mapNotNull { catalog.byId(it) }.filter { !it.deleted }
    }

    /** For the given files (rel paths): how many of them carry each tag id. */
    fun tagCountsForRel(base: File, rels: Collection<String>): Map<Int, Int> {
        version // subscribe
        val out = HashMap<Int, Int>()
        for (r in rels) {
            val f = File(base, r)
            val parent = f.parent ?: continue
            val ids = folderFiles[parent]?.get(f.name) ?: continue
            for (id in ids) out[id] = (out[id] ?: 0) + 1
        }
        return out
    }

    /** Like toggleTag, for one file named by a rel path. */
    suspend fun toggleTagRel(base: File, rel: String, tagId: Int, only: Boolean? = null): String? {
        val f = File(base, rel)
        val parent = f.parentFile ?: return "Cannot find this file's folder"
        return toggleTag(parent, f.name, tagId, only)
    }

    /**
     * Like setTagOnFiles, for files named by rel paths. The files are grouped by folder and
     * each folder is saved once. Returns null on success, or the first error message.
     */
    suspend fun setTagOnRels(
        base: File,
        rels: Collection<String>,
        tagId: Int,
        present: Boolean
    ): String? {
        val groups = LinkedHashMap<File, MutableList<String>>()
        for (r in rels) {
            val f = File(base, r)
            val parent = f.parentFile ?: continue
            groups.getOrPut(parent) { ArrayList() }.add(f.name)
        }

        var firstError: String? = null
        for ((dir, names) in groups) {
            val err = setTagOnFiles(dir, names, tagId, present)
            if (err != null && firstError == null) firstError = err
        }
        return firstError
    }

    // ---------- Undo support (milestone 8i) ----------

    /** The raw tag ids of the given files (rel paths), to be handed to restoreRels later. */
    fun snapshotRels(base: File, rels: Collection<String>): Map<String, List<Int>> {
        val out = LinkedHashMap<String, List<Int>>()
        for (r in rels) out[r] = tagsOfRel(base, r)
        return out
    }

    /**
     * Puts each file's tag list back to the one in [before] (from snapshotRels).
     * One save per folder. Returns null on success, or the first error message.
     */
    suspend fun restoreRels(base: File, before: Map<String, List<Int>>): String? {
        val groups = LinkedHashMap<File, MutableMap<String, List<Int>>>()
        for ((r, ids) in before) {
            val f = File(base, r)
            val parent = f.parentFile ?: continue
            groups.getOrPut(parent) { LinkedHashMap() }[f.name] = ids
        }

        var firstError: String? = null
        for ((dir, wanted) in groups) {
            val err = restoreFiles(dir, wanted)
            if (err != null && firstError == null) firstError = err
        }
        return firstError
    }

    private suspend fun restoreFiles(dir: File, wanted: Map<String, List<Int>>): String? = lock.withLock {
        if (rootBroken) return@withLock "Root tag file is damaged. Saving is switched off"

        val key = dir.path
        if (key in brokenFolders) return@withLock "This folder's tag file is damaged. Saving is switched off here"

        val files = folderFiles[key] ?: return@withLock "This folder's tags are not loaded yet"

        val newFiles = LinkedHashMap<String, List<Int>>(files)
        var changed = false

        for ((n, ids) in wanted) {
            val old = newFiles[n] ?: emptyList()
            if (old == ids) continue
            if (ids.isEmpty()) newFiles.remove(n) else newFiles[n] = ids
            changed = true
        }

        if (!changed) return@withLock null

        val cat = catalog
        val isRoot = key == rootDir.path
        val names = namesFor(newFiles, folderNames[key] ?: emptyMap())

        val err = withContext(Dispatchers.IO) {
            if (isRoot) TagFiles.writeRoot(dir, RootFile(cat, newFiles))
            else TagFiles.writeFolder(dir, FolderFile(names, newFiles))
        }
        if (err != null) return@withLock "Could not save: $err"

        folderFiles[key] = newFiles
        if (!isRoot) folderNames[key] = if (newFiles.isEmpty()) emptyMap() else names
        version++
        null
    }

    // ---------- Changing tags ----------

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

    /**
     * Renames a tag. Only the root file changes; folders refresh their name copy
     * the next time they are opened. Returns null on success, or a message.
     */
    suspend fun renameTag(id: Int, newName: String): String? = lock.withLock {
        if (rootBroken) return@withLock "Root tag file is damaged. Saving is switched off"

        if (id < 0) return@withLock "Built-in tags cannot be renamed"
        val tag = catalog.byId(id) ?: return@withLock "That tag does not exist"
        if (tag.deleted) return@withLock "That tag is deleted"

        val problem = validateTagName(newName, catalog)
        if (problem != null) return@withLock problem

        val newCatalog = catalog.copy(
            tags = catalog.tags.map { if (it.id == id) it.copy(name = newName) else it }
        )
        val rootFiles = folderFiles[rootDir.path] ?: emptyMap()

        val err = withContext(Dispatchers.IO) {
            TagFiles.writeRoot(rootDir, RootFile(newCatalog, rootFiles))
        }
        if (err != null) return@withLock "Could not save: $err"

        catalog = newCatalog
        version++
        null
    }

    /**
     * Deletes a tag by marking it deleted in the root (the id is never reused).
     * The root's own file entries are cleaned now; every other folder is cleaned
     * when it is next opened. Returns null on success, or a message.
     */
    suspend fun deleteTag(id: Int): String? = lock.withLock {
        if (rootBroken) return@withLock "Root tag file is damaged. Saving is switched off"

        if (id < 0) return@withLock "Built-in tags cannot be deleted"
        val tag = catalog.byId(id) ?: return@withLock "That tag does not exist"
        if (tag.deleted) return@withLock null

        val newCatalog = catalog.copy(
            tags = catalog.tags.map { if (it.id == id) it.copy(deleted = true) else it }
        )

        val rootFiles = LinkedHashMap<String, List<Int>>()
        for ((name, ids) in folderFiles[rootDir.path] ?: emptyMap()) {
            val kept = ids.filter { it != id }
            if (kept.isNotEmpty()) rootFiles[name] = kept
        }

        val err = withContext(Dispatchers.IO) {
            TagFiles.writeRoot(rootDir, RootFile(newCatalog, rootFiles))
        }
        if (err != null) return@withLock "Could not save: $err"

        catalog = newCatalog
        folderFiles[rootDir.path] = rootFiles
        version++
        null
    }

    /** Adds the tag to the file if missing, removes it if present. Returns null or a message. */
    suspend fun toggleTag(dir: File, fileName: String, tagId: Int, only: Boolean? = null): String? = lock.withLock {
        if (rootBroken) return@withLock "Root tag file is damaged. Saving is switched off"

        val key = dir.path
        if (key in brokenFolders) return@withLock "This folder's tag file is damaged. Saving is switched off here"

        val files = folderFiles[key] ?: return@withLock "This folder's tags are not loaded yet"

        val old = files[fileName] ?: emptyList()
        val has = tagId in old

        // only = true: make sure it is there. only = false: make sure it is gone. null: flip it.
        if (only != null && has == only) return@withLock null

        val updated = if (has) old - tagId else old + tagId
        val newFiles =
            if (updated.isEmpty()) files - fileName else files + (fileName to updated)

        val cat = catalog
        val isRoot = key == rootDir.path
        val names = namesFor(newFiles, folderNames[key] ?: emptyMap())

        val err = withContext(Dispatchers.IO) {
            if (isRoot) TagFiles.writeRoot(dir, RootFile(cat, newFiles))
            else TagFiles.writeFolder(dir, FolderFile(names, newFiles))
        }
        if (err != null) return@withLock "Could not save: $err"

        folderFiles[key] = newFiles
        if (!isRoot) folderNames[key] = if (newFiles.isEmpty()) emptyMap() else names
        version++
        null
    }


    /**
     * Puts a tag on every one of the files (present = true) or takes it off all of them
     * (present = false). One save for the whole batch. Returns null on success, or a message.
     */
    suspend fun setTagOnFiles(
        dir: File,
        fileNames: Collection<String>,
        tagId: Int,
        present: Boolean
    ): String? = lock.withLock {
        if (rootBroken) return@withLock "Root tag file is damaged. Saving is switched off"

        val key = dir.path
        if (key in brokenFolders) return@withLock "This folder's tag file is damaged. Saving is switched off here"

        val files = folderFiles[key] ?: return@withLock "This folder's tags are not loaded yet"

        val newFiles = LinkedHashMap<String, List<Int>>(files)
        var changed = false

        for (n in fileNames) {
            val old = newFiles[n] ?: emptyList()
            val has = tagId in old
            if (has == present) continue

            val updated = if (has) old - tagId else old + tagId
            if (updated.isEmpty()) newFiles.remove(n) else newFiles[n] = updated
            changed = true
        }

        if (!changed) return@withLock null

        val cat = catalog
        val isRoot = key == rootDir.path
        val names = namesFor(newFiles, folderNames[key] ?: emptyMap())

        val err = withContext(Dispatchers.IO) {
            if (isRoot) TagFiles.writeRoot(dir, RootFile(cat, newFiles))
            else TagFiles.writeFolder(dir, FolderFile(names, newFiles))
        }
        if (err != null) return@withLock "Could not save: $err"

        folderFiles[key] = newFiles
        if (!isRoot) folderNames[key] = if (newFiles.isEmpty()) emptyMap() else names
        version++
        null
    }


    // The folder's small "id -> name" copy: current names from the master list,
    // falling back to what the folder already stored for ids the master list lacks.
    private fun namesFor(
        files: Map<String, List<Int>>,
        stored: Map<Int, String>
    ): Map<Int, String> {
        val out = LinkedHashMap<Int, String>()
        for (id in files.values.flatten().toSet()) {
            val name = catalog.byId(id)?.name ?: stored[id]
            if (name != null) out[id] = name
        }
        return out
    }
}
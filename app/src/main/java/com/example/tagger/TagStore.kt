package com.example.tagger

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// =====================================================================
// Tag storage layer (milestone 5, stage 1). No UI in this file.
// Files it manages (all start with a dot, so the grid already hides them):
//   .tags.json        the real data
//   .tags.json.bak    the previous version, kept for safety
//   .tags.json.tmp    only exists for a moment while saving
// =====================================================================

const val TAGS_FILE = ".tags.json"
const val TAGS_BAK = ".tags.json.bak"
const val TAGS_TMP = ".tags.json.tmp"
const val TAGS_VERSION = 1


// ---------- Data model (immutable: every change makes a new copy) ----------

data class Tag(
    val id: Int,
    val name: String,
    val deleted: Boolean = false
)

/** The master list of tags. Lives in the root folder's .tags.json. */
data class TagCatalog(
    val nextId: Int = 1,
    val tags: List<Tag> = emptyList()
) {
    val active: List<Tag> get() = tags.filter { !it.deleted }

    fun byId(id: Int): Tag? = tags.firstOrNull { it.id == id }

    fun byName(name: String): Tag? =
        tags.firstOrNull { !it.deleted && it.name == name }

    /** Adds a tag with the next free id. Does NOT check the name (validation comes later). */
    fun withNewTag(name: String): Pair<TagCatalog, Tag> {
        val t = Tag(nextId, name)
        return TagCatalog(nextId + 1, tags + t) to t
    }
}

/** Content of the root folder's .tags.json: the master list plus the root's own file entries. */
data class RootFile(
    val catalog: TagCatalog,
    val files: Map<String, List<Int>>
)

/** Content of any other folder's .tags.json: a small id->name copy plus that folder's file entries. */
data class FolderFile(
    val names: Map<Int, String>,
    val files: Map<String, List<Int>>
)


// ---------- Result of reading ----------

sealed class ReadResult<out T> {
    /** No tag file (and no backup) in this folder. Normal for most folders. */
    object Missing : ReadResult<Nothing>()

    /** Read fine. fromBackup = true means the main file was damaged or gone and the backup was used. */
    data class Loaded<T>(val value: T, val fromBackup: Boolean) : ReadResult<T>()

    /** File exists but cannot be understood, and the backup is no help. Never overwrite in this case. */
    data class Broken(val message: String) : ReadResult<Nothing>()
}


// ---------- Public API ----------

object TagFiles {

    fun readRoot(dir: File): ReadResult<RootFile> = readWithBackup(dir, ::parseRoot)

    fun readFolder(dir: File): ReadResult<FolderFile> = readWithBackup(dir, ::parseFolder)

    /** Returns null on success, or an error message. The old file stays intact on any failure. */
    fun writeRoot(dir: File, data: RootFile): String? =
        writeSafely(dir, rootToJson(data)) { parseRoot(it) }

    /**
     * Returns null on success, or an error message.
     * A folder with no tagged files gets no file at all, so an empty list deletes the files.
     * (Never use this for the root: the root keeps the master list even when empty.)
     */
    fun writeFolder(dir: File, data: FolderFile): String? {
        val cleaned = data.files.filterValues { it.isNotEmpty() }
        if (cleaned.isEmpty()) {
            return try {
                keepFolderDate(dir) {
                    File(dir, TAGS_FILE).delete()
                    File(dir, TAGS_BAK).delete()
                    File(dir, TAGS_TMP).delete()
                }
                null
            } catch (e: Exception) {
                e.message ?: e.javaClass.simpleName
            }
        }
        return writeSafely(dir, folderToJson(data.copy(files = cleaned))) { parseFolder(it) }
    }
}


// ---------- Reading ----------

private fun <T> readWithBackup(dir: File, parse: (String) -> T): ReadResult<T> {
    val main = File(dir, TAGS_FILE)
    val bak = File(dir, TAGS_BAK)

    if (!main.exists() && !bak.exists()) return ReadResult.Missing

    var problem = ""

    if (main.exists()) {
        try {
            return ReadResult.Loaded(parse(main.readText(Charsets.UTF_8)), false)
        } catch (e: Exception) {
            problem = "main file: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    if (bak.exists()) {
        try {
            return ReadResult.Loaded(parse(bak.readText(Charsets.UTF_8)), true)
        } catch (e: Exception) {
            problem += " | backup: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    return ReadResult.Broken(problem.ifEmpty { "unreadable" })
}

private fun checkVersion(o: JSONObject) {
    val v = o.optInt("version", 1)
    if (v > TAGS_VERSION) {
        throw IllegalStateException("file version $v is newer than this app understands")
    }
}

private fun parseFiles(o: JSONObject?): Map<String, List<Int>> {
    val out = LinkedHashMap<String, List<Int>>()
    if (o == null) return out
    for (name in o.keys()) {
        val arr = o.getJSONArray(name)
        out[name] = List(arr.length()) { arr.getInt(it) }
    }
    return out
}

private fun parseRoot(text: String): RootFile {
    val o = JSONObject(text)
    checkVersion(o)

    val tags = ArrayList<Tag>()
    val arr = o.optJSONArray("tags") ?: JSONArray()
    for (i in 0 until arr.length()) {
        val t = arr.getJSONObject(i)
        tags.add(
            Tag(
                id = t.getInt("id"),
                name = t.getString("name"),
                deleted = t.optBoolean("deleted", false)
            )
        )
    }

    // Safety: nextId can never be lower than the highest id in use.
    val highest = tags.maxOfOrNull { it.id } ?: 0
    val nextId = maxOf(o.optInt("nextId", 1), highest + 1)

    return RootFile(TagCatalog(nextId, tags), parseFiles(o.optJSONObject("files")))
}

private fun parseFolder(text: String): FolderFile {
    val o = JSONObject(text)
    checkVersion(o)

    val names = LinkedHashMap<Int, String>()
    val n = o.optJSONObject("names")
    if (n != null) {
        for (k in n.keys()) names[k.toInt()] = n.getString(k)
    }

    return FolderFile(names, parseFiles(o.optJSONObject("files")))
}


// ---------- Writing ----------

private fun filesJson(files: Map<String, List<Int>>): JSONObject {
    val o = JSONObject()
    for ((name, ids) in files) {
        if (ids.isNotEmpty()) o.put(name, JSONArray(ids))
    }
    return o
}

private fun rootToJson(r: RootFile): String {
    val o = JSONObject()
    o.put("version", TAGS_VERSION)
    o.put("nextId", r.catalog.nextId)

    val arr = JSONArray()
    for (t in r.catalog.tags) {
        val j = JSONObject()
        j.put("id", t.id)
        j.put("name", t.name)
        if (t.deleted) j.put("deleted", true)
        arr.put(j)
    }
    o.put("tags", arr)
    o.put("files", filesJson(r.files))
    return o.toString(2)
}

private fun folderToJson(f: FolderFile): String {
    val o = JSONObject()
    o.put("version", TAGS_VERSION)

    val names = JSONObject()
    for ((id, name) in f.names) names.put(id.toString(), name)
    o.put("names", names)

    o.put("files", filesJson(f.files))
    return o.toString(2)
}

/**
 * Safe save:
 * 1. write the new text to .tags.json.tmp and force it to disk
 * 2. read the temp file back and parse it (proves it is valid)
 * 3. copy the current .tags.json to .tags.json.bak
 * 4. move the temp file over .tags.json
 * If anything fails, the temp file is removed and the old .tags.json is untouched.
 */
private fun writeSafely(dir: File, text: String, verify: (String) -> Unit): String? =
    keepFolderDate(dir) { writeSafelyInner(dir, text, verify) }

private fun writeSafelyInner(dir: File, text: String, verify: (String) -> Unit): String? {
    val main = File(dir, TAGS_FILE)
    val bak = File(dir, TAGS_BAK)
    val tmp = File(dir, TAGS_TMP)

    return try {
        FileOutputStream(tmp).use { out ->
            out.write(text.toByteArray(Charsets.UTF_8))
            out.fd.sync()
        }

        verify(tmp.readText(Charsets.UTF_8))

        if (main.exists()) main.copyTo(bak, overwrite = true)

        try {
            Files.move(
                tmp.toPath(), main.toPath(),
                StandardCopyOption.REPLACE_EXISTING,
                StandardCopyOption.ATOMIC_MOVE
            )
        } catch (e: Exception) {
            // Some file systems refuse "atomic". A plain replace is the fallback.
            Files.move(tmp.toPath(), main.toPath(), StandardCopyOption.REPLACE_EXISTING)
        }
        null
    } catch (e: Exception) {
        tmp.delete()
        e.message ?: e.javaClass.simpleName
    }
}


// ---------- Self-test (temporary; remove after milestone 5) ----------

/**
 * Exercises the storage layer inside a hidden temporary folder under [parent],
 * then deletes that folder. Run it on the real storage (the root folder), because
 * the point is to check that renaming and copying files behaves on this phone.
 */
fun runTagSelfTest(parent: File): String {
    val dir = File(parent, ".tagger_selftest")
    val log = StringBuilder()
    var failed = 0

    fun check(label: String, ok: Boolean) {
        if (!ok) failed++
        log.append(if (ok) "PASS  " else "FAIL  ").append(label).append('\n')
    }

    try {
        dir.deleteRecursively()
        if (!dir.mkdirs()) return "Cannot create a test folder inside:\n${parent.path}"

        // Odd file names on purpose.
        val v1 = RootFile(
            TagCatalog(3, listOf(Tag(1, "friend"), Tag(2, "tree"))),
            mapOf(
                "alex #1.jpg" to listOf(1, 2),
                "caf\u00e9 100%.png" to listOf(1),
                "a \"q\" & b+c?.mp4" to listOf(2)
            )
        )
        val v2 = v1.copy(catalog = v1.catalog.withNewTag("brother").first)

        val r0 = TagFiles.readRoot(dir)
        check("empty folder reads as Missing", r0 is ReadResult.Missing)

        check("first write succeeds", TagFiles.writeRoot(dir, v1) == null)
        check("no .tmp left behind", !File(dir, TAGS_TMP).exists())
        check("no backup after first write", !File(dir, TAGS_BAK).exists())

        val r1 = TagFiles.readRoot(dir)
        check("read back equals what was written",
            r1 is ReadResult.Loaded && r1.value == v1 && !r1.fromBackup)

        check("second write succeeds", TagFiles.writeRoot(dir, v2) == null)
        check("backup now exists", File(dir, TAGS_BAK).exists())
        val r2 = TagFiles.readRoot(dir)
        check("main file holds the new version", r2 is ReadResult.Loaded && r2.value == v2)

        File(dir, TAGS_FILE).writeText("{ this is not json", Charsets.UTF_8)
        val r3 = TagFiles.readRoot(dir)
        check("damaged main -> backup used (old version)",
            r3 is ReadResult.Loaded && r3.fromBackup && r3.value == v1)

        File(dir, TAGS_BAK).writeText("garbage", Charsets.UTF_8)
        val r4 = TagFiles.readRoot(dir)
        check("both damaged -> Broken, not silently empty", r4 is ReadResult.Broken)

        File(dir, TAGS_FILE).writeText("{\"version\": 99}", Charsets.UTF_8)
        File(dir, TAGS_BAK).delete()
        val r5 = TagFiles.readRoot(dir)
        check("file from a newer version -> Broken", r5 is ReadResult.Broken)

        // Subfolder file
        val sub = File(dir, "sub")
        sub.mkdirs()
        val f1 = FolderFile(
            mapOf(1 to "friend", 2 to "tree"),
            mapOf("bob.jpg" to listOf(1), "charlie #2.jpg" to listOf(1, 2))
        )
        check("folder write succeeds", TagFiles.writeFolder(sub, f1) == null)
        val s1 = TagFiles.readFolder(sub)
        check("folder read back equals", s1 is ReadResult.Loaded && s1.value == f1)

        check("folder write with no tags succeeds",
            TagFiles.writeFolder(sub, FolderFile(f1.names, emptyMap())) == null)
        check("folder with no tags has no files left",
            !File(sub, TAGS_FILE).exists() && !File(sub, TAGS_BAK).exists())
        check("and reads as Missing", TagFiles.readFolder(sub) is ReadResult.Missing)

    } catch (e: Exception) {
        failed++
        log.append("CRASH  ").append(e.javaClass.simpleName).append(": ").append(e.message).append('\n')
    } finally {
        dir.deleteRecursively()
    }

    log.append('\n')
        .append(if (failed == 0) "ALL PASSED" else "$failed PROBLEM(S)")
        .append("\nTested in: ").append(parent.path)
    return log.toString()
}

/** Runs [block], then puts the folder's modified date back, so saving tags does not change it. Best effort. */
private fun <T> keepFolderDate(dir: File, block: () -> T): T {
    val before = dir.lastModified()
    try {
        return block()
    } finally {
        try {
            if (before > 0L) dir.setLastModified(before)
        } catch (e: Exception) {
            // Some storage refuses this. Nothing is lost, the folder date just moves.
        }
    }
}
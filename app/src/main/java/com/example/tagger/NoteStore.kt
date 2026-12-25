package com.example.tagger

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption

// =====================================================================
// Note storage. One .notes.json per folder: the folder's own note and the
// notes of its files. Separate from the tag files. No UI here.
// =====================================================================

private const val NOTES_FILE = ".notes.json"
private const val NOTES_BAK = ".notes.json.bak"
private const val NOTES_TMP = ".notes.json.tmp"
private const val NOTES_VERSION = 1

/** [title] is null when it is just the file or folder name. */
data class Note(val title: String?, val text: String) {
    val isEmpty: Boolean get() = title == null && text.isBlank()
}

data class FolderNotes(
    val folder: Note? = null,
    val files: Map<String, Note> = emptyMap()
) {
    /** key = file name, or null for the folder's own note. */
    fun get(key: String?): Note? = if (key == null) folder else files[key]
}

object NoteFiles {

    /** Goes up on every save, so screens that show "has a note" update. */
    var version by mutableIntStateOf(0)
        private set

    /** An error means a file exists but can't be read. It must not be overwritten then. */
    @Synchronized
    fun read(dir: File): Result<FolderNotes> {
        val main = File(dir, NOTES_FILE)
        val bak = File(dir, NOTES_BAK)
        if (!main.exists() && !bak.exists()) return Result.success(FolderNotes())
        val first = runCatching { parse(main.readText(Charsets.UTF_8)) }
        if (first.isSuccess) return first
        val second = runCatching { parse(bak.readText(Charsets.UTF_8)) }
        return if (second.isSuccess) second else first
    }

    /** Saves or removes one note. Returns null on success, or a message. */
    @Synchronized
    fun set(dir: File, key: String?, note: Note): String? {
        val old = read(dir).getOrElse { return "The notes file is damaged, so nothing was saved" }
        val wanted = if (note.isEmpty) null else note
        if (old.get(key) == wanted) return null

        val new = if (key == null) old.copy(folder = wanted)
        else old.copy(files = if (wanted == null) old.files - key else old.files + (key to wanted))

        val before = dir.lastModified()
        return try {
            if (new.folder == null && new.files.isEmpty()) {
                File(dir, NOTES_FILE).delete()
                File(dir, NOTES_BAK).delete()
                File(dir, NOTES_TMP).delete()
            } else {
                write(dir, toJson(new))
            }
            version++
            null
        } catch (e: Exception) {
            File(dir, NOTES_TMP).delete()
            e.message ?: e.javaClass.simpleName
        } finally {
            // Saving a note should not change the folder's date (best effort).
            if (before > 0L) runCatching { dir.setLastModified(before) }
        }
    }

    /** Temp file, check it, keep the old one as backup, then swap. */
    private fun write(dir: File, text: String) {
        val main = File(dir, NOTES_FILE)
        val tmp = File(dir, NOTES_TMP)
        FileOutputStream(tmp).use {
            it.write(text.toByteArray(Charsets.UTF_8))
            it.fd.sync()
        }
        parse(tmp.readText(Charsets.UTF_8))
        // A damaged main file never replaces a good backup.
        if (main.exists() && runCatching { parse(main.readText(Charsets.UTF_8)) }.isSuccess) {
            main.copyTo(File(dir, NOTES_BAK), overwrite = true)
        }
        Files.move(tmp.toPath(), main.toPath(), StandardCopyOption.REPLACE_EXISTING)
    }

    private fun parse(text: String): FolderNotes {
        val o = JSONObject(text)
        check(o.optInt("version", 1) <= NOTES_VERSION) { "newer file version" }

        fun note(j: JSONObject) = Note(
            if (j.has("title")) j.getString("title") else null,
            j.optString("text", "")
        )

        val files = LinkedHashMap<String, Note>()
        o.optJSONObject("files")?.let { f ->
            for (name in f.keys()) files[name] = note(f.getJSONObject(name))
        }
        return FolderNotes(o.optJSONObject("folder")?.let { note(it) }, files)
    }

    private fun toJson(n: FolderNotes): String {
        fun json(note: Note) = JSONObject().apply {
            note.title?.let { put("title", it) }
            put("text", note.text)
        }
        val o = JSONObject().put("version", NOTES_VERSION)
        n.folder?.let { o.put("folder", json(it)) }
        val files = JSONObject()
        for ((name, note) in n.files) files.put(name, json(note))
        o.put("files", files)
        return o.toString(2)
    }
}
package com.example.tagger

import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

// =====================================================================
// The list of roots (milestone 8g) and the rules for adding one.
// Preferences: "roots" = JSON list of paths, "root" = the root that is open.
// =====================================================================

object RootList {
    private const val KEY = "roots"
    private const val ACTIVE = "root"

    /** The saved roots. An older install has only "root": it becomes the first entry. */
    fun load(prefs: SharedPreferences): List<String> {
        val out = ArrayList<String>()
        val text = prefs.getString(KEY, null)
        if (text != null) {
            try {
                val arr = JSONArray(text)
                for (i in 0 until arr.length()) {
                    val p = arr.getString(i)
                    if (p !in out) out.add(p)
                }
            } catch (e: Exception) {
                // damaged list: start from "root" below
            }
        }
        val old = prefs.getString(ACTIVE, null)
        if (old != null && old !in out) out.add(old)
        return out
    }

    private fun save(prefs: SharedPreferences, list: List<String>) {
        prefs.edit().putString(KEY, JSONArray(list).toString()).apply()
    }

    /** Takes a root off the list (only the list entry; no file or folder is touched). */
    fun remove(prefs: SharedPreferences, list: List<String>, path: String): List<String> {
        val n = list - path
        save(prefs, n)
        // If the saved "last used root" is this one, forget it too. Otherwise load() would
        // add it back to the list at the next start.
        if (prefs.getString(ACTIVE, null) == path) {
            prefs.edit().remove(ACTIVE).apply()
        }
        return n
    }

    /** Adds a root (no change if it is already there) and returns the new list. */
    fun add(prefs: SharedPreferences, list: List<String>, path: String): List<String> {
        if (path in list) return list
        val n = list + path
        save(prefs, n)
        return n
    }

    /** The root to open at start: the last used one if its folder still exists, else the first that does. */
    fun startRoot(prefs: SharedPreferences, roots: List<String>): String? {
        val active = prefs.getString(ACTIVE, null)
        if (active != null && active in roots && File(active).isDirectory) return active
        return roots.firstOrNull { File(it).isDirectory }
    }
}

/**
 * Why [candidate] cannot be a root, or null if it is fine. The message is shown to the person.
 * [existing] = the roots already in the list. [top] = the phone's main storage.
 */
fun rootProblem(candidate: File, existing: List<String>, top: File): String? {
    val c = candidate.path.trimEnd('/')
    val t = top.path.trimEnd('/')

    if (c.equals(t, ignoreCase = true)) {
        return "The phone's main storage itself cannot be a root. Open a folder inside it."
    }
    if (!c.startsWith("$t/", ignoreCase = true)) {
        return "Only the phone's main storage is supported."
    }

    val rel = c.substring(t.length + 1)
    for (p in listOf("Android/data", "Android/obb")) {
        if (rel.equals(p, ignoreCase = true) || rel.startsWith("$p/", ignoreCase = true)) {
            return "Android's protected folders cannot be used."
        }
    }

    for (r in existing) {
        val rp = r.trimEnd('/')
        val name = File(rp).name.ifEmpty { rp }
        if (c.equals(rp, ignoreCase = true)) return "Already a root: $name"
        if (c.startsWith("$rp/", ignoreCase = true)) return "Inside root: $name"
        if (rp.startsWith("$c/", ignoreCase = true)) return "Contains root: $name"
    }

    if (tagFileStyle(File(candidate, TAGS_FILE)) == "folder") {
        return "This folder has a subfolder-style .tags.json (it was inside another root). " +
                "Move or delete that file yourself first."
    }

    return null
}

/** "root" if the tag file has a master list, "folder" if it is a subfolder file, else null. */
private fun tagFileStyle(file: File): String? {
    if (!file.isFile) return null
    var style: String? = null
    try {
        val o = JSONObject(file.readText(Charsets.UTF_8))
        style = when {
            o.has("tags") || o.has("nextId") -> "root"
            o.has("names") -> "folder"
            else -> null
        }
    } catch (e: Exception) {
        // unreadable files are handled by the normal loading code
    }
    return style
}
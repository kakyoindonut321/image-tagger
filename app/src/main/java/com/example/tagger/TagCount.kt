package com.example.tagger

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

// =====================================================================
// Files per tag across many folders, for the tag manager. READ ONLY: it reads
// tag files directly and never goes through the repo, so nothing gets rewritten.
// Only media files that still exist are counted, like the filter does.
// =====================================================================

class TagCount(val counts: Map<Int, Int>, val folders: Int, val unreadable: Int, val done: Boolean)

private class OneFolder(val subdirs: List<File>, val ids: List<Int>, val unreadable: Boolean)

private fun countOne(dir: File, isRoot: Boolean): OneFolder {
    val subs = ArrayList<File>()
    val media = HashSet<String>()
    var hasTagFile = false

    for (f in dir.listFiles() ?: emptyArray()) {
        val name = f.name
        if (name == TAGS_FILE || name == TAGS_BAK) hasTagFile = true
        if (name.startsWith(".")) continue
        if (f.isDirectory) {
            subs.add(f)
        } else {
            val ext = f.extension.lowercase()
            if (ext in IMAGE_EXT || ext in VIDEO_EXT) media.add(name)
        }
    }
    if (!hasTagFile) return OneFolder(subs, emptyList(), false)

    var files: Map<String, List<Int>>? = null
    if (isRoot) {
        val r = TagFiles.readRoot(dir)
        if (r is ReadResult.Loaded) files = r.value.files
    } else {
        val r = TagFiles.readFolder(dir)
        if (r is ReadResult.Loaded) files = r.value.files
    }

    val ids = ArrayList<Int>()
    files?.forEach { (name, list) -> if (name in media) ids.addAll(list.distinct()) }
    return OneFolder(subs, ids, files == null)
}

/** Walks [base] and everything inside it. [publish] is called about every 0.3 s and at the end. */
suspend fun countTags(base: File, root: File, publish: (TagCount) -> Unit) {
    val counts = HashMap<Int, Int>()
    var folders = 0
    var unreadable = 0
    var lastPublish = System.nanoTime()

    val pending = ArrayDeque<Pair<File, Int>>()
    pending.addLast(base to 0)

    while (pending.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val (dir, depth) = pending.removeLast()

        val one = withContext(Dispatchers.IO) { countOne(dir, dir.path == root.path) }
        folders++
        if (one.unreadable) unreadable++
        for (id in one.ids) counts[id] = (counts[id] ?: 0) + 1
        if (depth < SUB_MAX_DEPTH) {
            for (s in one.subdirs) pending.addLast(s to depth + 1)
        }

        val now = System.nanoTime()
        if (now - lastPublish > 300_000_000L) {
            publish(TagCount(HashMap(counts), folders, unreadable, false))
            lastPublish = now
        }
    }

    publish(TagCount(HashMap(counts), folders, unreadable, true))
}
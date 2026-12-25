package com.example.tagger

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File

// =====================================================================
// Include subfolders (milestone 7, stage 4d).
// =====================================================================

const val SUB_MAX_DEPTH = 15

/** One folder of the scan: its media files, each with rel = path from the scan's base folder. */
class ScannedFolder(val dir: File, val entries: List<Entry>)

class ScanState(
    val folders: List<ScannedFolder>,
    val folderCount: Int,
    val fileCount: Int,
    val done: Boolean
) {
    companion object {
        val EMPTY = ScanState(emptyList(), 0, 0, true)
    }
}

/**
 * Walks [base] and every folder inside it (dot-folders skipped, depth limited). Calls [publish]
 * about every 0.3 s with what has been found so far, and once more at the end.
 *
 * Runs on the caller's context (the screen's main one). Only the folder listing itself is
 * moved to the IO thread, because the tag repo must be called from the main thread.
 * Cancelling the calling coroutine stops the scan.
 */
suspend fun scanSubfolders(base: File, repo: TagRepo, publish: (ScanState) -> Unit) {
    val found = ArrayList<ScannedFolder>()
    var files = 0
    var lastPublish = System.nanoTime()

    // Each item: the folder, its path from base with a trailing "/" ("" for base), its depth.
    val pending = ArrayDeque<Triple<File, String, Int>>()
    pending.addLast(Triple(base, "", 0))

    while (pending.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val (dir, prefix, depth) = pending.removeLast()

        val listing = withContext(Dispatchers.IO) { loadFolder(dir) }
        repo.openFolder(dir, force = false)   // loads this folder's tags into memory

        val mine = ArrayList<Entry>()
        for (e in listing.entries) {
            if (e.isDir) {
                if (depth < SUB_MAX_DEPTH) {
                    pending.addLast(Triple(File(dir, e.name), prefix + e.name + "/", depth + 1))
                }
            } else {
                mine.add(e.copy(rel = prefix + e.name))
            }
        }
        found.add(ScannedFolder(dir, mine))
        files += mine.size

        val now = System.nanoTime()
        if (now - lastPublish > 300_000_000L) {
            publish(ScanState(found.toList(), found.size, files, false))
            lastPublish = now
        }
    }

    publish(ScanState(found.toList(), found.size, files, true))
}

/** The files of the scan that match the query. [notedIn] = names of a folder's files with a note. */
fun matchScanned(
    folders: List<ScannedFolder>,
    repo: TagRepo,
    q: CompiledQuery,
    notedIn: (File) -> Set<String>
): List<Entry> {
    val out = ArrayList<Entry>()
    for (f in folders) {
        val tags = repo.filesWithTags(f.dir)
        val noted = if (q.usesNotes) notedIn(f.dir) else emptySet()
        for (e in f.entries) {
            var ids = tags[e.name] ?: emptyList()
            if (e.name in noted) ids = ids + NOTED_ID
            if (q.matches(ids, e)) out.add(e)
        }
    }
    return out
}

/** "../name" for a file that lives in a subfolder, or null for a file directly in the base folder. */
fun parentLabel(rel: String): String? {
    val i = rel.lastIndexOf('/')
    if (i < 0) return null
    return "../" + rel.substring(0, i).substringAfterLast('/')
}


// ---------- UI ----------

/**
 * The switch next to the filter field: a small square with a folder-tree icon.
 * Blue when the mode is on. Tapping it never changes anything by itself (a warning comes first).
 */
@Composable
fun SubfoldersSwitch(checked: Boolean, onClick: () -> Unit) {
    val fg = if (checked) Color.White else Color(0xFF9AA0A6)

    Box(
        Modifier
            .padding(top = 2.dp, end = 12.dp)
            .size(COMPACT_FIELD_HEIGHT)
            .clip(RoundedCornerShape(8.dp))
            .background(if (checked) Color(0xFF3B82F6) else Color(0xFF2A2A2A))
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.size(20.dp)) {
            val w = size.width
            val h = size.height
            val line = 1.5.dp.toPx()
            val r = CornerRadius(1.5.dp.toPx())

            fun node(l: Float, t: Float, rt: Float, b: Float) =
                drawRoundRect(fg, Offset(l * w, t * h), Size((rt - l) * w, (b - t) * h), r)

            node(0.02f, 0.04f, 0.48f, 0.30f)   // parent folder
            node(0.50f, 0.42f, 0.98f, 0.64f)   // child folder 1
            node(0.50f, 0.74f, 0.98f, 0.96f)   // child folder 2

            // The branch: down from the parent, then across to each child.
            drawLine(fg, Offset(0.18f * w, 0.30f * h), Offset(0.18f * w, 0.85f * h), line, StrokeCap.Round)
            drawLine(fg, Offset(0.18f * w, 0.53f * h), Offset(0.50f * w, 0.53f * h), line, StrokeCap.Round)
            drawLine(fg, Offset(0.18f * w, 0.85f * h), Offset(0.50f * w, 0.85f * h), line, StrokeCap.Round)
        }
    }
}

/** The warning shown before switching the mode on or off. */
@Composable
fun SubfoldersDialog(turningOn: Boolean, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(if (turningOn) "Search inside subfolders?" else "Turn off subfolder search?")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(if (turningOn) "Start scan" else "Turn off") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    )
}
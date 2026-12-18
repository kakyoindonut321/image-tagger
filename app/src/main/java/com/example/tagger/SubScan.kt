package com.example.tagger

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/** The files of the scan that match the query. Reads tags from memory only. */
fun matchScanned(folders: List<ScannedFolder>, repo: TagRepo, q: CompiledQuery): List<Entry> {
    val out = ArrayList<Entry>()
    for (f in folders) {
        val tags = repo.filesWithTags(f.dir)
        for (e in f.entries) {
            if (q.matches(tags[e.name] ?: emptyList())) out.add(e)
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

/** The small checkbox next to the filter field. Tapping it never changes anything by itself. */
@Composable
fun SubfoldersSwitch(checked: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .padding(top = 2.dp)
            .height(40.dp)
            .clickable(onClick = onClick)
            .padding(start = 2.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text("Subfolders", fontSize = 12.sp, modifier = Modifier.padding(start = 6.dp))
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
        text = {
            Text(
                if (turningOn) {
                    "This scans every folder inside this one. A big folder tree can take a long " +
                            "time (roughly 1 second per 2,000 files). Filter results will then " +
                            "include files from all subfolders.\n\nThe mode turns itself off when " +
                            "you leave this folder."
                } else {
                    "The grid goes back to showing only this folder."
                }
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) { Text(if (turningOn) "Start scan" else "Turn off") }
        },
        dismissButton = {
            TextButton(onClick = onCancel) { Text("Cancel") }
        }
    )
}
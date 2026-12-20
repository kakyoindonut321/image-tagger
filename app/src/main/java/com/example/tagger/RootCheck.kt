package com.example.tagger

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File

// =====================================================================
// Nested-root check (temporary safety tool, milestone 8g).
// Looks for folders INSIDE the root whose tag file (or its backup) is root-style, meaning it
// has a master tag list. Such a folder was probably a root once. READ ONLY: never changes a file.
// =====================================================================

/** [where] = "tag file" (still root-style) or "backup only" (the main file was converted). */
class NestedRoot(val rel: String, val where: String, val tags: Int, val files: Int)

/** (live tags, tagged files) if the file is root-style, else null. */
private fun rootStyleInfo(file: File): Pair<Int, Int>? {
    if (!file.isFile) return null
    var result: Pair<Int, Int>? = null
    try {
        val o = JSONObject(file.readText(Charsets.UTF_8))
        if (o.has("tags") || o.has("nextId")) {
            var live = 0
            val arr = o.optJSONArray("tags")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    if (!arr.getJSONObject(i).optBoolean("deleted", false)) live++
                }
            }
            result = Pair(live, o.optJSONObject("files")?.length() ?: 0)
        }
    } catch (e: Exception) {
        // unreadable files are not this check's business
    }
    return result
}

/** One folder: its subfolders, and a finding if its tag file is root-style (never for the base). */
private class FolderCheck(val subdirs: List<File>, val finding: Pair<String, Pair<Int, Int>>?)

private fun checkOne(dir: File, isBase: Boolean): FolderCheck {
    val subs = (dir.listFiles() ?: emptyArray())
        .filter { it.isDirectory && !it.name.startsWith(".") }

    var finding: Pair<String, Pair<Int, Int>>? = null
    if (!isBase) {
        val main = rootStyleInfo(File(dir, TAGS_FILE))
        val bak = rootStyleInfo(File(dir, TAGS_BAK))
        finding = when {
            main != null -> "tag file" to main
            bak != null -> "backup only" to bak
            else -> null
        }
    }
    return FolderCheck(subs, finding)
}

/**
 * Walks every folder under [base] (dot-folders skipped, depth limited) and reports those with
 * root-style tag data. Runs on the caller's context; only the disk work moves to IO.
 * [publish] gets (folders checked, findings so far, finished).
 */
suspend fun findNestedRoots(
    base: File,
    publish: (Int, List<NestedRoot>, Boolean) -> Unit
) {
    val found = ArrayList<NestedRoot>()
    var checked = 0
    var lastPublish = System.nanoTime()

    val pending = ArrayDeque<Triple<File, String, Int>>()
    pending.addLast(Triple(base, "", 0))

    while (pending.isNotEmpty()) {
        currentCoroutineContext().ensureActive()
        val (dir, prefix, depth) = pending.removeLast()

        val r = withContext(Dispatchers.IO) { checkOne(dir, dir.path == base.path) }
        checked++

        r.finding?.let { (where, info) ->
            found.add(NestedRoot(prefix.trimEnd('/'), where, info.first, info.second))
        }
        if (depth < SUB_MAX_DEPTH) {
            for (s in r.subdirs) pending.addLast(Triple(s, prefix + s.name + "/", depth + 1))
        }

        val now = System.nanoTime()
        if (r.finding != null || now - lastPublish > 300_000_000L) {
            publish(checked, found.sortedBy { it.rel }, false)
            lastPublish = now
        }
    }

    publish(checked, found.sortedBy { it.rel }, true)
}

@Composable
fun RootCheckDialog(root: File, onClose: () -> Unit) {
    var folders by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<List<NestedRoot>>(emptyList()) }
    var done by remember { mutableStateOf(false) }

    // Closing the dialog cancels the walk.
    LaunchedEffect(root) {
        findNestedRoots(root) { n, list, finished ->
            folders = n
            found = list
            done = finished
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Nested root check") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    when {
                        !done -> "Checking... $folders folders"
                        found.isEmpty() -> "Checked $folders folders. Nothing found."
                        else -> "Checked $folders folders. Found ${found.size}:"
                    },
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                for (f in found) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        f.rel,
                        fontSize = 13.sp,
                        lineHeight = 16.sp,
                        color = Color.White
                    )
                    Text(
                        "${f.where} | ${f.tags} tags | ${f.files} tagged files",
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = Color.Gray
                    )
                }

                Spacer(Modifier.height(12.dp))
                Text(
                    "Read only. Paths are inside the root. \"tag file\" = still a root file. " +
                            "\"backup only\" = the app already converted the main file; " +
                            "the backup still has the old root data.",
                    fontSize = 11.sp,
                    lineHeight = 14.sp,
                    color = Color.Gray,
                    modifier = Modifier.padding(top = 4.dp)
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onClose) { Text("Close") }
        }
    )
}

/**
 * Shown after "Use this folder" when adding a root. Walks the candidate folder; if no
 * root-style tag data is found inside it, [onPass] runs (the root gets added). Otherwise the
 * findings are listed and the folder is refused. Closing the dialog cancels the walk.
 */
@Composable
fun AddRootCheckDialog(candidate: File, onPass: () -> Unit, onCancel: () -> Unit) {
    var folders by remember { mutableIntStateOf(0) }
    var found by remember { mutableStateOf<List<NestedRoot>>(emptyList()) }
    var done by remember { mutableStateOf(false) }

    LaunchedEffect(candidate) {
        var last: List<NestedRoot> = emptyList()
        findNestedRoots(candidate) { n, list, finished ->
            folders = n
            found = list
            done = finished
            last = list
        }
        // Reached only when the walk was not cancelled.
        if (last.isEmpty()) onPass()
    }

    AlertDialog(
        onDismissRequest = onCancel,
        title = {
            Text(
                when {
                    found.isNotEmpty() -> "Can't use this folder"
                    else -> "Checking folder"
                }
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    when {
                        found.isNotEmpty() && done ->
                            "It contains root tag data inside it (checked $folders folders). " +
                                    "A root cannot contain another root. Move or delete these " +
                                    "tag files yourself, then try again:"
                        found.isNotEmpty() ->
                            "Found root tag data so far (checking... $folders folders):"
                        else ->
                            "Looking for root tag data inside the folder... $folders folders"
                    },
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )

                for (f in found) {
                    Spacer(Modifier.height(8.dp))
                    Text(f.rel, fontSize = 13.sp, lineHeight = 16.sp, color = Color.White)
                    Text(
                        "${f.where} | ${f.tags} tags | ${f.files} tagged files",
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = Color.Gray
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text(if (done) "Close" else "Cancel")
            }
        }
    )
}
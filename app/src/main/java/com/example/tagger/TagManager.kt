package com.example.tagger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.launch
import java.io.File
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow

// =====================================================================
// Tag manager (milestone 9.1, stage 1): create, search, sort, rename, delete.
// Tapping a tag filters the grid by it. Counts: this folder, with subfolders, or whole root.
// =====================================================================

private val SORT_NAMES = listOf("Name", "Files", "Newest")

/** Name: A to Z. Files: most first. Newest: highest id first (built-ins keep colour order). */
private fun sortTags(tags: List<Tag>, counts: Map<Int, Int>, sort: Int, reversed: Boolean): List<Tag> {
    val order: Comparator<Tag> = when (sort) {
        1 -> compareByDescending<Tag> { counts[it.id] ?: 0 }.thenBy { it.name }
        2 -> compareByDescending<Tag> { it.id }
        else -> compareBy<Tag> { it.name }
    }
    val sorted = tags.sortedWith(order)
    return if (reversed) sorted.reversed() else sorted
}

@Composable
fun TagManager(
    repo: TagRepo,
    dir: File,
    root: File,
    fileNames: List<String>,
    hasSubfolders: Boolean,
    onPick: (String, Int) -> Unit,   // tag name, range (0 folder, 1 subfolders, 2 root)
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var query by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var editingId by remember { mutableStateOf<Int?>(null) }
    var editText by remember { mutableStateOf("") }
    var deleting by remember { mutableStateOf<Tag?>(null) }

    LaunchedEffect(dir) {
        repo.ensureLoaded(dir)
    }

    var range by remember { mutableIntStateOf(0) }
    val scans = remember { mutableStateMapOf<Int, TagCount>() }

    // Changing the range cancels a running count. Finished counts are kept while open.
    LaunchedEffect(range) {
        val r = range
        if (r == 0 || scans[r]?.done == true) return@LaunchedEffect
        countTags(if (r == 2) root else dir, root) { scans[r] = it }
    }

    val here = remember(repo.version, dir, fileNames) { repo.tagCountsFor(dir, fileNames) }
    val scan = if (range == 0) null else scans[range]
    val counts = if (range == 0) here else scan?.counts ?: emptyMap()
    // Rows keep their order while a count is running.
    val sortBy = if (range != 0 && scan?.done != true) here else counts

    val all = repo.catalog.active
    val sort = AppSettings.tagSort
    val reversed = AppSettings.tagSortReversed

    fun arrange(tags: List<Tag>): List<Tag> {
        val sorted = sortTags(tags.filter { it.name.contains(query) }, sortBy, sort, reversed)
        // While searching, names that start with the text come first.
        return if (query.isEmpty()) sorted else sorted.sortedBy { !it.name.startsWith(query) }
    }

    val own = arrange(all.filter { it.id >= 0 })
    val builtIn = arrange(all.filter { it.id < 0 })

    val exact = repo.catalog.byName(query)

    val createProblem =
        if (query.isEmpty() || exact != null) null
        else validateTagName(query, repo.catalog)

    val canCreate = query.isNotEmpty() && exact == null && createProblem == null

    fun create() {
        val name = query
        scope.launch {
            val err = repo.createTag(name)
            if (err == null) {
                message = null
                query = ""
            } else {
                message = err
            }
        }
    }

    fun saveRename(t: Tag) {
        val name = editText
        scope.launch {
            val err = repo.renameTag(t.id, name)
            if (err == null) {
                editingId = null
                message = null
            } else {
                message = err
            }
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(0.dp),
            color = Color(0xFF1C1C1C),
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
        ) {
            Column(Modifier.padding(12.dp)) {

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "Tags (${all.size})",
                        fontSize = 15.sp,
                        modifier = Modifier.weight(1f)
                    )
                    RowAction("Close", onClick = onClose)
                }

                Text(repo.status, fontSize = 11.sp, color = Color.Gray)

                Row(verticalAlignment = Alignment.CenterVertically) {
                    SORT_NAMES.forEachIndexed { i, label ->
                        val on = i == sort
                        // The arrow shows which way the numbers or letters run.
                        val up = (i == 0) != reversed
                        RowAction(
                            if (on) label + if (up) " \u2191" else " \u2193" else label,
                            color = if (on) Color.White else Color.Gray
                        ) {
                            AppSettings.changeTagSort(i, if (on) !reversed else false)
                        }
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    fun tint(r: Int) = if (range == r) Color.White else Color.Gray
                    RowAction("This folder", color = tint(0)) { range = 0 }
                    if (hasSubfolders && dir.path != root.path) {
                        RowAction("+ Subfolders", color = tint(1)) { range = 1 }
                    }
                    RowAction("Whole root", color = tint(2)) { range = 2 }
                }
                if (range != 0) {
                    val n = scan?.folders ?: 0
                    val bad = scan?.unreadable ?: 0
                    Text(
                        (if (scan?.done == true) "Counted $n folders" else "Counting... $n folders") +
                                (if (bad > 0) ", $bad with unreadable tags" else ""),
                        fontSize = 11.sp,
                        color = Color.Gray
                    )
                }

                Spacer(Modifier.height(8.dp))

                // One field: filters the list, and offers "create" for a new valid name.
                CompactField(
                    value = query,
                    onValue = {
                        query = it.lowercase()
                        message = null
                    },
                    placeholder = "Search or create a tag",
                    onDone = { },
                    modifier = Modifier.fillMaxWidth()
                )

                if (canCreate) {
                    Spacer(Modifier.height(5.dp))
                    SuggestionPill("+ create \"$query\"", Color(0xFF2E6B3E)) { create() }
                }

                if (createProblem != null) {
                    Text(
                        createProblem,
                        fontSize = 12.sp,
                        color = Color(0xFFFFB74D),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                message?.let {
                    Text(
                        it,
                        fontSize = 12.sp,
                        color = Color(0xFFFF8A80),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }

                Spacer(Modifier.height(6.dp))

                LazyColumn(Modifier.weight(1f)) {

                    if (own.isEmpty() && (query.isEmpty() || builtIn.isEmpty())) {
                        item {
                            Text(
                                if (query.isEmpty()) "No tags yet" else "No tags match",
                                fontSize = 13.sp,
                                color = Color.Gray,
                                modifier = Modifier.padding(vertical = 8.dp)
                            )
                        }
                    }

                    val rows: List<Tag?> =
                        if (builtIn.isEmpty()) own else own + listOf<Tag?>(null) + builtIn

                    items(rows, key = { it?.id ?: "builtin-header" }) { t ->

                        if (t == null) {
                            Text(
                                "Built-in",
                                fontSize = 11.sp,
                                color = Color(0xFF8AB4F8),
                                modifier = Modifier.padding(top = 10.dp, bottom = 4.dp)
                            )
                            return@items
                        }

                        if (editingId == t.id) {

                            val problem =
                                if (editText == t.name) null
                                else validateTagName(editText, repo.catalog)
                            val canSave = editText != t.name && problem == null

                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 3.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    CompactField(
                                        value = editText,
                                        onValue = {
                                            editText = it.lowercase()
                                            message = null
                                        },
                                        placeholder = "",
                                        onDone = { if (canSave) saveRename(t) },
                                        modifier = Modifier.weight(1f),
                                        autoFocus = true
                                    )
                                    RowAction("Save", enabled = canSave) { saveRename(t) }
                                    RowAction("Cancel", color = Color.Gray) {
                                        editingId = null
                                        message = null
                                    }
                                }
                                if (problem != null) {
                                    Text(
                                        problem,
                                        fontSize = 12.sp,
                                        color = Color(0xFFFFB74D),
                                        modifier = Modifier.padding(start = 4.dp, top = 2.dp)
                                    )
                                }
                            }

                        } else {

                            Row(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 1.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                // Name: takes all the free space, "..." when it is too long.
                                Text(
                                    t.name,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .weight(1f)
                                        .clickable { onPick(t.name, range) }
                                        .padding(vertical = 8.dp)
                                )
                                // Count: fixed-width column, right-aligned (fits 5 digits).
                                Text(
                                    "${counts[t.id] ?: 0}",
                                    fontSize = 12.sp,
                                    color = Color(0xFF9AA0A6),
                                    textAlign = TextAlign.End,
                                    maxLines = 1,
                                    modifier = Modifier
                                        .width(40.dp)
                                        .padding(end = 4.dp)
                                )
                                if (t.id >= 0) {
                                    RowAction("RE") {
                                        editingId = t.id
                                        editText = t.name
                                        message = null
                                    }
                                    RowAction("DEL", color = Color(0xFFFF8A80)) {
                                        if (AppSettings.confirmDeleteTag) deleting = t
                                        else scope.launch { message = repo.deleteTag(t.id) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    deleting?.let { t ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            title = { Text("Delete this tag?") },
            text = {
                Text(
                    "\"${t.name}\" is removed from every file that has it. " +
                            (scans[2]?.takeIf { it.done }
                                ?.let { "Files in the whole root: ${it.counts[t.id] ?: 0}." }
                                ?: "In this folder: ${here[t.id] ?: 0}. " +
                                "Use Whole root to count everywhere.")
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleting = null
                    scope.launch {
                        message = repo.deleteTag(t.id)
                    }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { deleting = null }) { Text("Cancel") }
            }
        )
    }
}


/** A small text button for a list row. */
@Composable
private fun RowAction(
    text: String,
    color: Color = Color(0xFF8AB4F8),
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Text(
        text,
        fontSize = 13.sp,
        color = if (enabled) color else Color(0xFF555555),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 8.dp)
    )
}


/** The same compact field as the tag sheets: COMPACT_FIELD_HEIGHT tall, 13 sp text. */
@Composable
private fun CompactField(
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    onDone: () -> Unit,
    modifier: Modifier = Modifier,
    autoFocus: Boolean = false
) {
    val focusRequester = remember { FocusRequester() }

    if (autoFocus) {
        LaunchedEffect(Unit) { focusRequester.requestFocus() }
    }

    BasicTextField(
        value = value,
        onValueChange = onValue,
        singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
        cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
        modifier = modifier
            .height(COMPACT_FIELD_HEIGHT)
            .focusRequester(focusRequester),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF2A2A2A))
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty() && placeholder.isNotEmpty()) {
                    Text(placeholder, fontSize = 13.sp, color = Color(0xFF777777))
                }
                inner()
            }
        }
    )
}
package com.example.tagger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File

// =====================================================================
// Real tagging screens. This file grows stage by stage.
//   TagChip / MixedTagChip   the pills showing tags
//   TagSearch                the search + create field, shared by both sheets
//   ViewerTagSheet           the sheet under the image in the viewer
//   SelectionBar             the bar above the grid while selecting
//   SelectionTagSheet        the sheet under the grid while selecting
//   AllTagsPanel             the full list of tags, opened from either sheet
// =====================================================================

/** Height of the compact text fields (tag search now; filter field and subfolder switch next). */
val COMPACT_FIELD_HEIGHT = 34.dp


/** A pill showing a tag name with a small x. Tapping it calls onClick. */
@Composable
fun TagChip(name: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0xFF2F4F7F))
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 7.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, fontSize = 12.sp, color = Color.White)
        Text("  \u00D7", fontSize = 13.sp, color = Color(0xFFBBBBBB))
    }
}


/**
 * A tag pill for a group of files. Solid when all of them have the tag,
 * dashed with "count/total" when only some do (like Word's bold on mixed text).
 */
@Composable
fun MixedTagChip(name: String, count: Int, total: Int, onClick: () -> Unit) {
    val partial = count < total

    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(if (partial) Color(0xFF26354A) else Color(0xFF2F4F7F))
            .then(
                if (partial) {
                    Modifier.drawBehind {
                        drawRoundRect(
                            Color(0xFF8AB4F8),
                            cornerRadius = CornerRadius(12.dp.toPx()),
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                        )
                    }
                } else Modifier
            )
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, fontSize = 12.sp, color = Color.White)
        Text(
            if (partial) "  $count/$total" else "  \u00D7",
            fontSize = 11.sp,
            color = Color(0xFFBBBBBB)
        )
    }
}


/** A rounded button-like pill for suggestions above the text field. */
@Composable
fun SuggestionPill(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 12.sp,
        color = Color.White,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 4.dp)
    )
}


/** A small text button for sheet headers. (Material's TextButton is 40 dp tall; this is not.) */
@Composable
fun SheetTextButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 13.sp,
        color = Color(0xFF8AB4F8),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}


/** What one change looked like before it happened: the files' tag lists, for Undo. */
class UndoPoint(val base: File, val before: Map<String, List<Int>>)

/** How many of the undo point's files differ from now (0 = nothing to undo). */
@Composable
fun undoCount(repo: TagRepo, u: UndoPoint): Int =
    u.before.count { (rel, ids) -> repo.tagsOfRel(u.base, rel) != ids }

/** The warning shown before an undo. */
@Composable
fun UndoDialog(count: Int, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Undo the last tag change?") },
        text = {
            Text(
                (if (count == 1) "1 file goes" else "$count files go") +
                        " back to how " + (if (count == 1) "it was" else "they were") +
                        " just before that change."
            )
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Undo") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}

/** The optional warning before a tag is taken off files (see Settings). */
@Composable
fun RemoveTagDialog(name: String, count: Int, onConfirm: () -> Unit, onCancel: () -> Unit) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text("Remove this tag?") },
        text = {
            Text("\"$name\" from " + (if (count == 1) "1 file" else "$count files"))
        },
        confirmButton = { TextButton(onClick = onConfirm) { Text("Remove") } },
        dismissButton = { TextButton(onClick = onCancel) { Text("Cancel") } }
    )
}

/**
 * One tag in the All tags panel.
 * [folderCount] = files in this folder that have the tag.
 * [targetCount] / [total] = how many of the file(s) being tagged have it.
 * Not on any: plain. On all: solid. On some: dashed with "x/total".
 */
@Composable
fun AllTagsChip(
    name: String,
    folderCount: Int,
    targetCount: Int,
    total: Int,
    onClick: () -> Unit
) {
    val full = total > 0 && targetCount >= total
    val partial = targetCount in 1 until total

    Row(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .background(
                when {
                    full -> Color(0xFF2F4F7F)
                    partial -> Color(0xFF26354A)
                    else -> Color(0xFF2E2E2E)
                }
            )
            .then(
                if (partial) {
                    Modifier.drawBehind {
                        drawRoundRect(
                            Color(0xFF8AB4F8),
                            cornerRadius = CornerRadius(12.dp.toPx()),
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                        )
                    }
                } else Modifier
            )
            .clickable(onClick = onClick)
            .padding(start = 10.dp, end = 8.dp, top = 3.dp, bottom = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, fontSize = 12.sp, color = Color.White)
        Text("  $folderCount", fontSize = 11.sp, color = Color(0xFF9AA0A6))
        if (partial) Text("  $targetCount/$total", fontSize = 11.sp, color = Color(0xFF8AB4F8))
    }
}


/** Every tag, alphabetical, so you can pick without typing. [onTap] handles the tap. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AllTagsPanel(
    repo: TagRepo,
    dir: File,
    targetCounts: Map<Int, Int>,
    total: Int,
    onTap: (Tag) -> Unit
) {
    val folderCounts = remember(repo.version, dir) { repo.tagCounts(dir) }
    val all = repo.catalog.active.sortedBy { it.name }

    if (all.isEmpty()) {
        Text(
            "No tags yet. Type a name below and press + create.",
            fontSize = 12.sp,
            color = Color.Gray,
            modifier = Modifier.padding(bottom = 6.dp)
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
            modifier = Modifier.padding(bottom = 6.dp)
        ) {
            all.forEach { t ->
                AllTagsChip(
                    name = t.name,
                    folderCount = folderCounts[t.id] ?: 0,
                    targetCount = targetCounts[t.id] ?: 0,
                    total = total
                ) { onTap(t) }
            }
        }
    }
}


/**
 * The search field with suggestions, used by both sheets.
 * - Suggestions are existing tags matching what is typed, except those in [excludeIds],
 *   with the number of files in this folder that have each.
 * - If the typed name is new and allowed, a green "+ create" button makes it.
 * - A name that breaks a rule gets a message. The only automatic change is lowercase.
 * - [apply] puts a tag on whatever the sheet is about (one file, or all selected files).
 *   It returns null on success or a message.
 * - [resetKey]: when it changes, the typed text is cleared.
 */
@Composable
fun TagSearch(
    repo: TagRepo,
    dir: File,
    excludeIds: Set<Int>,
    resetKey: Any,
    apply: suspend (Int) -> String?
) {
    val scope = rememberCoroutineScope()

    var query by remember(resetKey) { mutableStateOf("") }
    var message by remember(resetKey) { mutableStateOf<String?>(null) }

    val counts = remember(repo.version, dir) { repo.tagCounts(dir) }

    val exact = repo.catalog.byName(query)

    val matches =
        if (query.isEmpty()) emptyList()
        else repo.catalog.active
            .filter { it.id !in excludeIds && it.name.contains(query) }
            .sortedWith(
                compareBy<Tag>(
                    { !it.name.startsWith(query) },
                    { -(counts[it.id] ?: 0) },
                    { it.name }
                )
            )
            .take(12)

    val createProblem =
        if (query.isEmpty() || exact != null) null
        else validateTagName(query, repo.catalog)

    val canCreate = query.isNotEmpty() && exact == null && createProblem == null

    fun add(t: Tag) {
        scope.launch {
            message = apply(t.id)
            if (message == null) query = ""
        }
    }

    fun create() {
        val name = query
        scope.launch {
            val err = repo.createTag(name)
            if (err != null) {
                message = err
                return@launch
            }
            val tag = repo.catalog.byName(name)
            if (tag == null) {
                message = "Created, but could not find it again"
                return@launch
            }
            message = apply(tag.id)
            if (message == null) query = ""
        }
    }

    // Done on the keyboard only adds an existing tag. New tags use the green button.
    fun commit() {
        when {
            exact != null && exact.id !in excludeIds -> add(exact)
            exact != null -> message = "Already applied"
        }
    }

    // Suggestions: one scrolling row, so the sheet does not jump in height while typing.
    if (query.isNotEmpty()) {
        Row(
            Modifier
                .horizontalScroll(rememberScrollState())
                .padding(bottom = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canCreate) {
                SuggestionPill("+ create \"$query\"", Color(0xFF2E6B3E)) { create() }
            }

            matches.forEach { t ->
                SuggestionPill("${t.name}  ${counts[t.id] ?: 0}", Color(0xFF3A3A3A)) { add(t) }
            }

            if (createProblem != null) {
                Text(createProblem, fontSize = 12.sp, color = Color(0xFFFFB74D))
            }

            if (exact != null && exact.id in excludeIds) {
                Text("Already applied", fontSize = 12.sp, color = Color.Gray)
            }
        }
    }

    message?.let {
        Text(
            it,
            fontSize = 12.sp,
            color = Color(0xFFFF8A80),
            modifier = Modifier.padding(bottom = 4.dp)
        )
    }

    // A compact field: a plain text field inside a rounded box of fixed height.
    BasicTextField(
        value = query,
        onValueChange = {
            query = it.lowercase()
            message = null
        },
        singleLine = true,
        textStyle = TextStyle(color = Color.White, fontSize = 13.sp),
        cursorBrush = SolidColor(Color.White),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 4.dp)
            .height(COMPACT_FIELD_HEIGHT),
        decorationBox = { inner ->
            Box(
                Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(8.dp))
                    .background(Color(0xFF2A2A2A))
                    .padding(horizontal = 10.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (query.isEmpty()) {
                    Text("Add a tag", fontSize = 13.sp, color = Color(0xFF777777))
                }
                inner()
            }
        }
    )
}


/**
 * The panel under the image in the viewer. The image above shrinks to make room.
 * Collapsed: chips for the tags on the current file (tap one to remove it).
 * "All tags": every tag, with this file's tags marked; tap to flip.
 * "Undo" appears after a change and goes back one step (dropped when you swipe away).
 */
@Composable
fun ViewerTagSheet(
    repo: TagRepo,
    dir: File,
    fileName: String,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var message by remember(fileName) { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var undo by remember(fileName) { mutableStateOf<UndoPoint?>(null) }
    var undoAsk by remember(fileName) { mutableStateOf(false) }
    var removeAsk by remember(fileName) { mutableStateOf<Tag?>(null) }

    // Runs a change and remembers how the file was before it, if the change did something.
    suspend fun tracked(action: suspend () -> String?): String? {
        val rels = listOf(fileName)
        val before = repo.snapshotRels(dir, rels)
        val err = action()
        if (err == null && repo.snapshotRels(dir, rels) != before) {
            undo = UndoPoint(dir, before)
        }
        return err
    }

    val applied = repo.activeTagsOfRel(dir, fileName)   // fileName is a rel path (see Entry.rel)
    val appliedIds = applied.map { it.id }.toSet()

    fun removeNow(t: Tag) {
        scope.launch {
            message = tracked { repo.toggleTagRel(dir, fileName, t.id, only = false) }
        }
    }

    fun remove(t: Tag) {
        if (AppSettings.confirmRemoveTag) removeAsk = t else removeNow(t)
    }

    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp

    Column(
        Modifier
            .imePadding()
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(Color(0xFF1C1C1C))
            .padding(start = 12.dp, end = 12.dp, top = 0.dp, bottom = 2.dp)
    ) {

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "Tags (${applied.size})",
                fontSize = 12.sp,
                color = Color.Gray,
                modifier = Modifier.weight(1f)
            )
            val u = undo
            if (u != null && undoCount(repo, u) > 0) {
                SheetTextButton("Undo") { undoAsk = true }
            }
            SheetTextButton(if (expanded) "Fewer" else "All tags") { expanded = !expanded }
            SheetTextButton("Close", onClose)
        }

        // This part scrolls if there are many tags; the field below stays in view.
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
        ) {
            if (expanded) {
                AllTagsPanel(
                    repo = repo,
                    dir = dir,
                    targetCounts = appliedIds.associateWith { 1 },
                    total = 1
                ) { t ->
                    if (t.id in appliedIds) {
                        remove(t)
                    } else {
                        scope.launch {
                            message = tracked { repo.toggleTagRel(dir, fileName, t.id, only = true) }
                        }
                    }
                }
            } else if (applied.isEmpty()) {
                Text(
                    "No tags on this file",
                    fontSize = 12.sp,
                    color = Color.Gray,
                    modifier = Modifier.padding(bottom = 6.dp)
                )
            } else {
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    applied.forEach { t ->
                        TagChip(t.name) { remove(t) }
                    }
                }
            }
        }

        message?.let {
            Text(it, fontSize = 12.sp, color = Color(0xFFFF8A80), modifier = Modifier.padding(bottom = 4.dp))
        }

        TagSearch(
            repo = repo,
            dir = dir,
            excludeIds = appliedIds,
            resetKey = fileName
        ) { id ->
            tracked { repo.toggleTagRel(dir, fileName, id, only = true) }
        }
    }

    removeAsk?.let { t ->
        RemoveTagDialog(
            name = t.name,
            count = 1,
            onConfirm = { removeAsk = null; removeNow(t) },
            onCancel = { removeAsk = null }
        )
    }

    val u = undo
    if (undoAsk && u != null) {
        UndoDialog(
            count = undoCount(repo, u),
            onConfirm = {
                undoAsk = false
                scope.launch {
                    val err = repo.restoreRels(u.base, u.before)
                    message = err
                    if (err == null) undo = null
                }
            },
            onCancel = { undoAsk = false }
        )
    }
}


/** The bar shown above the grid while selecting files. */
@Composable
fun SelectionBar(
    count: Int,
    allSelected: Boolean,
    canBetween: Boolean,
    onClose: () -> Unit,
    onBetween: () -> Unit,
    onToggleAll: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(Color(0xFF223A5E))
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconBtn(Ic.CLOSE, onClick = onClose)

        Text(
            "$count selected",
            fontSize = 15.sp,
            modifier = Modifier.weight(1f)
        )

        TextButton(onClick = onBetween, enabled = canBetween) { Text("Between") }

        TextButton(onClick = onToggleAll) { Text(if (allSelected) "None" else "All") }
    }
}

/**
 * The panel under the grid while selecting. About a third of the screen, more when expanded.
 * Collapsed: every tag that at least one selected file has:
 *  - solid = all selected files have it. Tap to remove it from all of them.
 *  - dashed (count/total) = only some do. Tap to put it on all of them.
 * "All tags": every tag in the app, same rules for tapping.
 * The search field below adds any tag (or creates one) for all selected files.
 * "Undo" appears after a change and goes back one step (dropped when selecting ends).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SelectionTagSheet(
    repo: TagRepo,
    dir: File,
    names: List<String>
) {
    val scope = rememberCoroutineScope()

    var message by remember { mutableStateOf<String?>(null) }
    var expanded by remember { mutableStateOf(false) }
    var undo by remember { mutableStateOf<UndoPoint?>(null) }
    var undoAsk by remember { mutableStateOf(false) }
    var removeAsk by remember { mutableStateOf<Tag?>(null) }

    // Runs a change and remembers how the selected files were before it, if it did something.
    suspend fun tracked(action: suspend () -> String?): String? {
        val rels = names.toList()
        val before = repo.snapshotRels(dir, rels)
        val err = action()
        if (err == null && repo.snapshotRels(dir, rels) != before) {
            undo = UndoPoint(dir, before)
        }
        return err
    }

    val total = names.size

    val counts = remember(repo.version, dir, names) { repo.tagCountsForRel(dir, names) }

    val shown = repo.catalog.active
        .filter { (counts[it.id] ?: 0) > 0 }
        .sortedBy { it.name }

    val fullIds = shown.filter { counts[it.id] == total }.map { it.id }.toSet()

    val screenH = LocalConfiguration.current.screenHeightDp
    val maxHeight = (screenH * (if (expanded) 0.6f else 0.33f)).dp

    fun setOnAll(t: Tag, present: Boolean) {
        scope.launch {
            message = tracked { repo.setTagOnRels(dir, names, t.id, present = present) }
        }
    }

    fun tap(t: Tag) {
        // On all -> remove from all. On some or none -> put on all.
        val onAll = (counts[t.id] ?: 0) >= total
        if (!onAll) setOnAll(t, true)
        else if (AppSettings.confirmRemoveTag) removeAsk = t
        else setOnAll(t, false)
    }

    Column(
        Modifier
            .imePadding()
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(Color(0xFF1C1C1C))
            .padding(start = 12.dp, end = 12.dp, top = 0.dp, bottom = 2.dp)
    ) {

        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                when (total) {
                    0 -> "Select files to tag them"
                    1 -> "Tagging 1 file"
                    else -> "Tagging $total files"
                },
                fontSize = 12.sp,
                color = Color.Gray,
                modifier = Modifier.weight(1f)
            )
            val u = undo
            if (u != null && undoCount(repo, u) > 0) {
                SheetTextButton("Undo") { undoAsk = true }
            }
            if (total > 0) {
                SheetTextButton(if (expanded) "Fewer" else "All tags") { expanded = !expanded }
            }
        }

        if (total > 0) {

            // This part scrolls if there are many tags; the field below stays in view.
            Column(
                Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState())
            ) {
                if (expanded) {
                    AllTagsPanel(
                        repo = repo,
                        dir = dir,
                        targetCounts = counts,
                        total = total
                    ) { t -> tap(t) }
                } else if (shown.isEmpty()) {
                    Text(
                        "None of the selected files have tags",
                        fontSize = 12.sp,
                        color = Color.Gray,
                        modifier = Modifier.padding(bottom = 6.dp)
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(5.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                        modifier = Modifier.padding(bottom = 6.dp)
                    ) {
                        shown.forEach { t ->
                            MixedTagChip(t.name, counts[t.id] ?: 0, total) { tap(t) }
                        }
                    }
                }
            }

            message?.let {
                Text(it, fontSize = 12.sp, color = Color(0xFFFF8A80), modifier = Modifier.padding(bottom = 4.dp))
            }

            TagSearch(
                repo = repo,
                dir = dir,
                excludeIds = fullIds,
                resetKey = dir.path
            ) { id ->
                tracked { repo.setTagOnRels(dir, names, id, present = true) }
            }
        }
    }

    removeAsk?.let { t ->
        RemoveTagDialog(
            name = t.name,
            count = total,
            onConfirm = { removeAsk = null; setOnAll(t, false) },
            onCancel = { removeAsk = null }
        )
    }

    val u = undo
    if (undoAsk && u != null) {
        UndoDialog(
            count = undoCount(repo, u),
            onConfirm = {
                undoAsk = false
                scope.launch {
                    val err = repo.restoreRels(u.base, u.before)
                    message = err
                    if (err == null) undo = null
                }
            },
            onCancel = { undoAsk = false }
        )
    }
}
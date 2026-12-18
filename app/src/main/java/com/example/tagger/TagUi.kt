package com.example.tagger

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File

// =====================================================================
// Real tagging screens (milestone 6). This file grows stage by stage.
//   TagChip / MixedTagChip   the pills showing tags
//   TagSearch                the search + create field, shared by both sheets
//   ViewerTagSheet           the sheet under the image in the viewer
//   SelectionBar             the bar above the grid while selecting
//   SelectionTagSheet        the sheet under the grid while selecting
//   AllTagsPanel             the full list of tags, opened from either sheet
// =====================================================================


/** A pill showing a tag name with a small x. Tapping it calls onClick. */
@Composable
fun TagChip(name: String, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xFF2F4F7F))
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 8.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, fontSize = 13.sp, color = Color.White)
        Text("  \u00D7", fontSize = 14.sp, color = Color(0xFFBBBBBB))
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
            .clip(RoundedCornerShape(16.dp))
            .background(if (partial) Color(0xFF26354A) else Color(0xFF2F4F7F))
            .then(
                if (partial) {
                    Modifier.drawBehind {
                        drawRoundRect(
                            Color(0xFF8AB4F8),
                            cornerRadius = CornerRadius(16.dp.toPx()),
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                        )
                    }
                } else Modifier
            )
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, fontSize = 13.sp, color = Color.White)
        Text(
            if (partial) "  $count/$total" else "  \u00D7",
            fontSize = 12.sp,
            color = Color(0xFFBBBBBB)
        )
    }
}


/** A rounded button-like pill for suggestions under the text field. */
@Composable
fun SuggestionPill(text: String, color: Color, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 13.sp,
        color = Color.White,
        maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(color)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp)
    )
}


/** Swipe up on this area to call onExpand, swipe down to call onCollapse. */
fun Modifier.dragToToggle(onExpand: () -> Unit, onCollapse: () -> Unit): Modifier =
    pointerInput(Unit) {
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = { total = 0f },
            onDragEnd = {
                if (total < -40f) onExpand() else if (total > 40f) onCollapse()
            },
            onVerticalDrag = { change, amount ->
                change.consume()
                total += amount
            }
        )
    }


/** The small grey bar at the top of a sheet that hints it can be dragged. */
@Composable
fun DragHandle() {
    Box(
        Modifier
            .padding(top = 4.dp, bottom = 2.dp)
            .size(width = 36.dp, height = 4.dp)
            .clip(RoundedCornerShape(2.dp))
            .background(Color(0xFF555555))
    )
}


/**
 * One tag in the All tags panel.
 * [folderCount] = files in this folder that have the tag.
 * [targetCount] / [total] = how many of the file(s) being tagged have it.
 * Not on any: plain. On all: solid with a check. On some: dashed with "x/total".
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
            .clip(RoundedCornerShape(16.dp))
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
                            cornerRadius = CornerRadius(16.dp.toPx()),
                            style = Stroke(
                                width = 1.5.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                            )
                        )
                    }
                } else Modifier
            )
            .clickable(onClick = onClick)
            .padding(start = 12.dp, end = 10.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(name, fontSize = 13.sp, color = Color.White)
        Text("  $folderCount", fontSize = 12.sp, color = Color(0xFF9AA0A6))
//        if (full) Text("  \u2713", fontSize = 13.sp, color = Color.White)
        if (partial) Text("  $targetCount/$total", fontSize = 12.sp, color = Color(0xFF8AB4F8))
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
            fontSize = 13.sp,
            color = Color.Gray,
            modifier = Modifier.padding(bottom = 10.dp)
        )
    } else {
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 10.dp)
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
                .padding(bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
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
            modifier = Modifier.padding(bottom = 6.dp)
        )
    }

    OutlinedTextField(
        value = query,
        onValueChange = {
            query = it.lowercase()
            message = null
        },
        singleLine = true,
        placeholder = { Text("Add a tag") },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = { commit() }),
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 8.dp)
    )
}


/**
 * The panel under the image in the viewer. The image above shrinks to make room.
 * Collapsed: chips for the tags on the current file (tap one to remove it).
 * "All tags" (or swipe up on the header): every tag, with this file's tags marked; tap to flip.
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

    val applied = repo.activeTagsOfRel(dir, fileName)   // fileName is a rel path (see Entry.rel)
    val appliedIds = applied.map { it.id }.toSet()

    val maxHeight = (LocalConfiguration.current.screenHeightDp * 0.55f).dp

    Column(
        Modifier
            .imePadding()
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(Color(0xFF1C1C1C))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {

        Column(
            Modifier
                .fillMaxWidth()
                .dragToToggle(onExpand = { expanded = true }, onCollapse = { expanded = false }),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DragHandle()

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Tags (${applied.size})",
                    fontSize = 13.sp,
                    color = Color.Gray,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) "Fewer" else "All tags")
                }
                TextButton(onClick = onClose) { Text("Close") }
            }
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
                    scope.launch {
                        message = repo.toggleTagRel(dir, fileName, t.id)
                    }
                }
            } else if (applied.isEmpty()) {
                Text(
                    "No tags on this file",
                    fontSize = 13.sp,
                    color = Color.Gray,
                    modifier = Modifier.padding(bottom = 10.dp)
                )
            } else {
                Row(
                    Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(bottom = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    applied.forEach { t ->
                        TagChip(t.name) {
                            scope.launch {
                                message = repo.toggleTagRel(dir, fileName, t.id, only = false)
                            }
                        }
                    }
                }
            }
        }

        message?.let {
            Text(it, fontSize = 12.sp, color = Color(0xFFFF8A80), modifier = Modifier.padding(bottom = 8.dp))
        }

        TagSearch(
            repo = repo,
            dir = dir,
            excludeIds = appliedIds,
            resetKey = fileName
        ) { id ->
            repo.toggleTagRel(dir, fileName, id, only = true)
        }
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
 * "All tags" (or swipe up on the header): every tag in the app, same rules for tapping.
 * The search field below adds any tag (or creates one) for all selected files.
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

    val total = names.size

    val counts = remember(repo.version, dir, names) { repo.tagCountsForRel(dir, names) }

    val shown = repo.catalog.active
        .filter { (counts[it.id] ?: 0) > 0 }
        .sortedBy { it.name }

    val fullIds = shown.filter { counts[it.id] == total }.map { it.id }.toSet()

    val screenH = LocalConfiguration.current.screenHeightDp
    val maxHeight = (screenH * (if (expanded) 0.6f else 0.33f)).dp

    fun tap(t: Tag) {
        val c = counts[t.id] ?: 0
        scope.launch {
            // On all -> remove from all. On some or none -> put on all.
            message = repo.setTagOnRels(dir, names, t.id, present = c < total)
        }
    }

    Column(
        Modifier
            .imePadding()
            .fillMaxWidth()
            .heightIn(max = maxHeight)
            .background(Color(0xFF1C1C1C))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {

        Column(
            Modifier
                .fillMaxWidth()
                .dragToToggle(onExpand = { expanded = true }, onCollapse = { expanded = false }),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            DragHandle()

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
                    fontSize = 13.sp,
                    color = Color.Gray,
                    modifier = Modifier.weight(1f)
                )
                if (total > 0) {
                    TextButton(onClick = { expanded = !expanded }) {
                        Text(if (expanded) "Fewer" else "All tags")
                    }
                }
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
                        fontSize = 13.sp,
                        color = Color.Gray,
                        modifier = Modifier.padding(bottom = 10.dp)
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 10.dp)
                    ) {
                        shown.forEach { t ->
                            MixedTagChip(t.name, counts[t.id] ?: 0, total) { tap(t) }
                        }
                    }
                }
            }

            message?.let {
                Text(it, fontSize = 12.sp, color = Color(0xFFFF8A80), modifier = Modifier.padding(bottom = 6.dp))
            }

            TagSearch(
                repo = repo,
                dir = dir,
                excludeIds = fullIds,
                resetKey = dir.path
            ) { id ->
                repo.setTagOnRels(dir, names, id, present = true)
            }
        }
    }
}
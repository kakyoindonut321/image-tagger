package com.example.tagger

import androidx.compose.foundation.layout.imePadding

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import java.io.File

// =====================================================================
// Real tagging screens (milestone 6). This file grows stage by stage.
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


/**
 * The panel under the image in the viewer. The image above shrinks to make room.
 * - Chips show the tags on the current file; tapping one removes it.
 * - The field searches existing tags (suggestions show how many files in this folder
 *   have each tag). If the typed name is new and allowed, "+ create" makes it and adds it.
 * Nothing is auto-corrected except lowercase: a name that breaks a rule gets a message.
 */
@Composable
fun ViewerTagSheet(
    repo: TagRepo,
    dir: File,
    fileName: String,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var query by remember(fileName) { mutableStateOf("") }
    var message by remember(fileName) { mutableStateOf<String?>(null) }

    val applied = repo.activeTagsOf(dir, fileName)
    val appliedIds = applied.map { it.id }.toSet()
    val counts = remember(repo.version, dir) { repo.tagCounts(dir) }

    val exact = repo.catalog.byName(query)

    val matches =
        if (query.isEmpty()) emptyList()
        else repo.catalog.active
            .filter { it.id !in appliedIds && it.name.contains(query) }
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
            message = repo.toggleTag(dir, fileName, t.id, only = true)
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
            message = repo.toggleTag(dir, fileName, tag.id, only = true)
            if (message == null) query = ""
        }
    }

    // Pressing Done on the keyboard only adds an existing tag. New tags are made
    // with the green "+ create" button, so a typo cannot create one by accident.
    fun commit() {
        when {
            exact != null && exact.id !in appliedIds -> add(exact)
            exact != null -> message = "Already on this file"
        }
    }

    Column(
        Modifier
            .imePadding()
            .fillMaxWidth()
            .background(Color(0xFF1C1C1C))
            .padding(horizontal = 12.dp, vertical = 4.dp)
    ) {

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Tags (${applied.size})",
                fontSize = 13.sp,
                color = Color.Gray,
                modifier = Modifier.weight(1f)
            )
            TextButton(onClick = onClose) { Text("Close") }
        }

        if (applied.isEmpty()) {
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
                            message = repo.toggleTag(dir, fileName, t.id, only = false)
                        }
                    }
                }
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

                if (exact != null && exact.id in appliedIds) {
                    Text("Already on this file", fontSize = 12.sp, color = Color.Gray)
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

        // The only automatic change is lowercase (a settled rule).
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
}
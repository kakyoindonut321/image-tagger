package com.example.tagger

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

// =====================================================================
// TEMPORARY debug screen for milestone 5. Delete this whole file (and the
// "Tags" button in Browser) once milestone 6 has the real tagging screens.
// =====================================================================

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TagDebugDialog(
    repo: TagRepo,
    dir: File,
    files: List<Entry>,
    onClose: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var newName by remember { mutableStateOf("") }
    var message by remember { mutableStateOf<String?>(null) }
    var raw by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(dir) {
        repo.ensureLoaded(dir)
    }

    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = onClose) { Text("Close") }
        },
        title = { Text("Tag debug") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {

                Text(repo.status, fontSize = 12.sp, color = Color.Gray)

                if (repo.lastSync.isNotEmpty()) {
                    Text(repo.lastSync, fontSize = 12.sp, color = Color.Gray)
                }

                Text(
                    "Tags (Rename uses the text typed in the field below; Delete is permanent):",
                    fontSize = 12.sp,
                    modifier = Modifier.padding(top = 6.dp)
                )

                repo.catalog.active.forEach { t ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Text("${t.name} (#${t.id})", fontSize = 13.sp, modifier = Modifier.weight(1f))
                        TextButton(onClick = {
                            scope.launch {
                                val err = repo.renameTag(t.id, newName)
                                if (err == null) {
                                    message = "Renamed to \"$newName\""
                                    newName = ""
                                } else {
                                    message = err
                                }
                            }
                        }) { Text("Rename") }
                        TextButton(onClick = {
                            scope.launch {
                                message = repo.deleteTag(t.id) ?: "Deleted ${t.name}"
                            }
                        }) { Text("Delete") }
                    }
                }

                // The field lowercases what you type (a settled rule). Nothing else is corrected.
                OutlinedTextField(
                    value = newName,
                    onValueChange = {
                        newName = it.lowercase()
                        message = null
                    },
                    singleLine = true,
                    label = { Text("New tag name") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                )

                Button(
                    onClick = {
                        scope.launch {
                            val err = repo.createTag(newName)
                            if (err == null) {
                                message = "Created \"$newName\""
                                newName = ""
                            } else {
                                message = err
                            }
                        }
                    },
                    modifier = Modifier.padding(top = 4.dp)
                ) { Text("Create tag") }

                message?.let {
                    Text(it, fontSize = 13.sp, color = Color(0xFFFFB74D))
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))

                Text("First 5 files in this folder (tap a tag to add or remove):", fontSize = 12.sp)

                if (repo.isFolderBroken(dir)) {
                    Text("This folder's tag file is damaged.", color = Color(0xFFFF8A80))
                }

                files.filter { !it.isDir }.take(5).forEach { e ->

                    val applied = repo.tagsOf(dir, e.name)

                    Text(e.name, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))

                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        repo.catalog.active.forEach { t ->
                            FilterChip(
                                selected = t.id in applied,
                                onClick = {
                                    scope.launch {
                                        val err = repo.toggleTag(dir, e.name, t.id)
                                        if (err != null) message = err
                                    }
                                },
                                label = { Text(t.name) }
                            )
                        }
                    }
                }

                HorizontalDivider(Modifier.padding(vertical = 8.dp))

                OutlinedButton(onClick = {
                    scope.launch {
                        raw = withContext(Dispatchers.IO) {
                            val f = File(dir, TAGS_FILE)
                            if (f.exists()) f.readText(Charsets.UTF_8)
                            else "(no .tags.json in this folder)"
                        }
                    }
                }) { Text("Show this folder's .tags.json") }

                raw?.let {
                    Text(it, fontSize = 11.sp, modifier = Modifier.padding(top = 6.dp))
                }
            }
        }
    )
}
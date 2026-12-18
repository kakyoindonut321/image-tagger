package com.example.tagger

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

/** TEMPORARY. Type a query, see how many files of the current folder match. */
@Composable
fun QueryTestDialog(repo: TagRepo, dir: File, media: List<Entry>, onClose: () -> Unit) {
    val selfTest = remember { runQuerySelfTest() }
    var text by remember { mutableStateOf("") }

    val files = repo.filesWithTags(dir)
    val catalog = repo.catalog
    val parsed = remember(text) { parseQuery(text) }

    val summary = remember(parsed, catalog, files, media) {
        if (parsed.hasErrors) {
            "Problem(s):\n" + parsed.errors.joinToString("\n")
        } else {
            val compiled = compileQuery(parsed, catalog)
            val t0 = System.nanoTime()
            val matched = media.filter { compiled.matches(files[it.name] ?: emptyList()) }
            val ms = (System.nanoTime() - t0) / 1_000_000.0
            buildString {
                append("${matched.size} of ${media.size} files match  (")
                append("%.2f".format(ms)).append(" ms)\n")
                if (compiled.unknownNames.isNotEmpty()) {
                    append("Unknown tag(s): ").append(compiled.unknownNames.joinToString(", ")).append('\n')
                }
                append('\n')
                append(matched.take(8).joinToString("\n") { it.name })
                if (matched.size > 8) append("\n...")
            }
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("Query test") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it.lowercase() },
                    singleLine = true,
                    label = { Text("query") },
                    modifier = Modifier.fillMaxWidth()
                )
                Text(summary, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "Self-test:\n$selfTest",
                    fontSize = 11.sp,
                    modifier = Modifier.padding(top = 12.dp)
                )
            }
        }
    )
}
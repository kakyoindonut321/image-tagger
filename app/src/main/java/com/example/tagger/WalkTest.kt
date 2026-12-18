package com.example.tagger

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

// TEMPORARY (milestone 7, stage 4a): times a walk through every subfolder,
// reading each one the same way the folder grid does.

private class WalkStats {
    var folders = 0
    var media = 0
    var deepest = 0
}

private fun walk(dir: File, depth: Int, s: WalkStats) {
    if (depth > 15) return
    val listing = loadFolder(dir)
    s.folders++
    if (depth > s.deepest) s.deepest = depth
    for (e in listing.entries) {
        if (e.isDir) walk(File(dir, e.name), depth + 1, s) else s.media++
    }
}

@Composable
fun WalkTestDialog(dir: File, onClose: () -> Unit) {
    var report by remember { mutableStateOf("Walking ${dir.path} ...") }

    LaunchedEffect(dir) {
        report = withContext(Dispatchers.IO) {
            val sb = StringBuilder()
            repeat(2) { n ->
                val s = WalkStats()
                val t0 = System.nanoTime()
                walk(dir, 0, s)
                val ms = (System.nanoTime() - t0) / 1_000_000
                sb.append("Run ${n + 1}: ${s.folders} folders, ${s.media} media files, ")
                    .append("deepest level ${s.deepest}: $ms ms\n")
            }
            sb.toString()
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
        title = { Text("Subfolder walk") },
        text = {
            Column {
                Text(dir.path, fontSize = 11.sp)
                Text(report, fontSize = 13.sp)
            }
        }
    )
}
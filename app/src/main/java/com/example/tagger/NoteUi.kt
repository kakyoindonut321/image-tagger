package com.example.tagger

import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File

private const val TITLE_MAX = 280

/**
 * The note box, on top of the current screen. [key] = file name, or null for the folder's
 * own note. Saves half a second after you stop typing, on close, and on leaving the app.
 */
@Composable
fun NoteEditor(dir: File, key: String?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val focus = LocalFocusManager.current
    val defaultTitle = key ?: dir.name

    val loaded = remember { NoteFiles.read(dir) }
    val broken = loaded.isFailure
    val original = remember { loaded.getOrNull()?.get(key) ?: Note(null, "") }

    var title by remember { mutableStateOf(original.title ?: defaultTitle) }
    var text by remember { mutableStateOf(original.text) }
    // What Revert replaced, while it can still be redone.
    var redo by remember { mutableStateOf<Pair<String, String>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun draft() = Note(title.takeIf { it.isNotBlank() && it != defaultTitle }, text)

    fun save() {
        // Locked, so an older background save can never land after a newer one.
        if (!broken) synchronized(NoteFiles) { error = NoteFiles.set(dir, key, draft()) }
    }

    LaunchedEffect(title, text) {
        delay(500)
        withContext(Dispatchers.IO) { save() }
    }

    val activity = ctx as ComponentActivity
    DisposableEffect(Unit) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE) save()
        }
        activity.lifecycle.addObserver(observer)
        onDispose {
            activity.lifecycle.removeObserver(observer)
            save()
            error?.let { Toast.makeText(ctx, "Note not saved: $it", Toast.LENGTH_LONG).show() }
        }
    }

    // When the keyboard is closed (for example with Back), leave typing mode.
    val keyboardOpen = WindowInsets.ime.getBottom(LocalDensity.current) > 0
    var wasOpen by remember { mutableStateOf(false) }
    LaunchedEffect(keyboardOpen) {
        if (keyboardOpen) wasOpen = true
        else if (wasOpen) {
            wasOpen = false
            focus.clearFocus()
        }
    }

    // The keyboard opens by itself only for an empty note.
    val bodyFocus = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        if (!broken && original.text.isEmpty()) bodyFocus.requestFocus()
    }

    BackHandler { onClose() }

    Box(
        Modifier
            .fillMaxSize()
            .background(Color(0xCC000000))
            // Catches touches so nothing underneath reacts.
            .pointerInput(Unit) { detectTapGestures { } }
            .imePadding()
            .padding(8.dp)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1C1C1C))
                .padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Note", fontSize = 12.sp, color = Color.Gray, modifier = Modifier.weight(1f))

                val changed = title != (original.title ?: defaultTitle) || text != original.text
                // Typing after a Revert ends the chance to redo, so new text is never lost.
                if (redo != null) {
                    NoteButton("Redo") {
                        redo?.let { title = it.first; text = it.second }
                        redo = null
                    }
                } else if (changed) {
                    NoteButton("Revert") {
                        redo = title to text
                        title = original.title ?: defaultTitle
                        text = original.text
                    }
                }
                NoteButton("Close", onClose)
            }

            BasicTextField(
                value = title,
                onValueChange = {
                    title = it.replace("\n", "").take(TITLE_MAX)
                    redo = null
                },
                readOnly = broken,
                maxLines = 3,
                textStyle = TextStyle(color = Color.White, fontSize = 17.sp, lineHeight = 22.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                decorationBox = { inner ->
                    if (title.isEmpty()) {
                        Text(defaultTitle, fontSize = 17.sp, color = Color(0xFF777777))
                    }
                    inner()
                }
            )

            HorizontalDivider()

            if (broken) {
                Text("This folder's notes file is damaged. It is left untouched.",
                    fontSize = 12.sp, color = Color(0xFFFF8A80))
            }
            error?.let { Text(it, fontSize = 12.sp, color = Color(0xFFFF8A80)) }

            BasicTextField(
                value = text,
                onValueChange = {
                    text = it
                    redo = null
                },
                readOnly = broken,
                textStyle = TextStyle(color = Color.White, fontSize = 15.sp, lineHeight = 21.sp),
                cursorBrush = SolidColor(Color.White),
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 8.dp)
                    .focusRequester(bodyFocus),
                decorationBox = { inner ->
                    Box(Modifier.fillMaxSize()) {
                        if (text.isEmpty()) {
                            Text("Write a note", fontSize = 15.sp, color = Color(0xFF777777))
                        }
                        inner()
                    }
                }
            )
        }
    }
}

@Composable
private fun NoteButton(text: String, onClick: () -> Unit) {
    Text(
        text,
        fontSize = 14.sp,
        color = Color(0xFF8AB4F8),
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    )
}
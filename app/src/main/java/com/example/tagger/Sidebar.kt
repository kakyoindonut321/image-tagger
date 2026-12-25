package com.example.tagger


import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.io.File

// =====================================================================
// Sidebar (milestone 8e) and the settings screen shell (8f).
// The sidebar holds the roots and ONE button that opens the settings screen.
// Every preference lives on the settings screen, never in the sidebar.
// =====================================================================

/**
 * The sidebar sheet. [roots] = all roots, [active] = the open one, [open] = the sidebar is
 * showing (folders that are gone are re-checked whenever it opens).
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SidebarContent(
    roots: List<String>,
    active: String,
    open: Boolean,
    onSwitch: (String) -> Unit,
    onRemove: (String) -> Unit,
    onAdd: () -> Unit,
    onSettings: () -> Unit
) {
    val missing = remember(roots, open) { roots.filter { !File(it).isDirectory }.toSet() }

    Column(
        Modifier
            .fillMaxSize()
            .padding(top = 16.dp)
    ) {
        Text(
            "Roots",
            fontSize = 11.sp,
            lineHeight = 14.sp,
            color = Color.Gray,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
        )

        Column(
            Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
        ) {
            for (path in roots) {
                val isActive = path == active
                val isMissing = path in missing
                val f = File(path)

                Column(
                    Modifier
                        .fillMaxWidth()
                        .background(if (isActive) Color(0x333B82F6) else Color.Transparent)
                        .combinedClickable(
                            onClick = { if (!isMissing) onSwitch(path) },
                            onLongClick = { onRemove(path) }
                        )
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    Text(
                        f.name.ifEmpty { f.path },
                        fontSize = 15.sp,
                        lineHeight = 20.sp,
                        color = if (isMissing) Color.Gray else Color.White,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (isMissing) "missing | $path" else path,
                        fontSize = 11.sp,
                        lineHeight = 14.sp,
                        color = Color.Gray,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }

            Text(
                "+ Add root",
                fontSize = 14.sp,
                lineHeight = 20.sp,
                color = Color(0xFF8AB4F8),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(onClick = onAdd)
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }

        HorizontalDivider()

        Text(
            "Settings",
            fontSize = 15.sp,
            lineHeight = 20.sp,
            color = Color.White,
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSettings)
                .padding(horizontal = 16.dp, vertical = 14.dp)
        )
    }
}


/**
 * The settings screen: a full page that sits on top of the folder screen (like the viewer),
 * so the open folder, scroll position and filter are still there when you come back.
 * Every preference of the app lives here.
 */
@Composable
fun SettingsScreen(onClose: () -> Unit) {
    BackHandler { onClose() }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            // Catches touches so nothing underneath reacts.
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            IconBtn(Ic.BACK, onClick = onClose, boxSize = 44, iconSize = 22)
            Text("Settings", fontSize = 18.sp, lineHeight = 22.sp, color = Color.White)
        }

        HorizontalDivider()

        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .padding(bottom = 16.dp)
        ) {

            SettingsHeading("Grid")
            SettingChoice(
                title = "Tile size",
                description = "Small: 4 columns. Medium: as before. Large: 2 columns.",
                options = listOf("Small", "Medium", "Large"),
                selected = AppSettings.gridSize,
                onSelect = { AppSettings.changeGridSize(it) }
            )
            SettingToggle(
                title = "Show newest picture on folders",
                description = "Off: folders without cover.jpg show the plain folder tile and file dates are not read.",
                checked = AppSettings.newestPreview,
                onChange = { AppSettings.changeNewestPreview(it) }
            )

            SettingToggle(
                title = "Show file names",
                description = "Up to two lines under each file.",
                checked = AppSettings.showFileNames,
                onChange = { AppSettings.changeShowFileNames(it) }
            )

            SettingsHeading("Search")
            SettingToggle(
                title = "Ask before searching subfolders",
                description = "When off, the folder-tree button turns the search on or off immediately.",
                checked = AppSettings.askSubfolders,
                onChange = { AppSettings.changeAskSubfolders(it) }
            )

            SettingsHeading("Confirmations")
            SettingToggle(
                title = "Ask before deleting a tag",
                description = "Deleting a tag can't be undone.",
                checked = AppSettings.confirmDeleteTag,
                onChange = { AppSettings.changeConfirmDeleteTag(it) }
            )
            SettingToggle(
                title = "Ask before removing a tag from files",
                description = "Applies to the viewer and to multi-select.",
                checked = AppSettings.confirmRemoveTag,
                onChange = { AppSettings.changeConfirmRemoveTag(it) }
            )

            SettingsHeading("Video")
            SettingToggle(
                title = "Loop videos by default",
                description = "The loop button in the player still works for each video.",
                checked = AppSettings.loopVideos,
                onChange = { AppSettings.changeLoopVideos(it) }
            )
        }
    }
}

@Composable
private fun SettingsHeading(text: String) {
    Text(
        text,
        fontSize = 11.sp,
        lineHeight = 14.sp,
        color = Color(0xFF8AB4F8),
        modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 4.dp)
    )
}

/** One compact row: title and gray description on the left, a small switch on the right. */
@Composable
private fun SettingToggle(
    title: String,
    description: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable { onChange(!checked) }
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 14.sp, lineHeight = 20.sp, color = Color.White)
            Text(description, fontSize = 11.sp, lineHeight = 14.sp, color = Color.Gray)
        }
        Switch(
            checked = checked,
            onCheckedChange = onChange,
            modifier = Modifier.scale(0.75f)
        )
    }
}

/** A row with a title, a gray description and a few small buttons; one is selected. */
@Composable
private fun SettingChoice(
    title: String,
    description: String,
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp)
    ) {
        Text(title, fontSize = 14.sp, lineHeight = 20.sp, color = Color.White)
        Text(description, fontSize = 11.sp, lineHeight = 14.sp, color = Color.Gray)
        Row(
            Modifier.padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            options.forEachIndexed { i, label ->
                Text(
                    label,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    color = Color.White,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (i == selected) Color(0xFF3B82F6) else Color(0xFF2A2A2A))
                        .clickable { onSelect(i) }
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                )
            }
        }
    }
}
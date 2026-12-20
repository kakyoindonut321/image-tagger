package com.example.tagger

import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

// =====================================================================
// App settings (milestone 8f). Live values: screens that read them update
// the moment they change. Saved in SharedPreferences("tagger").
// =====================================================================

object AppSettings {
    private const val ASK_SUB = "askSubfolders"
    private const val NEWEST = "newestPreview"
    private const val GRID = "gridSize"
    private const val LOOP = "loopVideos"

    private var prefs: SharedPreferences? = null

    /** Warn before turning subfolder search on or off. Default: yes. */
    var askSubfolders by mutableStateOf(true)
        private set

    /** Show the newest picture on folders without a cover.jpg. Default: yes. */
    var newestPreview by mutableStateOf(true)
        private set

    /** Tile size: 0 = small (4 columns), 1 = medium (as before), 2 = large (2 columns). */
    var gridSize by mutableIntStateOf(1)
        private set

    /** Videos start with loop turned on. Default: no. */
    var loopVideos by mutableStateOf(false)
        private set

    fun init(p: SharedPreferences) {
        prefs = p
        askSubfolders = p.getBoolean(ASK_SUB, true)
        newestPreview = p.getBoolean(NEWEST, true)
        gridSize = p.getInt(GRID, 1).coerceIn(0, 2)
        loopVideos = p.getBoolean(LOOP, false)
    }

    fun changeAskSubfolders(v: Boolean) {
        askSubfolders = v
        prefs?.edit()?.putBoolean(ASK_SUB, v)?.apply()
    }

    fun changeNewestPreview(v: Boolean) {
        // The folder info cache was made with the old value, so it is thrown away.
        FolderCounts.clear()
        newestPreview = v
        prefs?.edit()?.putBoolean(NEWEST, v)?.apply()
    }

    fun changeGridSize(v: Int) {
        gridSize = v.coerceIn(0, 2)
        prefs?.edit()?.putInt(GRID, gridSize)?.apply()
    }

    fun changeLoopVideos(v: Boolean) {
        loopVideos = v
        prefs?.edit()?.putBoolean(LOOP, v)?.apply()
    }
}
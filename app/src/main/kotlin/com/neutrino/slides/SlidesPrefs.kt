package com.neutrino.slides

import android.content.SharedPreferences
import com.neutrino.slides.core.model.SlideSortOrder
import com.neutrino.slides.core.model.SlidesSection
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

enum class AppTheme(val title: String) { SYSTEM("System"), LIGHT("Light"), DARK("Dark") }

/** The user's preferences, in the account's own `nslide.settings` file under `nslide.` keys — the iOS app's. */
class SlidesPrefs(private val prefs: SharedPreferences) {

    private val _theme = MutableStateFlow(AppTheme.entries.firstOrNull { it.name == prefs.getString(THEME, null) } ?: AppTheme.SYSTEM)
    val theme: StateFlow<AppTheme> = _theme
    fun setTheme(v: AppTheme) { prefs.edit().putString(THEME, v.name).apply(); _theme.value = v }

    private val _autoSave = MutableStateFlow(prefs.getInt(AUTO_SAVE, DEFAULT_AUTO_SAVE))
    /** Seconds of quiet before an autosave. */
    val autoSaveSeconds: StateFlow<Int> = _autoSave
    fun setAutoSaveSeconds(v: Int) { prefs.edit().putInt(AUTO_SAVE, v).apply(); _autoSave.value = v }

    private val _snap = MutableStateFlow(prefs.getFloat(SNAP, 1f))
    /** What a drag moves by, in percent of the slide; zero is freely. */
    val snapStep: StateFlow<Float> = _snap
    fun setSnapStep(v: Float) { prefs.edit().putFloat(SNAP, v).apply(); _snap.value = v }

    /** Seconds before a presentation moves on by itself; zero is never. */
    private val _advance = MutableStateFlow(prefs.getInt(ADVANCE, 0))
    val advanceSeconds: StateFlow<Int> = _advance
    fun setAdvanceSeconds(v: Int) { prefs.edit().putInt(ADVANCE, v).apply(); _advance.value = v }

    /** A setting that is on or off. */
    inner class Flag(private val key: String, val default: Boolean) {
        private val state = MutableStateFlow(prefs.getBoolean(key, default))
        val value: StateFlow<Boolean> = state
        fun set(v: Boolean) { prefs.edit().putBoolean(key, v).apply(); state.value = v }
    }

    val guides = Flag("nslide.guides", true)
    val notes = Flag("nslide.notes", false)
    val thumbnails = Flag("nslide.thumbnails", true)
    val keepAwake = Flag("nslide.keep_awake", true)

    private val _sortOrder = MutableStateFlow(SlideSortOrder.entries.firstOrNull { it.name == prefs.getString(SORT, null) })
    val sortOrder: StateFlow<SlideSortOrder?> = _sortOrder
    fun setSortOrder(v: SlideSortOrder?) { prefs.edit().putString(SORT, v?.name).apply(); _sortOrder.value = v }
    fun sortOrder(section: SlidesSection) = _sortOrder.value ?: section.defaultSortOrder

    fun resetToDefaults() {
        setTheme(AppTheme.SYSTEM); setAutoSaveSeconds(DEFAULT_AUTO_SAVE); setSortOrder(null)
        setSnapStep(1f); setAdvanceSeconds(0)
        for (flag in listOf(guides, notes, thumbnails, keepAwake)) flag.set(flag.default)
    }

    companion object {
        val AUTO_SAVE_OPTIONS = listOf(1, 3, 5, 10, 30)
        const val DEFAULT_AUTO_SAVE = 3
        fun autoSaveLabel(seconds: Int) = if (seconds == 1) "Every second" else "Every $seconds seconds"

        val SNAP_OPTIONS = listOf(0f, 0.5f, 1f, 2.5f, 5f)
        fun snapLabel(step: Float) = if (step == 0f) "Off" else "${if (step % 1 == 0f) step.toInt().toString() else step.toString()}%"
        val ADVANCE_OPTIONS = listOf(0, 5, 10, 15, 30, 60)
        fun advanceLabel(seconds: Int) = if (seconds == 0) "Off" else "Every $seconds seconds"

        private const val THEME = "nslide.theme"
        private const val AUTO_SAVE = "nslide.auto_save_seconds"
        private const val SNAP = "nslide.snap"
        private const val ADVANCE = "nslide.advance_seconds"
        private const val SORT = "nslide.sort_order"
    }
}

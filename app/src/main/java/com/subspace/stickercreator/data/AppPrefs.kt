package com.subspace.stickercreator.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Preview background behind the transparent parts of the sticker. */
@Serializable
enum class PreviewBackground(val label: String) {
    CHECKER_LIGHT("Light checker"),
    CHECKER_DARK("Dark checker"),
    STRIPES("Moving stripes"),
    WHITE("White"),
    BLACK("Black"),
    GREEN("Green"),
    RED("Red"),
    BLUE("Blue"),
    CUSTOM("Custom"),
}

/** Pattern of the "removed area" overlay. */
@Serializable
enum class RemovedPattern(val label: String) { SOLID("Solid"), STRIPES("Stripes"), CHECKER("Checker"), DOTS("Dots") }

/** Whether the before/after compare is off, a split bar, or both images side by side. */
enum class CompareMode { OFF, SPLIT, SIDE_BY_SIDE }

/** App-wide settings (not per project). */
@Serializable
data class AppSettings(
    val background: PreviewBackground = PreviewBackground.CHECKER_LIGHT,
    val customBackgroundArgb: Int = 0xFF808080.toInt(),
    val removedArgb: Int = 0xFFC62828.toInt(),
    val removedOpacity: Float = 0.6f,
    val removedPattern: RemovedPattern = RemovedPattern.STRIPES,
    /** Height of the editor's bottom panel (below the tabs), dp. */
    val panelHeightDp: Float = DEFAULT_PANEL_HEIGHT,
    /** [Preset.id] applied to new projects; null = none. */
    val autoPreset: String? = null,
    /** Sliders reset with a double tap instead of a reset button. */
    val doubleTapReset: Boolean = false,
    /** Presets tab: 0 = built-in, 1 = custom. */
    val presetTab: Int = 0,
    val settingsTab: Int = 0,
    /** Preview overlays switched on (the overlay button); which ones: [showRemoved], [showOutline]. */
    val overlaysOn: Boolean = false,
    /** Overlay choice: removed area tinted. */
    val showRemoved: Boolean = true,
    /** Overlay choice: dotted outline around the whole selection. */
    val showOutline: Boolean = false,
    /** Compare style when compare is on: side by side instead of the split bar. */
    val compareSideBySide: Boolean = false,
    /** Background drawn behind transparent parts (off = plain canvas color). */
    val backgroundOn: Boolean = true,
    /** Color picker view: 0 = wheel, 1 = sliders. */
    val colorPickerView: Int = 0,
    /** Color picker slider channels: 0 = RGB, 1 = HSL, 2 = HSV. */
    val colorPickerChannels: Int = 0,
    /** Long edge (px) the editor works at; higher = sharper preview, slower and more memory. */
    val editorResolution: Int = DEFAULT_EDITOR_RESOLUTION,
    /** Saving: sticker width (square: side) in px; 0 = original, -1 = editor resolution. */
    val exportWidth: Int = 1024,
    /** Saving: fit into a transparent square. */
    val exportSquare: Boolean = false,
) {
    companion object {
        const val DEFAULT_PANEL_HEIGHT = 236f
        /** Always enough room for the settings tab's reset button. */
        const val MIN_PANEL_HEIGHT = 120f
        const val MAX_PANEL_HEIGHT = 520f
        const val DEFAULT_EDITOR_RESOLUTION = 1600
        val EDITOR_RESOLUTIONS = listOf(1024, 1600, 2048, 2560, 3072)
        val EXPORT_WIDTHS = listOf(512, 1024, 2048, 4096, 0, -1)
    }
}

/** Stores [AppSettings] as JSON in app storage. One instance per process ([get]). */
class AppPrefs private constructor(context: Context) {
    private val file = File(context.filesDir, "app_settings.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun load(): AppSettings = runCatching {
        if (file.exists()) json.decodeFromString<AppSettings>(file.readText()) else AppSettings()
    }.getOrDefault(AppSettings())

    @Synchronized
    fun update(change: (AppSettings) -> AppSettings) {
        _settings.update(change)
        runCatching {
            val tmp = File(file.parentFile, file.name + ".tmp")
            tmp.writeText(json.encodeToString(_settings.value))
            tmp.renameTo(file)
        }
    }

    companion object {
        @Volatile private var instance: AppPrefs? = null

        fun get(context: Context): AppPrefs =
            instance ?: synchronized(this) { instance ?: AppPrefs(context.applicationContext).also { instance = it } }
    }
}

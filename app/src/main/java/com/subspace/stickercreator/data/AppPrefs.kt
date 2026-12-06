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

/** File format of saved stickers. */
@Serializable
enum class ExportFormat(val label: String, val ext: String, val mime: String, val lossy: Boolean, val alpha: Boolean) {
    PNG("PNG", "png", "image/png", lossy = false, alpha = true),
    WEBP_LOSSLESS("WebP lossless", "webp", "image/webp", lossy = false, alpha = true),
    WEBP("WebP", "webp", "image/webp", lossy = true, alpha = true),
    /** No transparency: always saved on a background (white when none is chosen). */
    JPEG("JPEG", "jpg", "image/jpeg", lossy = true, alpha = false),
}

/**
 * A saving preset: format + quality, optionally also the size ([width] as in
 * [AppSettings.exportWidth], [square]).
 */
data class SavePreset(
    val label: String,
    val format: ExportFormat,
    val quality: Int = 100,
    val width: Int? = null,
    val square: Boolean? = null,
) {
    fun matches(s: AppSettings) = s.exportFormat == format &&
        (!format.lossy || s.exportQuality == quality) &&
        (width == null || s.exportWidth == width) && (square == null || s.exportSquare == square)

    fun applyTo(s: AppSettings) = s.copy(
        exportFormat = format,
        exportQuality = if (format.lossy) quality else s.exportQuality,
        exportWidth = width ?: s.exportWidth,
        exportSquare = square ?: s.exportSquare,
    )

    companion object {
        val ALL = listOf(
            SavePreset("PNG · lossless", ExportFormat.PNG),
            SavePreset("WebP · lossless", ExportFormat.WEBP_LOSSLESS),
            SavePreset("WebP · high (90)", ExportFormat.WEBP, 90),
            SavePreset("WebP · small (75)", ExportFormat.WEBP, 75),
            SavePreset("JPEG · 90", ExportFormat.JPEG, 90),
            SavePreset("Messenger sticker (512² WebP)", ExportFormat.WEBP, 80, width = 512, square = true),
        )
    }
}

/**
 * Very rough file size (bytes) of a [w] × [h] sticker: typical bytes per pixel of drawn stickers
 * (transparent margins compress well, a background costs more), meant as an order of magnitude.
 */
fun estimateFileBytes(w: Int, h: Int, format: ExportFormat, quality: Int, background: Boolean): Long {
    val q = (quality.coerceIn(0, 100) / 100f).let { it * it * it * it }
    val bg = background || !format.alpha
    val bpp = when (format) {
        ExportFormat.PNG -> if (bg) 2.0f else 1.3f
        ExportFormat.WEBP_LOSSLESS -> if (bg) 1.3f else 0.85f
        ExportFormat.WEBP -> 0.04f + 0.32f * q + if (bg) 0.03f else 0.05f
        ExportFormat.JPEG -> 0.1f + 0.55f * q
    }
    return (w.toLong() * h * bpp).toLong()
}

/** "≈ 340 KB" / "≈ 1.4 MB". */
fun formatBytesRough(b: Long): String = when {
    b < 10_000 -> "≈ ${maxOf(1, b / 1000)} KB"
    b < 1_000_000 -> "≈ ${b / 10_000 * 10} KB"
    else -> "≈ %.1f MB".format(b / 1_000_000f)
}

/**
 * A background for the project pictures on the home screen: [AUTO] (a shade darker than the
 * screen), a solid color, a checker of two colors, or a diagonal gradient through [colors].
 */
data class TileBackground(val id: String, val label: String, val kind: Kind, val colors: List<Int> = emptyList()) {
    enum class Kind { AUTO, SOLID, CHECKER, GRADIENT }

    companion object {
        private fun c(v: Long) = v.toInt()
        val AUTO = TileBackground("auto", "Auto", Kind.AUTO)
        val ALL = listOf(
            AUTO,
            TileBackground("black", "Black", Kind.SOLID, listOf(c(0xFF000000))),
            TileBackground("charcoal", "Charcoal", Kind.SOLID, listOf(c(0xFF1C1C1E))),
            TileBackground("navy", "Navy", Kind.SOLID, listOf(c(0xFF141A2E))),
            TileBackground("gray", "Gray", Kind.SOLID, listOf(c(0xFF5C5F66))),
            TileBackground("light", "Light", Kind.SOLID, listOf(c(0xFFD6D8DC))),
            TileBackground("white", "White", Kind.SOLID, listOf(c(0xFFFFFFFF))),
            TileBackground("checker_dark", "Dark", Kind.CHECKER, listOf(c(0xFF2B2C31), c(0xFF1A1B1F))),
            TileBackground("checker_light", "Bright", Kind.CHECKER, listOf(c(0xFFEDEDED), c(0xFFCFCFCF))),
            TileBackground("checker_gray", "Gray", Kind.CHECKER, listOf(c(0xFF6E7076), c(0xFF55575C))),
            TileBackground("checker_navy", "Navy", Kind.CHECKER, listOf(c(0xFF1E2640), c(0xFF141A2E))),
            TileBackground("checker_mint", "Mint", Kind.CHECKER, listOf(c(0xFFDFF5EA), c(0xFFC2E8D4))),
            TileBackground("grad_night", "Night", Kind.GRADIENT, listOf(c(0xFF0F1226), c(0xFF2E1F4F))),
            TileBackground("grad_ocean", "Ocean", Kind.GRADIENT, listOf(c(0xFF0B2A3F), c(0xFF1F7A8C))),
            TileBackground("grad_steel", "Steel", Kind.GRADIENT, listOf(c(0xFF232526), c(0xFF5A6570))),
            TileBackground("grad_forest", "Forest", Kind.GRADIENT, listOf(c(0xFF0F2A1D), c(0xFF2F6B45))),
            TileBackground("grad_sunset", "Sunset", Kind.GRADIENT, listOf(c(0xFFFF9A8B), c(0xFFFF6A88), c(0xFFFF99AC))),
            TileBackground("grad_peach", "Peach", Kind.GRADIENT, listOf(c(0xFFFFECD2), c(0xFFFCB69F))),
            TileBackground("grad_mint", "Mint", Kind.GRADIENT, listOf(c(0xFFD4FC79), c(0xFF96E6A1))),
            TileBackground("grad_sky", "Sky", Kind.GRADIENT, listOf(c(0xFFA1C4FD), c(0xFFC2E9FB))),
            TileBackground("grad_candy", "Candy", Kind.GRADIENT, listOf(c(0xFFFBC2EB), c(0xFFA6C1EE))),
        )

        fun byId(id: String) = ALL.find { it.id == id } ?: AUTO
    }
}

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
    /**
     * Largest image the app keeps and saves (long edge, px; [ResolutionLimit]): photos, imports
     * and burst results are stored up to it, saving works up to it.
     */
    val maxResolution: Int = ResolutionLimit.STANDARD,
    /** Saving: sticker width (square: side) in px; 0 = original, -1 = editor resolution. */
    val exportWidth: Int = 1024,
    /** Saving: fit into a transparent square. */
    val exportSquare: Boolean = false,
    /** Saving: file format, and its quality (0..100, lossy formats only). */
    val exportFormat: ExportFormat = ExportFormat.PNG,
    val exportQuality: Int = 90,
    /** Saving: the preview background ([background]) is drawn behind the sticker. */
    val exportWithBackground: Boolean = false,
    /**
     * Leveling calibration (camera): offset of this phone's gravity sensor in device x / y (m/s²),
     * subtracted from every gravity reading so the angle correction of photos is exact.
     */
    val levelCalibrated: Boolean = false,
    val levelBiasX: Float = 0f,
    val levelBiasY: Float = 0f,
    /** Leveling on the phone's back (screen up) instead of screen-down: only for flat backs. */
    val levelFlatBack: Boolean = false,
    /** The flat-back warning was dismissed with "Don't show again". */
    val levelFlatBackNoWarn: Boolean = false,
    /** Editor rotate mode: the angle moves in steps of [rotateSnapStep] degrees (off = free). */
    val rotateSnap: Boolean = true,
    val rotateSnapStep: Float = 5f,
    /** Home screen: background behind the project pictures, a [TileBackground.id]. */
    val tileBackground: String = TileBackground.AUTO.id,
) {
    companion object {
        val ROTATE_SNAP_STEPS = listOf(1f, 5f, 15f, 45f, 90f)
        const val DEFAULT_PANEL_HEIGHT = 236f
        /** Always enough room for the settings tab's reset button. */
        const val MIN_PANEL_HEIGHT = 120f
        const val MAX_PANEL_HEIGHT = 520f
        const val DEFAULT_EDITOR_RESOLUTION = 1600
        val EDITOR_RESOLUTIONS = listOf(1024, 1600, 2048, 2560, 3072)
        val EXPORT_WIDTHS = listOf(512, 1024, 2048, 4096, 8192, 0, -1)
        val MAX_RESOLUTIONS = listOf(ResolutionLimit.STANDARD, ResolutionLimit.HIGH)
    }
}

/**
 * The resolution limits, from [AppSettings.maxResolution], for code without the settings at
 * hand (projects, pipeline). Kept up to date by [AppPrefs].
 */
object ResolutionLimit {
    const val STANDARD = 4096
    const val HIGH = 8192
    /** Single photos and imports at the standard limit (bursts: [STANDARD]). */
    private const val STANDARD_PHOTO = 2200

    /** Long edge of burst results and of saving. */
    @Volatile var max: Int = STANDARD
        private set

    /** Long edge single photos and imports are kept at. */
    val photo: Int get() = if (max > STANDARD) max else STANDARD_PHOTO

    fun apply(s: AppSettings) {
        max = s.maxResolution.coerceIn(STANDARD, HIGH)
    }
}

/** Stores [AppSettings] as JSON in app storage. One instance per process ([get]). */
class AppPrefs private constructor(context: Context) {
    private val file = File(context.filesDir, "app_settings.json")
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _settings = MutableStateFlow(load())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    init { ResolutionLimit.apply(_settings.value) }

    private fun load(): AppSettings = runCatching {
        if (file.exists()) json.decodeFromString<AppSettings>(file.readText()) else AppSettings()
    }.getOrDefault(AppSettings())

    @Synchronized
    fun update(change: (AppSettings) -> AppSettings) {
        _settings.update(change)
        ResolutionLimit.apply(_settings.value)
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

package com.subspace.stickercreator.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.alpha
import com.subspace.stickercreator.data.SavePreset
import com.subspace.stickercreator.data.estimateFileBytes
import com.subspace.stickercreator.data.formatBytesRough
import kotlin.math.roundToInt
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.data.AppSettings
import com.subspace.stickercreator.data.Preset

/*
 * App-wide settings that make sense outside a project, shared by the main menu's settings and
 * the editor's settings / save dialog.
 */

@Composable
private fun Heading(text: String) {
    Text(text, fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun Note(text: String) {
    Text(text, fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Choice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 1.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 13.sp, maxLines = 1)
    }
}

/** The long edge the editor works at. */
@Composable
fun EditorResolutionSetting(prefs: AppSettings, app: AppPrefs) {
    Heading("Editor resolution (long edge, px)")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
        AppSettings.EDITOR_RESOLUTIONS.forEachIndexed { i, r ->
            SegmentedButton(
                selected = prefs.editorResolution == r,
                onClick = { app.update { it.copy(editorResolution = r) } },
                shape = SegmentedButtonDefaults.itemShape(i, AppSettings.EDITOR_RESOLUTIONS.size), icon = {},
            ) { Text("$r", fontSize = 10.sp, maxLines = 1) }
        }
    }
    Note(
        "The size the editor works at (default ${AppSettings.DEFAULT_EDITOR_RESOLUTION}). Higher: sharper preview and " +
            "brushes, and small stickers save straight from it, but every edit is slower and needs more memory " +
            "(2× the size = 4× the pixels). Photos smaller than this stay at their size. Saving still uses up to " +
            "full resolution when the sticker needs it.",
    )
}

/** A rounded "tag" bubble (pill): one option of a choice, filled when selected. */
@Composable
fun Bubble(label: String, selected: Boolean, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(50),
        color = if (selected) cs.primaryContainer else cs.surfaceContainerHighest,
        contentColor = if (selected) cs.onPrimaryContainer else cs.onSurfaceVariant,
        border = BorderStroke(1.dp, if (selected) cs.primary else cs.outlineVariant),
        modifier = modifier.alpha(if (enabled) 1f else 0.45f),
    ) {
        Text(
            label, fontSize = 12.sp, maxLines = 1,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            modifier = Modifier.clickable(enabled = enabled, onClick = onClick).padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/**
 * Saving: sticker size ([AppSettings.exportWidth]: 0 = original, -1 = editor resolution) and
 * square, file format (presets + quality), background, and (with [estimate]: output size in
 * px for a width / square choice, null = unknown) a rough file size. Also the save dialog.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ExportSettings(
    prefs: AppSettings,
    app: AppPrefs,
    heading: Boolean = true,
    estimate: ((width: Int, square: Boolean) -> Pair<Int, Int>?)? = null,
) {
    if (heading) Heading("Saving stickers")
    CompactToggle("Square 1:1 (fitted, transparent fill)", prefs.exportSquare) { v -> app.update { it.copy(exportSquare = v) } }
    Text(
        if (prefs.exportSquare) "Size per side" else "Width (height follows the shape)",
        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
    )
    // fixed sizes as tags in rows, the two "as rendered" sizes underneath each other
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        for (w in AppSettings.EXPORT_WIDTHS.filter { it > 0 }) {
            Bubble(if (prefs.exportSquare) "$w × $w px" else "$w px", prefs.exportWidth == w) {
                app.update { it.copy(exportWidth = w) }
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Bubble("Original (as rendered)", prefs.exportWidth == 0) { app.update { it.copy(exportWidth = 0) } }
        Bubble("Editor resolution (${prefs.editorResolution} px, instant)", prefs.exportWidth == -1) {
            app.update { it.copy(exportWidth = -1) }
        }
    }

    SectionDivider()
    Heading("Format")
    FlowRow(
        Modifier.fillMaxWidth().padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        SavePreset.ALL.forEach { p ->
            Bubble(p.label, p.matches(prefs)) { app.update { p.applyTo(it) } }
        }
    }
    if (prefs.exportFormat.lossy) {
        // kept locally while dragging, saved when let go
        var q by remember(prefs.exportQuality) { mutableFloatStateOf(prefs.exportQuality.toFloat()) }
        CompactSlider(
            "Quality", q, 10f..100f, 90f,
            { v -> q = v.roundToInt().toFloat() },
            { app.update { it.copy(exportQuality = q.roundToInt()) } }, "%.0f",
        )
    }
    CompactToggle("Include preview background (${prefs.background.label})", prefs.exportWithBackground) { v ->
        app.update { it.copy(exportWithBackground = v) }
    }
    Note(
        "PNG / WebP lossless keep every pixel; lossy WebP is much smaller (transparency kept), JPEG has no " +
            "transparency (saved on the background, white when it is off). The background is the one " +
            "chosen in the view options (hold the background button).",
    )
    estimate?.let { est ->
        val q = if (prefs.exportFormat.lossy) prefs.exportQuality else 100
        val px = est(prefs.exportWidth, prefs.exportSquare)
        Text(
            if (px == null) "Estimated file size: unknown (select something first)"
            else "Output ≈ ${px.first} × ${px.second} px · ${prefs.exportFormat.label} · " +
                formatBytesRough(estimateFileBytes(px.first, px.second, prefs.exportFormat, q, prefs.exportWithBackground)) +
                " (very rough)",
            fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp),
        )
    }
}

/** Preset applied when a project is opened in the editor for the first time. */
@Composable
fun AutoPresetSetting(prefs: AppSettings, app: AppPrefs, presets: List<Preset>) {
    Heading("Preset for new projects")
    Choice("None", prefs.autoPreset == null) { app.update { it.copy(autoPreset = null) } }
    presets.forEach { p ->
        Choice((if (p.builtIn) "" else "★ ") + p.name, prefs.autoPreset == p.id) {
            app.update { it.copy(autoPreset = p.id) }
        }
    }
    Note("Used when a project is opened in the editor for the first time. ★ = your own presets.")
}

/** Everything above plus the slider control style: the main menu's settings. */
@Composable
fun GeneralSettings(prefs: AppSettings, app: AppPrefs, presets: List<Preset>) {
    EditorResolutionSetting(prefs, app)
    SectionDivider()
    ExportSettings(prefs, app)
    SectionDivider()
    AutoPresetSetting(prefs, app, presets)
    SectionDivider()
    Heading("Controls")
    CompactToggle("Reset sliders with a double tap (hide reset buttons)", prefs.doubleTapReset) { v ->
        app.update { it.copy(doubleTapReset = v) }
    }
}

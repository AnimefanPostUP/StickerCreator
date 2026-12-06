package com.subspace.stickercreator.ui.common

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.platform.LocalDensity
import com.subspace.stickercreator.data.TileBackground
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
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

/**
 * Draws the home screen's project picture background ([AppSettings.tileBackground]) behind
 * the element: solid, checker or gradient.
 */
@Composable
fun Modifier.tileBackground(prefs: AppSettings): Modifier = tileBackground(TileBackground.byId(prefs.tileBackground))

@Composable
fun Modifier.tileBackground(bg: TileBackground): Modifier {
    val auto = Color.Black.copy(alpha = 0.45f).compositeOver(MaterialTheme.colorScheme.background)
    val cell = with(LocalDensity.current) { 9.dp.toPx() }
    return drawBehind { drawTileBackground(bg, auto, cell) }
}

private fun DrawScope.drawTileBackground(bg: TileBackground, auto: Color, cell: Float) {
    val colors = bg.colors.map { Color(it) }
    when (bg.kind) {
        TileBackground.Kind.AUTO -> drawRect(auto)
        TileBackground.Kind.SOLID -> drawRect(colors[0])
        TileBackground.Kind.CHECKER -> {
            drawRect(colors[0])
            var y = 0f
            var row = 0
            while (y < size.height) {
                var x = if (row % 2 == 0) cell else 0f
                while (x < size.width) {
                    drawRect(colors[1], Offset(x, y), Size(cell, cell))
                    x += cell * 2
                }
                y += cell; row++
            }
        }
        TileBackground.Kind.GRADIENT -> drawRect(Brush.linearGradient(colors, Offset.Zero, Offset(size.width, size.height)))
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TileBackgroundSetting(prefs: AppSettings, app: AppPrefs) {
    Heading("Project picture background")
    Note("Behind the project pictures on the home screen. Auto: a shade darker than the screen.")
    val groups = listOf(
        "Colors" to TileBackground.ALL.filter { it.kind == TileBackground.Kind.AUTO || it.kind == TileBackground.Kind.SOLID },
        "Checker" to TileBackground.ALL.filter { it.kind == TileBackground.Kind.CHECKER },
        "Gradients" to TileBackground.ALL.filter { it.kind == TileBackground.Kind.GRADIENT },
    )
    groups.forEach { (title, list) ->
        Text(title, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 6.dp))
        FlowRow(
            Modifier.padding(top = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            list.forEach { bg ->
                val selected = prefs.tileBackground == bg.id
                Column(
                    Modifier.clickable { app.update { it.copy(tileBackground = bg.id) } },
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.size(38.dp).clip(RoundedCornerShape(8.dp))
                            .tileBackground(bg)
                            .border(
                                if (selected) 3.dp else 1.dp,
                                if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                RoundedCornerShape(8.dp),
                            ),
                    )
                    Text(bg.label, fontSize = 10.sp, fontWeight = if (selected) FontWeight.Bold else null)
                }
            }
        }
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

/** The largest image the app keeps and saves: 4K (standard) or 8K. */
@Composable
fun MaxResolutionSetting(prefs: AppSettings, app: AppPrefs) {
    Heading("Maximum resolution (photos and saving)")
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
        AppSettings.MAX_RESOLUTIONS.forEachIndexed { i, r ->
            SegmentedButton(
                selected = prefs.maxResolution == r,
                // a saving width above the limit falls back to the limit
                onClick = { app.update { it.copy(maxResolution = r, exportWidth = if (it.exportWidth > r) r else it.exportWidth) } },
                shape = SegmentedButtonDefaults.itemShape(i, AppSettings.MAX_RESOLUTIONS.size), icon = {},
            ) { Text(if (r >= 8192) "8K ($r px)" else "4K ($r px)", fontSize = 11.sp, maxLines = 1) }
        }
    }
    Note(
        "4K: photos and imports are kept at up to 2200 px, burst results and saving at up to 4096 px. " +
            "8K: photos, imports, bursts and saving all at up to 8192 px (as far as the camera / picture has " +
            "them); adds an 8192 px saving size. Applies to new photos and imports; existing projects keep their " +
            "size. 8K needs a lot of memory: if a save runs out, it is saved at a lower resolution.",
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
        for (w in AppSettings.EXPORT_WIDTHS.filter { it > 0 && it <= prefs.maxResolution }) {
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
    MaxResolutionSetting(prefs, app)
    SectionDivider()
    ExportSettings(prefs, app)
    SectionDivider()
    AutoPresetSetting(prefs, app, presets)
    SectionDivider()
    TileBackgroundSetting(prefs, app)
    SectionDivider()
    Heading("Controls")
    CompactToggle("Reset sliders with a double tap (hide reset buttons)", prefs.doubleTapReset) { v ->
        app.update { it.copy(doubleTapReset = v) }
    }
}

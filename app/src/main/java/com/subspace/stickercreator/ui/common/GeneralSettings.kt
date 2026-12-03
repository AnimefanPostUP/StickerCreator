package com.subspace.stickercreator.ui.common

import androidx.compose.foundation.clickable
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

/**
 * Sticker size when saving ([AppSettings.exportWidth]: 0 = original, -1 = editor resolution)
 * and square. Also the choice list of the save dialog.
 */
@Composable
fun ExportSizeSetting(prefs: AppSettings, app: AppPrefs, heading: Boolean = true) {
    if (heading) Heading("Saving stickers")
    CompactToggle("Square 1:1 (fitted, transparent fill)", prefs.exportSquare) { v -> app.update { it.copy(exportSquare = v) } }
    Text(
        if (prefs.exportSquare) "Size per side" else "Width (height follows the shape)",
        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 2.dp),
    )
    Column {
        for (w in AppSettings.EXPORT_WIDTHS) {
            Choice(
                when {
                    w == 0 -> "Original (as rendered)"
                    w == -1 -> "Editor resolution (${prefs.editorResolution} px, instant)"
                    prefs.exportSquare -> "$w × $w px"
                    else -> "$w px"
                },
                prefs.exportWidth == w,
            ) { app.update { it.copy(exportWidth = w) } }
        }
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
    ExportSizeSetting(prefs, app)
    SectionDivider()
    AutoPresetSetting(prefs, app, presets)
    SectionDivider()
    Heading("Controls")
    CompactToggle("Reset sliders with a double tap (hide reset buttons)", prefs.doubleTapReset) { v ->
        app.update { it.copy(doubleTapReset = v) }
    }
}

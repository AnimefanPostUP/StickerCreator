package com.subspace.stickercreator.ui.editor

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Height
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.data.AppSettings
import com.subspace.stickercreator.data.Preset
import com.subspace.stickercreator.data.PreviewBackground
import com.subspace.stickercreator.data.RemovedPattern
import com.subspace.stickercreator.ui.common.ColorRequest
import com.subspace.stickercreator.ui.common.ColorRow
import com.subspace.stickercreator.ui.common.CompactSlider
import com.subspace.stickercreator.ui.common.CompactToggle
import com.subspace.stickercreator.ui.common.SectionDivider
import com.subspace.stickercreator.ui.common.Tracks

private val SUBTABS = listOf("Preview", "Layout", "Presets", "Controls")

/** App-wide settings, in sub-tabs. The reset button is always the first row (see the minimum panel height). */
@Composable
internal fun SettingsPanel(
    prefs: AppSettings,
    app: AppPrefs,
    presets: List<Preset>,
    onColor: (ColorRequest) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f).height(34.dp)) {
            SUBTABS.forEachIndexed { i, l ->
                SegmentedButton(
                    selected = prefs.settingsTab == i, onClick = { app.update { it.copy(settingsTab = i) } },
                    shape = SegmentedButtonDefaults.itemShape(i, SUBTABS.size), icon = {},
                ) { Text(l, fontSize = 10.sp, maxLines = 1) }
            }
        }
        OutlinedButton(
            onClick = { app.update { AppSettings(settingsTab = it.settingsTab, presetTab = it.presetTab) } },
            modifier = Modifier.height(34.dp),
            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp),
        ) {
            Icon(Icons.Filled.RestartAlt, null, Modifier.size(16.dp))
            Text(" Reset", fontSize = 11.sp)
        }
    }
    SectionDivider()
    when (prefs.settingsTab) {
        0 -> {
            Text("Editor resolution (long edge, px)", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
                AppSettings.EDITOR_RESOLUTIONS.forEachIndexed { i, r ->
                    SegmentedButton(
                        selected = prefs.editorResolution == r,
                        onClick = { app.update { it.copy(editorResolution = r) } },
                        shape = SegmentedButtonDefaults.itemShape(i, AppSettings.EDITOR_RESOLUTIONS.size), icon = {},
                    ) { Text("$r", fontSize = 10.sp, maxLines = 1) }
                }
            }
            Text(
                "The size the editor works at (default ${AppSettings.DEFAULT_EDITOR_RESOLUTION}). Higher: sharper preview and " +
                    "brushes, and small stickers export straight from it, but every edit is slower and needs more memory " +
                    "(2× the size = 4× the pixels). Photos smaller than this stay at their size. Saving still uses up to " +
                    "full resolution when the sticker needs it.",
                fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            SectionDivider()
            Text("Background", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            CompactToggle("Background on", prefs.backgroundOn) { v -> app.update { it.copy(backgroundOn = v) } }
            BackgroundGrid(
                prefs.background, Color(prefs.customBackgroundArgb),
                { b -> app.update { it.copy(background = b, backgroundOn = true) } },
                { onColor(customBackgroundRequest(prefs, app)) },
            )
            SectionDivider()
            Text("Overlays (hold the overlay button on the preview for these too)", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            CompactToggle("Removed area (tinted)", prefs.showRemoved) { v -> app.update { it.copy(showRemoved = v) } }
            CompactToggle("Selection outline (dotted)", prefs.showOutline) { v -> app.update { it.copy(showOutline = v) } }
            RemovedStyleControls(prefs, app, onColor)
        }
        1 -> {
            CompactSlider(
                "Panel height", prefs.panelHeightDp, AppSettings.MIN_PANEL_HEIGHT..AppSettings.MAX_PANEL_HEIGHT,
                AppSettings.DEFAULT_PANEL_HEIGHT,
                { v -> app.update { it.copy(panelHeightDp = v) } }, {}, "%.0f",
                icon = Icons.Filled.Height, track = Tracks.Width,
            )
            Text(
                "Height of the bottom panel below the tabs in dp (the preview gets the rest), " +
                    "at least ${AppSettings.MIN_PANEL_HEIGHT.toInt()} dp. Settings (top bar) always open on top of it, " +
                    "so Reset stays reachable.",
                fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        2 -> {
            Text("Apply automatically to new projects", fontSize = 12.sp, fontWeight = FontWeight.Medium)
            PresetChoice("None", prefs.autoPreset == null) { app.update { it.copy(autoPreset = null) } }
            presets.forEach { p ->
                PresetChoice((if (p.builtIn) "" else "★ ") + p.name, prefs.autoPreset == p.id) {
                    app.update { it.copy(autoPreset = p.id) }
                }
            }
            Text(
                "Used when a project is opened in the editor for the first time. ★ = your own presets.",
                fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        else -> {
            CompactToggle("Reset sliders with a double tap (hide reset buttons)", prefs.doubleTapReset) { v ->
                app.update { it.copy(doubleTapReset = v) }
            }
            Text(
                "Tap the icon / name left of a slider to switch that effect off and on (compare with and " +
                    "without it). Tapping the already open Tone, Color, Detail or Border tab switches all of its effects.",
                fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun PresetChoice(label: String, selected: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(34.dp).clickable(onClick = onClick).padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = onClick)
        Text(label, fontSize = 13.sp, maxLines = 1)
    }
}

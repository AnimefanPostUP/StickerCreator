package com.subspace.stickercreator.ui.editor

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.Preset
import com.subspace.stickercreator.data.PreviewBackground
import com.subspace.stickercreator.ui.common.drawPreviewBackground

/** Presets in two columns with a small rendered preview each; built-in / custom tabs. */
@Composable
internal fun PresetsPanel(
    presets: List<Preset>,
    thumbs: Map<String, Bitmap>,
    tab: Int,
    onTab: (Int) -> Unit,
    onApply: (Preset) -> Unit,
    onDelete: (Preset) -> Unit,
    onMove: (Preset, Int) -> Unit,
    onSave: () -> Unit,
    background: PreviewBackground,
    customBackground: Color,
) {
    var reorder by remember { mutableStateOf(false) }
    val builtIn = presets.filter { it.builtIn }
    val custom = presets.filterNot { it.builtIn }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        SingleChoiceSegmentedButtonRow(Modifier.weight(1f).height(34.dp)) {
            listOf("Built-in (${builtIn.size})", "Custom (${custom.size})").forEachIndexed { i, l ->
                SegmentedButton(
                    selected = tab == i, onClick = { onTab(i) },
                    shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                ) { Text(l, fontSize = 12.sp, maxLines = 1) }
            }
        }
        FilledTonalIconToggleButton(checked = reorder, onCheckedChange = { reorder = it }, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Filled.SwapHoriz, "Reorder presets", Modifier.size(20.dp))
        }
        FilledTonalIconButton(onClick = onSave, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Filled.Add, "Save current settings as preset", Modifier.size(20.dp))
        }
    }
    Spacer(Modifier.height(4.dp))
    val list = if (tab == 0) builtIn else custom
    if (list.isEmpty()) {
        Text(
            "No custom presets yet. Tap + to save the current settings as a preset.",
            fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(8.dp),
        )
    }
    list.chunked(2).forEachIndexed { r, row ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEachIndexed { c, p ->
                val index = r * 2 + c
                PresetCard(
                    p, thumbs[p.id], reorder, index > 0, index < list.size - 1,
                    background, customBackground,
                    onApply = { onApply(p) }, onDelete = { onDelete(p) }, onMove = { onMove(p, it) },
                    modifier = Modifier.weight(1f),
                )
            }
            if (row.size == 1) Spacer(Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun PresetCard(
    p: Preset,
    thumb: Bitmap?,
    reorder: Boolean,
    canLeft: Boolean,
    canRight: Boolean,
    background: PreviewBackground,
    customBackground: Color,
    onApply: () -> Unit,
    onDelete: () -> Unit,
    onMove: (Int) -> Unit,
    modifier: Modifier,
) {
    Surface(
        onClick = onApply,
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
        shadowElevation = 1.dp,
        modifier = modifier,
    ) {
        Column {
            Box(Modifier.fillMaxWidth().height(84.dp).clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))) {
                Canvas(Modifier.fillMaxSize()) { drawPreviewBackground(Rect(Offset.Zero, size), background, 0f, customBackground) }
                val img = remember(thumb) { thumb?.asImageBitmap() }
                if (img != null) {
                    Image(img, p.name, Modifier.fillMaxSize().padding(4.dp), contentScale = ContentScale.Fit)
                } else {
                    CircularProgressIndicator(Modifier.align(Alignment.Center).size(18.dp), strokeWidth = 2.dp)
                }
                if (reorder) {
                    Row(Modifier.align(Alignment.Center), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        FilledTonalIconButton(onClick = { onMove(-1) }, enabled = canLeft, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, "Move earlier", Modifier.size(18.dp))
                        }
                        FilledTonalIconButton(onClick = { onMove(1) }, enabled = canRight, modifier = Modifier.size(34.dp)) {
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, "Move later", Modifier.size(18.dp))
                        }
                    }
                }
            }
            Row(Modifier.padding(start = 10.dp, end = 2.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(p.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, lineHeight = 15.sp)
                    Text(
                        p.settings.mode.label, fontSize = 10.sp, lineHeight = 11.sp, textAlign = TextAlign.Start,
                        color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                    )
                }
                if (!p.builtIn) {
                    IconButton(onClick = onDelete, modifier = Modifier.size(30.dp)) {
                        Icon(Icons.Filled.Delete, "Delete preset", Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

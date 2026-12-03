package com.subspace.stickercreator.ui.editor

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Opacity
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.data.AppSettings
import com.subspace.stickercreator.data.PreviewBackground
import com.subspace.stickercreator.data.RemovedPattern
import com.subspace.stickercreator.ui.common.ColorRequest
import com.subspace.stickercreator.ui.common.ColorRow
import com.subspace.stickercreator.ui.common.CompactSlider
import com.subspace.stickercreator.ui.common.CompactToggle
import com.subspace.stickercreator.ui.common.SectionDivider
import com.subspace.stickercreator.ui.common.Tracks
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private val REMOVED_COLORS = listOf(Color(0xFFC62828), Color(0xFFD81B9A), Color(0xFF1565C0), Color(0xFF212121), Color(0xFF00A844))
private val BACKGROUND_SWATCHES = listOf(0xFF808080.toInt(), 0xFFFFE0B2.toInt(), 0xFFB2DFDB.toInt(), 0xFF263238.toInt())

internal fun customBackgroundRequest(prefs: AppSettings, app: AppPrefs) =
    ColorRequest("Background color", prefs.customBackgroundArgb, BACKGROUND_SWATCHES) { c, _ ->
        app.update { it.copy(customBackgroundArgb = c, background = PreviewBackground.CUSTOM, backgroundOn = true) }
    }

/**
 * View settings sheet over the bottom of the screen (opened by holding a preview button).
 * Swipe it down or tap ✕ to close.
 */
@Composable
internal fun ViewSheet(
    tab: ViewSheetTab?,
    onTab: (ViewSheetTab) -> Unit,
    onClose: () -> Unit,
    prefs: AppSettings,
    app: AppPrefs,
    compareOn: Boolean,
    onCompareOn: (Boolean) -> Unit,
    onColor: (ColorRequest) -> Unit,
    modifier: Modifier = Modifier,
) {
    val drag = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val closeDistance = with(LocalDensity.current) { 80.dp.toPx() }
    AnimatedVisibility(
        visible = tab != null,
        enter = slideInVertically { it },
        exit = slideOutVertically { it },
        modifier = modifier,
    ) {
        val shown = tab ?: ViewSheetTab.OVERLAYS
        Surface(
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = 12.dp,
            modifier = Modifier.fillMaxWidth()
                .offset { IntOffset(0, drag.value.roundToInt()) }
                .draggable(
                    rememberDraggableState { d -> scope.launch { drag.snapTo((drag.value + d).coerceAtLeast(0f)) } },
                    Orientation.Vertical,
                    onDragStopped = {
                        if (drag.value > closeDistance) { onClose(); drag.snapTo(0f) } else drag.animateTo(0f)
                    },
                ),
        ) {
            Column(Modifier.padding(horizontal = 12.dp).padding(bottom = 10.dp)) {
                // drag handle
                Box(Modifier.fillMaxWidth().padding(top = 6.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.width(36.dp).height(4.dp).background(MaterialTheme.colorScheme.outline, RoundedCornerShape(2.dp)))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SingleChoiceSegmentedButtonRow(Modifier.weight(1f).height(34.dp)) {
                        ViewSheetTab.entries.forEachIndexed { i, t ->
                            SegmentedButton(
                                selected = shown == t, onClick = { onTab(t) },
                                shape = SegmentedButtonDefaults.itemShape(i, ViewSheetTab.entries.size), icon = {},
                            ) { Text(t.label, fontSize = 11.sp, maxLines = 1) }
                        }
                    }
                    IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close") }
                }
                Column(
                    Modifier.fillMaxWidth().heightIn(max = 330.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    when (shown) {
                        ViewSheetTab.OVERLAYS -> {
                            CompactToggle("Overlays on", prefs.overlaysOn) { v -> app.update { it.copy(overlaysOn = v) } }
                            CompactToggle("Removed area (tinted)", prefs.showRemoved) { v ->
                                app.update { it.copy(showRemoved = v, overlaysOn = it.overlaysOn || v) }
                            }
                            CompactToggle("Selection outline (dotted)", prefs.showOutline) { v ->
                                app.update { it.copy(showOutline = v, overlaysOn = it.overlaysOn || v) }
                            }
                            SectionDivider()
                            RemovedStyleControls(prefs, app, onColor)
                        }
                        ViewSheetTab.COMPARE -> {
                            CompactToggle("Compare before / after", compareOn, onChange = onCompareOn)
                            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(34.dp)) {
                                listOf("Split bar", "Side by side").forEachIndexed { i, l ->
                                    SegmentedButton(
                                        selected = prefs.compareSideBySide == (i == 1),
                                        onClick = { app.update { it.copy(compareSideBySide = i == 1) }; onCompareOn(true) },
                                        shape = SegmentedButtonDefaults.itemShape(i, 2), icon = {},
                                    ) { Text(l, fontSize = 12.sp) }
                                }
                            }
                            Text(
                                "Split bar: drag the bar to compare. Side by side: both images next to each other " +
                                    "(or stacked, whichever shows them larger); zoom and tools work in both.",
                                fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        ViewSheetTab.BACKGROUND -> {
                            CompactToggle("Background on", prefs.backgroundOn) { v -> app.update { it.copy(backgroundOn = v) } }
                            BackgroundGrid(
                                prefs.background, Color(prefs.customBackgroundArgb),
                                { b -> app.update { it.copy(background = b, backgroundOn = true) } },
                                { onColor(customBackgroundRequest(prefs, app)) },
                            )
                        }
                    }
                }
            }
        }
    }
}

/** Color, opacity and pattern of the removed-area overlay. */
@Composable
internal fun RemovedStyleControls(prefs: AppSettings, app: AppPrefs, onColor: (ColorRequest) -> Unit) {
    Text("Removed area style", fontSize = 12.sp, fontWeight = FontWeight.Medium)
    ColorRow(
        "Color", prefs.removedArgb, REMOVED_COLORS,
        onPick = { c -> app.update { it.copy(removedArgb = c) } },
        onCustom = {
            onColor(ColorRequest("Removed area color", prefs.removedArgb, REMOVED_COLORS.map { it.toArgb() }) { c, _ ->
                app.update { it.copy(removedArgb = c) }
            })
        },
    )
    CompactSlider(
        "Opacity", prefs.removedOpacity, 0.1f..1f, 0.6f,
        { v -> app.update { it.copy(removedOpacity = v) } }, {},
        icon = Icons.Filled.Opacity, track = Tracks.Overlay,
    )
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        RemovedPattern.entries.forEach { p ->
            FilterChip(
                selected = prefs.removedPattern == p,
                onClick = { app.update { it.copy(removedPattern = p) } },
                label = { Text(p.label, fontSize = 12.sp) },
                modifier = Modifier.height(30.dp),
            )
        }
    }
}

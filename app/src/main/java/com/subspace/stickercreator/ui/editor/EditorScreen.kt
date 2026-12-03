package com.subspace.stickercreator.ui.editor

import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Deblur
import androidx.compose.material.icons.filled.HighlightAlt
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.BorderOuter
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.LineWeight
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.RestartAlt
import com.subspace.stickercreator.ui.common.Tracks
import com.subspace.stickercreator.ui.common.SectionDivider
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.key
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.BlurLinear
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.Details
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.ui.graphics.vector.ImageVector
import com.subspace.stickercreator.ui.common.CompareState
import com.subspace.stickercreator.ui.common.CompareHandle
import com.subspace.stickercreator.ui.common.drawCompare
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.ui.text.font.FontWeight
import kotlin.math.abs
import androidx.compose.material3.Surface
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import kotlin.math.roundToInt
import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.material3.RadioButton
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.subspace.stickercreator.data.BrushKind
import com.subspace.stickercreator.data.EditSettings
import com.subspace.stickercreator.data.InkMode
import com.subspace.stickercreator.data.InkOp
import androidx.compose.material.icons.filled.LayersClear
import com.subspace.stickercreator.data.RenderMode
import com.subspace.stickercreator.data.SelectMode
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.data.SelectionOp
import com.subspace.stickercreator.ui.common.CompactSlider
import com.subspace.stickercreator.ui.common.CompactToggle
import com.subspace.stickercreator.ui.common.PreviewBackground
import com.subspace.stickercreator.ui.common.ZoomState
import com.subspace.stickercreator.ui.common.drawPreviewBackground
import com.subspace.stickercreator.ui.common.fitRect
import com.subspace.stickercreator.ui.common.fromNormalized
import com.subspace.stickercreator.ui.common.stripePhase
import com.subspace.stickercreator.ui.common.toNormalized
import com.subspace.stickercreator.ui.common.zoomAndTools
import kotlin.math.min

private val DEFAULTS = EditSettings()
private val PANEL_HEIGHT = 236.dp
private val TABS = listOf("Select", "Tone", "Color", "Detail", "Ink", "Cutout", "Border", "Presets")
private val TAB_ICONS = listOf(
    Icons.Filled.HighlightAlt, Icons.Filled.Exposure, Icons.Filled.Palette, Icons.Filled.Deblur,
    Icons.Filled.Draw, Icons.Filled.ContentCut, Icons.Filled.BorderOuter, Icons.Filled.Bookmarks,
)
private const val SELECT_TAB = 0
private const val INK_TAB = 4

/** Ink tab: local sensitivity painting (same shape tools as the selection). */
private class InkPaintState {
    /** Paint tools open (instead of the ink settings). */
    var active by mutableStateOf(false)
    val tools = ToolState().apply { tool = SelectTool.BRUSH; radius = 0.03f }
    var mode by mutableStateOf(InkMode.STRONGER)
    var strength by mutableFloatStateOf(0.5f)
    var softness by mutableFloatStateOf(0.6f)
    var show by mutableStateOf(true)
}

/** Selection tool configuration (UI state, shared by all tools). */
private class ToolState {
    var tool by mutableStateOf(SelectTool.LASSO)
    var mode by mutableStateOf(SelectMode.ADD)
    var brush by mutableStateOf(BrushKind.PAINT)
    var radius by mutableFloatStateOf(0.015f)
    var smart by mutableStateOf(true)
    /** In-progress lasso / brush stroke, normalized image coordinates. */
    val stroke: SnapshotStateList<Offset> = mutableStateListOf()
    /** Polygon vertices placed so far, normalized. */
    val polygon: SnapshotStateList<Offset> = mutableStateListOf()

    fun op(points: List<Offset>, tool: SelectTool = this.tool) = SelectionOp(
        tool = tool, mode = mode,
        points = points.flatMap { listOf(it.x, it.y) },
        smart = smart, brush = brush, radius = radius,
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    projectId: String,
    onBack: () -> Unit,
    onAddShots: (String) -> Unit,
    vm: EditorViewModel = viewModel(),
) {
    val ctx = LocalContext.current
    LaunchedEffect(projectId) { vm.load(projectId) }
    LifecycleResumeEffect(Unit) {
        vm.reloadIfChanged()
        onPauseOrDispose { }
    }
    val ui by vm.ui.collectAsStateWithLifecycle()
    val presets by vm.presets.presets.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableIntStateOf(SELECT_TAB) }
    var savePresetDialog by remember { mutableStateOf(false) }
    var saveDialog by remember { mutableStateOf(false) }
    val tools = remember { ToolState() }
    val inkPaint = remember { InkPaintState() }
    val inkActive = tab == INK_TAB && inkPaint.active
    LaunchedEffect(inkActive && inkPaint.show) { vm.setInkView(inkActive && inkPaint.show) }
    val zoom = remember { ZoomState() }
    var background by remember { mutableStateOf(PreviewBackground.CHECKER_LIGHT) }
    var compare by remember { mutableStateOf(false) }
    val s = ui.doc.settings

    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Edit", fontSize = 18.sp) },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = vm::undo, enabled = ui.canUndo) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                    IconButton(onClick = vm::redo, enabled = ui.canRedo) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                    IconButton(onClick = { vm.prepareForShots(onAddShots) }) {
                        Icon(Icons.Filled.AddAPhoto, "Remove glare (add shots with other light)")
                    }
                    ui.exportedUri?.let { uri ->
                        IconButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share sticker"))
                        }) { Icon(Icons.Filled.Share, "Share") }
                    }
                    if (ui.exporting) {
                        CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp))
                    } else {
                        IconButton(onClick = { saveDialog = true }, enabled = ui.preview != null && !ui.exporting) { Icon(Icons.Filled.Save, "Save PNG") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.fillMaxSize().padding(pad)) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                EditorCanvas(
                    ui, zoom, if (inkActive) inkPaint.tools else tools,
                    toolActive = tab == SELECT_TAB || inkActive, background = background,
                    compare = compare,
                    strokeColor = if (inkActive) inkPaint.mode.color else null,
                    showTapMarker = tab == SELECT_TAB,
                    onOp = { op ->
                        if (inkActive) vm.addInkOp(InkOp(op, inkPaint.mode, inkPaint.strength, inkPaint.softness))
                        else vm.addOp(op)
                    },
                )
                CanvasButtons(
                    zoom = zoom, background = background, onBackground = { background = it },
                    compare = compare, onCompare = { compare = it },
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                )
                if (ui.processing || ui.preview == null) {
                    CircularProgressIndicator(Modifier.align(Alignment.TopStart).padding(10.dp).size(20.dp), strokeWidth = 2.dp)
                }
            }

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).height(34.dp)) {
                RenderMode.entries.forEachIndexed { i, mode ->
                    SegmentedButton(
                        selected = s.mode == mode,
                        onClick = { vm.edit { it.copy(settings = it.settings.copy(mode = mode)) } },
                        shape = SegmentedButtonDefaults.itemShape(i, RenderMode.entries.size),
                        icon = {},
                    ) { Text(mode.label, maxLines = 1, fontSize = 12.sp) }
                }
            }
            // Icon tabs: all fit on screen; the selected one also shows its name.
            PrimaryTabRow(selectedTabIndex = tab) {
                TABS.forEachIndexed { i, t ->
                    val selected = tab == i
                    Tab(selected = selected, onClick = { tab = i }, modifier = Modifier.height(46.dp)) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(TAB_ICONS[i], t, Modifier.size(22.dp))
                            if (selected) Text(t, fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1)
                        }
                    }
                }
            }
            Column(
                // Fixed height: switching tabs never resizes the canvas; longer tabs scroll.
                Modifier.fillMaxWidth().height(PANEL_HEIGHT).verticalScroll(key(tab) { rememberScrollState() })
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val set: (EditSettings.() -> EditSettings) -> Unit = { f -> vm.updateSettings { it.f() } }
                val commit = vm::commit
                when (tab) {
                    SELECT_TAB -> SelectPanel(ui, tools, vm)
                    1 -> {
                        CompactSlider("Exposure", s.exposure, -2f..2f, DEFAULTS.exposure, { v -> set { copy(exposure = v) } }, commit, icon = Icons.Filled.Exposure, track = Tracks.Exposure)
                        CompactSlider("Contrast", s.contrast, -1f..1f, DEFAULTS.contrast, { v -> set { copy(contrast = v) } }, commit, icon = Icons.Filled.Contrast, track = Tracks.Contrast)
                        SectionDivider()
                        CompactSlider("Dark spots", s.shadows, -1f..1f, DEFAULTS.shadows, { v -> set { copy(shadows = v) } }, commit, icon = Icons.Filled.DarkMode, track = Tracks.Shadows)
                        CompactSlider("Highlights", s.highlights, -1f..1f, DEFAULTS.highlights, { v -> set { copy(highlights = v) } }, commit, icon = Icons.Filled.LightMode, track = Tracks.Highlights)
                        SectionDivider()
                        CompactSlider("Paper white", s.paperFlatten, 0f..1f, DEFAULTS.paperFlatten, { v -> set { copy(paperFlatten = v) } }, commit, icon = Icons.Filled.Description, track = Tracks.PaperWhite)
                    }
                    3 -> {
                        CompactSlider("Sharpen", s.sharpenAmount, 0f..2f, DEFAULTS.sharpenAmount, { v -> set { copy(sharpenAmount = v) } }, commit, icon = Icons.Filled.Details, track = Tracks.Sharpen)
                        CompactSlider("Radius", s.sharpenRadius, 0.5f..3f, DEFAULTS.sharpenRadius, { v -> set { copy(sharpenRadius = v) } }, commit, "%.1f", icon = Icons.Filled.LineWeight, track = Tracks.Width)
                        CompactSlider("Masking", s.sharpenMasking, 0f..1f, DEFAULTS.sharpenMasking, { v -> set { copy(sharpenMasking = v) } }, commit, icon = Icons.Filled.FilterCenterFocus, track = Tracks.Plain)
                        SectionDivider()
                        CompactSlider("Clarity", s.clarity, -1f..1f, DEFAULTS.clarity, { v -> set { copy(clarity = v) } }, commit, icon = Icons.Filled.Contrast, track = Tracks.Contrast)
                        CompactSlider("Texture", s.texture, -1f..1f, DEFAULTS.texture, { v -> set { copy(texture = v) } }, commit, icon = Icons.Filled.Grain, track = Tracks.Contrast)
                        SectionDivider()
                        CompactSlider("Denoise", s.denoiseLuma, 0f..1f, DEFAULTS.denoiseLuma, { v -> set { copy(denoiseLuma = v) } }, commit, icon = Icons.Filled.BlurOn, track = Tracks.Noise)
                        CompactSlider("Color noise", s.denoiseColor, 0f..1f, DEFAULTS.denoiseColor, { v -> set { copy(denoiseColor = v) } }, commit, icon = Icons.Filled.Palette, track = Tracks.ColorNoise)
                        Text(
                            "Sharpen: radius = edge width, masking = sharpen only edges (paper stays clean). Clarity = " +
                                "large-scale contrast, texture = fine detail (negative softens). Denoise smooths grain, color " +
                                "noise removes colored speckles. Only the colors change, not the cutout or the line art.",
                            fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    2 -> {
                        CompactSlider("Temperature", s.temperature, -1f..1f, DEFAULTS.temperature, { v -> set { copy(temperature = v) } }, commit, icon = Icons.Filled.Thermostat, track = Tracks.Temperature)
                        CompactSlider("Tint", s.tint, -1f..1f, DEFAULTS.tint, { v -> set { copy(tint = v) } }, commit, icon = Icons.Filled.Colorize, track = Tracks.Tint)
                        SectionDivider()
                        CompactSlider("Hue", s.hue, -180f..180f, DEFAULTS.hue, { v -> set { copy(hue = v) } }, commit, "%.0f°", icon = Icons.Filled.Palette, track = Tracks.Hue)
                        CompactSlider("Saturation", s.saturation, -1f..1f, DEFAULTS.saturation, { v -> set { copy(saturation = v) } }, commit, icon = Icons.Filled.InvertColors, track = Tracks.Saturation)
                        SectionDivider()
                        CompactSlider("Smooth colors", s.colorSmooth, 0f..1f, DEFAULTS.colorSmooth, { v -> set { copy(colorSmooth = v) } }, commit, icon = Icons.Filled.BlurLinear, track = Tracks.Smoothing)
                        CompactSlider(
                            "Color levels", s.colorLevels.toFloat(), 0f..16f, DEFAULTS.colorLevels.toFloat(),
                            { v -> val l = v.roundToInt(); set { copy(colorLevels = if (l < 2) 0 else l) } }, commit, "%.0f",
                            icon = Icons.Filled.Gradient, track = Tracks.Levels,
                        )
                        Text(
                            "Smooth colors flattens paper grain and marker streaks but keeps edges. Color levels " +
                                "reduces the drawing to that many flat colors (0 = off). Line art and ink overlay are not affected.",
                            fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    INK_TAB -> InkTab(ui, inkPaint, vm, set, commit)
                    5 -> {
                        Text(
                            "Mask defaults: used by the automatic cutout and by selection steps without their own " +
                                "sensitivity. Tone / Color / Ink settings never change the mask.",
                            fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CompactSlider("Paper tolerance", s.paperTolerance, 0f..1f, DEFAULTS.paperTolerance, { v -> set { copy(paperTolerance = v) } }, commit, icon = Icons.Filled.Tune, track = Tracks.Tolerance)
                        CompactSlider("Close gaps", s.gapClose, 0f..1f, DEFAULTS.gapClose, { v -> set { copy(gapClose = v) } }, commit, icon = Icons.Filled.Link, track = Tracks.Gaps)
                        SectionDivider()
                        CompactSlider("Smooth edge", s.edgeSmooth, 0f..1f, DEFAULTS.edgeSmooth, { v -> set { copy(edgeSmooth = v) } }, commit, icon = Icons.Filled.Gesture, track = Tracks.Smoothing)
                        CompactSlider("Remove specks", s.minSpeck, 0f..1f, DEFAULTS.minSpeck, { v -> set { copy(minSpeck = v) } }, commit, icon = Icons.Filled.Grain, track = Tracks.Specks)
                        SectionDivider()
                        CompactToggle("Keep enclosed paper (fill holes)", s.fillHoles) { v ->
                            vm.edit { it.copy(settings = it.settings.copy(fillHoles = v)) }
                        }
                    }
                    6 -> {
                        CompactSlider("Border width", s.borderWidth, 0f..1f, DEFAULTS.borderWidth, { v -> set { copy(borderWidth = v) } }, commit, icon = Icons.Filled.BorderOuter, track = Tracks.Width)
                        CompactSlider("Fill slits", s.borderBridge, 0f..1f, DEFAULTS.borderBridge, { v -> set { copy(borderBridge = v) } }, commit, icon = Icons.Filled.FormatColorFill, track = Tracks.Gaps)
                        SectionDivider()
                        CompactToggle("Fill inside (holes, enclosed gaps)", s.borderFillInside) { v ->
                            vm.edit { it.copy(settings = it.settings.copy(borderFillInside = v)) }
                        }
                        SectionDivider()
                        ColorRow("Border color", s.borderColorArgb, BORDER_COLORS) { c -> vm.edit { it.copy(settings = it.settings.copy(borderColorArgb = c)) } }
                    }
                    7 -> {
                        OutlinedButton(onClick = { savePresetDialog = true }, modifier = Modifier.fillMaxWidth().height(36.dp)) {
                            Text("Save current settings as preset", fontSize = 13.sp)
                        }
                        Spacer(Modifier.height(4.dp))
                        presets.forEach { p ->
                            // a tappable card per preset: tonal background, ripple, clear "apply" affordance
                            Surface(
                                onClick = { vm.applyPreset(p) },
                                shape = RoundedCornerShape(12.dp),
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                shadowElevation = 1.dp,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            ) {
                                Row(
                                    Modifier.padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Column(Modifier.weight(1f)) {
                                        Text(p.name, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                                        Text(
                                            (if (p.builtIn) "Built-in · " else "") + p.settings.mode.label,
                                            fontSize = 11.sp,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.7f),
                                        )
                                    }
                                    if (!p.builtIn) {
                                        IconButton(onClick = { vm.deletePreset(p.name) }) {
                                            Icon(Icons.Filled.Delete, "Delete preset", Modifier.size(20.dp))
                                        }
                                    }
                                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Apply", Modifier.size(24.dp).padding(end = 2.dp))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (ui.exporting) {
        AlertDialog(
            onDismissRequest = {}, // runs to the end
            title = { Text("Saving sticker…") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    LinearProgressIndicator(progress = { ui.exportProgress }, modifier = Modifier.fillMaxWidth())
                    Text(ui.exportStep, fontSize = 13.sp)
                }
            },
            confirmButton = {},
        )
    }
    ui.exportResult?.let { r ->
        val uri = r.uri
        AlertDialog(
            onDismissRequest = vm::clearExportResult,
            title = { Text(if (uri != null) "Saved ✓" else "Export failed") },
            text = {
                Text(
                    if (uri != null) "${r.width} × ${r.height} px PNG saved to Pictures/StickerCreator."
                    else "The sticker could not be saved: ${r.error}",
                )
            },
            confirmButton = { TextButton(onClick = vm::clearExportResult) { Text("OK") } },
            dismissButton = {
                if (uri != null) {
                    Row {
                        TextButton(onClick = {
                            vm.clearExportResult()
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "image/png"
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share sticker"))
                        }) { Text("Share") }
                        TextButton(onClick = {
                            vm.clearExportResult()
                            val view = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, "image/png")
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            runCatching { ctx.startActivity(view) }
                        }) { Text("Open") }
                    }
                }
            },
        )
    }

    if (saveDialog) {
        val prefs = remember { ctx.getSharedPreferences("export", Context.MODE_PRIVATE) }
        // the choice is remembered as soon as it is made (also when the dialog is cancelled)
        var width by remember { mutableIntStateOf(prefs.getInt("width", 1024)) } // 0 = original
        var square by remember { mutableStateOf(prefs.getBoolean("square", false)) }
        fun pickWidth(w: Int) { width = w; prefs.edit().putInt("width", w).apply() }
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Save sticker") },
            text = {
                Column {
                    CompactToggle("Square 1:1 (fitted, transparent fill)", square) { v ->
                        square = v
                        prefs.edit().putBoolean("square", v).apply()
                    }
                    Text(
                        if (square) "Size per side" else "Width (height follows the shape)",
                        fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    for (w in listOf(512, 1024, 2048, 4096, 0)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { pickWidth(w) }.padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(selected = width == w, onClick = { pickWidth(w) })
                            Text(
                                when {
                                    w == 0 -> "Original (as rendered)"
                                    square -> "$w × $w px"
                                    else -> "$w px"
                                },
                            )
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    prefs.edit().putInt("width", width).putBoolean("square", square).apply()
                    saveDialog = false
                    vm.export(width.takeIf { it > 0 }, square)
                }) { Text("Save PNG") }
            },
            dismissButton = { TextButton(onClick = { saveDialog = false }) { Text("Cancel") } },
        )
    }

    if (savePresetDialog) {
        var presetName by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { savePresetDialog = false },
            title = { Text("Save preset") },
            text = { OutlinedTextField(presetName, { presetName = it }, label = { Text("Name") }, singleLine = true) },
            confirmButton = {
                TextButton(onClick = { vm.savePreset(presetName); savePresetDialog = false }, enabled = presetName.isNotBlank()) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { savePresetDialog = false }) { Text("Cancel") } },
        )
    }
}

/** Ink tab: settings, or the local sensitivity paint tools. */
@Composable
private fun InkTab(
    ui: EditorViewModel.Ui,
    ink: InkPaintState,
    vm: EditorViewModel,
    set: (EditSettings.() -> EditSettings) -> Unit,
    commit: () -> Unit,
) {
    val s = ui.doc.settings
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
        val painted = ui.doc.inkOps.size
        listOf("Settings", "Paint strength" + if (painted > 0) " ($painted)" else "").forEachIndexed { i, label ->
            SegmentedButton(
                selected = ink.active == (i == 1),
                onClick = { ink.active = i == 1; ink.tools.polygon.clear() },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                icon = {},
            ) { Text(label, maxLines = 1, fontSize = 12.sp) }
        }
    }
    Spacer(Modifier.height(2.dp))
    if (ink.active) {
        InkPaintPanel(ui, ink, vm)
        return
    }
    CompactSlider("Ink threshold", s.inkThreshold, 0.05f..0.95f, DEFAULTS.inkThreshold, { v -> set { copy(inkThreshold = v) } }, commit, icon = Icons.Filled.Tonality, track = Tracks.Threshold)
    CompactSlider("Edge softness", s.inkSoftness, 0.005f..0.3f, DEFAULTS.inkSoftness, { v -> set { copy(inkSoftness = v) } }, commit, icon = Icons.Filled.BlurOn, track = Tracks.Softness)
    CompactSlider("Line smoothing", s.lineSmoothing, 0f..1f, DEFAULTS.lineSmoothing, { v -> set { copy(lineSmoothing = v) } }, commit, icon = Icons.Filled.ShowChart, track = Tracks.Smoothing)
    SectionDivider()
    CompactToggle("Crisp black lines (no blur)", s.crispInk) { v ->
        vm.edit { it.copy(settings = it.settings.copy(crispInk = v)) }
    }
    CompactToggle("Ink follows color edits", s.inkFromEdited) { v ->
        vm.edit { it.copy(settings = it.settings.copy(inkFromEdited = v)) }
    }
    Text(
        "Crisp: lines are taken as sharp black ink: razor edge, and the blurry dark fringe around them is " +
            "filled with the neighboring colors (edge softness is not used). Ink follows color edits: ink is " +
            "detected on the edited image (tone, color, detail); off = on the unedited photo.",
        fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SectionDivider()
    CompactSlider("Ink overlay", s.inkOverlay, 0f..1f, DEFAULTS.inkOverlay, { v -> set { copy(inkOverlay = v) } }, commit, icon = Icons.Filled.Layers, track = Tracks.Overlay)
    Text(
        "Ink overlay (Color / High contrast): the smooth line-art ink is multiplied onto the " +
            "colors: crisp, dark outlines, colors stay. Uses threshold, softness, smoothing and ink color.",
        fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    SectionDivider()
    CompactToggle("Line art: transparent paper", s.lineArtTransparentPaper) { v ->
        vm.edit { it.copy(settings = it.settings.copy(lineArtTransparentPaper = v)) }
    }
    ColorRow("Ink color", s.inkColorArgb, INK_COLORS) { c -> vm.edit { it.copy(settings = it.settings.copy(inkColorArgb = c)) } }
}

/** Paint where lines should count as ink more (stronger) or less (weaker). */
@Composable
private fun InkPaintPanel(ui: EditorViewModel.Ui, ink: InkPaintState, vm: EditorViewModel) {
    val tools = ink.tools
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        InkMode.entries.forEach { m -> ToolButton(m.icon, m.label, ink.mode == m, m.color) { ink.mode = m } }
        Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(32.dp).background(MaterialTheme.colorScheme.outlineVariant))
        SelectTool.entries.filter { it.isPointerTool }.forEach { t ->
            ToolButton(t.icon, t.label, tools.tool == t) {
                tools.tool = t
                tools.polygon.clear()
            }
        }
        Spacer(Modifier.weight(1f).widthIn(min = 2.dp))
        ResetSelectionButton(ui.doc.inkOps.size, vm::clearInkOps)
    }
    SectionDivider()
    when (tools.tool) {
        SelectTool.BRUSH -> {
            Row(Modifier.fillMaxWidth()) {
                for (k in listOf(BrushKind.PAINT, BrushKind.ELEMENT)) {
                    ToolButton(k.icon, if (k == BrushKind.ELEMENT) "Lines" else "Soft", tools.brush == k) { tools.brush = k }
                }
            }
            CompactSlider("Brush size", tools.radius * 100f, 0.3f..10f, 3f, { tools.radius = it / 100f }, {}, "%.1f", icon = Icons.Filled.LineWeight, track = Tracks.Width)
        }
        SelectTool.LASSO, SelectTool.POLYGON -> {
            CompactToggle("Smart: only the drawing inside", tools.smart) { tools.smart = it }
            if (tools.tool == SelectTool.POLYGON && tools.polygon.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (tools.polygon.size >= 3) vm.addInkOp(InkOp(tools.op(tools.polygon.toList()), ink.mode, ink.strength, ink.softness))
                            tools.polygon.clear()
                        },
                        enabled = tools.polygon.size >= 3, modifier = Modifier.height(34.dp),
                    ) { Text("Close shape", fontSize = 12.sp) }
                    TextButton(onClick = { tools.polygon.clear() }, modifier = Modifier.height(34.dp)) { Text("Cancel", fontSize = 12.sp) }
                }
            }
        }
        SelectTool.AUTO, SelectTool.CLEANUP -> Unit
    }
    CompactSlider("Strength", ink.strength, 0.05f..1f, 0.5f, { ink.strength = it }, {}, icon = Icons.Filled.Tonality, track = Tracks.Threshold)
    CompactSlider("Softness", ink.softness, 0f..1f, 0.6f, { ink.softness = it }, {}, icon = Icons.Filled.BlurOn, track = Tracks.Softness)
    Text(
        when (ink.mode) {
            InkMode.STRONGER -> "Stronger: faint or gray lines there become ink (green)."
            InkMode.WEAKER -> "Weaker: shadows, smudges or dark colors there stop counting as ink (magenta)."
            InkMode.RESET -> "Reset: back to the normal ink threshold where you paint."
        } + when (tools.tool) {
            SelectTool.AUTO -> " Tap a drawing to affect it whole."
            SelectTool.BRUSH -> if (tools.brush == BrushKind.ELEMENT) " Lines: whole strokes touched by the brush." else " Soft brush; two fingers pan and zoom."
            else -> ""
        },
        fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    CompactToggle("Show painted areas", ink.show) { ink.show = it }
}

@Composable
private fun SelectPanel(ui: EditorViewModel.Ui, tools: ToolState, vm: EditorViewModel) {
    val s = ui.doc.settings
    // Mode | tool, as icon buttons in one row
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        SelectMode.entries.forEach { m -> ToolButton(m.icon, m.label, tools.mode == m, m.tint) { tools.mode = m } }
        Box(Modifier.padding(horizontal = 6.dp).width(1.dp).height(32.dp).background(MaterialTheme.colorScheme.outlineVariant))
        SelectTool.entries.filter { it.isPointerTool }.forEach { t ->
            ToolButton(t.icon, t.label, tools.tool == t) {
                tools.tool = t
                tools.polygon.clear()
            }
        }
        Spacer(Modifier.weight(1f).widthIn(min = 8.dp))
        ResetSelectionButton(ui.doc.ops.size, vm::clearSelection)
    }
    SectionDivider()
    when (tools.tool) {
        SelectTool.BRUSH -> {
            Row(Modifier.fillMaxWidth()) {
                BrushKind.entries.forEach { k -> ToolButton(k.icon, k.label, tools.brush == k) { tools.brush = k } }
            }
            CompactSlider("Brush size", tools.radius * 100f, 0.3f..8f, 1.5f, { tools.radius = it / 100f }, {}, "%.1f", icon = Icons.Filled.LineWeight, track = Tracks.Width)
        }
        SelectTool.LASSO, SelectTool.POLYGON -> {
            CompactToggle("Smart: keep only the drawing inside", tools.smart) { tools.smart = it }
            if (tools.tool == SelectTool.POLYGON && tools.polygon.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            if (tools.polygon.size >= 3) vm.addOp(tools.op(tools.polygon.toList()))
                            tools.polygon.clear()
                        },
                        enabled = tools.polygon.size >= 3, modifier = Modifier.height(34.dp),
                    ) { Text("Close shape", fontSize = 12.sp) }
                    TextButton(onClick = { tools.polygon.clear() }, modifier = Modifier.height(34.dp)) { Text("Cancel", fontSize = 12.sp) }
                }
            }
        }
        SelectTool.AUTO, SelectTool.CLEANUP -> Unit
    }
    Text(
        when (tools.tool) {
            SelectTool.AUTO -> "Tap a drawing to select it (outline + inside). A + marks the tap; adjust it below."
            SelectTool.CLEANUP -> ""
            SelectTool.LASSO -> "Draw a loop around the area. Two fingers pan and zoom."
            SelectTool.POLYGON -> "Tap corners; tap the first corner again to close."
            SelectTool.BRUSH -> when (tools.brush) {
                BrushKind.PAINT -> "Paint the selection directly."
                BrushKind.ELEMENT -> "Brush over lines, dots or strokes to add/remove them whole."
                BrushKind.PAPER -> "Brush over white areas: enclosed paper is toggled whole, ink stays untouched."
                BrushKind.REFINE -> "Fine-tune edges: only paper under the brush changes, pixel by pixel; reaches narrow corners."
                BrushKind.CLEANUP -> "Brush along the outline: color splats and paper gaps outside the black outline are removed there. Only removes; mode is ignored."
            }
        },
        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp),
    )
    SectionDivider()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { vm.addOp(SelectionOp(SelectTool.CLEANUP, SelectMode.ADD, emptyList())) },
            modifier = Modifier.height(34.dp),
        ) {
            Icon(Icons.Filled.CleaningServices, null, Modifier.size(16.dp))
            Text(" Outline cleanup", fontSize = 12.sp)
        }
        Text(
            "For art with black outlines: removes color splats outside the outline and narrow paper gaps.",
            fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
    LastStepPanel(ui, vm)
    SectionDivider()
    CompactToggle("Show removed area in red", ui.maskView, onChange = vm::setMaskView)
    CompactToggle("Start from automatic cutout", s.cutout) { v -> vm.edit { it.copy(settings = it.settings.copy(cutout = v)) } }
}

/**
 * Sensitivity of the most recent selection step (tap, smart lasso, element / white space /
 * refine brush, outline cleanup), independent of the Cutout tab and of all look settings.
 */
@Composable
private fun LastStepPanel(ui: EditorViewModel.Ui, vm: EditorViewModel) {
    val last = ui.doc.ops.lastOrNull() ?: return
    if (!last.isAdjustable) return
    val s = ui.doc.settings
    val name = when (last.tool) {
        SelectTool.BRUSH -> "Brush · " + if (last.isCleanupBrush) BrushKind.CLEANUP.label else last.brush.label
        else -> last.tool.label
    }
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text("Adjust last step: $name (${last.mode.label})", fontSize = 11.sp, fontWeight = FontWeight.Medium)
            val defSens = 1f - s.paperTolerance
            CompactSlider(
                "Sensitivity", 1f - last.effectiveTolerance(s.paperTolerance), 0f..1f, defSens,
                icon = Icons.Filled.Visibility, track = Tracks.Tolerance,
                onChange = { v ->
                    vm.adjustLastOp { it.copy(tolerance = if (abs(v - defSens) < 1e-3f) null else 1f - v) }
                },
                onCommit = vm::commit,
            )
            val defGap = last.copy(gapClose = null).effectiveGapClose(s.gapClose)
            CompactSlider(
                "Close gaps", last.effectiveGapClose(s.gapClose), 0f..1f, defGap,
                icon = Icons.Filled.Link, track = Tracks.Gaps,
                onChange = { v ->
                    vm.adjustLastOp { it.copy(gapClose = if (abs(v - defGap) < 1e-3f) null else v) }
                },
                onCommit = vm::commit,
            )
        }
    }
}

/** Preview with background, zoom/pan and the selection tools. */
@Composable
private fun EditorCanvas(
    ui: EditorViewModel.Ui,
    zoom: ZoomState,
    tools: ToolState,
    toolActive: Boolean,
    background: PreviewBackground,
    compare: Boolean,
    strokeColor: Color? = null,
    showTapMarker: Boolean = true,
    onOp: (SelectionOp) -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val image = remember(ui.preview) { ui.preview?.asImageBitmap() }
    val originalImage = remember(ui.original) { ui.original?.asImageBitmap() }
    val compareState = remember { CompareState() }
    val density = LocalDensity.current.density
    val phase by stripePhase(background == PreviewBackground.STRIPES)
    val closeRadiusPx = 28f * LocalDensity.current.density
    fun display(): Rect = zoom.display(fitRect(size, ui.imageW, ui.imageH))
    val modeColor = strokeColor ?: when (tools.mode) {
        SelectMode.NEW -> Color(0xFF2962FF)
        SelectMode.ADD -> Color(0xFF00C853)
        SelectMode.SUBTRACT -> Color(0xFFFF1744)
    }

    Box(Modifier.fillMaxSize().clipToBounds()) {
    Canvas(
        Modifier.fillMaxSize().clipToBounds()
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .onSizeChanged { size = it }
            .zoomAndTools(
                zoom = zoom,
                toolActive = toolActive && ui.imageW > 0,
                onStart = { p ->
                    if (tools.tool == SelectTool.LASSO || tools.tool == SelectTool.BRUSH) {
                        tools.stroke.clear()
                        tools.stroke += display().toNormalized(p)
                    }
                },
                onMove = { p ->
                    if (tools.tool == SelectTool.LASSO || tools.tool == SelectTool.BRUSH) {
                        val d = display()
                        val last = tools.stroke.lastOrNull()
                        if (last == null || (d.fromNormalized(last) - p).getDistance() > 3f) tools.stroke += d.toNormalized(p)
                    }
                },
                onEnd = { isTap, at ->
                    val d = display()
                    val n = d.toNormalized(at)
                    when (tools.tool) {
                        SelectTool.AUTO -> if (isTap) onOp(tools.op(listOf(n)))
                        SelectTool.LASSO -> if (!isTap && tools.stroke.size >= 3) onOp(tools.op(tools.stroke.toList()))
                        SelectTool.BRUSH -> if (tools.stroke.isNotEmpty()) onOp(tools.op(tools.stroke.toList()))
                        SelectTool.POLYGON -> {
                            val first = tools.polygon.firstOrNull()
                            if (first != null && tools.polygon.size >= 3 && (d.fromNormalized(first) - at).getDistance() < closeRadiusPx) {
                                onOp(tools.op(tools.polygon.toList()))
                                tools.polygon.clear()
                            } else {
                                tools.polygon += n
                            }
                        }
                        SelectTool.CLEANUP -> Unit
                    }
                    tools.stroke.clear()
                },
                onCancel = { tools.stroke.clear() },
            ),
    ) {
        if (image == null || ui.imageW == 0) return@Canvas
        val d = zoom.display(fitRect(size, ui.imageW, ui.imageH))
        val orig = originalImage
        val drawAfter: DrawScope.() -> Unit = {
            if (!ui.maskView) drawPreviewBackground(d, background, phase)
            drawImage(
                image,
                dstOffset = IntOffset(d.left.toInt(), d.top.toInt()),
                dstSize = IntSize(d.width.toInt(), d.height.toInt()),
            )
        }
        if (compare && orig != null) drawCompare(compareState, d, orig, drawAfter) else drawAfter()
        drawToolOverlay(d, tools, modeColor, ui.imageW, ui.imageH)
        // "+" on the last tap, while its sensitivity can be adjusted
        val last = ui.doc.ops.lastOrNull()
        if (toolActive && showTapMarker && last?.tool == SelectTool.AUTO && last.points.size >= 2) {
            val c = d.fromNormalized(Offset(last.points[0], last.points[1]))
            val a = 11f * density
            for ((col, wdt) in listOf(Color.White to 5f * density, modeColor to 2.5f * density)) {
                drawLine(col, Offset(c.x - a, c.y), Offset(c.x + a, c.y), wdt, StrokeCap.Round)
                drawLine(col, Offset(c.x, c.y - a), Offset(c.x, c.y + a), wdt, StrokeCap.Round)
            }
        }
    }
    if (compare && originalImage != null && ui.imageW > 0 && size.width > 0) {
        CompareHandle(compareState, size.width, { display() })
    }
    }
}

private fun DrawScope.drawToolOverlay(d: Rect, tools: ToolState, color: Color, imgW: Int, imgH: Int) {
    if (tools.stroke.size >= 2 || (tools.tool == SelectTool.BRUSH && tools.stroke.isNotEmpty())) {
        val path = Path().apply {
            tools.stroke.forEachIndexed { i, n ->
                val p = d.fromNormalized(n)
                if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y)
            }
        }
        if (tools.tool == SelectTool.BRUSH) {
            val widthPx = 2f * tools.radius * min(imgW, imgH) * (d.width / imgW)
            if (tools.stroke.size == 1) {
                drawCircle(color.copy(alpha = 0.45f), widthPx / 2, d.fromNormalized(tools.stroke[0]))
            } else {
                drawPath(path, color.copy(alpha = 0.45f), style = Stroke(widthPx, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        } else {
            drawPath(path, Color.White, style = Stroke(4f))
            drawPath(path, color, style = Stroke(2.5f))
        }
    }
    if (tools.polygon.isNotEmpty()) {
        val pts = tools.polygon.map { d.fromNormalized(it) }
        val path = Path().apply {
            pts.forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) }
        }
        drawPath(path, Color.White, style = Stroke(4f))
        drawPath(path, color, style = Stroke(2.5f))
        if (pts.size >= 3) {
            drawLine(color, pts.last(), pts.first(), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
        }
        pts.forEachIndexed { i, p ->
            drawCircle(Color.White, if (i == 0) 9f else 6f, p)
            drawCircle(color, if (i == 0) 7f else 4f, p)
        }
    }
}

@Composable
private fun CanvasButtons(
    zoom: ZoomState,
    background: PreviewBackground,
    onBackground: (PreviewBackground) -> Unit,
    compare: Boolean,
    onCompare: (Boolean) -> Unit,
    modifier: Modifier,
) {
    var menu by remember { mutableStateOf(false) }
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        FilledTonalIconToggleButton(checked = compare, onCheckedChange = onCompare, modifier = Modifier.size(36.dp)) {
            Icon(Icons.Filled.Compare, "Compare before / after", Modifier.size(20.dp))
        }
        if (zoom.isZoomed) {
            FilledTonalIconButton(onClick = zoom::reset, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.FitScreen, "Fit to screen", Modifier.size(20.dp))
            }
        }
        Box {
            FilledTonalIconButton(onClick = { menu = true }, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.Wallpaper, "Background", Modifier.size(20.dp))
            }
            DropdownMenu(menu, { menu = false }) {
                PreviewBackground.entries.forEach { b ->
                    DropdownMenuItem(
                        text = { Text((if (b == background) "✓ " else "    ") + b.label, fontSize = 13.sp) },
                        onClick = { onBackground(b); menu = false },
                    )
                }
            }
        }
    }
}

@Composable
private fun ChipRow(content: @Composable () -> Unit) {
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) { content() }
}

/** Red "reset selection edits" button (circling arrow), shows how many edits there are. */
@Composable
private fun ResetSelectionButton(count: Int, onClick: () -> Unit) {
    val red = Color(0xFFD32F2F)
    val enabled = count > 0
    Column(
        Modifier.width(52.dp).clip(RoundedCornerShape(10.dp))
            .background(if (enabled) red.copy(alpha = 0.12f) else Color.Transparent)
            .clickable(enabled = enabled, onClick = onClick).padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(Icons.Filled.RestartAlt, "Reset selection edits", Modifier.size(22.dp), tint = if (enabled) red else red.copy(alpha = 0.35f))
        Text(if (enabled) "Reset ($count)" else "Reset", fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1, color = if (enabled) red else red.copy(alpha = 0.35f))
    }
}

/** Compact tool button: icon with a tiny caption, highlighted when selected. */
@Composable
private fun ToolButton(icon: ImageVector, label: String, selected: Boolean, tint: Color? = null, onClick: () -> Unit) {
    val bg = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    val fg = if (selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
    Column(
        Modifier.width(44.dp).clip(RoundedCornerShape(10.dp)).background(bg).clickable(onClick = onClick).padding(vertical = 3.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Icon(icon, label, Modifier.size(22.dp), tint = if (selected && tint != null) tint else fg)
        Text(label, fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1, color = fg)
    }
}

private val SelectMode.icon: ImageVector
    get() = when (this) {
        SelectMode.NEW -> Icons.Filled.CropFree
        SelectMode.ADD -> Icons.Filled.AddCircleOutline
        SelectMode.SUBTRACT -> Icons.Filled.RemoveCircleOutline
    }

private val SelectMode.tint: Color
    get() = when (this) {
        SelectMode.NEW -> Color(0xFF2962FF)
        SelectMode.ADD -> Color(0xFF00A844)
        SelectMode.SUBTRACT -> Color(0xFFE0102E)
    }

private val InkMode.icon: ImageVector
    get() = when (this) {
        InkMode.STRONGER -> Icons.Filled.AddCircleOutline
        InkMode.WEAKER -> Icons.Filled.RemoveCircleOutline
        InkMode.RESET -> Icons.Filled.LayersClear
    }

private val InkMode.color: Color
    get() = when (this) {
        InkMode.STRONGER -> Color(0xFF00A844)
        InkMode.WEAKER -> Color(0xFFD81B9A)
        InkMode.RESET -> Color(0xFF757575)
    }

private val SelectTool.icon: ImageVector
    get() = when (this) {
        SelectTool.AUTO -> Icons.Filled.TouchApp
        SelectTool.LASSO -> Icons.Filled.Gesture
        SelectTool.POLYGON -> Icons.Filled.Polyline
        SelectTool.BRUSH -> Icons.Filled.Brush
        SelectTool.CLEANUP -> Icons.Filled.CleaningServices
    }

private val BrushKind.icon: ImageVector
    get() = when (this) {
        BrushKind.PAINT -> Icons.Filled.FormatPaint
        BrushKind.ELEMENT -> Icons.Filled.Category
        BrushKind.PAPER -> Icons.Filled.CropSquare
        BrushKind.REFINE -> Icons.Filled.AutoFixNormal
        BrushKind.CLEANUP -> Icons.Filled.CleaningServices
    }

@Composable
private fun SmallChip(label: String, selected: Boolean, onClick: () -> Unit) {
    FilterChip(selected = selected, onClick = onClick, label = { Text(label, fontSize = 12.sp) }, modifier = Modifier.height(30.dp))
}

@Composable
private fun ColorRow(label: String, selected: Int, colors: List<Color>, onPick: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth().height(36.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.width(104.dp), fontSize = 12.sp)
        colors.forEach { c ->
            val argb = c.toArgb()
            Box(
                Modifier.padding(3.dp).size(24.dp)
                    .background(c, CircleShape)
                    .border(
                        if (argb == selected) 3.dp else 1.dp,
                        if (argb == selected) MaterialTheme.colorScheme.primary else Color.Gray,
                        CircleShape,
                    )
                    .clickable { onPick(argb) },
            )
        }
    }
}

private val BORDER_COLORS = listOf(Color.White, Color.Black, Color(0xFFFFF3C4), Color(0xFFFFD1DC), Color(0xFFCDEBFF))
private val INK_COLORS = listOf(Color.Black, Color(0xFF1B2A49), Color(0xFF3E2723), Color(0xFF4A148C), Color.White)

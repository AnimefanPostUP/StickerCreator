package com.subspace.stickercreator.ui.editor

import android.content.Context
import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Rotate90DegreesCw
import androidx.compose.material.icons.filled.Flip
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.BlurLinear
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Colorize
import androidx.compose.material.icons.filled.ContentCut
import androidx.compose.material.icons.filled.Contrast
import androidx.compose.material.icons.filled.DarkMode
import androidx.compose.material.icons.filled.Deblur
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Details
import androidx.compose.material.icons.filled.Draw
import androidx.compose.material.icons.filled.Exposure
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.FilterCenterFocus
import androidx.compose.material.icons.filled.FormatColorFill
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.Gradient
import androidx.compose.material.icons.filled.Grain
import androidx.compose.material.icons.filled.HighlightAlt
import androidx.compose.material.icons.filled.InvertColors
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LightMode
import androidx.compose.material.icons.filled.LineWeight
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ShowChart
import androidx.compose.material.icons.filled.Thermostat
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.subspace.stickercreator.data.AppSettings
import com.subspace.stickercreator.data.BrushStroke
import com.subspace.stickercreator.data.CompareMode
import com.subspace.stickercreator.data.EdgeColor
import com.subspace.stickercreator.data.EdgeMode
import com.subspace.stickercreator.data.EdgeRemove
import com.subspace.stickercreator.data.EdgeStyle
import com.subspace.stickercreator.data.RetouchTool
import com.subspace.stickercreator.data.EditSettings
import com.subspace.stickercreator.data.Fx
import com.subspace.stickercreator.data.InkBlend
import com.subspace.stickercreator.data.InkOp
import com.subspace.stickercreator.data.RenderMode
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.ui.common.AppIcons
import com.subspace.stickercreator.ui.common.ColorPickerPanel
import com.subspace.stickercreator.ui.common.ColorRequest
import com.subspace.stickercreator.ui.common.ColorRow
import com.subspace.stickercreator.ui.common.HoverPanel
import androidx.compose.ui.text.font.FontWeight
import com.subspace.stickercreator.ui.common.CompactSlider
import com.subspace.stickercreator.ui.common.ExportSettings
import com.subspace.stickercreator.ui.common.CompactToggle
import com.subspace.stickercreator.ui.common.LocalDoubleTapReset
import com.subspace.stickercreator.ui.common.SectionDivider
import com.subspace.stickercreator.ui.common.Tracks
import com.subspace.stickercreator.ui.common.ZoomState
import androidx.compose.ui.graphics.toArgb
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlin.math.roundToInt

private val DEFAULTS = EditSettings()

/** [group]: the effect category ([Fx]) that tapping the open tab again switches off / on. */
private enum class EditorTab(val label: String, val icon: ImageVector, val group: String? = null) {
    CUTOUT("Cutout", Icons.Filled.ContentCut),
    SELECT("Select", Icons.Filled.HighlightAlt),
    TONE("Tone", Icons.Filled.Exposure, Fx.TONE),
    COLOR("Color", Icons.Filled.Palette, Fx.COLOR),
    DETAIL("Detail", Icons.Filled.Deblur, Fx.DETAIL),
    INK("Ink", Icons.Filled.Draw),
    BORDER("Border", AppIcons.BorderBlob, Fx.BORDER),
    PRESETS("Presets", Icons.Filled.Bookmarks),
    RETOUCH("Retouch", Icons.Filled.Healing, Fx.RETOUCH),
}

private val BORDER_COLORS = listOf(Color.White, Color.Black, Color(0xFFFFF3C4), Color(0xFFFFD1DC), Color(0xFFCDEBFF))
private val EDGE_COLORS = listOf(Color.Black, Color.White, Color(0xFF1B2A49), Color(0xFF3E2723))
private val RETOUCH_COLORS = listOf(Color.White, Color.Black, Color(0xFFF5F1E8))
private val INK_COLORS = listOf(Color.Black, Color(0xFF1B2A49), Color(0xFF3E2723), Color(0xFF4A148C), Color.White)

/** Switch-off helpers for the effect sliders ([Fx]). */
private class FxToggles(val s: EditSettings, val vm: EditorViewModel) {
    fun on(key: String, group: String? = null) = s.isOn(key, group)
    fun toggle(key: String, group: String? = null): (Boolean) -> Unit = { v ->
        vm.edit { d -> d.copy(settings = d.settings.toggled(key, v, group)) }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditorScreen(
    projectId: String,
    onBack: () -> Unit,
    onAddShots: (String) -> Unit,
    /** Opens another project (one made from an element) in a new editor. */
    onOpenProject: (String) -> Unit = {},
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
    val thumbs by vm.thumbs.collectAsStateWithLifecycle()
    val prefs by vm.appPrefs.settings.collectAsStateWithLifecycle()
    val snackbar = remember { SnackbarHostState() }
    var tab by remember { mutableStateOf(EditorTab.SELECT) }
    var savePresetDialog by remember { mutableStateOf(false) }
    var saveDialog by remember { mutableStateOf(false) }
    val tools = remember { ToolState() }
    val inkPaint = remember { InkPaintState() }
    val cleanupTools = remember { ToolState(SelectTool.BRUSH, 0.02f) }
    val brushPreview = remember { BrushPreview() }
    val inkActive = tab == EditorTab.INK && inkPaint.active
    val retouch = remember { RetouchState() }
    val retouchActive = tab == EditorTab.RETOUCH
    val elements = remember { ElementState() }
    val elementsActive = tab == EditorTab.CUTOUT && elements.active
    val elementUpTool = remember { ToolState(SelectTool.AUTO) }
    val cleanup = ui.cleanup != null
    LaunchedEffect(inkActive && inkPaint.show) { vm.setInkView(inkActive && inkPaint.show) }
    val zoom = remember { ZoomState() }
    var compareOn by remember { mutableStateOf(false) }
    var viewSheet by remember { mutableStateOf<ViewSheetTab?>(null) }
    var settingsOpen by remember { mutableStateOf(false) }
    var rotateOpen by remember { mutableStateOf(false) }
    val s = ui.doc.settings
    val fx = FxToggles(s, vm)

    // color picker: the open panel (with the color it shows), and the eyedropper waiting for a
    // tap on the image (for the open panel, or for a color row's eyedropper button)
    var colorReq by remember { mutableStateOf<ColorRequest?>(null) }
    var colorCur by remember { mutableIntStateOf(0) }
    var eyedrop by remember { mutableStateOf<ColorRequest?>(null) }
    fun openColor(r: ColorRequest) {
        // another picker still open: its live color is kept (saved as one undo step)
        if (colorReq != null && colorReq !== r) vm.commit()
        colorCur = r.original; colorReq = r; eyedrop = null
    }
    fun startEyedrop(r: ColorRequest) { eyedrop = r }
    fun cancelColor() { colorReq?.let { it.apply(it.original, true) }; colorReq = null; eyedrop = null }

    LaunchedEffect(ui.message) {
        ui.message?.let { snackbar.showSnackbar(it); vm.clearMessage() }
    }
    LaunchedEffect(brushPreview.tick) {
        if (brushPreview.radius != null) { delay(900); brushPreview.radius = null }
    }
    // tool settings are saved with the project (loaded once per project load)
    val toolsLoad by vm.tools.collectAsStateWithLifecycle()
    LaunchedEffect(toolsLoad?.first) {
        val p = vm.tools.value?.second ?: return@LaunchedEffect
        tools.load(p.select)
        inkPaint.load(p)
        cleanupTools.radius = p.cleanupRadius
        retouch.load(p)
        snapshotFlow { toolPrefsOf(tools, inkPaint, cleanupTools, retouch) }.drop(1).collectLatest {
            delay(300)
            vm.saveTools(it)
        }
    }
    LaunchedEffect(tab, presets, ui.doc.ops, ui.doc.inkOps, ui.original) {
        if (tab == EditorTab.PRESETS) vm.requestThumbnails(presets)
    }
    BackHandler(enabled = cleanup || eyedrop != null || viewSheet != null || colorReq != null || settingsOpen || rotateOpen) {
        when {
            eyedrop != null -> eyedrop = null
            colorReq != null -> cancelColor()
            settingsOpen -> settingsOpen = false
            rotateOpen -> rotateOpen = false
            viewSheet != null -> viewSheet = null
            else -> vm.cancelCleanup()
        }
    }
    val inkColorRequest = {
        ColorRequest("Ink color", s.inkColorArgb, INK_COLORS.map { it.toArgb() }) { c, final ->
            vm.updateSettings { it.withInkColor(c) }
            if (final) vm.commit()
        }
    }
    val borderColorRequest = {
        ColorRequest("Border color (outer)", s.borderColorArgb, BORDER_COLORS.map { it.toArgb() }) { c, final ->
            vm.updateSettings { it.copy(borderColorArgb = c) }
            if (final) vm.commit()
        }
    }
    val retouchColorRequest = {
        ColorRequest("Retouch brush color", retouch.colorArgb, RETOUCH_COLORS.map { it.toArgb() }) { c, _ -> retouch.colorArgb = c }
    }
    fun edgeColorRequest(inner: Boolean): ColorRequest {
        val st = if (inner) s.edgeInner else s.edgeOuter
        return ColorRequest(if (inner) "Edge color (inner)" else "Edge color", st.colorArgb, EDGE_COLORS.map { it.toArgb() }) { c, final ->
            vm.updateSettings {
                if (inner) it.copy(edgeFix = true, edgeInner = it.edgeInner.copy(color = EdgeColor.CUSTOM, colorArgb = c))
                else it.copy(edgeFix = true, edgeOuter = it.edgeOuter.copy(color = EdgeColor.CUSTOM, colorArgb = c))
            }
            if (final) vm.commit()
        }
    }
    val fillColorRequest = {
        ColorRequest("Border fill color (inside)", s.borderFillColorArgb ?: s.borderColorArgb, BORDER_COLORS.map { it.toArgb() }) { c, final ->
            vm.updateSettings { it.copy(borderFillColorArgb = c) }
            if (final) vm.commit()
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                // undo / redo in the middle, away from back and save
                title = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        IconButton(onClick = vm::undo, enabled = ui.canUndo && !cleanup) { Icon(Icons.AutoMirrored.Filled.Undo, "Undo") }
                        IconButton(onClick = vm::redo, enabled = ui.canRedo && !cleanup) { Icon(Icons.AutoMirrored.Filled.Redo, "Redo") }
                    }
                },
                navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
                actions = {
                    IconButton(onClick = { vm.prepareForShots(onAddShots) }, enabled = !cleanup) {
                        Icon(Icons.Filled.AddAPhoto, "Remove glare (add shots with other light)")
                    }
                    ui.exportedUri?.let { uri ->
                        IconButton(onClick = {
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = ui.exportedMime
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share sticker"))
                        }) { Icon(Icons.Filled.Share, "Share") }
                    }
                    // rotate: on = one finger turns the image, the rotate panel shows at the bottom
                    IconToggleButton(
                        checked = rotateOpen && !cleanup,
                        onCheckedChange = { on -> rotateOpen = on; if (on) { settingsOpen = false; viewSheet = null } },
                        enabled = !cleanup,
                    ) {
                        Icon(
                            Icons.Filled.Rotate90DegreesCw, "Rotate",
                            tint = if (rotateOpen || ui.doc.transformed) MaterialTheme.colorScheme.primary else LocalContentColor.current,
                        )
                    }
                    IconButton(onClick = { settingsOpen = !settingsOpen; viewSheet = null; rotateOpen = false }) {
                        Icon(Icons.Filled.Settings, "Settings")
                    }
                    if (ui.exporting) {
                        CircularProgressIndicator(Modifier.size(24.dp).padding(end = 4.dp))
                    } else {
                        IconButton(onClick = { saveDialog = true }, enabled = ui.preview != null && !ui.exporting && !cleanup) { Icon(Icons.Filled.Save, "Save sticker") }
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad).consumeWindowInsets(pad)) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                val activeTools = when {
                    cleanup -> cleanupTools
                    elementsActive && elements.up -> elementUpTool
                    elementsActive -> elements.tools
                    inkActive -> inkPaint.tools
                    retouchActive -> retouch.tools
                    else -> tools
                }
                EditorCanvas(
                    ui, zoom, activeTools,
                    toolActive = cleanup || tab == EditorTab.SELECT || inkActive || retouchActive || elementsActive,
                    background = if (prefs.backgroundOn) prefs.background else null,
                    customBackground = Color(prefs.customBackgroundArgb),
                    compare = when {
                        cleanup || !compareOn -> CompareMode.OFF
                        prefs.compareSideBySide -> CompareMode.SIDE_BY_SIDE
                        else -> CompareMode.SPLIT
                    },
                    strokeColor = when {
                        cleanup -> Color(0xFF00C853)
                        inkActive -> inkPaint.mode.color
                        retouchActive -> if (retouch.tool == RetouchTool.EDGES) retouch.edgeMode.color else retouch.tool.color
                        else -> null
                    },
                    showTapMarker = tab == EditorTab.SELECT && !cleanup,
                    showOutline = !cleanup && prefs.overlaysOn && prefs.showOutline,
                    showStepOutline = tab == EditorTab.SELECT && !cleanup,
                    brushPreview = brushPreview,
                    rotation = ui.doc.rotation,
                    flipH = ui.doc.flipH,
                    flipV = ui.doc.flipV,
                    elements = if (tab == EditorTab.CUTOUT && elements.showOutlines && !cleanup) {
                        ui.doc.elements.mapIndexedNotNull { i, e ->
                            val sh = ui.elementShapes[e.id] ?: return@mapIndexedNotNull null
                            ElementOverlay(sh.outline, sh.bounds, elementColor(i), e.name, e.id == elements.selected, e.rotation)
                        }
                    } else emptyList(),
                    onRotate = if (rotateOpen && !cleanup) { deg, final -> vm.setRotation(snapRotation(deg, prefs), final) } else null,
                    onPick = eyedrop?.let { r ->
                        { n ->
                            vm.sampleColor(n.x, n.y)?.let { c ->
                                eyedrop = null
                                if (colorReq === r) {
                                    // into the open panel (still adjustable there)
                                    r.apply(c, false)
                                    colorCur = c
                                } else {
                                    r.apply(c, true)
                                }
                            }
                        }
                    },
                    onOp = { op ->
                        when {
                            cleanup -> vm.adjustCleanup { it.copy(protect = it.protect + BrushStroke(op.points, op.radius)) }
                            elementsActive && elements.up && op.points.size >= 2 ->
                                vm.setElementUp(elements.selected, op.points[0], op.points[1]) { snapRotation(it, prefs) }?.let { elements.selected = it }
                            elementsActive && op.tool == SelectTool.AUTO && op.points.size >= 2 ->
                                vm.tapElement(elements.selected, op.mode, op.points[0], op.points[1]) { id -> id?.let { elements.selected = it } }
                            elementsActive -> vm.addElementShape(elements.selected, op.mode, op.points)?.let { elements.selected = it }
                            inkActive -> vm.addInkOp(InkOp(op, inkPaint.mode, inkPaint.strength, inkPaint.softness))
                            retouchActive && retouch.tool == RetouchTool.EDGES ->
                                vm.addEdgeOp(InkOp(op, retouch.edgeMode, retouch.strength, retouch.softness))
                            retouchActive -> vm.addRetouch(retouch.op(op))
                            else -> vm.addOp(op)
                        }
                    },
                )
                if (!cleanup) {
                    CanvasButtons(
                        zoom = zoom,
                        overlaysOn = prefs.overlaysOn,
                        onOverlays = { v ->
                            // nothing chosen yet: switching on shows the removed area
                            vm.appPrefs.update {
                                it.copy(overlaysOn = v, showRemoved = it.showRemoved || (v && !it.showOutline))
                            }
                        },
                        compareOn = compareOn, sideBySide = prefs.compareSideBySide, onCompare = { compareOn = it },
                        backgroundOn = prefs.backgroundOn,
                        onBackground = { v -> vm.appPrefs.update { it.copy(backgroundOn = v) } },
                        onHold = { viewSheet = it; settingsOpen = false; rotateOpen = false },
                        modifier = Modifier.align(Alignment.TopEnd).padding(6.dp),
                    )
                }
                if (ui.processing || ui.preview == null) {
                    CircularProgressIndicator(Modifier.align(Alignment.TopStart).padding(10.dp).size(20.dp), strokeWidth = 2.dp)
                }
                if (eyedrop != null && colorReq == null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = MaterialTheme.colorScheme.inverseSurface,
                        contentColor = MaterialTheme.colorScheme.inverseOnSurface,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(10.dp),
                    ) {
                        Row(Modifier.padding(start = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Colorize, null, Modifier.size(18.dp))
                            Text("  Tap the image to pick a color", fontSize = 13.sp)
                            TextButton(onClick = { eyedrop = null }) { Text("Cancel") }
                        }
                    }
                }
            }

            // render mode, or (while reviewing an outline cleanup) cancel / reset / apply
            if (cleanup) {
                CleanupBar(ui, vm, Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).height(34.dp))
            } else {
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
            }
            val panelHeight = prefs.panelHeightDp.coerceIn(AppSettings.MIN_PANEL_HEIGHT, AppSettings.MAX_PANEL_HEIGHT).dp
            if (cleanup) {
                // same height as tabs + panel, so the preview keeps its size
                Column(
                    Modifier.fillMaxWidth().height(panelHeight + 46.dp).verticalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) { CleanupPanel(ui, cleanupTools, tools, vm, brushPreview) }
                return@Column
            }
            // Icon tabs: all fit on screen; the selected one also shows its name.
            PrimaryTabRow(selectedTabIndex = tab.ordinal) {
                EditorTab.entries.forEach { t ->
                    val selected = tab == t
                    // tapping the open tab again switches its whole category of effects off / on
                    val group = t.group
                    val groupOn = group == null || fx.on(group)
                    Tab(
                        selected = selected,
                        onClick = { if (selected && group != null) fx.toggle(group)(!groupOn) else tab = t },
                        modifier = Modifier.height(46.dp).alpha(if (groupOn) 1f else 0.4f),
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Icon(t.icon, t.label + if (groupOn) "" else " (off)", Modifier.size(22.dp))
                            if (selected) Text(
                                if (groupOn) t.label else "${t.label} off", fontSize = 9.sp, lineHeight = 10.sp, maxLines = 1,
                                textDecoration = if (groupOn) null else TextDecoration.LineThrough,
                            )
                        }
                    }
                }
            }
            Column(
                // Fixed height: switching tabs never resizes the canvas; longer tabs scroll.
                Modifier.fillMaxWidth().height(panelHeight).verticalScroll(key(tab) { rememberScrollState() })
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                val set: (EditSettings.() -> EditSettings) -> Unit = { f -> vm.updateSettings { it.f() } }
                val commit = vm::commit
                when (tab) {
                    EditorTab.SELECT -> SelectPanel(ui, tools, vm, brushPreview)
                    EditorTab.TONE -> {
                        CompactSlider("Exposure", s.exposure, -2f..2f, DEFAULTS.exposure, { v -> set { copy(exposure = v) } }, commit, icon = Icons.Filled.Exposure, track = Tracks.Exposure, enabled = fx.on(Fx.EXPOSURE, Fx.TONE), onToggle = fx.toggle(Fx.EXPOSURE, Fx.TONE))
                        CompactSlider("Contrast", s.contrast, -1f..1f, DEFAULTS.contrast, { v -> set { copy(contrast = v) } }, commit, icon = Icons.Filled.Contrast, track = Tracks.Contrast, enabled = fx.on(Fx.CONTRAST, Fx.TONE), onToggle = fx.toggle(Fx.CONTRAST, Fx.TONE))
                        SectionDivider()
                        CompactSlider("Dark spots", s.shadows, -1f..1f, DEFAULTS.shadows, { v -> set { copy(shadows = v) } }, commit, icon = Icons.Filled.DarkMode, track = Tracks.Shadows, enabled = fx.on(Fx.SHADOWS, Fx.TONE), onToggle = fx.toggle(Fx.SHADOWS, Fx.TONE))
                        CompactSlider("Highlights", s.highlights, -1f..1f, DEFAULTS.highlights, { v -> set { copy(highlights = v) } }, commit, icon = Icons.Filled.LightMode, track = Tracks.Highlights, enabled = fx.on(Fx.HIGHLIGHTS, Fx.TONE), onToggle = fx.toggle(Fx.HIGHLIGHTS, Fx.TONE))
                        SectionDivider()
                        CompactSlider("Paper white", s.paperFlatten, 0f..1f, DEFAULTS.paperFlatten, { v -> set { copy(paperFlatten = v) } }, commit, icon = Icons.Filled.Description, track = Tracks.PaperWhite, enabled = fx.on(Fx.PAPER, Fx.TONE), onToggle = fx.toggle(Fx.PAPER, Fx.TONE))
                    }
                    EditorTab.DETAIL -> {
                        val sharpenOn = fx.on(Fx.SHARPEN, Fx.DETAIL)
                        CompactSlider("Sharpen", s.sharpenAmount, 0f..2f, DEFAULTS.sharpenAmount, { v -> set { copy(sharpenAmount = v) } }, commit, icon = Icons.Filled.Details, track = Tracks.Sharpen, enabled = sharpenOn, onToggle = fx.toggle(Fx.SHARPEN, Fx.DETAIL))
                        CompactSlider("Radius", s.sharpenRadius, 0.5f..3f, DEFAULTS.sharpenRadius, { v -> set { copy(sharpenRadius = v) } }, commit, "%.1f", icon = Icons.Filled.LineWeight, track = Tracks.Width, enabled = sharpenOn)
                        CompactSlider("Masking", s.sharpenMasking, 0f..1f, DEFAULTS.sharpenMasking, { v -> set { copy(sharpenMasking = v) } }, commit, icon = Icons.Filled.FilterCenterFocus, track = Tracks.Plain, enabled = sharpenOn)
                        SectionDivider()
                        CompactSlider("Clarity", s.clarity, -1f..1f, DEFAULTS.clarity, { v -> set { copy(clarity = v) } }, commit, icon = Icons.Filled.Contrast, track = Tracks.Contrast, enabled = fx.on(Fx.CLARITY, Fx.DETAIL), onToggle = fx.toggle(Fx.CLARITY, Fx.DETAIL))
                        CompactSlider("Texture", s.texture, -1f..1f, DEFAULTS.texture, { v -> set { copy(texture = v) } }, commit, icon = Icons.Filled.Grain, track = Tracks.Contrast, enabled = fx.on(Fx.TEXTURE, Fx.DETAIL), onToggle = fx.toggle(Fx.TEXTURE, Fx.DETAIL))
                        SectionDivider()
                        CompactSlider("Denoise", s.denoiseLuma, 0f..1f, DEFAULTS.denoiseLuma, { v -> set { copy(denoiseLuma = v) } }, commit, icon = Icons.Filled.BlurOn, track = Tracks.Noise, enabled = fx.on(Fx.DENOISE, Fx.DETAIL), onToggle = fx.toggle(Fx.DENOISE, Fx.DETAIL))
                        CompactSlider("Color noise", s.denoiseColor, 0f..1f, DEFAULTS.denoiseColor, { v -> set { copy(denoiseColor = v) } }, commit, icon = Icons.Filled.Palette, track = Tracks.ColorNoise, enabled = fx.on(Fx.COLOR_NOISE, Fx.DETAIL), onToggle = fx.toggle(Fx.COLOR_NOISE, Fx.DETAIL))
                        Hint(
                            "Sharpen: radius = edge width, masking = sharpen only edges (paper stays clean). Clarity = " +
                                "large-scale contrast, texture = fine detail (negative softens). Denoise smooths grain, color " +
                                "noise removes colored speckles. Tap a name to switch that effect off / on, tap the open tab to switch all of them.",
                        )
                    }
                    EditorTab.COLOR -> {
                        CompactSlider("Temperature", s.temperature, -1f..1f, DEFAULTS.temperature, { v -> set { copy(temperature = v) } }, commit, icon = Icons.Filled.Thermostat, track = Tracks.Temperature, enabled = fx.on(Fx.TEMPERATURE, Fx.COLOR), onToggle = fx.toggle(Fx.TEMPERATURE, Fx.COLOR))
                        CompactSlider("Tint", s.tint, -1f..1f, DEFAULTS.tint, { v -> set { copy(tint = v) } }, commit, icon = Icons.Filled.Colorize, track = Tracks.Tint, enabled = fx.on(Fx.TINT, Fx.COLOR), onToggle = fx.toggle(Fx.TINT, Fx.COLOR))
                        SectionDivider()
                        CompactSlider("Hue", s.hue, -180f..180f, DEFAULTS.hue, { v -> set { copy(hue = v) } }, commit, "%.0f°", icon = Icons.Filled.Palette, track = Tracks.Hue, enabled = fx.on(Fx.HUE, Fx.COLOR), onToggle = fx.toggle(Fx.HUE, Fx.COLOR))
                        CompactSlider("Saturation", s.saturation, -1f..1f, DEFAULTS.saturation, { v -> set { copy(saturation = v) } }, commit, icon = Icons.Filled.InvertColors, track = Tracks.Saturation, enabled = fx.on(Fx.SATURATION, Fx.COLOR), onToggle = fx.toggle(Fx.SATURATION, Fx.COLOR))
                        SectionDivider()
                        CompactSlider("Smooth colors", s.colorSmooth, 0f..1f, DEFAULTS.colorSmooth, { v -> set { copy(colorSmooth = v) } }, commit, icon = Icons.Filled.BlurLinear, track = Tracks.Smoothing, enabled = fx.on(Fx.COLOR_SMOOTH, Fx.COLOR), onToggle = fx.toggle(Fx.COLOR_SMOOTH, Fx.COLOR))
                        CompactSlider(
                            "Color levels", s.colorLevels.toFloat(), 0f..16f, DEFAULTS.colorLevels.toFloat(),
                            { v -> val l = v.roundToInt(); set { copy(colorLevels = if (l < 2) 0 else l) } }, commit, "%.0f",
                            icon = Icons.Filled.Gradient, track = Tracks.Levels,
                            enabled = fx.on(Fx.COLOR_LEVELS, Fx.COLOR), onToggle = fx.toggle(Fx.COLOR_LEVELS, Fx.COLOR),
                        )
                        Hint(
                            "Smooth colors flattens paper grain and marker streaks but keeps edges. Color levels " +
                                "reduces the drawing to that many flat colors (0 = off). Line art and ink overlay are not affected.",
                        )
                    }
                    EditorTab.INK -> InkTab(ui, inkPaint, vm, set, commit, fx, brushPreview,
                        onColor = { openColor(inkColorRequest()) },
                        onEyedrop = { startEyedrop(inkColorRequest()) },
                    )
                    EditorTab.CUTOUT -> CutoutTab(ui, elements, vm, onOpenProject) {
                        Hint(
                            "Mask defaults: used by the automatic cutout and by selection steps without their own " +
                                "sensitivity. Tone / Color / Ink settings never change the mask.",
                        )
                        CompactSlider("Paper tolerance", s.paperTolerance, 0f..1f, DEFAULTS.paperTolerance, { v -> set { copy(paperTolerance = v) } }, commit, icon = Icons.Filled.Tune, track = Tracks.Tolerance)
                        CompactSlider("Close gaps", s.gapClose, 0f..1f, DEFAULTS.gapClose, { v -> set { copy(gapClose = v) } }, commit, icon = Icons.Filled.Link, track = Tracks.Gaps, enabled = fx.on(Fx.GAPS), onToggle = fx.toggle(Fx.GAPS))
                        SectionDivider()
                        CompactSlider("Smooth edge", s.edgeSmooth, 0f..1f, DEFAULTS.edgeSmooth, { v -> set { copy(edgeSmooth = v) } }, commit, icon = Icons.Filled.Gesture, track = Tracks.Smoothing, enabled = fx.on(Fx.EDGE_SMOOTH), onToggle = fx.toggle(Fx.EDGE_SMOOTH))
                        CompactSlider("Remove specks", s.minSpeck, 0f..1f, DEFAULTS.minSpeck, { v -> set { copy(minSpeck = v) } }, commit, icon = Icons.Filled.Grain, track = Tracks.Specks, enabled = fx.on(Fx.SPECKS), onToggle = fx.toggle(Fx.SPECKS))
                        SectionDivider()
                        CompactToggle("Keep enclosed paper (fill holes)", s.fillHoles) { v ->
                            vm.edit { it.copy(settings = it.settings.copy(fillHoles = v)) }
                        }
                    }
                    EditorTab.BORDER -> {
                        CompactSlider("Border width", s.borderWidth, 0f..1f, DEFAULTS.borderWidth, { v -> set { copy(borderWidth = v) } }, commit, icon = AppIcons.BorderBlob, track = Tracks.Width, enabled = fx.on(Fx.BORDER_WIDTH, Fx.BORDER), onToggle = fx.toggle(Fx.BORDER_WIDTH, Fx.BORDER))
                        CompactSlider("Fill slits", s.borderBridge, 0f..1f, DEFAULTS.borderBridge, { v -> set { copy(borderBridge = v) } }, commit, icon = Icons.Filled.FormatColorFill, track = Tracks.Gaps, enabled = fx.on(Fx.BORDER_BRIDGE, Fx.BORDER), onToggle = fx.toggle(Fx.BORDER_BRIDGE, Fx.BORDER))
                        SectionDivider()
                        CompactToggle("Fill inside (holes, enclosed gaps)", s.borderFillInside) { v ->
                            vm.edit { it.copy(settings = it.settings.copy(borderFillInside = v)) }
                        }
                        SectionDivider()
                        ColorRow(
                            "Outer color", s.borderColorArgb, BORDER_COLORS,
                            onPick = { c -> vm.edit { it.copy(settings = it.settings.copy(borderColorArgb = c)) } },
                            onCustom = { openColor(borderColorRequest()) },
                            onEyedropper = { startEyedrop(borderColorRequest()) },
                        )
                        ColorRow(
                            "Fill color", s.borderFillColorArgb ?: s.borderColorArgb, BORDER_COLORS,
                            onPick = { c -> vm.edit { it.copy(settings = it.settings.copy(borderFillColorArgb = c)) } },
                            onCustom = { openColor(fillColorRequest()) },
                            onEyedropper = { startEyedrop(fillColorRequest()) },
                        )
                        Hint(
                            "Outer color: the border along the outside edge. Fill color: what the border fills " +
                                "deeper inside (holes and gaps closed by \"Fill inside\" / \"Fill slits\").",
                        )
                    }
                    EditorTab.RETOUCH -> RetouchPanel(
                        ui, retouch, vm, brushPreview,
                        colorRow = {
                            ColorRow(
                                "Color", retouch.colorArgb, RETOUCH_COLORS,
                                onPick = { retouch.colorArgb = it },
                                onCustom = { openColor(retouchColorRequest()) },
                                onEyedropper = { startEyedrop(retouchColorRequest()) },
                            )
                        },
                        edgeSettings = {
                            EdgeFixSettings(
                                s, vm, set, commit,
                                onCustom = { inner -> openColor(edgeColorRequest(inner)) },
                                onEyedrop = { inner -> startEyedrop(edgeColorRequest(inner)) },
                            )
                        },
                    )
                    EditorTab.PRESETS -> PresetsPanel(
                        presets, thumbs,
                        tab = prefs.presetTab,
                        onTab = { t -> vm.appPrefs.update { it.copy(presetTab = t) } },
                        onApply = vm::applyPreset,
                        onDelete = { vm.deletePreset(it.name) },
                        onMove = vm::movePreset,
                        onSave = { savePresetDialog = true },
                        background = prefs.background,
                        customBackground = Color(prefs.customBackgroundArgb),
                    )
                }
            }
        }
        // view settings (hold a preview button): over the bottom panel, swipe down / ✕ closes
        ViewSheet(
            tab = viewSheet,
            onTab = { viewSheet = it },
            onClose = { viewSheet = null },
            prefs = prefs, app = vm.appPrefs,
            compareOn = compareOn, onCompareOn = { compareOn = it },
            onColor = ::openColor,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
        // settings (top bar), hovering over the bottom like the view settings
        HoverPanel(
            visible = settingsOpen,
            onClose = { settingsOpen = false },
            modifier = Modifier.align(Alignment.BottomCenter),
            maxContentHeight = 420.dp,
            header = { Text("Settings", fontSize = 16.sp, fontWeight = FontWeight.Medium) },
        ) { SettingsPanel(prefs, vm.appPrefs, presets, onColor = ::openColor) }
        // rotate (top bar): hovering over the bottom while one finger turns the image
        HoverPanel(
            visible = rotateOpen && !cleanup,
            onClose = { rotateOpen = false },
            modifier = Modifier.align(Alignment.BottomCenter),
            maxContentHeight = 320.dp,
            header = {
                Text("Rotate", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(
                    "  %.1f°".format(ui.doc.rotation) + if (ui.doc.flipH != ui.doc.flipV) " · mirrored" else "", fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f),
                )
                TextButton(
                    onClick = { vm.resetTransform() },
                    enabled = ui.doc.transformed,
                ) {
                    Icon(Icons.Filled.RestartAlt, null, Modifier.size(18.dp))
                    Text(" Reset", fontSize = 13.sp)
                }
            },
        ) { RotatePanel(ui.doc.rotation, vm, prefs) }
        // color picker hovering over the bottom; the preview above stays visible and live
        colorReq?.let { r ->
            ColorPickerPanel(
                r, colorCur,
                onDismiss = { colorReq = null; eyedrop = null },
                modifier = Modifier.align(Alignment.BottomCenter),
                eyedropper = eyedrop === r,
                onEyedropper = { on -> eyedrop = if (on) r else null },
            )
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
                    when {
                        uri == null -> "The sticker could not be saved: ${r.error}"
                        r.count > 1 -> "${r.count} stickers (${r.format.label}, one per element) saved to Pictures/StickerCreator."
                        else -> "${r.width} × ${r.height} px ${r.format.label} saved to Pictures/StickerCreator."
                    },
                )
            },
            confirmButton = { TextButton(onClick = vm::clearExportResult) { Text("OK") } },
            dismissButton = {
                if (uri != null && r.count <= 1) {
                    Row {
                        TextButton(onClick = {
                            vm.clearExportResult()
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = ui.exportedMime
                                putExtra(Intent.EXTRA_STREAM, uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            ctx.startActivity(Intent.createChooser(send, "Share sticker"))
                        }) { Text("Share") }
                        TextButton(onClick = {
                            vm.clearExportResult()
                            val view = Intent(Intent.ACTION_VIEW).apply {
                                setDataAndType(uri, ui.exportedMime)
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
        // each element on its own (only offered when there are elements with an area)
        val elementCount = ui.doc.elements.count { ui.elementShapes[it.id]?.bounds != null }
        var perElement by remember { mutableStateOf(false) }
        val each = perElement && elementCount > 0
        // the choice is the app-wide default (also in the main menu's settings), kept as it is made
        AlertDialog(
            onDismissRequest = { saveDialog = false },
            title = { Text("Save sticker") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (elementCount > 0) {
                        CompactToggle("Each element separately ($elementCount stickers)", perElement) { perElement = it }
                        Hint("Every element (Cutout tab) is saved as a sticker of its own, with the same settings.")
                        SectionDivider()
                    }
                    ExportSettings(prefs, vm.appPrefs, heading = false, estimate = { w, sq -> vm.estimateExportPixels(ui, w, sq) })
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    saveDialog = false
                    val w = prefs.exportWidth
                    vm.export(w.takeIf { it > 0 }, prefs.exportSquare, fromEditor = w == -1, elements = each)
                }) { Text(if (each) "Save $elementCount ${prefs.exportFormat.label}" else "Save ${prefs.exportFormat.label}") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { saveDialog = false }) { Text("Cancel") }
                    // same settings, but straight to the share sheet (nothing is saved to the gallery)
                    TextButton(onClick = {
                        saveDialog = false
                        val w = prefs.exportWidth
                        vm.export(w.takeIf { it > 0 }, prefs.exportSquare, fromEditor = w == -1, share = true, elements = each)
                    }) {
                        Icon(Icons.Filled.Share, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Share")
                    }
                }
            },
        )
    }

    ui.shareRequest?.let { (uris, mime) ->
        LaunchedEffect(uris) {
            vm.clearShareRequest()
            val send = if (uris.size == 1) Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uris[0])
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            } else Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                type = mime
                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(uris))
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            ctx.startActivity(Intent.createChooser(send, "Share sticker"))
        }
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

/**
 * New ink color. In Color mode the ink color is drawn through the ink overlay, so picking a
 * color there switches the overlay on (full strength) when it was off.
 */
private fun EditSettings.withInkColor(c: Int): EditSettings {
    val needsOverlay = mode == RenderMode.COLOR && !crispInk && (inkOverlay == 0f || !isOn(Fx.INK_OVERLAY))
    return if (!needsOverlay) copy(inkColorArgb = c)
    else copy(inkColorArgb = c, inkOverlay = if (inkOverlay == 0f) 1f else inkOverlay, off = off - Fx.INK_OVERLAY)
}

/** Increment snapping (app setting): the angle in steps of the chosen size, or free when off. */
private fun snapRotation(deg: Float, prefs: AppSettings): Float {
    if (!prefs.rotateSnap || prefs.rotateSnapStep <= 0f) return deg
    val step = prefs.rotateSnapStep
    return (deg / step).roundToInt() * step
}

/** Rotate panel: fine angle, step buttons, mirroring, increment snapping, and what the rotation does. */
@Composable
private fun RotatePanel(rotation: Float, vm: EditorViewModel, prefs: AppSettings) {
    CompactSlider(
        "Angle", rotation, -180f..180f, 0f,
        { v -> vm.setRotation(snapRotation(v, prefs), false) }, vm::commit, "%.1f°",
        icon = Icons.Filled.Rotate90DegreesCw, track = Tracks.Plain,
    )
    // exact steps (not snapped): counter-clockwise on the left, clockwise on the right
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(-90f, -20f, -5f, 5f, 20f, 90f).forEach { step ->
            OutlinedButton(
                onClick = { vm.setRotation(rotation + step, true) },
                modifier = Modifier.weight(1f).height(34.dp),
                contentPadding = PaddingValues(0.dp),
            ) {
                Text((if (step > 0) "+" else "−") + "%.0f°".format(kotlin.math.abs(step)), fontSize = 12.sp, maxLines = 1)
            }
        }
    }
    // mirroring, as seen on screen: left-right / top-bottom
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(true to "Flip horizontal", false to "Flip vertical").forEach { (horizontal, label) ->
            OutlinedButton(
                onClick = { vm.toggleFlip(horizontal) },
                modifier = Modifier.weight(1f).height(34.dp),
                contentPadding = PaddingValues(horizontal = 4.dp),
            ) {
                Icon(Icons.Filled.Flip, null, Modifier.size(16.dp).rotate(if (horizontal) 0f else 90f))
                Text(" $label", fontSize = 12.sp, maxLines = 1)
            }
        }
    }
    SectionDivider()
    CompactToggle("Increment snapping", prefs.rotateSnap) { v -> vm.appPrefs.update { it.copy(rotateSnap = v) } }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
        val steps = AppSettings.ROTATE_SNAP_STEPS
        steps.forEachIndexed { i, step ->
            SegmentedButton(
                selected = prefs.rotateSnap && prefs.rotateSnapStep == step,
                // picking a step also switches snapping on
                onClick = { vm.appPrefs.update { it.copy(rotateSnap = true, rotateSnapStep = step) } },
                shape = SegmentedButtonDefaults.itemShape(i, steps.size),
                icon = {},
                modifier = Modifier.alpha(if (prefs.rotateSnap) 1f else 0.5f),
            ) { Text("%.0f°".format(step), fontSize = 11.sp, maxLines = 1) }
        }
    }
    Spacer(Modifier.height(4.dp))
    Hint(
        "Drag on the image with one finger, or twist two fingers, to turn it around its center; two fingers " +
            "also still zoom and pan. Increment snapping moves the angle (gestures and slider) in steps of the " +
            "chosen size; off = free angle. The buttons always turn by exactly their amount.",
    )
    Hint(
        "The rotation is only shown here: the photo, the cutout and all edits stay as they are, and the " +
            "tools keep working while the image is shown rotated or flipped. Saving applies the rotation and flip, " +
            "the empty corners stay transparent and the sticker is trimmed tight again.",
    )
}

@Composable
private fun Hint(text: String) {
    Text(text, fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

/** Cutout tab: the mask settings ([settings]), or the elements (objects that can become projects). */
@Composable
private fun CutoutTab(
    ui: EditorViewModel.Ui,
    elements: ElementState,
    vm: EditorViewModel,
    onOpenProject: (String) -> Unit,
    settings: @Composable () -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
        val n = ui.doc.elements.size
        listOf("Settings", "Elements" + if (n > 0) " ($n)" else "").forEachIndexed { i, label ->
            SegmentedButton(
                selected = elements.active == (i == 1),
                onClick = { elements.active = i == 1; elements.tools.stroke.clear() },
                shape = SegmentedButtonDefaults.itemShape(i, 2),
                icon = {},
            ) { Text(label, maxLines = 1, fontSize = 12.sp) }
        }
    }
    Spacer(Modifier.height(2.dp))
    if (elements.active) ElementsPanel(ui, elements, vm, onOpenProject) else settings()
}

/** Ink tab: settings, or the local sensitivity paint tools. */
@Composable
private fun InkTab(
    ui: EditorViewModel.Ui,
    ink: InkPaintState,
    vm: EditorViewModel,
    set: (EditSettings.() -> EditSettings) -> Unit,
    commit: () -> Unit,
    fx: FxToggles,
    brushPreview: BrushPreview,
    onColor: () -> Unit,
    onEyedrop: () -> Unit,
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
        InkPaintPanel(ui, ink, vm, brushPreview)
        return
    }
    ColorRow(
        "Ink color", s.inkColorArgb, INK_COLORS,
        onPick = { c -> vm.edit { it.copy(settings = it.settings.withInkColor(c)) } },
        onCustom = onColor,
        onEyedropper = onEyedrop,
    )
    BlendModeRow(s.inkBlend) { b -> vm.edit { it.copy(settings = it.settings.copy(inkBlend = b)) } }
    CompactSlider("Ink overlay", s.inkOverlay, 0f..1f, DEFAULTS.inkOverlay, { v -> set { copy(inkOverlay = v) } }, commit, icon = Icons.Filled.Layers, track = Tracks.Overlay, enabled = fx.on(Fx.INK_OVERLAY), onToggle = fx.toggle(Fx.INK_OVERLAY))
    Hint(
        "Ink overlay (Color / High contrast): the smooth line-art ink is laid onto the colors with the " +
            "blend mode: crisp outlines in the ink color, colors stay. In Color mode the ink color needs " +
            "the overlay (picking a color turns it on).",
    )
    SectionDivider()
    CompactSlider("Ink threshold", s.inkThreshold, 0.05f..0.95f, DEFAULTS.inkThreshold, { v -> set { copy(inkThreshold = v) } }, commit, icon = Icons.Filled.Tonality, track = Tracks.Threshold)
    CompactSlider("Edge softness", s.inkSoftness, 0.005f..0.3f, DEFAULTS.inkSoftness, { v -> set { copy(inkSoftness = v) } }, commit, icon = Icons.Filled.BlurOn, track = Tracks.Softness)
    CompactSlider("Line smoothing", s.lineSmoothing, 0f..1f, DEFAULTS.lineSmoothing, { v -> set { copy(lineSmoothing = v) } }, commit, icon = Icons.Filled.ShowChart, track = Tracks.Smoothing, enabled = fx.on(Fx.LINE_SMOOTH), onToggle = fx.toggle(Fx.LINE_SMOOTH))
    SectionDivider()
    CompactToggle("Crisp black lines (no blur)", s.crispInk) { v ->
        vm.edit { it.copy(settings = it.settings.copy(crispInk = v)) }
    }
    CompactToggle("Ink follows color edits", s.inkFromEdited) { v ->
        vm.edit { it.copy(settings = it.settings.copy(inkFromEdited = v)) }
    }
    Hint(
        "Crisp: lines are taken as sharp ink: razor edge, and the blurry dark fringe around them is " +
            "filled with the neighboring colors (edge softness is not used). Ink follows color edits: ink is " +
            "detected on the edited image (tone, color, detail); off = on the unedited photo.",
    )
    SectionDivider()
    CompactToggle("Line art: transparent paper", s.lineArtTransparentPaper) { v ->
        vm.edit { it.copy(settings = it.settings.copy(lineArtTransparentPaper = v)) }
    }
}

/** Blend mode of the ink, as a dropdown. */
@Composable
private fun BlendModeRow(selected: InkBlend, onPick: (InkBlend) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().height(38.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Blend mode", Modifier.weight(1f), fontSize = 12.sp)
        Box {
            OutlinedButton(onClick = { open = true }, modifier = Modifier.height(32.dp).width(150.dp)) {
                Text(selected.label, Modifier.weight(1f), fontSize = 12.sp, maxLines = 1)
                Icon(Icons.Filled.ArrowDropDown, null, Modifier.size(18.dp))
            }
            DropdownMenu(open, { open = false }) {
                InkBlend.entries.forEach { b ->
                    DropdownMenuItem(
                        text = { Text((if (b == selected) "✓ " else "    ") + b.label, fontSize = 13.sp) },
                        onClick = { onPick(b); open = false },
                    )
                }
            }
        }
    }
}

/** Retouch tab, edge fix: recolor / soften the pixels along the cut edge (outer, holes). */
@Composable
private fun EdgeFixSettings(
    s: EditSettings,
    vm: EditorViewModel,
    set: (EditSettings.() -> EditSettings) -> Unit,
    commit: () -> Unit,
    onCustom: (inner: Boolean) -> Unit,
    onEyedrop: (inner: Boolean) -> Unit,
) {
    CompactToggle("Edge fix", s.edgeFix) { v -> vm.edit { it.copy(settings = it.settings.copy(edgeFix = v)) } }
    CompactToggle("Separate inner / outer outlines", s.edgeSeparate) { v ->
        // the inner settings start as a copy of the shared ones
        vm.edit { d ->
            val cur = d.settings
            d.copy(settings = cur.copy(edgeSeparate = v, edgeInner = if (v && !cur.edgeSeparate) cur.edgeOuter else cur.edgeInner))
        }
    }
    if (s.edgeSeparate) {
        Text("Outer outline", fontSize = 12.sp, fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 4.dp))
    }
    EdgeStyleControls(
        s.edgeOuter, s.edgeFix,
        onChange = { st, final ->
            if (final) vm.edit { it.copy(settings = it.settings.copy(edgeFix = true, edgeOuter = st)) }
            else set { copy(edgeFix = true, edgeOuter = st) }
        },
        commit = commit, onCustom = { onCustom(false) }, onEyedrop = { onEyedrop(false) },
    )
    if (s.edgeSeparate) {
        SectionDivider()
        Text("Inner outlines (edges of holes)", fontSize = 12.sp, fontWeight = FontWeight.Medium)
        EdgeStyleControls(
            s.edgeInner, s.edgeFix,
            onChange = { st, final ->
                if (final) vm.edit { it.copy(settings = it.settings.copy(edgeFix = true, edgeInner = st)) }
                else set { copy(edgeFix = true, edgeInner = st) }
            },
            commit = commit, onCustom = { onCustom(true) }, onEyedrop = { onEyedrop(true) },
        )
    }
    Hint(
        "Filter edge: only the white fringe between the line and the transparent edge – the search stops at " +
            "the first dark pixel, so black lines are never touched; Remove white makes it transparent (the line " +
            "edge stays crisp, no gray halo), Paint white recolors it. Tolerance: how gray still counts as white. " +
            "Add edge lays a color onto the whole band, Remove edge fades the band out (thinner outline). " +
            "Paint with the brush above to make it stronger / weaker in places.",
    )
}

@Composable
private fun EdgeStyleControls(
    st: EdgeStyle,
    enabled: Boolean,
    onChange: (EdgeStyle, Boolean) -> Unit,
    commit: () -> Unit,
    onCustom: () -> Unit,
    onEyedrop: () -> Unit,
) {
    // add (paint) the edge band, remove it, or filter out only the white fringe
    val mode = st.effectiveMode
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
        EdgeMode.entries.forEachIndexed { i, m ->
            SegmentedButton(
                selected = mode == m,
                onClick = { onChange(st.copy(mode = m, remove = m == EdgeMode.REMOVE), true) },
                shape = SegmentedButtonDefaults.itemShape(i, EdgeMode.entries.size),
                icon = {},
            ) { Text(m.label, fontSize = 11.sp, maxLines = 1) }
        }
    }
    if (mode == EdgeMode.REMOVE) {
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
            EdgeRemove.entries.forEachIndexed { i, r ->
                SegmentedButton(
                    selected = st.removeWhat == r,
                    onClick = { onChange(st.copy(removeWhat = r), true) },
                    shape = SegmentedButtonDefaults.itemShape(i, EdgeRemove.entries.size),
                    icon = {},
                ) { Text(r.label, fontSize = 11.sp, maxLines = 1) }
            }
        }
        CompactSlider("Width", st.width, 0f..1f, 0.3f, { onChange(st.copy(width = it), false) }, commit, icon = Icons.Filled.LineWeight, track = Tracks.Width, enabled = enabled)
        CompactSlider("Amount", st.strength, 0f..1f, 1f, { onChange(st.copy(strength = it), false) }, commit, icon = Icons.Filled.Contrast, track = Tracks.Plain, enabled = enabled)
        return
    }
    if (mode == EdgeMode.FILTER) {
        // only the white fringe: remove it, or paint it
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
            listOf(false to "Remove white", true to "Paint white").forEachIndexed { i, (paint, label) ->
                SegmentedButton(
                    selected = st.filterPaint == paint,
                    onClick = { onChange(st.copy(filterPaint = paint), true) },
                    shape = SegmentedButtonDefaults.itemShape(i, 2),
                    icon = {},
                ) { Text(label, fontSize = 11.sp, maxLines = 1) }
            }
        }
        if (st.filterPaint) {
            ColorRow(
                "Paint with", if (st.color == EdgeColor.CUSTOM) st.colorArgb else if (st.color == EdgeColor.WHITE) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(),
                EDGE_COLORS,
                onPick = { c -> onChange(st.copy(color = EdgeColor.CUSTOM, colorArgb = c), true) },
                onCustom = onCustom, onEyedropper = onEyedrop,
            )
        }
        CompactSlider("Width", st.width, 0f..1f, 0.3f, { onChange(st.copy(width = it), false) }, commit, icon = Icons.Filled.LineWeight, track = Tracks.Width, enabled = enabled)
        CompactSlider("Tolerance", st.tolerance, 0f..1f, 0.5f, { onChange(st.copy(tolerance = it), false) }, commit, icon = Icons.Filled.Tune, track = Tracks.Tolerance, enabled = enabled)
        CompactSlider("Amount", st.strength, 0f..1f, 1f, { onChange(st.copy(strength = it), false) }, commit, icon = Icons.Filled.Contrast, track = Tracks.Plain, enabled = enabled)
        return
    }
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().height(32.dp)) {
        EdgeColor.entries.forEachIndexed { i, c ->
            SegmentedButton(
                selected = st.color == c,
                onClick = { if (c == EdgeColor.CUSTOM && st.color == c) onCustom() else onChange(st.copy(color = c), true) },
                shape = SegmentedButtonDefaults.itemShape(i, EdgeColor.entries.size),
                icon = {},
            ) { Text(c.label, fontSize = 11.sp, maxLines = 1) }
        }
    }
    if (st.color == EdgeColor.CUSTOM) {
        ColorRow(
            "Edge color", st.colorArgb, EDGE_COLORS,
            onPick = { c -> onChange(st.copy(colorArgb = c), true) },
            onCustom = onCustom, onEyedropper = onEyedrop,
        )
    }
    CompactSlider("Width", st.width, 0f..1f, 0.3f, { onChange(st.copy(width = it), false) }, commit, icon = Icons.Filled.LineWeight, track = Tracks.Width, enabled = enabled)
    CompactSlider("Color amount", st.strength, 0f..1f, 1f, { onChange(st.copy(strength = it), false) }, commit, icon = Icons.Filled.Contrast, track = Tracks.Plain, enabled = enabled && st.color != EdgeColor.NONE)
    CompactSlider("Soften", st.soften, 0f..1f, 0f, { onChange(st.copy(soften = it), false) }, commit, icon = Icons.Filled.BlurOn, track = Tracks.Softness, enabled = enabled)
}

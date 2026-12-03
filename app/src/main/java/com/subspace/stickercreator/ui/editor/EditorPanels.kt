package com.subspace.stickercreator.ui.editor

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircleOutline
import androidx.compose.material.icons.filled.AutoFixNormal
import androidx.compose.material.icons.filled.BlurOn
import androidx.compose.material.icons.filled.Brush
import androidx.compose.material.icons.filled.BorderStyle
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.CenterFocusStrong
import androidx.compose.material.icons.filled.Healing
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CleaningServices
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.FormatPaint
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.LayersClear
import androidx.compose.material.icons.filled.LineWeight
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.Polyline
import androidx.compose.material.icons.filled.RemoveCircleOutline
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Tonality
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.subspace.stickercreator.data.BrushKind
import com.subspace.stickercreator.data.BrushStroke
import com.subspace.stickercreator.data.EditorDoc
import com.subspace.stickercreator.data.RetouchOp
import com.subspace.stickercreator.data.RetouchTool
import com.subspace.stickercreator.data.InkMode
import com.subspace.stickercreator.data.InkOp
import com.subspace.stickercreator.data.SelectMode
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.data.SelectionOp
import com.subspace.stickercreator.data.ToolPrefs
import com.subspace.stickercreator.data.ToolSnapshot
import com.subspace.stickercreator.ui.common.CompactSlider
import com.subspace.stickercreator.ui.common.CompactToggle
import com.subspace.stickercreator.ui.common.SectionDivider
import com.subspace.stickercreator.ui.common.Tracks
import kotlin.math.abs
import kotlin.math.max

/** Selection tool configuration (UI state; saved per project via [snapshot] / [load]). */
internal class ToolState(tool: SelectTool = SelectTool.LASSO, radius: Float = 0.015f) {
    var tool by mutableStateOf(tool)
    var mode by mutableStateOf(SelectMode.ADD)
    var brush by mutableStateOf(BrushKind.PAINT)
    var radius by mutableFloatStateOf(radius)
    var smart by mutableStateOf(true)
    /** Refine brush: optimized for lines (mask the line, repair its edge). */
    var lines by mutableStateOf(false)
    /** Outline cleanup: also the edges of holes inside the selection. */
    var inner by mutableStateOf(false)
    /** Remembered sensitivity / gap closing per tool key ([SelectionOp.toolKey]). */
    val tolerance = mutableStateMapOf<String, Float>()
    val gap = mutableStateMapOf<String, Float>()
    /** In-progress lasso / brush stroke, normalized image coordinates. */
    val stroke: SnapshotStateList<Offset> = mutableStateListOf()
    /** Polygon vertices placed so far, normalized. */
    val polygon: SnapshotStateList<Offset> = mutableStateListOf()

    val key: String get() = SelectionOp.toolKey(tool, brush)

    /** Whether the current tool uses ink detection (and so has a sensitivity). */
    val isAdjustable: Boolean
        get() = when (tool) {
            SelectTool.AUTO, SelectTool.CLEANUP -> true
            SelectTool.LASSO, SelectTool.POLYGON -> smart
            SelectTool.BRUSH -> brush != BrushKind.PAINT
        }

    fun op(points: List<Offset>, tool: SelectTool = this.tool): SelectionOp {
        val k = SelectionOp.toolKey(tool, brush)
        return SelectionOp(
            tool = tool, mode = mode,
            points = compactPoints(points, if (tool == SelectTool.BRUSH) (radius * 0.12f).coerceIn(1.5e-4f, 2e-3f) else 2.5e-4f, tool == SelectTool.POLYGON),
            smart = smart, brush = brush, radius = radius,
            lines = tool == SelectTool.BRUSH && brush == BrushKind.REFINE && lines,
            tolerance = tolerance[k], gapClose = gap[k],
        )
    }

    fun load(s: ToolSnapshot) {
        tool = s.tool; mode = s.mode; brush = s.brush; radius = s.radius; smart = s.smart; lines = s.refineLines; inner = s.cleanupInner
        tolerance.clear(); tolerance.putAll(s.tolerance)
        gap.clear(); gap.putAll(s.gap)
    }

    fun snapshot() = ToolSnapshot(tool, mode, brush, radius, smart, lines, tolerance.toMap(), gap.toMap(), inner)
}

/**
 * Stroke points as stored in the document: points that do not change the shape by more than
 * [tolerance] (normalized units) are dropped (Ramer-Douglas-Peucker), coordinates rounded to
 * 5 decimals (far below a pixel). Keeps saved projects and the undo history small.
 * [keepAll]: polygon corners, only rounded.
 */
internal fun compactPoints(points: List<Offset>, tolerance: Float, keepAll: Boolean = false): List<Float> {
    val kept = if (keepAll || points.size < 3) points else {
        val keep = BooleanArray(points.size)
        keep[0] = true; keep[points.size - 1] = true
        val stack = ArrayDeque<Pair<Int, Int>>()
        stack.addLast(0 to points.size - 1)
        while (stack.isNotEmpty()) {
            val (a, b) = stack.removeLast()
            if (b - a < 2) continue
            val pa = points[a]; val pb = points[b]
            val dx = pb.x - pa.x; val dy = pb.y - pa.y
            val len = kotlin.math.sqrt(dx * dx + dy * dy)
            var worst = -1; var worstD = tolerance
            for (i in a + 1 until b) {
                val p = points[i]
                val d = if (len < 1e-9f) (p - pa).getDistance() else abs((p.x - pa.x) * dy - (p.y - pa.y) * dx) / len
                if (d > worstD) { worstD = d; worst = i }
            }
            if (worst >= 0) {
                keep[worst] = true
                stack.addLast(a to worst); stack.addLast(worst to b)
            }
        }
        points.filterIndexed { i, _ -> keep[i] }
    }
    fun r(v: Float) = Math.round(v * 1e5f) / 1e5f
    return kept.flatMap { listOf(r(it.x), r(it.y)) }
}

/** Every stroke of [doc] compacted ([compactPoints]); for documents saved before compaction. */
internal fun compactDoc(doc: EditorDoc): EditorDoc {
    fun pts(p: List<Float>) = p.chunked(2).filter { it.size == 2 }.map { Offset(it[0], it[1]) }
    fun tol(r: Float) = (r * 0.12f).coerceIn(1.5e-4f, 2e-3f)
    fun op(o: SelectionOp) = o.copy(
        points = compactPoints(pts(o.points), if (o.tool == SelectTool.BRUSH) tol(o.radius) else 2.5e-4f, o.tool == SelectTool.POLYGON),
        protect = o.protect.map { it.copy(points = compactPoints(pts(it.points), tol(it.radius))) },
    )
    return doc.copy(
        ops = doc.ops.map(::op),
        inkOps = doc.inkOps.map { it.copy(shape = op(it.shape)) },
        edgeOps = doc.edgeOps.map { it.copy(shape = op(it.shape)) },
        retouch = doc.retouch.map { it.copy(stroke = it.stroke.copy(points = compactPoints(pts(it.stroke.points), tol(it.stroke.radius)))) },
    )
}

/** Ink tab: local sensitivity painting (same shape tools as the selection). */
internal class InkPaintState {
    /** Paint tools open (instead of the ink settings). */
    var active by mutableStateOf(false)
    val tools = ToolState(SelectTool.BRUSH, 0.03f)
    var mode by mutableStateOf(InkMode.STRONGER)
    var strength by mutableFloatStateOf(0.5f)
    var softness by mutableFloatStateOf(0.6f)
    var show by mutableStateOf(true)

    fun load(p: ToolPrefs) {
        tools.load(p.ink); mode = p.inkMode; strength = p.inkStrength; softness = p.inkSoftness; show = p.inkShow
    }
}

/** Retouch tab: correction layer brushes. */
internal class RetouchState {
    /** Pointer tool: always the brush (radius = brush size). */
    val tools = ToolState(SelectTool.BRUSH, 0.02f)
    var tool by mutableStateOf(RetouchTool.REPAIR)
    var strength by mutableFloatStateOf(0.6f)
    var softness by mutableFloatStateOf(0.4f)
    var colorArgb by mutableIntStateOf(-1)
    var smart by mutableStateOf(true)
    /** Edge fix brush: paints the edge fix stronger / weaker / back to normal. */
    var edgeMode by mutableStateOf(InkMode.STRONGER)

    fun op(shape: SelectionOp) = RetouchOp(tool, BrushStroke(shape.points, shape.radius), strength, softness, colorArgb, smart)

    fun load(p: ToolPrefs) {
        tool = p.retouchTool; tools.radius = p.retouchRadius; strength = p.retouchStrength
        softness = p.retouchSoftness; colorArgb = p.retouchColor; smart = p.retouchSmart
        edgeMode = p.edgeMode
    }
}

/** Shows a brush-size circle in the middle of the preview for a moment after a size change. */
internal class BrushPreview {
    var radius by mutableStateOf<Float?>(null)
    var tick by mutableIntStateOf(0)
    fun show(r: Float) { radius = r; tick++ }
}

internal fun toolPrefsOf(select: ToolState, ink: InkPaintState, cleanup: ToolState, retouch: RetouchState) = ToolPrefs(
    select = select.snapshot(),
    ink = ink.tools.snapshot(),
    inkMode = ink.mode,
    inkStrength = ink.strength,
    inkSoftness = ink.softness,
    inkShow = ink.show,
    cleanupRadius = cleanup.radius,
    retouchTool = retouch.tool,
    retouchRadius = retouch.tools.radius,
    retouchStrength = retouch.strength,
    retouchSoftness = retouch.softness,
    retouchColor = retouch.colorArgb,
    retouchSmart = retouch.smart,
    edgeMode = retouch.edgeMode,
)

/** Correction layer: repair specks, sharpen, blur, paint, erase retouching. */
@Composable
internal fun RetouchPanel(
    ui: EditorViewModel.Ui,
    rt: RetouchState,
    vm: EditorViewModel,
    brushPreview: BrushPreview,
    colorRow: @Composable () -> Unit,
    edgeSettings: @Composable () -> Unit,
) {
    val edges = rt.tool == RetouchTool.EDGES
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        RetouchTool.entries.forEach { t -> ToolButton(t.icon, t.label, rt.tool == t, t.color) { rt.tool = t } }
        Spacer(Modifier.weight(1f).widthIn(min = 2.dp))
        if (edges) ResetSelectionButton(ui.doc.edgeOps.size, vm::clearEdgeOps)
        else ResetSelectionButton(ui.doc.retouch.size, vm::clearRetouch)
    }
    SectionDivider()
    if (edges) {
        EdgeBrush(rt, brushPreview)
        SectionDivider()
        edgeSettings()
        return
    }
    CompactSlider(
        "Brush size", rt.tools.radius * 100f, 0.3f..10f, 2f,
        { rt.tools.radius = it / 100f; brushPreview.show(rt.tools.radius) }, {}, "%.1f",
        icon = Icons.Filled.LineWeight, track = Tracks.Width,
    )
    val strengthLabel = when (rt.tool) {
        RetouchTool.REPAIR -> "Sensitivity"
        RetouchTool.PAINT, RetouchTool.ERASE -> "Opacity"
        else -> "Strength"
    }
    CompactSlider(strengthLabel, rt.strength, 0.05f..1f, 0.6f, { rt.strength = it }, {}, icon = Icons.Filled.Tonality, track = Tracks.Threshold)
    if (!(rt.tool == RetouchTool.REPAIR && rt.smart)) {
        CompactSlider("Softness", rt.softness, 0f..1f, 0.4f, { rt.softness = it }, {}, icon = Icons.Filled.BlurOn, track = Tracks.Softness)
    }
    when (rt.tool) {
        RetouchTool.REPAIR -> CompactToggle("Smart: only specks inside the brush (keeps lines)", rt.smart) { rt.smart = it }
        RetouchTool.PAINT -> colorRow()
        else -> Unit
    }
    Text(
        when (rt.tool) {
            RetouchTool.REPAIR -> if (rt.smart) "Repair: paint over specks, dust or smudges – marks completely inside the brush are " +
                "rebuilt from their surroundings, lines crossing the brush stay. Higher sensitivity also catches faint marks."
            else "Repair (whole area): everything under the brush is rebuilt from its surroundings."
            RetouchTool.EDGES -> ""
            RetouchTool.SHARPEN -> "Sharpen: crisper edges where you paint (e.g. blurry lines)."
            RetouchTool.BLUR -> "Blur: softens grain, streaks or noise where you paint."
            RetouchTool.PAINT -> "Brush: paints the color (eyedropper: pick the paper color to cover marks)."
            RetouchTool.ERASE -> "Erase: removes the retouching under the brush (back to the image without corrections)."
        } + " Applies to colors and ink / line art. Tap the open tab to switch all retouching off / on; two fingers zoom.",
        fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

/** Edge fix brush: mode (stronger / weaker / reset), size, strength, softness. */
@Composable
private fun EdgeBrush(rt: RetouchState, brushPreview: BrushPreview) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        InkMode.entries.forEach { m -> ToolButton(m.icon, m.label, rt.edgeMode == m, m.color) { rt.edgeMode = m } }
        Spacer(Modifier.width(8.dp))
        Text(
            when (rt.edgeMode) {
                InkMode.STRONGER -> "Paint: wider, stronger edge fix there."
                InkMode.WEAKER -> "Paint: narrower, weaker edge fix there."
                InkMode.RESET -> "Paint: back to the normal edge fix."
            },
            Modifier.weight(1f), fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    CompactSlider(
        "Brush size", rt.tools.radius * 100f, 0.3f..10f, 2f,
        { rt.tools.radius = it / 100f; brushPreview.show(rt.tools.radius) }, {}, "%.1f",
        icon = Icons.Filled.LineWeight, track = Tracks.Width,
    )
    CompactSlider("Strength", rt.strength, 0.05f..1f, 0.6f, { rt.strength = it }, {}, icon = Icons.Filled.Tonality, track = Tracks.Threshold)
    CompactSlider("Softness", rt.softness, 0f..1f, 0.4f, { rt.softness = it }, {}, icon = Icons.Filled.BlurOn, track = Tracks.Softness)
}

internal val RetouchTool.icon: ImageVector
    get() = when (this) {
        RetouchTool.REPAIR -> Icons.Filled.Healing
        RetouchTool.EDGES -> Icons.Filled.BorderStyle
        RetouchTool.SHARPEN -> Icons.Filled.CenterFocusStrong
        RetouchTool.BLUR -> Icons.Filled.BlurOn
        RetouchTool.PAINT -> Icons.Filled.Brush
        RetouchTool.ERASE -> Icons.Filled.LayersClear
    }

/** Stroke color while painting with the tool. */
internal val RetouchTool.color: Color
    get() = when (this) {
        RetouchTool.REPAIR -> Color(0xFF00BFA5)
        RetouchTool.EDGES -> Color(0xFF00A844)
        RetouchTool.SHARPEN -> Color(0xFFFF9100)
        RetouchTool.BLUR -> Color(0xFF2979FF)
        RetouchTool.PAINT -> Color(0xFFD500F9)
        RetouchTool.ERASE -> Color(0xFF757575)
    }

/** Paint where lines should count as ink more (stronger) or less (weaker). */
@Composable
internal fun InkPaintPanel(ui: EditorViewModel.Ui, ink: InkPaintState, vm: EditorViewModel, brushPreview: BrushPreview) {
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
                for (k in listOf(BrushKind.PAINT, BrushKind.ELEMENT, BrushKind.REFINE)) {
                    val label = when (k) {
                        BrushKind.ELEMENT -> "Lines"
                        BrushKind.REFINE -> "Refine"
                        else -> "Soft"
                    }
                    ToolButton(k.icon, label, tools.brush == k) { tools.brush = k }
                }
            }
            if (tools.brush == BrushKind.REFINE) RefineLinesToggle(tools)
            CompactSlider(
                "Brush size", tools.radius * 100f, 0.3f..10f, 3f,
                { tools.radius = it / 100f; brushPreview.show(tools.radius) }, {}, "%.1f",
                icon = Icons.Filled.LineWeight, track = Tracks.Width,
            )
        }
        SelectTool.LASSO, SelectTool.POLYGON -> {
            CompactToggle("Smart: only the drawing inside", tools.smart) { tools.smart = it }
            if (tools.tool == SelectTool.POLYGON && tools.polygon.isNotEmpty()) {
                PolygonButtons(tools) { vm.addInkOp(InkOp(tools.op(tools.polygon.toList()), ink.mode, ink.strength, ink.softness)) }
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
            SelectTool.BRUSH -> when (tools.brush) {
                BrushKind.ELEMENT -> " Lines: whole strokes touched by the brush."
                BrushKind.REFINE -> if (tools.lines) " Refine (lines): paint along the line over bumps and specks – the line is found by its contrast and smoothed along its direction; bumps and specks become paper, the line ink. Stronger and Weaker do the same here (Reset undoes it)."
                else " Refine: exactly under the brush, hard edge (softness not used) – for fine corrections; zoom in with two fingers."
                else -> " Soft brush; two fingers pan and zoom."
            }
            else -> ""
        },
        fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    CompactToggle("Show painted areas", ink.show) { ink.show = it }
}

@Composable
private fun PolygonButtons(tools: ToolState, onClose: () -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = {
                if (tools.polygon.size >= 3) onClose()
                tools.polygon.clear()
            },
            enabled = tools.polygon.size >= 3, modifier = Modifier.height(34.dp),
        ) { Text("Close shape", fontSize = 12.sp) }
        TextButton(onClick = { tools.polygon.clear() }, modifier = Modifier.height(34.dp)) { Text("Cancel", fontSize = 12.sp) }
    }
}

@Composable
internal fun SelectPanel(ui: EditorViewModel.Ui, tools: ToolState, vm: EditorViewModel, brushPreview: BrushPreview) {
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
            if (tools.brush == BrushKind.REFINE) RefineLinesToggle(tools)
            CompactSlider(
                "Brush size", tools.radius * 100f, 0.3f..8f, 1.5f,
                { tools.radius = it / 100f; brushPreview.show(tools.radius) }, {}, "%.1f",
                icon = Icons.Filled.LineWeight, track = Tracks.Width,
            )
        }
        SelectTool.LASSO, SelectTool.POLYGON -> {
            CompactToggle("Smart: keep only the drawing inside", tools.smart) { tools.smart = it }
            if (tools.tool == SelectTool.POLYGON && tools.polygon.isNotEmpty()) {
                PolygonButtons(tools) { vm.addOp(tools.op(tools.polygon.toList())) }
            }
        }
        SelectTool.AUTO, SelectTool.CLEANUP -> Unit
    }
    Text(
        when (tools.tool) {
            SelectTool.AUTO -> "Tap a drawing to select it (outline + inside). A + marks the tap."
            SelectTool.CLEANUP -> ""
            SelectTool.LASSO -> "Draw a loop around the area. Two fingers pan and zoom."
            SelectTool.POLYGON -> "Tap corners; tap the first corner again to close."
            SelectTool.BRUSH -> when (tools.brush) {
                BrushKind.PAINT -> "Paint the selection directly."
                BrushKind.ELEMENT -> "Brush over lines, dots or strokes to add/remove them whole."
                BrushKind.PAPER -> "Brush over white areas: enclosed paper is toggled whole, ink stays untouched."
                BrushKind.REFINE -> if (tools.lines) "Lines: paint along the outline over bumps and specks – the line is found by its contrast and smoothed along its direction; bumps and specks are removed, small dents filled, the inside is not touched. Works the same in Add and Remove."
                else "Fine-tune edges: only paper under the brush changes, pixel by pixel; reaches narrow corners."
                BrushKind.CLEANUP -> "Brush along the outline: color splats and paper gaps outside the black outline are removed there. Only removes; mode is ignored."
            }
        },
        fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 2.dp),
    )
    SensitivityPanel(ui, tools, vm)
    SectionDivider()
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = { vm.startCleanup(tools.tolerance[CLEANUP_KEY], tools.gap[CLEANUP_KEY], tools.inner) },
            modifier = Modifier.height(34.dp),
        ) {
            Icon(Icons.Filled.CleaningServices, null, Modifier.size(16.dp))
            Text(" Outline cleanup", fontSize = 12.sp)
        }
        Text(
            "For art with black outlines: shows what it removes (color splats outside the outline, narrow paper gaps) before applying.",
            fontSize = 10.sp, lineHeight = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
        )
    }
    SectionDivider()
    CompactToggle("Start from automatic cutout", s.cutout) { v -> vm.edit { it.copy(settings = it.settings.copy(cutout = v)) } }
}

internal const val CLEANUP_KEY = "cleanup"

/** Refine brush option: optimize for lines. */
@Composable
private fun RefineLinesToggle(tools: ToolState) {
    CompactToggle("Optimize for lines (remove specks, smooth the line)", tools.lines) { tools.lines = it }
}

/**
 * Sensitivity of the current tool (remembered per tool in the project and used by its next
 * steps); when the most recent step was made with the same tool, it is adjusted too. When the
 * current tool has no sensitivity, the most recent step's is shown instead.
 */
@Composable
private fun SensitivityPanel(ui: EditorViewModel.Ui, tools: ToolState, vm: EditorViewModel) {
    val s = ui.doc.settings
    val last = ui.doc.ops.lastOrNull()?.takeIf { it.isAdjustable }
    val key = when {
        tools.isAdjustable -> tools.key
        last != null -> last.toolKey
        else -> return
    }
    val lastMatches = last != null && last.toolKey == key
    val name = toolKeyLabel(key)
    val isCleanup = key == CLEANUP_KEY || key == "brush:" + BrushKind.CLEANUP.name
    val defGap = if (isCleanup) max(s.gapClose, 0.45f) else s.gapClose
    val tol = if (lastMatches) last!!.effectiveTolerance(s.paperTolerance) else tools.tolerance[key] ?: s.paperTolerance
    val gap = if (lastMatches) last!!.effectiveGapClose(s.gapClose) else tools.gap[key] ?: defGap
    Surface(
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f),
        shape = RoundedCornerShape(8.dp),
        modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
    ) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 2.dp)) {
            Text(
                "Sensitivity · $name" + if (lastMatches) " (also the last step)" else " (next steps)",
                fontSize = 11.sp, fontWeight = FontWeight.Medium,
            )
            SensitivitySliders(
                tol, gap, s.paperTolerance, defGap,
                onTolerance = { t ->
                    if (t == null) tools.tolerance.remove(key) else tools.tolerance[key] = t
                    if (lastMatches) vm.adjustLastOp { it.copy(tolerance = t) }
                },
                onGap = { g ->
                    if (g == null) tools.gap.remove(key) else tools.gap[key] = g
                    if (lastMatches) vm.adjustLastOp { it.copy(gapClose = g) }
                },
                onCommit = vm::commit,
            )
        }
    }
}

/** Sensitivity (= 1 - tolerance) and gap closing; null values mean "the default". */
@Composable
internal fun SensitivitySliders(
    tolerance: Float,
    gap: Float,
    defTolerance: Float,
    defGap: Float,
    onTolerance: (Float?) -> Unit,
    onGap: (Float?) -> Unit,
    onCommit: () -> Unit,
) {
    val defSens = 1f - defTolerance
    CompactSlider(
        "Sensitivity", 1f - tolerance, 0f..1f, defSens,
        icon = Icons.Filled.Visibility, track = Tracks.Tolerance,
        onChange = { v -> onTolerance(if (abs(v - defSens) < 1e-3f) null else 1f - v) },
        onCommit = onCommit,
    )
    CompactSlider(
        "Close gaps", gap, 0f..1f, defGap,
        icon = Icons.Filled.Link, track = Tracks.Gaps,
        onChange = { v -> onGap(if (abs(v - defGap) < 1e-3f) null else v) },
        onCommit = onCommit,
    )
}

private fun toolKeyLabel(key: String): String = when {
    key == "tap" -> SelectTool.AUTO.label
    key == "lasso" -> SelectTool.LASSO.label
    key == "polygon" -> SelectTool.POLYGON.label
    key == CLEANUP_KEY -> SelectTool.CLEANUP.label
    key.startsWith("brush:") -> "Brush · " + (BrushKind.entries.firstOrNull { it.name == key.removePrefix("brush:") }?.label ?: "")
    else -> key
}

/** Bar in place of the render-mode buttons while an outline cleanup is reviewed. */
@Composable
internal fun CleanupBar(ui: EditorViewModel.Ui, vm: EditorViewModel, modifier: Modifier = Modifier) {
    val c = ui.cleanup ?: return
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedButton(onClick = vm::cancelCleanup, modifier = Modifier.weight(1f).height(34.dp)) {
            Icon(Icons.Filled.Close, null, Modifier.size(16.dp)); Text(" Cancel", fontSize = 12.sp, maxLines = 1)
        }
        OutlinedButton(
            onClick = { vm.adjustCleanup { it.copy(protect = emptyList()) } },
            enabled = c.protect.isNotEmpty(), modifier = Modifier.weight(1f).height(34.dp),
        ) {
            Icon(Icons.Filled.RestartAlt, null, Modifier.size(16.dp))
            Text(if (c.protect.isEmpty()) " Reset" else " Reset (${c.protect.size})", fontSize = 12.sp, maxLines = 1)
        }
        Button(onClick = vm::applyCleanup, modifier = Modifier.weight(1f).height(34.dp)) {
            Icon(Icons.Filled.Check, null, Modifier.size(16.dp)); Text(" Apply", fontSize = 12.sp, maxLines = 1)
        }
    }
}

/** Bottom panel while an outline cleanup is reviewed: a brush that keeps red areas. */
@Composable
internal fun CleanupPanel(ui: EditorViewModel.Ui, brush: ToolState, select: ToolState, vm: EditorViewModel, brushPreview: BrushPreview) {
    val c = ui.cleanup ?: return
    val s = ui.doc.settings
    Text("Outline cleanup", fontSize = 14.sp, fontWeight = FontWeight.Bold)
    Text(
        "Red = will be removed. Paint over red areas to keep them; Reset undoes the painting. " +
            "Two fingers pan and zoom.",
        fontSize = 11.sp, lineHeight = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    CompactSlider(
        "Brush size", brush.radius * 100f, 0.3f..10f, 2f,
        { brush.radius = it / 100f; brushPreview.show(brush.radius) }, {}, "%.1f",
        icon = Icons.Filled.Brush, track = Tracks.Width,
    )
    CompactToggle("Inner areas too (edges of holes inside the selection)", c.inner) { v ->
        select.inner = v
        vm.adjustCleanup { it.copy(inner = v) }
    }
    SectionDivider()
    val defGap = max(s.gapClose, 0.45f)
    SensitivitySliders(
        c.effectiveTolerance(s.paperTolerance), c.effectiveGapClose(s.gapClose), s.paperTolerance, defGap,
        onTolerance = { t ->
            if (t == null) select.tolerance.remove(CLEANUP_KEY) else select.tolerance[CLEANUP_KEY] = t
            vm.adjustCleanup { it.copy(tolerance = t) }
        },
        onGap = { g ->
            if (g == null) select.gap.remove(CLEANUP_KEY) else select.gap[CLEANUP_KEY] = g
            vm.adjustCleanup { it.copy(gapClose = g) }
        },
        onCommit = {},
    )
}

/** Red "reset selection edits" button (circling arrow), shows how many edits there are. */
@Composable
internal fun ResetSelectionButton(count: Int, onClick: () -> Unit) {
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
internal fun ToolButton(icon: ImageVector, label: String, selected: Boolean, tint: Color? = null, onClick: () -> Unit) {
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

internal val SelectMode.icon: ImageVector
    get() = when (this) {
        SelectMode.NEW -> Icons.Filled.CropFree
        SelectMode.ADD -> Icons.Filled.AddCircleOutline
        SelectMode.SUBTRACT -> Icons.Filled.RemoveCircleOutline
    }

internal val SelectMode.tint: Color
    get() = when (this) {
        SelectMode.NEW -> Color(0xFF2962FF)
        SelectMode.ADD -> Color(0xFF00A844)
        SelectMode.SUBTRACT -> Color(0xFFE0102E)
    }

internal val InkMode.icon: ImageVector
    get() = when (this) {
        InkMode.STRONGER -> Icons.Filled.AddCircleOutline
        InkMode.WEAKER -> Icons.Filled.RemoveCircleOutline
        InkMode.RESET -> Icons.Filled.LayersClear
    }

internal val InkMode.color: Color
    get() = when (this) {
        InkMode.STRONGER -> Color(0xFF00A844)
        InkMode.WEAKER -> Color(0xFFD81B9A)
        InkMode.RESET -> Color(0xFF757575)
    }

internal val SelectTool.icon: ImageVector
    get() = when (this) {
        SelectTool.AUTO -> Icons.Filled.TouchApp
        SelectTool.LASSO -> Icons.Filled.Gesture
        SelectTool.POLYGON -> Icons.Filled.Polyline
        SelectTool.BRUSH -> Icons.Filled.Brush
        SelectTool.CLEANUP -> Icons.Filled.CleaningServices
    }

internal val BrushKind.icon: ImageVector
    get() = when (this) {
        BrushKind.PAINT -> Icons.Filled.FormatPaint
        BrushKind.ELEMENT -> Icons.Filled.Category
        BrushKind.PAPER -> Icons.Filled.CropSquare
        BrushKind.REFINE -> Icons.Filled.AutoFixNormal
        BrushKind.CLEANUP -> Icons.Filled.CleaningServices
    }

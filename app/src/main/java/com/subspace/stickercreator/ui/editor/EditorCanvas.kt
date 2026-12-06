package com.subspace.stickercreator.ui.editor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material.icons.filled.Deselect
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.VerticalSplit
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilledTonalIconToggleButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import com.subspace.stickercreator.data.CompareMode
import com.subspace.stickercreator.data.PreviewBackground
import com.subspace.stickercreator.data.SelectMode
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.data.SelectionOp
import com.subspace.stickercreator.ui.common.AppIcons
import com.subspace.stickercreator.ui.common.CompareHandle
import com.subspace.stickercreator.ui.common.CompareState
import com.subspace.stickercreator.ui.common.ZoomState
import com.subspace.stickercreator.ui.common.drawCompare
import com.subspace.stickercreator.ui.common.drawPreviewBackground
import com.subspace.stickercreator.ui.common.fitRectRotated
import com.subspace.stickercreator.ui.common.rotateAround
import com.subspace.stickercreator.ui.common.viewTransform
import com.subspace.stickercreator.ui.common.fromNormalized
import com.subspace.stickercreator.ui.common.stripePhase
import com.subspace.stickercreator.ui.common.toNormalized
import com.subspace.stickercreator.ui.common.zoomAndTools
import kotlin.math.atan2
import kotlin.math.min
import kotlin.math.roundToInt

/** Preview with background, zoom/pan, compare views and the selection tools. */
@Composable
internal fun EditorCanvas(
    ui: EditorViewModel.Ui,
    zoom: ZoomState,
    tools: ToolState,
    toolActive: Boolean,
    /** null = no background (plain canvas color). */
    background: PreviewBackground?,
    customBackground: Color,
    compare: CompareMode,
    strokeColor: Color? = null,
    showTapMarker: Boolean = true,
    showOutline: Boolean = false,
    /** Dotted outline around the last adjustable brush step's area. */
    showStepOutline: Boolean = false,
    brushPreview: BrushPreview? = null,
    /** Eyedropper: a tap reports the normalized position instead of using the tools. */
    onPick: ((Offset) -> Unit)? = null,
    /** View rotation in degrees (clockwise): the image is shown rotated, touches are mapped back. */
    rotation: Float = 0f,
    /** View mirroring (left-right / top-bottom, before [rotation]); touches are mapped back. */
    flipH: Boolean = false,
    flipV: Boolean = false,
    /**
     * Rotate mode: one finger turns the image around its center instead of using the tools;
     * reports the new angle (unwrapped, degrees) and whether the gesture ended.
     */
    onRotate: ((deg: Float, final: Boolean) -> Unit)? = null,
    /** Cutout tab: the elements' dotted outlines (the selected one marching). */
    elements: List<ElementOverlay> = emptyList(),
    onOp: (SelectionOp) -> Unit,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val image = remember(ui.preview) { ui.preview?.asImageBitmap() }
    val originalImage = remember(ui.original) { ui.original?.asImageBitmap() }
    val compareState = remember { CompareState() }
    val density = LocalDensity.current.density
    val phase by stripePhase(background == PreviewBackground.STRIPES)
    val antsPhase by antsPhase(
        (showOutline && ui.outline.isNotEmpty()) || (showStepOutline && ui.stepOutline.isNotEmpty()) || elements.any { it.selected },
    )
    val textMeasurer = rememberTextMeasurer()
    val elementPaths = remember(elements, ui.imageW, ui.imageH) { elements.map { outlinePath(it.outline, ui.imageW, ui.imageH) } }
    val closeRadiusPx = 28f * density
    val modeColor = strokeColor ?: when (tools.mode) {
        SelectMode.NEW -> Color(0xFF2962FF)
        SelectMode.ADD -> Color(0xFF00C853)
        SelectMode.SUBTRACT -> Color(0xFFFF1744)
    }
    val outlinePath = remember(ui.outline, ui.imageW, ui.imageH) { outlinePath(ui.outline, ui.imageW, ui.imageH) }
    val stepPath = remember(ui.stepOutline, ui.imageW, ui.imageH) { outlinePath(ui.stepOutline, ui.imageW, ui.imageH) }

    // Side by side: two panels (left/right, or top/bottom when that shows the image larger);
    // zoom and tools work in panel coordinates, a touch in either panel maps to the same spot.
    val side = compare == CompareMode.SIDE_BY_SIDE && originalImage != null
    val horizontal = side && ui.imageW > 0 && size.width > 0 &&
        min(size.width / 2f / ui.imageW, size.height.toFloat() / ui.imageH) >=
        min(size.width.toFloat() / ui.imageW, size.height / 2f / ui.imageH)
    val area = when {
        !side -> size
        horizontal -> IntSize(size.width / 2, size.height)
        else -> IntSize(size.width, size.height / 2)
    }
    val second = when {
        !side -> Offset.Zero
        horizontal -> Offset(area.width.toFloat(), 0f)
        else -> Offset(0f, area.height.toFloat())
    }
    fun display(): Rect = zoom.display(fitRectRotated(area, ui.imageW, ui.imageH, rotation))
    // panel position -> the same spot in the unrotated, unmirrored image's frame (what the tools work in)
    fun unrotate(p: Offset): Offset {
        val c = display().center
        val q = rotateAround(p, c, -rotation)
        return Offset(if (flipH) 2 * c.x - q.x else q.x, if (flipV) 2 * c.y - q.y else q.y)
    }
    val rotDrag = remember { RotateDrag() }
    val toPanel: (Offset) -> Offset = { p ->
        when {
            !side -> p
            horizontal -> if (p.x >= area.width) p - second else p
            else -> if (p.y >= area.height) p - second else p
        }
    }
    val brushing = tools.tool == SelectTool.LASSO || tools.tool == SelectTool.BRUSH

    Box(Modifier.fillMaxSize().clipToBounds()) {
        Canvas(
            Modifier.fillMaxSize().clipToBounds()
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .onSizeChanged { size = it }
                .zoomAndTools(
                    zoom = zoom,
                    toolActive = (toolActive || onPick != null || onRotate != null) && ui.imageW > 0,
                    mapPosition = toPanel,
                    onStart = { sp ->
                        if (onRotate != null && onPick == null) {
                            rotDrag.start(sp, display().center, rotation)
                            return@zoomAndTools
                        }
                        val p = unrotate(sp)
                        if (onPick == null && brushing) {
                            tools.stroke.clear()
                            tools.stroke += display().toNormalized(p)
                        }
                    },
                    onMove = { sp ->
                        if (onRotate != null && onPick == null) {
                            onRotate(rotDrag.move(sp), false)
                            return@zoomAndTools
                        }
                        val p = unrotate(sp)
                        if (onPick == null && brushing) {
                            val d = display()
                            val last = tools.stroke.lastOrNull()
                            if (last == null || (d.fromNormalized(last) - p).getDistance() > 3f) tools.stroke += d.toNormalized(p)
                        }
                    },
                    onEnd = { isTap, sat ->
                        if (onRotate != null && onPick == null) {
                            onRotate(if (isTap) rotDrag.startAngle else rotDrag.move(sat), true)
                            return@zoomAndTools
                        }
                        val at = unrotate(sat)
                        val d = display()
                        val n = d.toNormalized(at)
                        if (onPick != null) {
                            onPick(n)
                            return@zoomAndTools
                        }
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
                    // rotate mode: twisting two fingers turns the image too (zoom / pan stay)
                    onMultiRotate = if (onRotate != null && onPick == null) { d -> onRotate(rotDrag.turn(d), false) } else null,
                    onMultiEnd = { if (onRotate != null && onPick == null) onRotate(rotDrag.current, true) },
                    onCancel = {
                        tools.stroke.clear()
                        if (onRotate != null && onPick == null) onRotate(rotDrag.current, true)
                    },
                ),
        ) {
            if (image == null || ui.imageW == 0) return@Canvas
            val d = display()
            val drawAfter: DrawScope.() -> Unit = {
                if (background != null && !ui.maskView && ui.cleanup == null) drawPreviewBackground(d, background, phase, customBackground)
                drawImageIn(image, d)
            }
            val overlays: DrawScope.() -> Unit = {
                if (showOutline) drawOutline(outlinePath, d, ui.imageW, antsPhase, Color.Black)
                if (showStepOutline) drawOutline(stepPath, d, ui.imageW, antsPhase, modeColor)
                elements.forEachIndexed { i, e ->
                    val path = elementPaths.getOrNull(i) ?: return@forEachIndexed
                    drawOutline(path, d, ui.imageW, if (e.selected) antsPhase else 0f, e.color, width = if (e.selected) 2.6f else 1.6f)
                    val b = e.bounds ?: return@forEachIndexed
                    e.rotation?.let { r -> drawUpArrow(d, b, r, flipH, flipV, e.color) }
                    val label = textMeasurer.measure(
                        e.label,
                        TextStyle(color = Color.White, fontSize = 11.sp, fontWeight = if (e.selected) FontWeight.Bold else FontWeight.Normal),
                    )
                    val at = d.fromNormalized(Offset(b[0], b[1]))
                    val pad = 3f * density
                    val top = Offset(at.x, at.y - label.size.height - 2 * pad - 2f * density)
                    drawRoundRect(
                        e.color.copy(alpha = if (e.selected) 0.95f else 0.75f), top,
                        androidx.compose.ui.geometry.Size(label.size.width + 2 * pad, label.size.height + 2 * pad),
                        androidx.compose.ui.geometry.CornerRadius(4f * density),
                    )
                    drawText(label, topLeft = top + Offset(pad, pad))
                }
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
                brushPreview?.radius?.let { r ->
                    val px = r * min(ui.imageW, ui.imageH) * (d.width / ui.imageW)
                    // the panel's center, in the (rotated / mirrored) drawing's frame
                    val c = unrotate(Offset(area.width / 2f, area.height / 2f))
                    drawCircle(modeColor.copy(alpha = 0.25f), px, c)
                    drawCircle(Color.Black.copy(alpha = 0.6f), px, c, style = Stroke(3f * density))
                    drawCircle(Color.White, px, c, style = Stroke(1.5f * density))
                }
            }
            val orig = originalImage
            if (side && orig != null) {
                clipRect(0f, 0f, area.width.toFloat(), area.height.toFloat()) {
                    viewTransform(rotation, flipH, flipV, d.center) {
                        drawImageIn(orig, d)
                        overlays()
                    }
                }
                translate(second.x, second.y) {
                    clipRect(0f, 0f, area.width.toFloat(), area.height.toFloat()) {
                        viewTransform(rotation, flipH, flipV, d.center) {
                            drawAfter()
                            overlays()
                        }
                    }
                }
                val a = if (horizontal) Offset(second.x, 0f) else Offset(0f, second.y)
                val b = if (horizontal) Offset(second.x, size.height.toFloat()) else Offset(size.width.toFloat(), second.y)
                drawLine(Color.Black.copy(alpha = 0.5f), a, b, 3f * density)
                drawLine(Color.White, a, b, 1.5f * density)
            } else {
                if (compare == CompareMode.SPLIT && orig != null) {
                    drawCompare(compareState, d, orig, drawAfter, rotation, flipH, flipV)
                    viewTransform(rotation, flipH, flipV, d.center) { overlays() }
                } else {
                    viewTransform(rotation, flipH, flipV, d.center) {
                        drawAfter()
                        overlays()
                    }
                }
            }
        }
        if (compare == CompareMode.SPLIT && originalImage != null && ui.imageW > 0 && size.width > 0) {
            CompareHandle(compareState, size.width, { display() })
        }
        if (side) {
            val dens = LocalDensity.current
            PanelLabel("Before", Modifier.align(Alignment.TopStart).padding(start = 8.dp, top = 44.dp))
            PanelLabel(
                "After",
                Modifier.align(Alignment.TopStart)
                    .offset { IntOffset(second.x.roundToInt() + with(dens) { 8.dp.roundToPx() }, second.y.roundToInt() + with(dens) { (if (horizontal) 44.dp else 8.dp).roundToPx() }) },
            )
        }
    }
}

@Composable
private fun PanelLabel(text: String, modifier: Modifier) {
    Text(
        text, color = Color.White, fontSize = 11.sp,
        modifier = modifier.background(Color.Black.copy(alpha = 0.5f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp),
    )
}

/** One-finger rotation: the finger's angle around the image center, unwrapped across ±180°. */
private class RotateDrag {
    private var center = Offset.Zero
    private var lastFinger = 0f
    var startAngle = 0f
        private set
    var current = 0f
        private set

    private fun angleOf(p: Offset) = Math.toDegrees(atan2((p.y - center.y).toDouble(), (p.x - center.x).toDouble())).toFloat()

    fun start(p: Offset, c: Offset, rotation: Float) {
        center = c
        lastFinger = angleOf(p)
        startAngle = rotation
        current = rotation
    }

    /** Two-finger twist by [deg]: continues from the current (unsnapped) angle. */
    fun turn(deg: Float): Float {
        current += deg
        return current
    }

    fun move(p: Offset): Float {
        // too close to the center: the angle jumps around, ignore
        if ((p - center).getDistance() < 24f) return current
        val a = angleOf(p)
        var d = a - lastFinger
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        lastFinger = a
        current += d
        return current
    }
}

private fun DrawScope.drawImageIn(img: ImageBitmap, d: Rect) = drawImage(
    img,
    dstOffset = IntOffset(d.left.toInt(), d.top.toInt()),
    dstSize = IntSize(d.width.toInt(), d.height.toInt()),
)

@Composable
private fun antsPhase(active: Boolean) =
    if (!active) remember { mutableStateOf(0f) }
    else rememberInfiniteTransition(label = "ants").animateFloat(
        0f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Restart), label = "antsPhase",
    )

/** One element's outline on the canvas: [bounds] left, top, right, bottom (normalized) place its [label]. */
internal data class ElementOverlay(
    val outline: List<FloatArray>,
    val bounds: FloatArray?,
    val color: Color,
    val label: String,
    val selected: Boolean,
    /** Its own rotation (Up arrow), drawn as an arrow from its center; null = none. */
    val rotation: Float? = null,
)

/** Selection outline polygons as one path in image pixels. */
private fun outlinePath(polys: List<FloatArray>, w: Int, h: Int): Path = Path().apply {
    for (p in polys) {
        if (p.size < 6) continue
        moveTo(p[0] * w, p[1] * h)
        var i = 2
        while (i + 1 < p.size) { lineTo(p[i] * w, p[i + 1] * h); i += 2 }
        close()
    }
}

/**
 * Arrow from the element's center pointing where "up" will be after its [rotation] (degrees,
 * clockwise, applied after the mirroring): in the photo's frame, fixed length relative to the element.
 */
private fun DrawScope.drawUpArrow(d: Rect, b: FloatArray, rotation: Float, flipH: Boolean, flipV: Boolean, color: Color) {
    val c = d.fromNormalized(Offset((b[0] + b[2]) / 2, (b[1] + b[3]) / 2))
    val a = Math.toRadians((-90f - rotation).toDouble())
    var vx = kotlin.math.cos(a).toFloat()
    var vy = kotlin.math.sin(a).toFloat()
    if (flipH) vx = -vx
    if (flipV) vy = -vy
    val ext = kotlin.math.max((b[2] - b[0]) * d.width, (b[3] - b[1]) * d.height)
    val len = (ext * 0.4f).coerceIn(28f * density, 160f * density)
    val tip = c + Offset(vx, vy) * len
    val head = 12f * density
    // the two barbs: the direction turned back by ±150°
    fun barb(sign: Float): Offset {
        val t = Math.toRadians(150.0 * sign)
        val bx = (vx * kotlin.math.cos(t) - vy * kotlin.math.sin(t)).toFloat()
        val by = (vx * kotlin.math.sin(t) + vy * kotlin.math.cos(t)).toFloat()
        return tip + Offset(bx, by) * head
    }
    for ((col, w) in listOf(Color.White to 6f * density, color to 3f * density)) {
        drawLine(col, c, tip, w, StrokeCap.Round)
        drawLine(col, tip, barb(1f), w, StrokeCap.Round)
        drawLine(col, tip, barb(-1f), w, StrokeCap.Round)
    }
    drawCircle(Color.White, 5f * density, c)
    drawCircle(color, 3f * density, c)
}

/** Marching ants: white line with a moving black dash, constant width on screen. */
private fun DrawScope.drawOutline(path: Path, d: Rect, imgW: Int, phase: Float, dashColor: Color, width: Float = 1.6f) {
    if (imgW <= 0 || path.isEmpty) return
    val sc = d.width / imgW
    val w = width * density / sc
    val dash = 5f * density / sc
    withTransform({
        translate(d.left, d.top)
        scale(sc, sc, pivot = Offset.Zero)
    }) {
        drawPath(path, Color.White, style = Stroke(w))
        drawPath(path, dashColor, style = Stroke(w, pathEffect = PathEffect.dashPathEffect(floatArrayOf(dash, dash), -phase * 2 * dash)))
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
            // brush outline at the finger
            val tip = d.fromNormalized(tools.stroke.last())
            drawCircle(Color.Black.copy(alpha = 0.6f), widthPx / 2, tip, style = Stroke(2.5f * density))
            drawCircle(Color.White, widthPx / 2, tip, style = Stroke(1.2f * density))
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

/** Which page the view-settings sheet opens on. */
internal enum class ViewSheetTab(val label: String) { OVERLAYS("Overlays"), COMPARE("Compare"), BACKGROUND("Background") }

/**
 * Top-right buttons: a tap switches the feature on / off, holding opens the view-settings sheet
 * where its variant is chosen (which overlays, split or side by side, which background).
 */
@Composable
internal fun CanvasButtons(
    zoom: ZoomState,
    overlaysOn: Boolean,
    onOverlays: (Boolean) -> Unit,
    compareOn: Boolean,
    sideBySide: Boolean,
    onCompare: (Boolean) -> Unit,
    backgroundOn: Boolean,
    onBackground: (Boolean) -> Unit,
    onHold: (ViewSheetTab) -> Unit,
    modifier: Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        if (zoom.isZoomed) {
            FilledTonalIconButton(onClick = zoom::reset, modifier = Modifier.size(36.dp)) {
                Icon(Icons.Filled.FitScreen, "Fit to screen", Modifier.size(20.dp))
            }
        }
        HoldIconButton(
            Icons.Filled.Deselect, "Overlays on / off (hold for options)", overlaysOn,
            onClick = { onOverlays(!overlaysOn) }, onLongClick = { onHold(ViewSheetTab.OVERLAYS) },
        )
        HoldIconButton(
            if (sideBySide) Icons.Filled.VerticalSplit else Icons.Filled.Compare,
            "Compare before / after on / off (hold for options)", compareOn,
            onClick = { onCompare(!compareOn) }, onLongClick = { onHold(ViewSheetTab.COMPARE) },
        )
        HoldIconButton(
            AppIcons.Checker, "Background on / off (hold for options)", backgroundOn,
            onClick = { onBackground(!backgroundOn) }, onLongClick = { onHold(ViewSheetTab.BACKGROUND) },
        )
    }
}

/** Round tonal icon button with a tap and a long-press action. */
@Composable
private fun HoldIconButton(icon: ImageVector, label: String, checked: Boolean, onClick: () -> Unit, onLongClick: () -> Unit) {
    val haptic = LocalHapticFeedback.current
    val bg = if (checked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.secondaryContainer
    val fg = if (checked) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSecondaryContainer
    Box(
        Modifier.size(36.dp).clip(CircleShape).background(bg)
            .combinedClickable(
                onClickLabel = label,
                onClick = onClick,
                onLongClick = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); onLongClick() },
            ),
        contentAlignment = Alignment.Center,
    ) { Icon(icon, label, Modifier.size(20.dp), tint = fg) }
}

/** 3 × 3 grid of preview backgrounds, and the custom color below it. */
@Composable
internal fun BackgroundGrid(
    selected: PreviewBackground,
    custom: Color,
    onSelect: (PreviewBackground) -> Unit,
    onEditCustom: () -> Unit,
) {
    Column(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Background", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        PreviewBackground.entries.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { b ->
                    val sel = b == selected
                    Canvas(
                        Modifier.size(48.dp).clip(RoundedCornerShape(8.dp))
                            .border(if (sel) 3.dp else 1.dp, if (sel) MaterialTheme.colorScheme.primary else Color.Gray, RoundedCornerShape(8.dp))
                            .clickable { onSelect(b) },
                    ) {
                        drawPreviewBackground(Rect(Offset.Zero, size), b, 0f, custom)
                    }
                }
            }
        }
        TextButton(onClick = onEditCustom, modifier = Modifier.width(156.dp)) {
            Box(Modifier.size(18.dp).background(custom, RoundedCornerShape(4.dp)).border(1.dp, Color.Gray, RoundedCornerShape(4.dp)))
            Icon(Icons.Filled.Edit, null, Modifier.padding(start = 6.dp).size(16.dp))
            Text(" Custom color", fontSize = 12.sp)
        }
    }
}

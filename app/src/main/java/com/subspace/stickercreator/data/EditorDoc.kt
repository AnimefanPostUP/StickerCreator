package com.subspace.stickercreator.data

import kotlinx.serialization.Serializable

/** How a selection tool combines its region with the current selection. */
@Serializable
enum class SelectMode(val label: String) { NEW("New"), ADD("Add"), SUBTRACT("Remove") }

@Serializable
enum class SelectTool(val label: String) {
    /** Tap an element: selects the whole drawing under the finger (outline + inside). */
    AUTO("Tap"),
    /** Freehand loop. */
    LASSO("Lasso"),
    /** Straight-line lasso: tap the corners. */
    POLYGON("Polygon"),
    /** Paint with a brush (see [BrushKind]). */
    BRUSH("Brush"),
    /**
     * "Outline cleanup" (a button, not a pointer tool): keeps only what black outlines enclose,
     * drops color splats outside them and narrow paper slivers between outline parts.
     */
    CLEANUP("Outline cleanup"),
    ;

    /** Shown as a pointer tool in the tool row. */
    val isPointerTool get() = this != CLEANUP
}

@Serializable
enum class BrushKind(val label: String) {
    /** Plain mask painting. */
    PAINT("Paint"),
    /** Adds/removes whole ink elements (lines, dots, strokes) touched by the brush. */
    ELEMENT("Elements"),
    /** Adds/removes only paper: enclosed white areas touched + paper under the brush. */
    PAPER("White space"),
    /** Paper pixels under the brush only, judged per pixel (works in narrow corners). */
    REFINE("Refine"),
    /** Local outline cleanup: removes splats / paper slivers outside the black outline under the brush. */
    CLEANUP("Cleanup"),
}

/** A brush stroke: normalized points (x0,y0,x1,y1...) and radius (fraction of the shorter side). */
@Serializable
data class BrushStroke(val points: List<Float>, val radius: Float)

/**
 * One selection step. Points are normalized (0..1) image coordinates, flattened x0,y0,x1,y1...,
 * so the same list re-renders at preview and at export resolution.
 */
@Serializable
data class SelectionOp(
    val tool: SelectTool,
    val mode: SelectMode,
    val points: List<Float>,
    /** Lasso/polygon: keep only the drawing inside the loop (paper is dropped). */
    val smart: Boolean = true,
    val brush: BrushKind = BrushKind.PAINT,
    /** Brush radius as a fraction of the shorter image side. */
    val radius: Float = 0.02f,
    /** Legacy (older saved docs): Refine brush with cleanup = the [BrushKind.CLEANUP] brush. */
    val cleanup: Boolean = false,
    /** This step's own "is it paper?" tolerance (0..1); null = the Cutout tab's value. */
    val tolerance: Float? = null,
    /** This step's own outline gap closing (0..1); null = the Cutout tab's value. */
    val gapClose: Float? = null,
    /** Refine brush optimized for lines: masks the line under it and repairs its edge. */
    val lines: Boolean = false,
    /** Outline cleanup: also clean the edges of holes inside the selection (not just the outside). */
    val inner: Boolean = false,
    /** Outline cleanup: areas painted here are kept even if the cleanup would remove them. */
    val protect: List<BrushStroke> = emptyList(),
) {
    /** Which tool's remembered sensitivity this step uses (see [toolKey]). */
    val toolKey: String
        get() = toolKey(tool, if (isCleanupBrush) BrushKind.CLEANUP else brush)

    /** Whether the step depends on ink detection (and so has sensitivity / gap settings). */
    val isAdjustable: Boolean
        get() = when (tool) {
            SelectTool.AUTO, SelectTool.CLEANUP -> true
            SelectTool.LASSO, SelectTool.POLYGON -> smart
            SelectTool.BRUSH -> brush != BrushKind.PAINT
        }

    /** Cleanup brush (removes only; mode is not used). */
    val isCleanupBrush: Boolean
        get() = tool == SelectTool.BRUSH && (brush == BrushKind.CLEANUP || (brush == BrushKind.REFINE && cleanup))

    fun effectiveTolerance(global: Float) = tolerance ?: global

    companion object {
        /** Key of a tool (and brush kind) for per-tool settings. */
        fun toolKey(tool: SelectTool, brush: BrushKind) = when (tool) {
            SelectTool.AUTO -> "tap"
            SelectTool.LASSO -> "lasso"
            SelectTool.POLYGON -> "polygon"
            SelectTool.CLEANUP -> "cleanup"
            SelectTool.BRUSH -> "brush:" + brush.name
        }
    }

    /** Cleanup bridges gaps more aggressively by default. */
    fun effectiveGapClose(global: Float) =
        gapClose ?: if (tool == SelectTool.CLEANUP || isCleanupBrush) maxOf(global, 0.45f) else global
}

/** What an ink-sensitivity stroke does to the ink threshold where it is painted. */
@Serializable
enum class InkMode(val label: String) { STRONGER("Stronger"), WEAKER("Weaker"), RESET("Reset") }

/**
 * One local ink-sensitivity step: the [shape] (tap / lasso / polygon / brush, same tools as the
 * selection; its mode is not used) raises or lowers the ink threshold there, with soft edges.
 */
@Serializable
data class InkOp(
    val shape: SelectionOp,
    val mode: InkMode,
    /** 0..1: how much the threshold moves (1 = the full range). */
    val strength: Float = 0.5f,
    /** 0..1: edge feathering (brush: relative to its size). */
    val softness: Float = 0.6f,
)

/** Retouch (correction layer) brushes. */
@Serializable
enum class RetouchTool(val label: String) {
    /** Heals specks / dust / blemishes from the surroundings. */
    REPAIR("Repair"),
    /** Not a stroke tool of its own: selects the edge fix (its brush paints [EditorDoc.edgeOps]). */
    EDGES("Edges"),
    SHARPEN("Sharpen"),
    BLUR("Blur"),
    /** Paints a color. */
    PAINT("Brush"),
    /** Removes earlier retouching under the brush (back to the uncorrected image). */
    ERASE("Erase"),
}

/**
 * One retouch stroke on the correction layer, applied on top of the processed colors (and the
 * ink layer) in order.
 * [strength] 0..1 (repair: how faint a speck still gets removed), [softness] 0..1 edge feather,
 * [smart] repair: only marks entirely inside the brush (lines crossing it are kept).
 */
@Serializable
data class RetouchOp(
    val tool: RetouchTool,
    val stroke: BrushStroke,
    val strength: Float = 0.6f,
    val softness: Float = 0.4f,
    val colorArgb: Int = -1,
    val smart: Boolean = true,
)

/**
 * One lasso loop of a [CutElement]: [points] normalized x0,y0,x1,y1...; [mode] [SelectMode.ADD]
 * adds the loop's area to the element, [SelectMode.SUBTRACT] cuts it away.
 */
@Serializable
data class ElementShape(val mode: SelectMode, val points: List<Float>)

/**
 * An object in the photo (Cutout tab, Elements): an area marked with lasso loops, applied in
 * order. A photo of several drawings gets one element each; every element can become a project
 * of its own (cropped to it, with this project's settings).
 */
@Serializable
data class CutElement(
    val id: Long,
    val name: String,
    val shapes: List<ElementShape> = emptyList(),
    /** The project made from it (last time), if any. */
    val projectId: String? = null,
    /**
     * Its own rotation (degrees, clockwise, as [EditorDoc.rotation]) set with the Up arrow;
     * applied when it is saved on its own or made a project. null = the project's rotation.
     */
    val rotation: Float? = null,
)

/** Complete, serializable editor state; the undo/redo history is a list of these. */
@Serializable
data class EditorDoc(
    val settings: EditSettings = EditSettings(),
    val ops: List<SelectionOp> = emptyList(),
    /** Local ink sensitivity painting (Ink tab), applied in order. */
    val inkOps: List<InkOp> = emptyList(),
    /** Retouch tab: correction layer strokes, applied in order. */
    val retouch: List<RetouchOp> = emptyList(),
    /** Retouch tab, edge fix: local strength painting (stronger / weaker / reset), applied in order. */
    val edgeOps: List<InkOp> = emptyList(),
    /**
     * Rotation of the sticker in degrees (clockwise, -180..180). Only shown rotated in the editor
     * (all edits stay in the photo's own orientation); applied to the image when it is exported.
     */
    val rotation: Float = 0f,
    /**
     * Mirrored left-right / top-bottom, in the photo's own frame (before [rotation]). Like the
     * rotation only shown in the editor and applied on export.
     */
    val flipH: Boolean = false,
    val flipV: Boolean = false,
    /** Cutout tab: objects marked in the photo, each can become its own project. */
    val elements: List<CutElement> = emptyList(),
    /**
     * Saving one element on its own: the selection is limited to these loops (as an element's
     * area). Empty = the whole selection; only set on the copy that is exported.
     */
    val clip: List<ElementShape> = emptyList(),
) {
    /** Rotated or mirrored: the exported image has to be transformed. */
    val transformed: Boolean get() = rotation != 0f || flipH || flipV

    /** What is rendered: switched-off effects neutral, retouching dropped when its tab is off. */
    fun effective(): EditorDoc = copy(
        settings = settings.effective(),
        retouch = if (settings.isOn(Fx.RETOUCH)) retouch else emptyList(),
    )
}

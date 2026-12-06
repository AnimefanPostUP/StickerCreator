package com.subspace.stickercreator.data

import android.content.Context
import android.graphics.Bitmap
import com.subspace.stickercreator.image.ElementShapes
import com.subspace.stickercreator.scan.Project
import java.io.File
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Turns a [CutElement] into a project of its own: the photo cropped to the element (with room
 * for the border), this project's settings (scaled so they act at the same size on the
 * drawing), and the element's loops as its selection.
 */
object ElementProjects {

    /**
     * Creates the project from [source] (the project's photo, full size) and returns its id, or
     * null if the element is empty.
     */
    fun create(ctx: Context, srcDir: File, source: Bitmap, doc: EditorDoc, element: CutElement): String? {
        val sw = source.width
        val sh = source.height
        val b = ElementShapes.compute(element, sw, sh).bounds ?: return null
        val short = min(sw, sh)
        val ex0 = b[0] * sw; val ey0 = b[1] * sh
        val ex1 = b[2] * sw; val ey1 = b[3] * sh
        // room around it: the border, a little paper for the edge detection
        val border = doc.settings.effective().toPixels(short).borderPx
        val pad = border * 1.15f + max(ex1 - ex0, ey1 - ey0) * 0.04f + short * 0.008f + 4f
        val x0 = floor(ex0 - pad).toInt().coerceIn(0, sw - 1)
        val y0 = floor(ey0 - pad).toInt().coerceIn(0, sh - 1)
        val x1 = ceil(ex1 + pad).toInt().coerceIn(x0 + 1, sw)
        val y1 = ceil(ey1 + pad).toInt().coerceIn(y0 + 1, sh)
        val cw = x1 - x0
        val ch = y1 - y0
        val crop = Bitmap.createBitmap(source, x0, y0, cw, ch)

        // settings are fractions of the image's shorter side: scaled to the same size in pixels
        val k = short.toFloat() / min(cw, ch)
        val area = sw.toFloat() * sh / (cw.toFloat() * ch)
        val newDoc = EditorDoc(
            settings = scaled(doc.settings, k, area),
            ops = selection(element, x0, y0, cw, ch, sw, sh, smart = doc.settings.cutout),
            rotation = element.rotation ?: doc.rotation,
            flipH = doc.flipH,
            flipV = doc.flipV,
        )

        val id = Project.create(WorkFiles.projectsDir(ctx)).use { p ->
            p.setReferenceFromImage(crop)
            p.manifest.id
        }
        if (crop !== source) crop.recycle()
        val dir = WorkFiles.projectDir(ctx, id)
        Project.saveDoc(dir, newDoc)
        ToolPrefs.save(dir, ToolPrefs.load(srcDir))
        val meta = ProjectStore.meta(srcDir)
        val title = if (meta.title.isBlank()) element.name else "${meta.title} – ${element.name}"
        ProjectStore.saveMeta(dir, ProjectMeta(title = title, folder = meta.folder))
        return id
    }

    /**
     * The element's loops as selection steps in the cropped image: the first added loop starts
     * the selection anew, the rest add / remove. [smart]: only the drawing inside the loops
     * (as the automatic cutout would), otherwise the loops' whole area.
     */
    private fun selection(e: CutElement, x0: Int, y0: Int, cw: Int, ch: Int, sw: Int, sh: Int, smart: Boolean): List<SelectionOp> {
        val out = ArrayList<SelectionOp>()
        for (s in e.shapes) {
            if (out.isEmpty() && s.mode != SelectMode.ADD) continue // nothing to cut from yet
            val pts = s.points.chunked(2).filter { it.size == 2 }.flatMap { (x, y) ->
                listOf(round5((x * sw - x0) / cw), round5((y * sh - y0) / ch))
            }
            if (pts.size < 6) continue
            out += SelectionOp(
                tool = SelectTool.LASSO,
                mode = if (out.isEmpty()) SelectMode.NEW else s.mode,
                points = pts,
                smart = smart,
            )
        }
        return out
    }

    /**
     * [s] for an image whose shorter side is [k] times smaller (and area [area] times smaller):
     * the size-dependent settings grow so they keep their size in pixels (as far as their
     * ranges allow). Linear ones by [k], quadratic ones ([EditSettings.toPixels]) by √[k].
     */
    fun scaled(s: EditSettings, k: Float, area: Float): EditSettings {
        if (k <= 1.0001f) return s
        val q = sqrt(k)
        fun c(v: Float) = v.coerceIn(0f, 1f)
        return s.copy(
            gapClose = c(s.gapClose * q),
            edgeSmooth = c(s.edgeSmooth * k),
            lineSmoothing = c(s.lineSmoothing * k),
            borderWidth = c(s.borderWidth * k),
            borderBridge = c(s.borderBridge * q),
            colorSmooth = c(s.colorSmooth * q),
            sharpenRadius = (s.sharpenRadius * k).coerceIn(0.5f, 3f),
            // a fraction of the image's area: the same speck size in pixels
            minSpeck = c(s.minSpeck * sqrt(area)),
            edgeOuter = s.edgeOuter.copy(width = c(s.edgeOuter.width * k)),
            edgeInner = s.edgeInner.copy(width = c(s.edgeInner.width * k)),
        )
    }

    private fun round5(v: Float) = Math.round(v * 1e5f) / 1e5f
}

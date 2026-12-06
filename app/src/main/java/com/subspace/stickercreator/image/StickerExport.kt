package com.subspace.stickercreator.image

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.subspace.stickercreator.data.AppSettings
import com.subspace.stickercreator.data.EditSettings
import com.subspace.stickercreator.data.EditorDoc
import com.subspace.stickercreator.data.PreviewBackground
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.ui.common.drawPreviewBackground
import org.opencv.android.Utils
import org.opencv.core.Mat
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Finishing a rendered sticker for saving (trim, rotate, size, background), and saving whole
 * projects as stickers without the editor (batch export).
 */
object StickerExport {
    private const val TAG = "Export"
    /** Batch working resolution over the output width: the sticker's share of the photo is not known before. */
    private const val BATCH_OVERSAMPLE = 2.5f
    private const val MIN_EDGE = 1200

    /**
     * Renders project [dir] as the editor's Save would with the saving settings [s] ([autoPreset]:
     * the look of a project that was never edited). Lower resolution when memory runs out.
     */
    fun renderProject(dir: File, s: AppSettings, autoPreset: EditSettings?): Bitmap {
        val m = requireNotNull(Project.readManifest(dir)) { "Not a project" }
        var doc = Project.loadDoc(dir, m)
        if (doc == EditorDoc() && autoPreset != null) doc = doc.copy(settings = autoPreset)
        val width = s.exportWidth.takeIf { it > 0 }
        val edge = when {
            s.exportWidth == 0 -> StickerPipeline.EXPORT_MAX
            s.exportWidth < 0 -> s.editorResolution
            else -> (s.exportWidth * BATCH_OVERSAMPLE).roundToInt()
        }.coerceIn(MIN_EDGE, StickerPipeline.EXPORT_MAX)
        val sizes = listOf(edge, edge * 3 / 4, edge / 2).filter { it >= MIN_EDGE }.ifEmpty { listOf(edge) }
        var out: Bitmap? = null
        for (e in sizes) {
            try {
                val full = BitmapIO.decode(File(dir, Project.SOURCE), e)
                out = StickerPipeline(full, lowMemory = true).use { p ->
                    val eff = doc.effective()
                    val layers = p.prepare(eff)
                    GpuRenderer().use { it.render(layers, eff.settings) }
                }
                break
            } catch (oom: OutOfMemoryError) {
                Log.w(TAG, "batch: out of memory at $e px for ${dir.name}", oom)
                if (e == sizes.last()) throw oom
                System.gc()
            }
        }
        return finish(out!!, doc, width, s.exportSquare, s)
    }

    /** Trim, rotation / flip of [doc], size ([width] null = as rendered; [square]) and background as set in [s]. */
    fun finish(rendered: Bitmap, doc: EditorDoc, width: Int?, square: Boolean, s: AppSettings): Bitmap {
        var trimmed = trimTransparent(rendered, padding = 8)
        if (doc.transformed) trimmed = trimTransparent(rotateBitmap(trimmed, doc.rotation, doc.flipH, doc.flipV), padding = 8)
        val sized = when {
            square -> fitSquare(trimmed, width ?: max(trimmed.width, trimmed.height))
            width == null || width == trimmed.width -> trimmed
            else -> scaleTo(trimmed, width, max(1, (trimmed.height.toLong() * width / trimmed.width).toInt()))
        }
        return when {
            s.exportWithBackground -> withBackground(sized, s.background, s.customBackgroundArgb)
            !s.exportFormat.alpha -> withBackground(sized, PreviewBackground.WHITE, 0)
            else -> sized
        }
    }

    /** A file name (without extension) for project [dir]'s sticker: its title, else its date. */
    fun fileName(title: String, createdAt: Long): String {
        val clean = title.replace(Regex("[\\\\/:*?\"<>|]"), "").trim()
        return clean.ifEmpty { "sticker_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(createdAt)) }
    }

    // ---------------- writing into a folder the user picked ----------------

    /** Creates file [name] in the picked folder [tree] (a name taken gets a number) and returns it. */
    fun createInTree(ctx: Context, tree: Uri, name: String, mime: String): Uri {
        val parent = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        return requireNotNull(DocumentsContract.createDocument(ctx.contentResolver, parent, mime, name)) {
            "Could not create $name"
        }
    }

    /** The picked folder's name, null if it is gone. */
    fun treeName(ctx: Context, tree: Uri): String? = runCatching {
        val doc = DocumentsContract.buildDocumentUriUsingTree(tree, DocumentsContract.getTreeDocumentId(tree))
        ctx.contentResolver.query(doc, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) it.getString(0) else null
        }
    }.getOrNull()

    /** Fits [bmp] (aspect kept) centered into a transparent [side] × [side] square. */
    fun fitSquare(bmp: Bitmap, side: Int): Bitmap {
        val f = side.toDouble() / max(bmp.width, bmp.height)
        val w = max(1, (bmp.width * f).roundToInt()).coerceAtMost(side)
        val h = max(1, (bmp.height * f).roundToInt()).coerceAtMost(side)
        val scaled = if (w == bmp.width && h == bmp.height) bmp else scaleTo(bmp, w, h)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(out).drawBitmap(scaled, ((side - w) / 2).toFloat(), ((side - h) / 2).toFloat(), null)
        return out
    }

    /** Scales to [width] × [height]; area averaging when shrinking, cubic when enlarging. */
    fun scaleTo(bmp: Bitmap, width: Int, height: Int): Bitmap {
        val src = Mat()
        Utils.bitmapToMat(bmp, src) // premultiplied RGBA: correct for resampling
        val dst = Mat()
        val interp = if (width < bmp.width) Imgproc.INTER_AREA else Imgproc.INTER_CUBIC
        Imgproc.resize(src, dst, Size(width.toDouble(), height.toDouble()), 0.0, 0.0, interp)
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(dst, out)
        src.release(); dst.release()
        return out
    }

    /**
     * Mirrors [bmp] ([flipH] left-right, [flipV] top-bottom), then rotates it by [deg] degrees
     * clockwise (bilinear) onto a transparent bitmap large enough for the whole rotated image.
     */
    fun rotateBitmap(bmp: Bitmap, deg: Float, flipH: Boolean = false, flipV: Boolean = false): Bitmap {
        val m = android.graphics.Matrix().apply {
            setScale(if (flipH) -1f else 1f, if (flipV) -1f else 1f)
            postRotate(deg)
        }
        val r = android.graphics.RectF(0f, 0f, bmp.width.toFloat(), bmp.height.toFloat())
        m.mapRect(r)
        val w = max(1, ceil(r.width()).toInt())
        val h = max(1, ceil(r.height()).toInt())
        m.postTranslate((w - r.width()) / 2 - r.left, (h - r.height()) / 2 - r.top)
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG or android.graphics.Paint.ANTI_ALIAS_FLAG)
        android.graphics.Canvas(out).drawBitmap(bmp, m, paint)
        return out
    }

    /**
     * [bmp] on the preview background [bg]: the same pattern as on screen, its cells scaled
     * to the image (about 40 checker cells along the long edge); moving stripes stand still.
     */
    fun withBackground(bmp: Bitmap, bg: PreviewBackground, customArgb: Int): Bitmap {
        val w = bmp.width; val h = bmp.height
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        CanvasDrawScope().draw(
            Density(max(w, h) / 480f), LayoutDirection.Ltr, androidx.compose.ui.graphics.Canvas(out.asImageBitmap()),
            androidx.compose.ui.geometry.Size(w.toFloat(), h.toFloat()),
        ) {
            drawPreviewBackground(Rect(0f, 0f, w.toFloat(), h.toFloat()), bg, 0f, Color(customArgb))
        }
        android.graphics.Canvas(out).drawBitmap(bmp, 0f, 0f, null)
        return out
    }

    /** Crops fully transparent margins (stickers should be tight around their border). */
    fun trimTransparent(bmp: Bitmap, padding: Int): Bitmap {
        val w = bmp.width
        val h = bmp.height
        val row = IntArray(w)
        var top = h; var bottom = -1; var left = w; var right = -1
        for (y in 0 until h) {
            bmp.getPixels(row, 0, w, 0, y, w, 1)
            var first = -1; var last = -1
            for (x in 0 until w) if ((row[x] ushr 24) > 2) { if (first < 0) first = x; last = x }
            if (first >= 0) {
                top = min(top, y); bottom = y
                left = min(left, first); right = max(right, last)
            }
        }
        if (bottom < 0) return bmp
        val l = max(0, left - padding); val t = max(0, top - padding)
        val r = min(w - 1, right + padding); val b = min(h - 1, bottom + padding)
        if (l == 0 && t == 0 && r == w - 1 && b == h - 1) return bmp
        return Bitmap.createBitmap(bmp, l, t, r - l + 1, b - t + 1)
    }
}

package com.subspace.stickercreator.image

import android.content.ContentValues
import android.content.Context
import com.subspace.stickercreator.data.ExportFormat
import android.graphics.Bitmap
import android.graphics.ColorSpace
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

object BitmapIO {
    /** Decodes [file] (EXIF orientation applied) as sRGB ARGB_8888, downscaled to [maxLongEdge]. */
    fun decode(file: File, maxLongEdge: Int): Bitmap {
        val bmp = ImageDecoder.decodeBitmap(ImageDecoder.createSource(file)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            decoder.setTargetColorSpace(ColorSpace.get(ColorSpace.Named.SRGB))
            val w = info.size.width
            val h = info.size.height
            val long = max(w, h)
            if (long > maxLongEdge) {
                val s = maxLongEdge.toFloat() / long
                decoder.setTargetSize((w * s).roundToInt().coerceAtLeast(1), (h * s).roundToInt().coerceAtLeast(1))
            }
        }
        return if (bmp.config == Bitmap.Config.ARGB_8888) bmp else bmp.copy(Bitmap.Config.ARGB_8888, false)
    }

    fun scaleToMax(src: Bitmap, maxLongEdge: Int): Bitmap {
        val long = max(src.width, src.height)
        if (long <= maxLongEdge) return src
        val s = maxLongEdge.toFloat() / long
        return Bitmap.createScaledBitmap(src, (src.width * s).roundToInt(), (src.height * s).roundToInt(), true)
    }

    fun rotate(src: Bitmap, degrees: Int): Bitmap {
        if (degrees % 360 == 0) return src
        val m = Matrix().apply { postRotate(degrees.toFloat()) }
        return Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    }

    fun saveJpeg(bmp: Bitmap, file: File, quality: Int = 95) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, quality, it) }
        tmp.renameTo(file)
    }

    fun savePng(bmp: Bitmap, file: File) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        tmp.renameTo(file)
    }

    /** Saves a transparent PNG to Pictures/StickerCreator and returns its content Uri. */
    /** Saves [bmp] as [format] ([quality] 0..100 for lossy formats) to Pictures/StickerCreator. */
    fun exportToGallery(ctx: Context, bmp: Bitmap, displayName: String, format: ExportFormat, quality: Int): Uri {
        val resolver = ctx.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "$displayName.${format.ext}")
            put(MediaStore.Images.Media.MIME_TYPE, format.mime)
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/StickerCreator")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val uri = requireNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) {
            "MediaStore insert failed"
        }
        val (cf, q) = compressFormat(format, quality)
        try {
            resolver.openOutputStream(uri).use { out ->
                requireNotNull(out)
                check(bmp.compress(cf, q, out)) { "Encoding as ${format.label} failed" }
            }
        } catch (e: Throwable) {
            resolver.delete(uri, null, null)
            throw e
        }
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
        return uri
    }

    private fun compressFormat(format: ExportFormat, quality: Int) = when (format) {
        ExportFormat.PNG -> Bitmap.CompressFormat.PNG to 100
        ExportFormat.WEBP_LOSSLESS -> Bitmap.CompressFormat.WEBP_LOSSLESS to 100
        ExportFormat.WEBP -> Bitmap.CompressFormat.WEBP_LOSSY to quality.coerceIn(0, 100)
        ExportFormat.JPEG -> Bitmap.CompressFormat.JPEG to quality.coerceIn(0, 100)
    }

    /** Writes [bmp] as [format] to [uri] (e.g. a file created in a folder the user picked). */
    fun writeTo(ctx: Context, bmp: Bitmap, uri: Uri, format: ExportFormat, quality: Int) {
        val (cf, q) = compressFormat(format, quality)
        requireNotNull(ctx.contentResolver.openOutputStream(uri)) { "Cannot write the file" }.use { out ->
            check(bmp.compress(cf, q, out)) { "Encoding as ${format.label} failed" }
        }
    }

    /**
     * Saves [bmp] to the app's cache (not the gallery) for sharing and returns a content Uri
     * other apps can read. Earlier share files are removed.
     */
    fun saveForShare(ctx: Context, bmp: Bitmap, displayName: String, format: ExportFormat, quality: Int): Uri {
        val dir = File(ctx.cacheDir, "share").apply { deleteRecursively(); mkdirs() }
        val file = File(dir, "$displayName.${format.ext}")
        val (cf, q) = compressFormat(format, quality)
        file.outputStream().use { check(bmp.compress(cf, q, it)) { "Encoding as ${format.label} failed" } }
        return FileProvider.getUriForFile(ctx, ctx.packageName + ".files", file)
    }
}

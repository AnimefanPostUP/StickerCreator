package com.subspace.stickercreator.image

import android.graphics.Bitmap
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.Scalar
import org.opencv.imgproc.Imgproc

/**
 * Light-transport math (dividing out illumination, averaging frames) must happen in linear light,
 * not in gamma-encoded sRGB. A plain 2.2 power is accurate enough for this purpose.
 */
object LinearColor {
    const val GAMMA = 2.2

    fun bitmapToRgb8(bmp: Bitmap): Mat {
        val rgba = Mat()
        Utils.bitmapToMat(bmp, rgba)
        val rgb = Mat()
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)
        rgba.release()
        return rgb
    }

    fun bitmapToLinear(bmp: Bitmap): Mat {
        val rgb = bitmapToRgb8(bmp)
        return srgb8ToLinear(rgb).also { rgb.release() }
    }

    /** 8UC3 sRGB -> 32FC3 linear 0..1 */
    fun srgb8ToLinear(rgb8: Mat): Mat {
        val f = Mat()
        rgb8.convertTo(f, CvType.CV_32FC3, 1.0 / 255.0)
        Core.pow(f, GAMMA, f)
        return f
    }

    /** 32FC3 linear -> 8UC3 sRGB (clamped). */
    fun linearToSrgb8(lin: Mat): Mat {
        val t = Mat()
        Core.min(lin, Scalar(1.0, 1.0, 1.0), t)
        Core.max(t, Scalar(0.0, 0.0, 0.0), t)
        Core.pow(t, 1.0 / GAMMA, t)
        val out = Mat()
        t.convertTo(out, CvType.CV_8UC3, 255.0)
        t.release()
        return out
    }

    fun rgb8ToBitmap(rgb8: Mat): Bitmap {
        val bmp = Bitmap.createBitmap(rgb8.cols(), rgb8.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(rgb8, bmp)
        return bmp
    }

    /** 8UC1 grayscale mask -> opaque ARGB bitmap (value in r,g,b). Shaders read `.r`. */
    fun maskToBitmap(mask8: Mat): Bitmap {
        val bmp = Bitmap.createBitmap(mask8.cols(), mask8.rows(), Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(mask8, bmp)
        return bmp
    }
}

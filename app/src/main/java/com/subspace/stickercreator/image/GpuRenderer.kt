package com.subspace.stickercreator.image

import android.graphics.Bitmap
import android.graphics.BlendMode
import android.graphics.ColorSpace
import android.graphics.HardwareRenderer
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.RenderNode
import android.hardware.HardwareBuffer
import android.media.ImageReader
import com.subspace.stickercreator.data.EditSettings

/**
 * Renders [StickerShader] off-screen on the GPU (RenderNode -> HardwareRenderer -> ImageReader)
 * and reads the result back into a software bitmap. Used for both the live preview and the
 * full-resolution export, so what you see is exactly what gets saved.
 */
class GpuRenderer : AutoCloseable {
    private val sticker = StickerShader()
    private val node = RenderNode("sticker")
    private val paint = Paint()
    private var reader: ImageReader? = null
    private var renderer: HardwareRenderer? = null
    private var width = 0
    private var height = 0

    private fun ensure(w: Int, h: Int) {
        if (w == width && h == height && renderer != null) return
        releaseSurfaces()
        val r = ImageReader.newInstance(
            w, h, PixelFormat.RGBA_8888, 2,
            HardwareBuffer.USAGE_GPU_SAMPLED_IMAGE or HardwareBuffer.USAGE_GPU_COLOR_OUTPUT,
        )
        reader = r
        renderer = HardwareRenderer().apply {
            setSurface(r.surface)
            setContentRoot(node)
            isOpaque = false
        }
        width = w
        height = h
    }

    @Synchronized
    fun render(layers: PreparedLayers, settings: EditSettings, maskView: Boolean = false, inkView: Boolean = false): Bitmap {
        val w = layers.base.width
        val h = layers.base.height
        ensure(w, h)
        sticker.bind(layers, settings, maskView, inkView)
        paint.shader = sticker.shader

        node.setPosition(0, 0, w, h)
        val canvas = node.beginRecording(w, h)
        canvas.drawColor(0, BlendMode.CLEAR)
        canvas.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paint)
        node.endRecording()

        renderer!!.createRenderRequest().setWaitForPresent(true).syncAndDraw()
        val image = requireNotNull(reader!!.acquireNextImage()) { "GPU render produced no image" }
        image.use {
            val buffer = requireNotNull(it.hardwareBuffer)
            try {
                val hw = requireNotNull(Bitmap.wrapHardwareBuffer(buffer, ColorSpace.get(ColorSpace.Named.SRGB)))
                val out = hw.copy(Bitmap.Config.ARGB_8888, false)
                hw.recycle()
                return out
            } finally {
                buffer.close()
            }
        }
    }

    private fun releaseSurfaces() {
        renderer?.destroy()
        renderer = null
        reader?.close()
        reader = null
    }

    @Synchronized
    override fun close() {
        releaseSurfaces()
        node.discardDisplayList()
    }
}

package com.subspace.stickercreator.scan

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.util.Log
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.image.LinearColor
import com.subspace.stickercreator.image.Segmentation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import org.opencv.core.Rect
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Video import: assembles one picture from the frames of a video ("multi-frame" like the detail
 * burst). The sharpest frames are picked from the whole clip, the sharpest one becomes the
 * reference, the drawing in it is outlined, and the others are aligned and merged onto it by
 * [BurstSession] (box + drift margin only, so it stays fast even for 4K video).
 */
object VideoStacker {
    private const val TAG = "VideoImport"

    /** How many candidate frames are examined per frame used. */
    private const val CANDIDATES_PER_FRAME = 3
    private const val WORKERS = 2

    class Outcome(val projectId: String, val message: String)

    /**
     * @param frames how many frames to merge (including the reference)
     * @param onProgress (0..1, message); called from a background thread
     */
    suspend fun import(
        ctx: Context,
        uri: Uri,
        frames: Int,
        upscale: Int,
        onProgress: (Float, String) -> Unit,
    ): Outcome = withContext(Dispatchers.Default) {
        val t0 = System.nanoTime()
        val mmr = MediaMetadataRetriever()
        try {
            mmr.setDataSource(ctx, uri)
            val count = mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_FRAME_COUNT)?.toIntOrNull()
                ?: error("Could not read the video's frame count")
            require(count > 0) { "The video has no frames" }
            val params = MediaMetadataRetriever.BitmapParams().apply { preferredConfig = Bitmap.Config.ARGB_8888 }
            fun frameAt(i: Int): Bitmap? = runCatching { mmr.getFrameAtIndex(i, params) }.getOrNull()

            // 1. sharpness of evenly spread candidates (skip the very start / end: shaky taps)
            val nCand = min(count, max(frames, frames * CANDIDATES_PER_FRAME))
            val lo = (count * 0.03).toInt(); val hi = max(lo, count - 1 - (count * 0.03).toInt())
            val cand = (0 until nCand).map { k -> if (nCand == 1) lo else lo + ((hi - lo).toLong() * k / (nCand - 1)).toInt() }.distinct()
            val sharp = HashMap<Int, Double>()
            cand.forEachIndexed { k, idx ->
                onProgress(0.4f * k / cand.size, "Finding sharp frames… ${k + 1}/${cand.size}")
                val bmp = frameAt(idx) ?: return@forEachIndexed
                val small = BitmapIO.scaleToMax(bmp, 960)
                val m = LinearColor.bitmapToRgb8(small)
                sharp[idx] = Project.sharpness(m)
                m.release()
                if (small !== bmp) small.recycle()
                bmp.recycle()
            }
            require(sharp.isNotEmpty()) { "No frames could be decoded" }
            val chosen = sharp.entries.sortedByDescending { it.value }.take(frames).map { it.key }
            val best = chosen.first()
            val t1 = System.nanoTime()
            Log.d(TAG, "$count frames, ${cand.size} candidates scored in ${BurstSession.ms(t0, t1)} ms")

            // 2. reference = sharpest frame; outline the drawing
            onProgress(0.42f, "Outlining the drawing…")
            val refBmp = frameAt(best) ?: error("Could not decode the reference frame")
            val w = refBmp.width; val h = refBmp.height
            val ref = LinearColor.bitmapToRgb8(refBmp)
            val sug = runCatching { Segmentation.suggestCrop(BitmapIO.scaleToMax(refBmp, 1600)) }.getOrNull()
            refBmp.recycle()
            val box = if (sug == null) Rect(0, 0, w, h) else Rect(
                (sug[0] * w).roundToInt(), (sug[1] * h).roundToInt(),
                ((sug[2] - sug[0]) * w).roundToInt(), ((sug[3] - sug[1]) * h).roundToInt(),
            )
            val lens = LensCalibration.estimated(w, h, hardware = true)
            val focal = lens.focalPx(w, h)

            // 3. align + merge the others (one decoder, several aligners)
            val others = chosen.drop(1)
            val result = BurstSession(ref, box, w, h, focal, Project.BURST_MAX, upscale = upscale, driftMargin = 0.15, workers = WORKERS)
                .use { s ->
                    ref.release()
                    val r = s.frameRect
                    val done = AtomicInteger(0)
                    coroutineScope {
                        val queue = Channel<Pair<Int, Mat>>(WORKERS)
                        val workers = List(WORKERS) {
                            launch {
                                for ((idx, m) in queue) {
                                    s.addRegion(m, "frame $idx")
                                    val n = done.incrementAndGet()
                                    onProgress(0.45f + 0.5f * n / max(1, others.size), "Merging frame ${n + 1}/${chosen.size}")
                                }
                            }
                        }
                        for (idx in others) {
                            val bmp = frameAt(idx) ?: continue
                            if (bmp.width != w || bmp.height != h) { bmp.recycle(); continue }
                            val part = Bitmap.createBitmap(bmp, r.x, r.y, r.width, r.height)
                            bmp.recycle()
                            val m = LinearColor.bitmapToRgb8(part)
                            part.recycle()
                            queue.send(idx to m)
                        }
                        queue.close()
                        workers.joinAll()
                    }
                    s.finish()
                }
            Log.d(TAG, "merged ${result.used}/${result.total} in ${BurstSession.ms(t1, System.nanoTime())} ms")

            // 4. new project
            onProgress(0.97f, "Saving…")
            val project = Project.create(WorkFiles.projectsDir(ctx))
            val id = project.use { p ->
                p.setReferenceFromBurst(result.image, result.focalPx, MotionSnapshot(), lens, result.used, result.principal)
                p.manifest.id
            }
            val skipped = result.blurry + result.unmatched
            val msg = buildString {
                append("Assembled from ${result.used} of ${chosen.size} video frames")
                if (skipped > 0) append(" ($skipped blurry / unmatched skipped)")
                if (result.scale < upscale - 0.05) append(", upscaling limited to x${"%.1f".format(result.scale)}")
                append(".")
            }
            Log.d(TAG, "total ${BurstSession.ms(t0, System.nanoTime())} ms")
            Outcome(id, msg)
        } finally {
            mmr.release()
        }
    }
}

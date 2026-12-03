package com.subspace.stickercreator.ui.burst

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.image.LinearColor
import com.subspace.stickercreator.image.Segmentation
import com.subspace.stickercreator.scan.BoxFrameLoader
import com.subspace.stickercreator.scan.BurstSession
import com.subspace.stickercreator.scan.MotionSnapshot
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.ui.common.CameraRig
import com.subspace.stickercreator.ui.common.CropRect
import com.subspace.stickercreator.ui.common.captureJpeg
import com.subspace.stickercreator.ui.common.lock3A
import com.subspace.stickercreator.ui.common.unlock3A
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.opencv.core.Mat
import org.opencv.core.Rect
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import java.io.File
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Detail burst in two steps:
 *  1. Target shot: one photo; the drawing in it is outlined (automatically, or adjusted by hand
 *     when [Ui.manualBox] is on). It becomes the reference.
 *  2. Burst: the remaining frames are captured as camera JPEGs and, while capturing continues,
 *     decoded only inside the box (+ drift margin), aligned and merged by [BurstSession].
 */
class BurstViewModel(app: Application) : AndroidViewModel(app) {

    enum class Phase { READY, TARGET, ADJUST, AIM, CAPTURING, PROCESSING, DONE, FAILED }

    data class Ui(
        val phase: Phase = Phase.READY,
        val count: Int = 12,
        /** Let the user adjust the box before the burst (else it is detected and used directly). */
        val manualBox: Boolean = false,
        /** Requested upscaling of the burst result (2..4). */
        val upscale: Int = 2,
        val captured: Int = 0,
        val merged: Int = 0,
        val progress: Float = 0f,
        val message: String = "",
        val projectId: String? = null,
        /** Target shot preview (ADJUST phase). */
        val targetPreview: Bitmap? = null,
        /** Target box, normalized to the upright target shot. */
        val box: CropRect? = null,
        /** Upright width / height of the camera image (for the box overlay). */
        val aspect: Float = 0.75f,
        /** Upright pixel size of the camera image (0 = not known yet). */
        val imageW: Int = 0,
        val imageH: Int = 0,
    )

    private val prefs = app.getSharedPreferences("burst", Context.MODE_PRIVATE)
    private val _ui = MutableStateFlow(
        Ui(
            count = prefs.getInt(KEY_COUNT, 12).coerceIn(MIN_COUNT, MAX_COUNT),
            manualBox = prefs.getBoolean(KEY_MANUAL, false),
            upscale = prefs.getInt(KEY_UPSCALE, 2).coerceIn(2, 4),
        ),
    )
    val ui: StateFlow<Ui> = _ui.asStateFlow()
    private var job: Job? = null

    // state between the target shot and the burst
    private var project: Project? = null
    private var burstDir: File? = null
    private var loader: BoxFrameLoader? = null
    private var target: Mat? = null
    private var targetMotion: MotionSnapshot? = null
    private var rotation = 0

    /** Sets the number of frames (clamped to [MIN_COUNT]..[MAX_COUNT]); remembered for next time. */
    fun setCount(n: Int) {
        if (_ui.value.phase != Phase.READY) return
        val c = n.coerceIn(MIN_COUNT, MAX_COUNT)
        _ui.update { it.copy(count = c) }
        prefs.edit().putInt(KEY_COUNT, c).apply()
    }

    fun setUpscale(n: Int) {
        if (_ui.value.phase != Phase.READY) return
        val u = n.coerceIn(2, 4)
        _ui.update { it.copy(upscale = u) }
        prefs.edit().putInt(KEY_UPSCALE, u).apply()
    }

    fun setManualBox(on: Boolean) {
        if (_ui.value.phase != Phase.READY) return
        _ui.update { it.copy(manualBox = on) }
        prefs.edit().putBoolean(KEY_MANUAL, on).apply()
    }

    /** Shutter button: target shot when READY, the burst when aiming after a manual box. */
    fun shoot(rig: CameraRig, motion: () -> MotionSnapshot) {
        when (_ui.value.phase) {
            Phase.READY -> takeTarget(rig, motion)
            Phase.AIM -> job = viewModelScope.launch { runBurst(rig, motion, relock = true) }
            else -> Unit
        }
    }

    private fun takeTarget(rig: CameraRig, motion: () -> MotionSnapshot) {
        _ui.update { it.copy(phase = Phase.TARGET, captured = 0, merged = 0, progress = 0f, message = "Hold still – target shot…") }
        job = viewModelScope.launch {
            try {
                val ctx = getApplication<Application>()
                val p = withContext(Dispatchers.IO) { Project.create(WorkFiles.projectsDir(ctx)) }
                project = p
                val dir = File(p.dir, "burst").apply { mkdirs() }
                burstDir = dir
                val t0 = System.nanoTime()
                rig.lock3A(0.5f, 0.5f, 0)
                waitFor(2000) { motion().isStable }
                val f = File(dir, "target.jpg")
                rotation = rig.captureJpeg(f)
                targetMotion = motion()
                val t1 = System.nanoTime()

                val (preview, suggestion) = withContext(Dispatchers.Default) {
                    val (w, h) = BoxFrameLoader.jpegSize(f)
                    val l = BoxFrameLoader(rig.lens, rotation, w, h)
                    loader = l
                    val t = l.loadFull(f)
                    target = t
                    val s = min1(1600.0 / max(t.cols(), t.rows()))
                    val small = Mat()
                    Imgproc.resize(t, small, Size(t.cols() * s, t.rows() * s), 0.0, 0.0, Imgproc.INTER_AREA)
                    val bmp = LinearColor.rgb8ToBitmap(small)
                    small.release()
                    val sug = runCatching { Segmentation.suggestCrop(bmp) }.getOrNull()
                    bmp to sug?.let { CropRect(it[0], it[1], it[2], it[3]) }
                }
                Log.d(BurstSession.TAG, "target: capture ${BurstSession.ms(t0, t1)} ms, load+outline ${BurstSession.ms(t1, System.nanoTime())} ms")
                val aspect = loader!!.uprightW.toFloat() / loader!!.uprightH
                if (_ui.value.manualBox) {
                    rig.unlock3A()
                    _ui.update {
                        it.copy(
                            phase = Phase.ADJUST, targetPreview = preview, box = suggestion, aspect = aspect, captured = 1, message = "",
                            imageW = loader!!.uprightW, imageH = loader!!.uprightH,
                        )
                    }
                } else {
                    _ui.update {
                        it.copy(box = suggestion ?: CropRect.FULL, aspect = aspect, captured = 1, imageW = loader!!.uprightW, imageH = loader!!.uprightH)
                    }
                    runBurst(rig, motion, relock = false)
                }
            } catch (e: Throwable) {
                rig.unlock3A()
                fail(e)
            }
        }
    }

    /** ADJUST -> AIM: the box is set, now aim the camera like in the target shot. */
    fun confirmBox(rect: CropRect) {
        if (_ui.value.phase != Phase.ADJUST) return
        _ui.update {
            it.copy(
                phase = Phase.AIM, box = rect, targetPreview = null,
                message = "Aim like in the target shot (box shown), hold still and press the button.",
            )
        }
    }

    private suspend fun runBurst(rig: CameraRig, motion: () -> MotionSnapshot, relock: Boolean) {
        val p = project ?: return
        val l = loader ?: return
        val dir = burstDir ?: return
        val count = _ui.value.count
        val manual = _ui.value.manualBox
        val box = _ui.value.box ?: CropRect.FULL
        _ui.update { it.copy(phase = Phase.CAPTURING, message = "Hold still…", progress = progressOf(it, count)) }
        try {
            val t0 = System.nanoTime()
            if (relock) rig.lock3A((box.l + box.r) / 2, (box.t + box.b) / 2, rotation)
            val boxPx = Rect(
                (box.l * l.uprightW).roundToInt(), (box.t * l.uprightH).roundToInt(),
                ((box.r - box.l) * l.uprightW).roundToInt(), ((box.b - box.t) * l.uprightH).roundToInt(),
            )
            val session = withContext(Dispatchers.Default) {
                BurstSession(target!!, boxPx, l.uprightW, l.uprightH, l.focalPx, Project.BURST_MAX, upscale = _ui.value.upscale, driftMargin = if (manual) 0.12 else 0.05, workers = WORKERS)
            }
            target?.release(); target = null
            val result = session.use { s ->
                coroutineScope {
                    val queue = Channel<File>(Channel.UNLIMITED)
                    val processed = AtomicInteger(0)
                    val workers = List(WORKERS) {
                        launch(Dispatchers.Default) {
                            for (f in queue) {
                                s.add(f, l)
                                withContext(Dispatchers.IO) { f.delete() }
                                val n = processed.incrementAndGet()
                                _ui.update { u -> u.copy(merged = n).let { it.copy(progress = progressOf(it, count)) } }
                            }
                        }
                    }
                    // ---- capture (merging runs alongside)
                    for (i in 1 until count) {
                        waitFor(300) { motion().score >= 0.6f }
                        val f = File(dir, "b_$i.jpg")
                        rig.captureJpeg(f)
                        queue.send(f)
                        _ui.update { u -> u.copy(captured = i + 1).let { it.copy(progress = progressOf(it, count)) } }
                    }
                    queue.close()
                    val t1 = System.nanoTime()
                    Log.d(BurstSession.TAG, "capture ${count - 1} frames: ${BurstSession.ms(t0, t1)} ms")
                    rig.unlock3A()
                    _ui.update { it.copy(phase = Phase.PROCESSING, message = "Merging the last frames…") }
                    workers.joinAll()
                    Log.d(BurstSession.TAG, "merge tail after capture: ${BurstSession.ms(t1, System.nanoTime())} ms")
                    withContext(Dispatchers.Default) { s.finish() }
                }
            }
            _ui.update { it.copy(phase = Phase.PROCESSING, progress = 1f, message = "Saving…") }
            val outcome = withContext(Dispatchers.Default) {
                p.setReferenceFromBurst(result.image, result.focalPx, targetMotion!!, rig.lens, result.used, result.principal)
            }
            val skipped = result.blurry + result.unmatched
            val requested = _ui.value.upscale
            val scaleNote = if (result.scale < requested - 0.05) {
                " Upscaling x$requested was limited to x${"%.1f".format(result.scale)} (max ${Project.BURST_MAX} px; use a smaller box for more)."
            } else ""
            Log.d(BurstSession.TAG, "total ${BurstSession.ms(t0, System.nanoTime())} ms, used ${result.used}/${result.total}")
            withContext(Dispatchers.IO) { dir.deleteRecursively(); p.close() }
            project = null
            release()
            _ui.update {
                it.copy(
                    phase = Phase.DONE, projectId = p.manifest.id,
                    message = outcome.message + scaleNote + if (skipped > 0) " $skipped blurry / unmatched frames skipped." else "",
                )
            }
        } catch (e: Throwable) {
            fail(e)
        } finally {
            rig.unlock3A()
        }
    }

    /** [Ui.captured] includes the target shot, [Ui.merged] counts processed burst frames (the target needs no merge). */
    private fun progressOf(u: Ui, count: Int) = (u.captured + u.merged + 1).toFloat() / (2 * count)

    private suspend fun waitFor(maxMs: Long, ok: () -> Boolean) {
        val end = System.currentTimeMillis() + maxMs
        while (!ok() && System.currentTimeMillis() < end) delay(20)
    }

    private suspend fun fail(e: Throwable) {
        if (e is CancellationException) throw e
        Log.w(BurstSession.TAG, "burst failed", e)
        discard()
        _ui.update { it.copy(phase = Phase.FAILED, message = "Burst failed: ${e.message}") }
    }

    /** Deletes the unfinished project and frees the target shot. */
    private suspend fun discard() {
        val p = project
        project = null
        release()
        if (p != null) withContext(Dispatchers.IO) { p.dir.deleteRecursively(); p.close() }
    }

    private fun release() {
        target?.release(); target = null
        loader?.close(); loader = null
        burstDir = null
    }

    fun reset() {
        val running = job
        job = null
        viewModelScope.launch {
            running?.cancel()
            running?.join()
            discard()
        }
        _ui.update { Ui(count = it.count, manualBox = it.manualBox, upscale = it.upscale) }
    }

    override fun onCleared() {
        val running = job
        running?.cancel()
        // Clean up only once the (non-interruptible) native work has stopped using the data.
        Thread {
            runBlocking { running?.join() }
            val p = project
            project = null
            release()
            p?.let { runCatching { it.dir.deleteRecursively(); it.close() } }
        }.start()
    }

    private fun min1(v: Double) = if (v < 1.0) v else 1.0

    companion object {
        const val MIN_COUNT = 2
        const val MAX_COUNT = 64
        val PRESETS = listOf(8, 12, 20)
        private const val WORKERS = 2
        private const val KEY_COUNT = "count"
        private const val KEY_MANUAL = "manualBox"
        private const val KEY_UPSCALE = "upscale"
    }
}

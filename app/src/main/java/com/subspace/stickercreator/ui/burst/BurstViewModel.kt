package com.subspace.stickercreator.ui.burst

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.scan.BurstStacker
import com.subspace.stickercreator.scan.MotionSnapshot
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.ui.common.CameraRig
import com.subspace.stickercreator.ui.common.captureBitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Detail burst: capture [Ui.count] frames back to back (saved as JPEGs right away, so memory
 * stays low), then merge them into one high-resolution picture as a new project.
 */
class BurstViewModel(app: Application) : AndroidViewModel(app) {

    enum class Phase { READY, CAPTURING, PROCESSING, DONE, FAILED }

    data class Ui(
        val phase: Phase = Phase.READY,
        val count: Int = 12,
        val captured: Int = 0,
        val progress: Float = 0f,
        val message: String = "",
        val projectId: String? = null,
    )

    private val prefs = app.getSharedPreferences("burst", Context.MODE_PRIVATE)
    private val _ui = MutableStateFlow(Ui(count = prefs.getInt(KEY_COUNT, 12).coerceIn(MIN_COUNT, MAX_COUNT)))
    val ui: StateFlow<Ui> = _ui.asStateFlow()
    private var job: Job? = null

    /** Sets the number of frames (clamped to [MIN_COUNT]..[MAX_COUNT]); remembered for next time. */
    fun setCount(n: Int) {
        if (_ui.value.phase != Phase.READY) return
        val c = n.coerceIn(MIN_COUNT, MAX_COUNT)
        _ui.update { it.copy(count = c) }
        prefs.edit().putInt(KEY_COUNT, c).apply()
    }

    fun start(rig: CameraRig, motion: () -> MotionSnapshot) {
        if (_ui.value.phase != Phase.READY) return
        val count = _ui.value.count
        _ui.update { it.copy(phase = Phase.CAPTURING, captured = 0, message = "Hold still…") }
        job = viewModelScope.launch {
            val ctx = getApplication<Application>()
            val project = withContext(Dispatchers.IO) { Project.create(WorkFiles.projectsDir(ctx)) }
            val burstDir = File(project.dir, "burst").apply { mkdirs() }
            try {
                // ---- capture
                val files = ArrayList<File>()
                var rotation = 0
                var firstMotion: MotionSnapshot? = null
                val saves = ArrayList<Job>()
                for (i in 0 until count) {
                    val m = motion()
                    val (bmp, rot) = rig.captureBitmap()
                    if (i == 0) { rotation = rot; firstMotion = m }
                    val f = File(burstDir, "b_$i.jpg")
                    files += f
                    saves += launch(Dispatchers.IO) { BitmapIO.saveJpeg(bmp, f, 95); bmp.recycle() }
                    _ui.update { it.copy(captured = i + 1, progress = (i + 1f) / count) }
                }
                saves.forEach { it.join() }

                // ---- merge
                _ui.update { it.copy(phase = Phase.PROCESSING, progress = 0f, message = "Aligning frames…") }
                val outcome = withContext(Dispatchers.Default) {
                    val r = BurstStacker.stack(files, rotation, rig.lens, Project.BURST_MAX) { step, total, msg ->
                        _ui.update { it.copy(progress = step.toFloat() / total, message = msg) }
                    }
                    project.setReferenceFromBurst(r.image, r.focalPx, firstMotion!!, rig.lens, r.used).also {
                        if (r.used < r.total) {
                            _ui.update { u -> u.copy(message = "${r.total - r.used} blurry / unmatched frames skipped") }
                        }
                    }
                }
                _ui.update { it.copy(phase = Phase.DONE, projectId = project.manifest.id, message = outcome.message) }
            } catch (e: Throwable) {
                withContext(Dispatchers.IO) { project.dir.deleteRecursively() }
                _ui.update { it.copy(phase = Phase.FAILED, message = "Burst failed: ${e.message}") }
            } finally {
                withContext(Dispatchers.IO) { burstDir.deleteRecursively(); project.close() }
            }
        }
    }

    fun reset() {
        job?.cancel()
        _ui.update { Ui(count = it.count) }
    }

    companion object {
        const val MIN_COUNT = 2
        const val MAX_COUNT = 64
        val PRESETS = listOf(8, 12, 20)
        private const val KEY_COUNT = "count"
    }
}

package com.subspace.stickercreator.ui.scan

import android.app.Application
import android.graphics.Bitmap
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.ui.common.Shot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Multi-shot refinement of one project. Two phases:
 *  - CAMERA: take one shot (reference first, then additional frames)
 *  - REVIEW: look at the current result (zoom/pan), then add another shot, discard the last
 *    one, or finish.
 */
class ScanViewModel(app: Application) : AndroidViewModel(app) {

    enum class Phase { CAMERA, CROP, REVIEW }

    data class Ui(
        val loading: Boolean = true,
        val projectId: String? = null,
        val phase: Phase = Phase.CAMERA,
        val hasReference: Boolean = false,
        val frames: Int = 0,
        val rejected: Int = 0,
        val busy: Boolean = false,
        val message: String = "",
        val tiltCorrected: Float = 0f,
        val result: Bitmap? = null,
        val coverage: FloatArray? = null,
        val glare: Float = 0.6f,
        val referenceRotation: FloatArray? = null,
        /** Reference to crop (CROP phase, right after the reference shot). */
        val cropSource: Bitmap? = null,
        val detailMode: Boolean = false,
        /** Result before the most recent shot was added / discarded (compare bar). */
        val previous: Bitmap? = null,
        /** The reference picture alone (compare bar, "vs reference"). */
        val reference: Bitmap? = null,
    )

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private var project: Project? = null
    private val mutex = Mutex()

    fun open(id: String) {
        if (project != null) return
        viewModelScope.launch(Dispatchers.Default) {
            mutex.withLock {
                val dir = WorkFiles.projectsDir(getApplication())
                val p = (if (id == "new") null else Project.open(java.io.File(dir, id))) ?: Project.create(dir)
                project = p
                _ui.update {
                    it.copy(
                        loading = false,
                        projectId = p.manifest.id,
                        phase = if (p.hasReference) Phase.REVIEW else Phase.CAMERA,
                        glare = p.manifest.glareRejection,
                        detailMode = p.manifest.detailMode,
                        message = if (p.hasReference) "Add shots with different light or angle to remove glare and even out colors."
                        else "",
                    )
                }
                refresh(p)
            }
        }
    }

    fun openCamera() = _ui.update { it.copy(phase = Phase.CAMERA) }
    fun closeCamera() = _ui.update { it.copy(phase = Phase.REVIEW) }

    fun onShot(shot: Shot) {
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch(Dispatchers.Default) {
            mutex.withLock {
                val p = project ?: return@withLock
                val isReference = !p.hasReference
                val outcome = runCatching {
                    if (isReference) p.setReferenceFromCamera(shot.raw, shot.rotation, shot.motion, shot.lens)
                    else p.addFrame(shot.raw, shot.rotation, shot.motion, shot.lens)
                }.getOrElse { Project.Outcome(false, "Processing failed: ${it.message}") }
                shot.raw.recycle()
                // Reference: crop it first (later shots are aligned to the cropped reference).
                val crop = if (isReference && p.hasReference) p.referenceBitmap() else null
                _ui.update {
                    it.copy(
                        message = outcome.message,
                        phase = if (crop != null) Phase.CROP else Phase.REVIEW,
                        cropSource = crop,
                    )
                }
                refresh(p)
            }
            _ui.update { it.copy(busy = false) }
        }
    }

    fun applyCrop(turns: Int, l: Float, t: Float, r: Float, b: Float) {
        _ui.update { it.copy(phase = Phase.REVIEW, cropSource = null) }
        work("Reference cropped.") { it.reframeReference(turns, l, t, r, b) }
    }

    fun skipCrop() = _ui.update { it.copy(phase = Phase.REVIEW, cropSource = null) }

    fun setDetailMode(on: Boolean) {
        if (_ui.value.busy) return
        _ui.update { it.copy(detailMode = on) }
        work(if (on) "Detail mode on: sharper shots (close-ups) win where they are sharper." else "Detail mode off.") {
            it.setDetailMode(on)
        }
    }

    fun discardLast() = work("Last shot discarded.") { it.discardLast() }

    fun setGlareLive(v: Float) = _ui.update { it.copy(glare = v) }

    /** Glare strength changed: rebuild the stack from all stored frames. */
    fun commitGlare() {
        val g = _ui.value.glare
        work("Re-stacked with glare rejection %.2f.".format(g)) { it.restack(g) }
    }

    private fun work(done: String, block: (Project) -> Unit) {
        if (_ui.value.busy) return
        _ui.update { it.copy(busy = true) }
        viewModelScope.launch(Dispatchers.Default) {
            mutex.withLock {
                val p = project ?: return@withLock
                val msg = runCatching { block(p); done }.getOrElse { "Failed: ${it.message}" }
                _ui.update { it.copy(message = msg) }
                refresh(p)
            }
            _ui.update { it.copy(busy = false) }
        }
    }

    private fun refresh(p: Project) {
        val m = p.manifest
        val result = if (p.hasReference) BitmapIO.scaleToMax(p.resultBitmap(), 1800) else null
        val reference = if (p.hasReference) BitmapIO.scaleToMax(p.referenceBitmap(), 1800) else null
        _ui.update {
            val shotsChanged = it.frames != m.frames.size && it.result != null &&
                it.result.width == result?.width && it.result.height == result.height
            it.copy(
                previous = when {
                    m.frames.isEmpty() -> null
                    shotsChanged -> it.result
                    else -> it.previous
                },
                reference = reference,
                hasReference = p.hasReference,
                frames = m.frames.size,
                rejected = m.rejected,
                tiltCorrected = m.tiltCorrectedDeg,
                result = result,
                coverage = p.coverage(COVERAGE_GRID, COVERAGE_GRID),
                referenceRotation = m.referenceRotation?.toFloatArray(),
            )
        }
    }

    override fun onCleared() {
        val p = project ?: return
        project = null
        // Make reopening fast: persist the stack if frames were added since the last checkpoint.
        // (Off the main thread: the checkpoint is ~100 MB.)
        Thread {
            kotlinx.coroutines.runBlocking {
                mutex.withLock { // wait for any frame still being processed
                    runCatching { if (p.manifest.checkpointFrames != p.manifest.frames.size) p.checkpoint() }
                    p.close()
                }
            }
        }.start()
    }

    companion object {
        const val COVERAGE_GRID = 8
    }
}

package com.subspace.stickercreator.ui.editor

import android.util.Log
import org.opencv.imgproc.Imgproc
import org.opencv.core.Size
import org.opencv.core.Mat
import org.opencv.android.Utils
import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.data.AppSettings
import com.subspace.stickercreator.data.ExportFormat
import com.subspace.stickercreator.data.PreviewBackground
import com.subspace.stickercreator.ui.common.drawPreviewBackground
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.subspace.stickercreator.data.EditSettings
import com.subspace.stickercreator.data.SelectTool
import com.subspace.stickercreator.data.ToolPrefs
import com.subspace.stickercreator.image.ViewOptions
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import com.subspace.stickercreator.data.EditorDoc
import com.subspace.stickercreator.data.Preset
import com.subspace.stickercreator.data.PresetRepository
import com.subspace.stickercreator.data.SelectMode
import com.subspace.stickercreator.data.RetouchOp
import com.subspace.stickercreator.data.SelectionOp
import com.subspace.stickercreator.data.InkOp
import com.subspace.stickercreator.data.Fx
import com.subspace.stickercreator.data.WorkFiles
import com.subspace.stickercreator.image.BitmapIO
import com.subspace.stickercreator.image.GpuRenderer
import com.subspace.stickercreator.image.StickerPipeline
import com.subspace.stickercreator.scan.Project
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.min

class EditorViewModel(app: Application) : AndroidViewModel(app) {

    /** [uri] null = failed with [error]. */
    data class ExportResult(
        val uri: Uri?, val width: Int, val height: Int, val error: String? = null,
        val format: ExportFormat = ExportFormat.PNG,
    )

    data class Ui(
        val doc: EditorDoc = EditorDoc(),
        val preview: Bitmap? = null,
        val imageW: Int = 0,
        val imageH: Int = 0,
        val shots: Int = 1,
        val processing: Boolean = false,
        val exporting: Boolean = false,
        val exportedUri: Uri? = null,
        /** MIME type of [exportedUri]. */
        val exportedMime: String = "image/png",
        /** Long edge of the photo as saved ("Original" export size), 0 = unknown. */
        val sourceLongEdge: Int = 0,
        /** Export progress (0..1) and current step while [exporting]. */
        val exportProgress: Float = 0f,
        val exportStep: String = "",
        /** Result of the last export, shown in a dialog until dismissed. */
        val exportResult: ExportResult? = null,
        /** A sticker rendered for sharing (content Uri + MIME), waiting for the share sheet. */
        val shareRequest: Pair<Uri, String>? = null,
        val message: String? = null,
        val canUndo: Boolean = false,
        val canRedo: Boolean = false,
        val maskView: Boolean = false,
        /** Tint the painted ink sensitivity (while the ink paint tools are open). */
        val inkView: Boolean = false,
        /** Unprocessed source at preview size (for the before/after compare bar). */
        val original: Bitmap? = null,
        /** Outline cleanup under review (not applied yet), with the strokes that protect areas. */
        val cleanup: SelectionOp? = null,
        /** Selection outline: closed polygons, normalized x,y pairs. */
        val outline: List<FloatArray> = emptyList(),
        /** Outline of the last adjustable brush step's area, same format. */
        val stepOutline: List<FloatArray> = emptyList(),
    )

    val presets = PresetRepository(app)
    val appPrefs = AppPrefs.get(app)

    /** Tool settings of the open project, with a counter that changes on every (re)load. */
    private val _tools = MutableStateFlow<Pair<Int, ToolPrefs>?>(null)
    val tools: StateFlow<Pair<Int, ToolPrefs>?> = _tools.asStateFlow()

    /** Low-resolution preview per [Preset.id]. */
    private val _thumbs = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val thumbs: StateFlow<Map<String, Bitmap>> = _thumbs.asStateFlow()
    private var thumbJob: Job? = null
    private var thumbKey: Any? = null
    private var thumbPipeline: StickerPipeline? = null
    private val thumbRenderer = GpuRenderer()
    private val thumbMutex = Mutex()

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private var projectDir: File? = null
    private var loadedVersion = -1
    private var pipeline: StickerPipeline? = null
    private val renderer = GpuRenderer()
    private val mutex = Mutex()
    private val renderRequests = MutableStateFlow(0L)
    private val iconRequests = MutableStateFlow(0L)

    // Undo/redo: snapshots of the complete editor state.
    private val history = ArrayList<EditorDoc>()
    private var hIndex = -1

    init {
        // Latest-wins render loop: slider drags coalesce; CPU stages are cached in the pipeline,
        // so tone/color changes only re-run the GPU shader.
        viewModelScope.launch(Dispatchers.Default) {
            renderRequests.collectLatest { v ->
                if (v == 0L) return@collectLatest
                delay(12)
                render()
            }
        }
        // the project's picture on the home screen: the latest result, once the edits pause
        viewModelScope.launch(Dispatchers.Default) {
            iconRequests.collectLatest { v ->
                if (v == 0L) return@collectLatest
                delay(ICON_DELAY_MS)
                runCatching { writeProjectIcon() }.onFailure { Log.w(EXPORT_TAG, "project icon failed", it) }
            }
        }
        // editor resolution changed: reload the image at the new size
        viewModelScope.launch(Dispatchers.Default) {
            appPrefs.settings.map { it.editorResolution }.distinctUntilChanged().drop(1).collect {
                val dir = projectDir ?: return@collect
                if (loadedVersion >= 0) loadSource(dir, loadedVersion, _ui.value.shots)
            }
        }
        // the removed-area style is drawn by the shader
        viewModelScope.launch {
            appPrefs.settings.map { it.overlaysOn && it.showRemoved }.distinctUntilChanged().collect { setMaskView(it) }
        }
        viewModelScope.launch {
            appPrefs.settings.map { listOf(it.removedArgb, it.removedOpacity, it.removedPattern) }
                .distinctUntilChanged().drop(1).collect { if (_ui.value.maskView) requestRender() }
        }
    }

    // ---------------- loading ----------------

    fun load(projectId: String) {
        val dir = WorkFiles.projectDir(getApplication(), projectId)
        if (projectDir == dir) { reloadIfChanged(); return }
        projectDir = dir
        viewModelScope.launch(Dispatchers.Default) {
            val m = Project.readManifest(dir)
            if (m == null) {
                _ui.update { it.copy(message = "Project not found") }
                return@launch
            }
            var doc = compactDoc(Project.loadDoc(dir, m))
            // a new project: start with the automatic preset, if one is set
            if (doc == EditorDoc()) {
                appPrefs.settings.value.autoPreset?.let(presets::find)?.let { p ->
                    doc = doc.copy(settings = p.settings)
                    Project.saveDoc(dir, doc)
                }
            }
            _tools.value = ((_tools.value?.first ?: 0) + 1) to ToolPrefs.load(dir)
            history.clear(); history += doc; hIndex = 0
            _ui.update { it.copy(doc = doc, canUndo = false, canRedo = false, cleanup = null) }
            loadSource(dir, m.version, m.frames.size + 1)
        }
    }

    /** After returning from "Add shots": reload the image if the stack changed. */
    fun reloadIfChanged() {
        val dir = projectDir ?: return
        viewModelScope.launch(Dispatchers.Default) {
            val m = Project.readManifest(dir) ?: return@launch
            if (m.version != loadedVersion && loadedVersion >= 0) loadSource(dir, m.version, m.frames.size + 1)
        }
    }

    @Volatile private var sourceLong = 0

    private suspend fun loadSource(dir: File, version: Int, shots: Int) {
        val result = runCatching {
            val srcFile = File(dir, Project.SOURCE)
            val bounds = android.graphics.BitmapFactory.Options().apply { inJustDecodeBounds = true }
            android.graphics.BitmapFactory.decodeFile(srcFile.path, bounds)
            sourceLong = max(bounds.outWidth, bounds.outHeight)
            val src = BitmapIO.decode(srcFile, editorResolution())
            mutex.withLock {
                pipeline?.close()
                pipeline = StickerPipeline(src)
            }
            thumbMutex.withLock {
                thumbPipeline?.close()
                thumbPipeline = null
                thumbKey = null
            }
            src
        }
        result.onSuccess { src ->
            loadedVersion = version
            _ui.update { it.copy(imageW = src.width, imageH = src.height, shots = shots, original = src, sourceLongEdge = sourceLong) }
            requestRender()
        }.onFailure { e -> _ui.update { it.copy(message = "Could not open image: ${e.message}") } }
    }

    // ---------------- rendering ----------------

    private fun requestRender() = renderRequests.update { it + 1 }

    private suspend fun render() {
        val p = pipeline ?: return
        val state = _ui.value
        _ui.update { it.copy(processing = true) }
        val prefs = appPrefs.settings.value
        val view = ViewOptions(
            maskView = state.maskView,
            inkView = state.inkView,
            removedArgb = prefs.removedArgb,
            removedOpacity = prefs.removedOpacity,
            removedPattern = prefs.removedPattern.ordinal,
        )
        var outline: List<FloatArray>? = null
        var stepOutline: List<FloatArray>? = null
        val bmp = runCatching {
            mutex.withLock {
                val doc = state.doc.effective()
                val layers = p.prepare(doc, state.cleanup)
                outline = p.currentOutline()
                stepOutline = p.currentStepOutline()
                renderer.render(layers, doc.settings, view)
            }
        }
        if (bmp.isSuccess) iconRequests.update { it + 1 }
        _ui.update {
            it.copy(
                preview = bmp.getOrNull() ?: it.preview,
                outline = outline ?: it.outline,
                stepOutline = stepOutline ?: it.stepOutline,
                processing = false,
                message = bmp.exceptionOrNull()?.let { e -> "Render failed: ${e.message}" } ?: it.message,
            )
        }
    }

    /**
     * Renders the sticker as it would be saved (no editor overlays, rotation applied), trims it
     * and fits it, unsqueezed and centered, into a transparent [Project.ICON_SIZE] square:
     * the project's picture in the home screen list.
     */
    private suspend fun writeProjectIcon() {
        val dir = projectDir ?: return
        val state = _ui.value
        if (state.cleanup != null) return // (a different view: written once it is done)
        val out = mutex.withLock {
            val p = pipeline ?: return
            val doc = state.doc.effective()
            renderer.render(p.prepare(doc), doc.settings)
        }
        var b = trimTransparent(out, padding = 0)
        if (state.doc.rotation != 0f) b = trimTransparent(rotateBitmap(b, state.doc.rotation), padding = 0)
        BitmapIO.savePng(fitSquare(b, Project.ICON_SIZE), File(dir, Project.ICON))
    }

    // ---------------- editing + history ----------------

    /** Live change (e.g. while dragging a slider). Call [commit] when the gesture ends. */
    fun setLive(change: (EditorDoc) -> EditorDoc) {
        _ui.update { it.copy(doc = change(it.doc), exportedUri = null) }
        requestRender()
    }

    /**
     * Sets the view rotation (degrees, clockwise). Only a display / export setting: nothing is
     * re-rendered. [final] = gesture finished (one undo step).
     */
    fun setRotation(deg: Float, final: Boolean) {
        val r = normalizeDegrees(deg)
        _ui.update { it.copy(doc = it.doc.copy(rotation = r), exportedUri = null) }
        if (final) commit()
    }

    fun updateSettings(change: (EditSettings) -> EditSettings) = setLive { it.copy(settings = change(it.settings)) }

    /** Change + commit in one step (buttons, toggles, selection operations). */
    fun edit(change: (EditorDoc) -> EditorDoc) {
        setLive(change)
        commit()
    }

    fun commit() {
        val d = _ui.value.doc
        if (hIndex >= 0 && history[hIndex] == d) return
        while (history.size > hIndex + 1) history.removeAt(history.size - 1)
        history += d
        if (history.size > MAX_HISTORY) history.removeAt(0)
        hIndex = history.size - 1
        historyChanged()
    }

    fun undo() {
        if (hIndex <= 0) return
        hIndex--
        _ui.update { it.copy(doc = history[hIndex], exportedUri = null) }
        historyChanged()
        requestRender()
    }

    fun redo() {
        if (hIndex >= history.size - 1) return
        hIndex++
        _ui.update { it.copy(doc = history[hIndex], exportedUri = null) }
        historyChanged()
        requestRender()
    }

    private fun historyChanged() {
        _ui.update { it.copy(canUndo = hIndex > 0, canRedo = hIndex < history.size - 1) }
        val dir = projectDir ?: return
        saveRequests.value = dir to _ui.value.doc
    }

    /** The newest state to save; saved one at a time, intermediate states are skipped. */
    private val saveRequests = MutableStateFlow<Pair<File, EditorDoc>?>(null)
    @Volatile private var lastSaved: EditorDoc? = null

    init {
        viewModelScope.launch(Dispatchers.IO) {
            saveRequests.collectLatest { r ->
                r ?: return@collectLatest
                delay(400) // a burst of edits (strokes, undo) is saved once
                withContext(NonCancellable) { Project.saveDoc(r.first, r.second) }
                lastSaved = r.second
            }
        }
    }

    fun addOp(op: SelectionOp) = edit { d ->
        // "New" replaces the selection, so earlier operations no longer matter.
        d.copy(ops = if (op.mode == SelectMode.NEW) listOf(op) else d.ops + op)
    }

    /**
     * Changes the most recent selection step (e.g. its own sensitivity after a tap).
     * [commit] = false while a slider is dragged; call [commit] when it is released.
     */
    fun adjustLastOp(commit: Boolean = false, change: (SelectionOp) -> SelectionOp) {
        if (_ui.value.doc.ops.isEmpty()) return
        setLive { d -> d.copy(ops = d.ops.dropLast(1) + change(d.ops.last())) }
        if (commit) commit()
    }

    fun clearSelection() = edit { it.copy(ops = emptyList()) }

    fun addInkOp(op: InkOp) = edit { d -> d.copy(inkOps = d.inkOps + op) }

    fun clearInkOps() = edit { it.copy(inkOps = emptyList()) }

    fun addRetouch(op: RetouchOp) = edit { d -> d.copy(retouch = d.retouch + op) }

    fun clearRetouch() = edit { it.copy(retouch = emptyList()) }

    /** Edge fix brush stroke; painting switches the edge fix on. */
    fun addEdgeOp(op: InkOp) = edit { d ->
        d.copy(edgeOps = d.edgeOps + op, settings = d.settings.copy(edgeFix = true).toggled(Fx.RETOUCH, true))
    }

    fun clearEdgeOps() = edit { it.copy(edgeOps = emptyList()) }

    fun setInkView(on: Boolean) {
        if (_ui.value.inkView == on) return
        _ui.update { it.copy(inkView = on) }
        requestRender()
    }

    fun setMaskView(on: Boolean) {
        _ui.update { it.copy(maskView = on) }
        requestRender()
    }

    // ---------------- outline cleanup review ----------------

    /** Starts reviewing an outline cleanup: the preview shows what it would remove. */
    fun startCleanup(tolerance: Float?, gapClose: Float?, inner: Boolean = false) {
        _ui.update {
            it.copy(cleanup = SelectionOp(SelectTool.CLEANUP, SelectMode.ADD, emptyList(), tolerance = tolerance, gapClose = gapClose, inner = inner))
        }
        requestRender()
    }

    /** Changes the cleanup under review (sensitivity, protect strokes). */
    fun adjustCleanup(change: (SelectionOp) -> SelectionOp) {
        val c = _ui.value.cleanup ?: return
        _ui.update { it.copy(cleanup = change(c)) }
        requestRender()
    }

    fun cancelCleanup() {
        _ui.update { it.copy(cleanup = null) }
        requestRender()
    }

    fun applyCleanup() {
        val c = _ui.value.cleanup ?: return
        _ui.update { it.copy(cleanup = null) }
        addOp(c)
    }

    // ---------------- tools, colors ----------------

    fun saveTools(prefs: ToolPrefs) {
        val dir = projectDir ?: return
        val cur = _tools.value ?: return
        _tools.value = cur.first to prefs
        viewModelScope.launch(Dispatchers.IO) { ToolPrefs.save(dir, prefs) }
    }

    /** Color at normalized [x], [y]: the rendered preview, or the photo where that is transparent. */
    fun sampleColor(x: Float, y: Float): Int? {
        val s = _ui.value
        fun at(b: Bitmap?): Int? {
            if (b == null || x !in 0f..1f || y !in 0f..1f) return null
            val px = (x * b.width).toInt().coerceIn(0, b.width - 1)
            val py = (y * b.height).toInt().coerceIn(0, b.height - 1)
            return b.getPixel(px, py)
        }
        val c = at(s.preview)
        val picked = if (c != null && (c ushr 24) >= 128) c else at(s.original) ?: return null
        return picked or 0xFF000000.toInt()
    }

    // ---------------- presets ----------------

    fun movePreset(p: Preset, delta: Int) = presets.move(p, delta)

    /** Renders small previews of [list] with the current selection (latest request wins). */
    fun requestThumbnails(list: List<Preset>) {
        val src = _ui.value.original ?: return
        val doc = _ui.value.doc
        val key = listOf(list.map { it.id to it.settings }, doc.ops, doc.inkOps, doc.retouch, doc.edgeOps, loadedVersion)
        if (key == thumbKey) return
        thumbKey = key
        thumbJob?.cancel()
        thumbJob = viewModelScope.launch(Dispatchers.Default) {
            thumbMutex.withLock {
                val pipe = thumbPipeline ?: run {
                    val f = THUMB_MAX.toFloat() / max(src.width, src.height)
                    val small = Bitmap.createScaledBitmap(
                        src, max(1, (src.width * f).roundToInt()), max(1, (src.height * f).roundToInt()), true,
                    )
                    StickerPipeline(small)
                }.also { thumbPipeline = it }
                for (p in list) {
                    ensureActive()
                    val d = doc.copy(settings = p.settings).effective()
                    val bmp = runCatching { thumbRenderer.render(pipe.prepare(d), d.settings) }.getOrNull() ?: continue
                    _thumbs.update { it + (p.id to bmp) }
                }
            }
        }
    }

    fun applyPreset(p: Preset) {
        edit { it.copy(settings = p.settings) }
        _ui.update { it.copy(message = "Preset “${p.name}” applied") }
    }

    fun savePreset(name: String) {
        val n = name.trim().ifEmpty { return }
        presets.save(n, _ui.value.doc.settings)
        _ui.update { it.copy(message = "Preset “$n” saved") }
    }

    fun deletePreset(name: String) = presets.delete(name)

    fun clearMessage() = _ui.update { it.copy(message = null) }

    fun clearExportResult() = _ui.update { it.copy(exportResult = null) }

    fun clearShareRequest() = _ui.update { it.copy(shareRequest = null) }

    /**
     * Before adding shots: store the current selection in the project, so alignment and the
     * paper-light estimate can focus on the drawing.
     */
    fun prepareForShots(onReady: (String) -> Unit) {
        val dir = projectDir ?: return
        viewModelScope.launch(Dispatchers.Default) {
            mutex.withLock {
                pipeline?.currentMaskBitmap()?.let { Project.saveMask(dir, it) }
            }
            Project.saveDoc(dir, _ui.value.doc)
            withContext(Dispatchers.Main) { onReady(dir.name) }
        }
    }

    // ---------------- export ----------------

    /**
     * Re-runs the whole pipeline at full resolution and saves a transparent PNG to the gallery.
     * @param width target width in px (height follows the aspect ratio); null = as rendered
     * @param square 1:1 image: the sticker is fitted centered into a transparent square and
     *   [width] is its side length (null = the longer side as rendered)
     */
    /** [fromEditor]: at the editor's resolution, rendered from what the editor has prepared. */
    /** [share]: rendered to the cache and handed to the share sheet instead of the gallery. */
    fun export(width: Int? = null, square: Boolean = false, fromEditor: Boolean = false, share: Boolean = false) {
        val dir = projectDir ?: return
        if (_ui.value.exporting) return
        _ui.update { it.copy(exporting = true, exportProgress = 0f, exportStep = "Loading full-resolution image…", exportResult = null) }
        viewModelScope.launch(Dispatchers.Default) {
            val doc = _ui.value.doc
            val prefs = appPrefs.settings.value
            val format = prefs.exportFormat
            val workEdge = exportEdge(_ui.value, width, square)
            val t0 = System.nanoTime()
            fun ms() = (System.nanoTime() - t0) / 1_000_000
            fun step(p: Float, s: String) = _ui.update { it.copy(exportProgress = p, exportStep = s) }
            var size = 0 to 0
            var reduced = false
            // the preset thumbnails are not needed meanwhile: free their pipeline (rebuilt later)
            thumbJob?.cancel()
            thumbMutex.withLock {
                thumbPipeline?.close()
                thumbPipeline = null
                thumbKey = null
            }
            val result = runCatching {
                Log.i(EXPORT_TAG, "export ${dir.name}, width=$width, square=$square, ops=${doc.ops.size}, ink ops=${doc.inkOps.size}")
                fun renderAt(maxEdge: Int): Bitmap {
                    val full = BitmapIO.decode(File(dir, Project.SOURCE), maxEdge)
                    Log.i(EXPORT_TAG, "source ${full.width}x${full.height} (${ms()} ms), " + memInfo())
                    step(0.1f, "Cutting out and applying edits (${full.width} × ${full.height})…")
                    return StickerPipeline(full, lowMemory = true).use { p ->
                        val eff = doc.effective()
                        val layers = p.prepare(eff)
                        Log.i(EXPORT_TAG, "layers prepared (${ms()} ms), " + memInfo())
                        step(0.75f, "Rendering…")
                        GpuRenderer().use { it.render(layers, eff.settings) }
                    }
                }
                // out of memory: try again smaller rather than failing
                var out: Bitmap? = null
                // the preview already has everything prepared at a resolution that is enough:
                // render from it instead of redoing the cutout at a higher resolution
                val previewEdge = max(_ui.value.imageW, _ui.value.imageH)
                if (fromEditor || workEdge <= previewEdge) {
                    step(0.5f, "Rendering from the preview…")
                    out = mutex.withLock {
                        val p = pipeline ?: return@withLock null
                        val eff = doc.effective()
                        renderer.render(p.prepare(eff), eff.settings)
                    }
                    Log.i(EXPORT_TAG, "rendered from the preview pipeline ($previewEdge px, needed $workEdge)")
                }
                val sizes = listOf(workEdge, workEdge * 3 / 4, workEdge / 2).filter { it >= MIN_EXPORT_EDGE }.ifEmpty { listOf(workEdge) }
                Log.i(EXPORT_TAG, "working resolution $workEdge px (long edge)")
                for (edge in sizes) {
                    if (out != null) break
                    try {
                        out = renderAt(edge)
                        break
                    } catch (e: OutOfMemoryError) {
                        Log.w(EXPORT_TAG, "out of memory at $edge px (${memInfo()}), retrying smaller", e)
                        if (edge == sizes.last()) throw e
                        reduced = true
                        System.gc()
                    }
                }
                out!!
                Log.i(EXPORT_TAG, "rendered ${out.width}x${out.height} (${ms()} ms)")
                step(0.85f, "Trimming and scaling…")
                // trimmed before rotating (a smaller bitmap to rotate), and again after it
                var trimmed = trimTransparent(out, padding = 8)
                if (doc.rotation != 0f) {
                    trimmed = trimTransparent(rotateBitmap(trimmed, doc.rotation), padding = 8)
                    Log.i(EXPORT_TAG, "rotated by ${doc.rotation}°")
                }
                Log.i(EXPORT_TAG, "trimmed ${trimmed.width}x${trimmed.height}")
                val sized = when {
                    square -> fitSquare(trimmed, width ?: max(trimmed.width, trimmed.height))
                    width == null || width == trimmed.width -> trimmed
                    else -> scaleTo(trimmed, width, max(1, (trimmed.height.toLong() * width / trimmed.width).toInt()))
                }
                // the preview background behind it (formats without transparency: white when off)
                val final = when {
                    prefs.exportWithBackground -> withBackground(sized, prefs.background, prefs.customBackgroundArgb)
                    !format.alpha -> withBackground(sized, PreviewBackground.WHITE, 0)
                    else -> sized
                }
                size = final.width to final.height
                step(0.93f, "Saving ${format.label}…")
                val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                val suffix = if (square) "_${final.width}sq" else width?.let { "_$it" } ?: ""
                if (share) BitmapIO.saveForShare(getApplication(), final, "sticker_$stamp$suffix", format, prefs.exportQuality)
                else BitmapIO.exportToGallery(getApplication(), final, "sticker_$stamp$suffix", format, prefs.exportQuality)
            }
            result.onSuccess {
                Log.i(EXPORT_TAG, "saved $it (${ms()} ms)")
                if (reduced) _ui.update { u -> u.copy(message = "Not enough memory for full resolution: saved at a lower resolution") }
            }
                .onFailure { Log.e(EXPORT_TAG, "export failed after ${ms()} ms", it) }
            _ui.update {
                it.copy(
                    exporting = false,
                    exportProgress = 1f,
                    exportedUri = (if (share) null else result.getOrNull()) ?: it.exportedUri,
                    exportedMime = if (result.isSuccess && !share) format.mime else it.exportedMime,
                    shareRequest = if (share) result.getOrNull()?.let { u -> u to format.mime } else null,
                    // shared: only a failure is reported
                    exportResult = if (share && result.isSuccess) null else ExportResult(
                        result.getOrNull(), size.first, size.second,
                        result.exceptionOrNull()?.let { e -> e.message ?: e.javaClass.simpleName },
                        format,
                    ),
                )
            }
        }
    }

    /**
     * Long edge to process the photo at for an export of [width] px (square: the square's side).
     * Only as large as the sticker needs: its extent in the photo comes from the selection
     * outline (plus border); a 1024 px sticker does not need the full 16 MP photo. No width =
     * full resolution.
     */
    private fun exportEdge(ui: Ui, width: Int?, square: Boolean): Int {
        if (width == null) return StickerPipeline.EXPORT_MAX
        val (rw, rh) = stickerExtent(ui) ?: return StickerPipeline.EXPORT_MAX
        val extent = if (square) max(rw, rh) else rw
        val need = width * EXPORT_OVERSAMPLE / extent
        return need.toInt().coerceIn(MIN_EXPORT_EDGE, StickerPipeline.EXPORT_MAX)
    }

    /**
     * The sticker's width and height as fractions of the photo's long edge: from the selection
     * outline, border and padding included, as the rotated sticker's bounding box (rotation is
     * applied after rendering). null = nothing selected yet.
     */
    private fun stickerExtent(ui: Ui): Pair<Float, Float>? {
        if (ui.outline.isEmpty() || ui.imageW <= 0 || ui.imageH <= 0) return null
        var x0 = 1f; var y0 = 1f; var x1 = 0f; var y1 = 0f
        for (poly in ui.outline) {
            var i = 0
            while (i + 1 < poly.size) {
                x0 = min(x0, poly[i]); x1 = max(x1, poly[i])
                y0 = min(y0, poly[i + 1]); y1 = max(y1, poly[i + 1])
                i += 2
            }
        }
        if (x1 <= x0 || y1 <= y0) return null
        val long = max(ui.imageW, ui.imageH).toFloat()
        val short = min(ui.imageW, ui.imageH)
        // sticker extent as a fraction of the photo's long edge, border and padding included
        val border = (ui.doc.settings.effective().toPixels(short).borderPx + 8f) / long
        val w = (x1 - x0) * ui.imageW / long + 2 * border
        val h = (y1 - y0) * ui.imageH / long + 2 * border
        val rad = Math.toRadians(ui.doc.rotation.toDouble())
        val c = abs(cos(rad)).toFloat(); val s = abs(sin(rad)).toFloat()
        return (w * c + h * s) to (w * s + h * c)
    }

    /**
     * Roughly the saved image's size in px for an export [width] (as [AppSettings.exportWidth])
     * and [square], for the file size estimate. null = not known yet.
     */
    fun estimateExportPixels(ui: Ui, width: Int, square: Boolean): Pair<Int, Int>? {
        val (fw, fh) = stickerExtent(ui) ?: return null
        val long = when (width) {
            -1 -> max(ui.imageW, ui.imageH)
            0 -> if (ui.sourceLongEdge > 0) min(ui.sourceLongEdge, StickerPipeline.EXPORT_MAX) else return null
            else -> 0
        }
        return when {
            square -> {
                val side = if (width > 0) width else (max(fw, fh) * long).roundToInt()
                side to side
            }
            width > 0 -> width to max(1, (width * fh / fw).roundToInt())
            else -> (fw * long).roundToInt() to (fh * long).roundToInt()
        }
    }

    private fun editorResolution() =
        appPrefs.settings.value.editorResolution.coerceIn(AppSettings.EDITOR_RESOLUTIONS.first(), StickerPipeline.EXPORT_MAX)

    private fun memInfo(): String {
        val r = Runtime.getRuntime()
        val used = (r.totalMemory() - r.freeMemory()) / 1_048_576
        return "heap ${used}/${r.maxMemory() / 1_048_576} MB"
    }

    /** Fits [bmp] (aspect kept) centered into a transparent [side] × [side] square. */
    private fun fitSquare(bmp: Bitmap, side: Int): Bitmap {
        val f = side.toDouble() / max(bmp.width, bmp.height)
        val w = max(1, (bmp.width * f).roundToInt()).coerceAtMost(side)
        val h = max(1, (bmp.height * f).roundToInt()).coerceAtMost(side)
        val scaled = if (w == bmp.width && h == bmp.height) bmp else scaleTo(bmp, w, h)
        val out = Bitmap.createBitmap(side, side, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(out).drawBitmap(scaled, ((side - w) / 2).toFloat(), ((side - h) / 2).toFloat(), null)
        return out
    }

    /** Scales to [width] × [height]; area averaging when shrinking, cubic when enlarging. */
    private fun scaleTo(bmp: Bitmap, width: Int, height: Int): Bitmap {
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
     * Rotates [bmp] by [deg] degrees clockwise (bilinear) onto a transparent bitmap large enough
     * for the whole rotated image.
     */
    private fun rotateBitmap(bmp: Bitmap, deg: Float): Bitmap {
        val m = android.graphics.Matrix().apply { setRotate(deg) }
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
    private fun withBackground(bmp: Bitmap, bg: PreviewBackground, customArgb: Int): Bitmap {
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
    private fun trimTransparent(bmp: Bitmap, padding: Int): Bitmap {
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

    override fun onCleared() {
        // a save still waiting: write it (the scope is gone)
        saveRequests.value?.let { (dir, doc) -> if (doc !== lastSaved) Thread { Project.saveDoc(dir, doc) }.start() }
        renderer.close()
        pipeline?.close()
        thumbRenderer.close()
        thumbPipeline?.close()
    }

    companion object {
        private const val EXPORT_TAG = "Export"
        /** Export never works below this long edge (unless the photo is smaller). */
        private const val MIN_EXPORT_EDGE = 1200
        /** Working resolution over the output size (resampled down at the end: crisper). */
        private const val EXPORT_OVERSAMPLE = 1.25f
        private const val MAX_HISTORY = 100
        private const val THUMB_MAX = 220
        /** Pause after the last change before the project's picture is updated. */
        private const val ICON_DELAY_MS = 700L
    }
}

/** Angle in -180..180 degrees. */
internal fun normalizeDegrees(deg: Float): Float {
    var r = deg % 360f
    if (r > 180f) r -= 360f
    if (r <= -180f) r += 360f
    return r
}

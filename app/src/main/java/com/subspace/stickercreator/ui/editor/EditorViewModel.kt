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
import com.subspace.stickercreator.data.CutElement
import com.subspace.stickercreator.data.ElementProjects
import com.subspace.stickercreator.data.ElementShape
import com.subspace.stickercreator.image.ElementShapes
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
import com.subspace.stickercreator.image.StickerExport.fitSquare
import com.subspace.stickercreator.image.StickerExport.rotateBitmap
import com.subspace.stickercreator.image.StickerExport.scaleTo
import com.subspace.stickercreator.image.StickerExport.trimTransparent
import com.subspace.stickercreator.image.StickerExport.withBackground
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
        /** Stickers saved (more than one: each element on its own). */
        val count: Int = 1,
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
        val shareRequest: Pair<List<Uri>, String>? = null,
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
        /** Cutout tab, elements: each element's outline and bounds, by [CutElement.id]. */
        val elementShapes: Map<Long, ElementShapes.Shape> = emptyMap(),
        /** Elements whose project is being created. */
        val creatingElements: Set<Long> = emptySet(),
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
        // element outlines: worked out again for the elements that changed
        viewModelScope.launch(Dispatchers.Default) {
            val cache = HashMap<Long, Pair<Any, ElementShapes.Shape>>()
            _ui.map { Triple(it.doc.elements, it.imageW, it.imageH) }.distinctUntilChanged().collectLatest { (els, w, h) ->
                if (w <= 0 || h <= 0) return@collectLatest
                val shapes = els.associate { e ->
                    val key = listOf(e.shapes, w, h)
                    val shape = cache[e.id]?.takeIf { it.first == key }?.second
                        ?: runCatching { ElementShapes.compute(e, w, h) }.getOrElse { ElementShapes.Shape(emptyList(), null) }
                    cache[e.id] = key to shape
                    e.id to shape
                }
                cache.keys.retainAll(shapes.keys)
                _ui.update { it.copy(elementShapes = shapes) }
            }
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
        if (state.doc.transformed) b = trimTransparent(rotateBitmap(b, state.doc.rotation, state.doc.flipH, state.doc.flipV), padding = 0)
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

    /**
     * Mirrors the sticker as it is shown: left-right ([horizontal]) or top-bottom, on screen.
     * The flip is stored in the photo's own frame (before the rotation), so the angle changes
     * sign to keep the mirror axis on screen. Display / export only, one undo step.
     */
    fun toggleFlip(horizontal: Boolean) {
        _ui.update {
            val d = it.doc
            var f = (if (horizontal) d.copy(flipH = !d.flipH) else d.copy(flipV = !d.flipV)).copy(rotation = -d.rotation)
            // both mirrors together are a half turn: kept as that (at most one flag set)
            if (f.flipH && f.flipV) f = f.copy(flipH = false, flipV = false, rotation = f.rotation + 180f)
            it.copy(doc = f.copy(rotation = normalizeDegrees(f.rotation)), exportedUri = null)
        }
        commit()
    }

    /** Back to no rotation and no flip (one undo step). */
    fun resetTransform() {
        _ui.update { it.copy(doc = it.doc.copy(rotation = 0f, flipH = false, flipV = false), exportedUri = null) }
        commit()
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

    // ---------------- elements (Cutout tab) ----------------

    /** Element changes: one undo step each; nothing to re-render (only the outlines change). */
    private fun editElements(change: (List<CutElement>) -> List<CutElement>) {
        _ui.update { it.copy(doc = it.doc.copy(elements = change(it.doc.elements))) }
        commit()
    }

    /** Adds an empty element and returns its id. */
    fun newElement(): Long {
        val els = _ui.value.doc.elements
        val id = max(System.currentTimeMillis(), (els.maxOfOrNull { it.id } ?: 0L) + 1)
        val n = (els.mapNotNull { it.name.removePrefix("Element ").toIntOrNull() }.maxOrNull() ?: 0) + 1
        editElements { it + CutElement(id, "Element $n") }
        return id
    }

    /**
     * Adds a lasso loop to element [id] ([mode] add or remove). No such element: an added loop
     * starts a new one. Returns the element's id (null = nothing changed).
     */
    fun addElementShape(id: Long?, mode: SelectMode, points: List<Float>): Long? =
        addElementShapes(id, mode, listOf(points))

    /** As [addElementShape], several loops in one undo step. */
    private fun addElementShapes(id: Long?, mode: SelectMode, loops: List<List<Float>>): Long? {
        val valid = loops.filter { it.size >= 6 }
        if (valid.isEmpty()) return null
        val target = id?.takeIf { i -> _ui.value.doc.elements.any { it.id == i } }
            ?: if (mode == SelectMode.SUBTRACT) return null else newElement()
        val m = if (mode == SelectMode.SUBTRACT) SelectMode.SUBTRACT else SelectMode.ADD
        val shapes = valid.map { ElementShape(m, it) }
        // (a new element's own step is merged into this one: one undo step)
        if (target != id) {
            _ui.update { u -> u.copy(doc = u.doc.copy(elements = u.doc.elements.map { if (it.id == target) it.copy(shapes = shapes) else it })) }
            if (hIndex >= 0) history[hIndex] = _ui.value.doc
            historyChanged()
        } else {
            editElements { list -> list.map { if (it.id == target) it.copy(shapes = it.shapes + shapes) else it } }
        }
        return target
    }

    /**
     * Tap tool for elements: the drawing under normalized [x], [y] (found as the Select tab's
     * Tap tool finds it) is added to / cut from element [id] (or starts a new one); [onDone]
     * gets the element's id.
     */
    fun tapElement(id: Long?, mode: SelectMode, x: Float, y: Float, onDone: (Long?) -> Unit) {
        viewModelScope.launch(Dispatchers.Default) {
            val loops = runCatching {
                mutex.withLock {
                    val p = pipeline ?: return@withLock null
                    val region = p.tapRegion(x, y) ?: return@withLock null
                    try {
                        val grow = min(region.cols(), region.rows()) * 0.006
                        ElementShapes.loops(region, grow)
                    } finally {
                        region.release()
                    }
                }
            }.onFailure { Log.w(EXPORT_TAG, "element tap failed", it) }.getOrNull()
            withContext(Dispatchers.Main) {
                if (loops.isNullOrEmpty()) {
                    _ui.update { it.copy(message = "No drawing found there") }
                    onDone(null)
                } else {
                    onDone(addElementShapes(id, mode, loops))
                }
            }
        }
    }

    /**
     * Up arrow: the direction from the center of element [id] (none: the one whose center is
     * nearest) to normalized [x], [y] becomes "up" when the element is saved on its own.
     * [snap] rounds the angle (increment snapping). Returns the element's id.
     */
    fun setElementUp(id: Long?, x: Float, y: Float, snap: (Float) -> Float): Long? {
        val u = _ui.value
        if (u.imageW <= 0) return null
        fun center(e: CutElement) = u.elementShapes[e.id]?.bounds?.let { b -> ((b[0] + b[2]) / 2) to ((b[1] + b[3]) / 2) }
        val target = u.doc.elements.firstOrNull { it.id == id && center(it) != null }
            ?: u.doc.elements.filter { center(it) != null }.minByOrNull { e ->
                val (cx, cy) = center(e)!!
                val dx = (cx - x) * u.imageW; val dy = (cy - y) * u.imageH
                dx * dx + dy * dy
            }
        if (target == null) {
            _ui.update { it.copy(message = "Mark an element first") }
            return null
        }
        val (cx, cy) = center(target)!!
        // in pixels (the aspect ratio matters), in the mirrored frame the rotation applies to
        var dx = (x - cx) * u.imageW
        var dy = (y - cy) * u.imageH
        if (dx * dx + dy * dy < 1f) return target.id
        if (u.doc.flipH) dx = -dx
        if (u.doc.flipV) dy = -dy
        // turned clockwise by r, the arrow's angle a becomes a + r: up is -90°
        val a = Math.toDegrees(kotlin.math.atan2(dy.toDouble(), dx.toDouble())).toFloat()
        val r = normalizeDegrees(snap(normalizeDegrees(-90f - a)))
        editElements { list -> list.map { if (it.id == target.id) it.copy(rotation = r) else it } }
        return target.id
    }

    /** Element [id] back to the project's rotation. */
    fun resetElementRotation(id: Long) = editElements { list -> list.map { if (it.id == id) it.copy(rotation = null) else it } }

    /** Removes every loop of element [id] (it stays in the list, empty). */
    fun resetElement(id: Long) = editElements { list -> list.map { if (it.id == id) it.copy(shapes = emptyList()) else it } }

    fun deleteElement(id: Long) = editElements { list -> list.filter { it.id != id } }

    fun renameElement(id: Long, name: String) {
        val n = name.trim().ifEmpty { return }
        editElements { list -> list.map { if (it.id == id) it.copy(name = n) else it } }
    }

    /**
     * Makes a project of its own from each element in [ids] (empty ones are skipped): the photo
     * cropped to the element, with this project's settings.
     */
    fun createElementProjects(ids: Collection<Long>) {
        val dir = projectDir ?: return
        if (_ui.value.creatingElements.isNotEmpty()) return
        val doc = _ui.value.doc
        val list = doc.elements.filter { it.id in ids && it.shapes.any { s -> s.mode == SelectMode.ADD } }
        if (list.isEmpty()) {
            _ui.update { it.copy(message = "Draw a loop around the element first") }
            return
        }
        _ui.update { it.copy(creatingElements = list.map { e -> e.id }.toSet()) }
        viewModelScope.launch(Dispatchers.Default) {
            val made = LinkedHashMap<Long, String>()
            val result = runCatching {
                val src = BitmapIO.decode(File(dir, Project.SOURCE), Int.MAX_VALUE)
                for (e in list) {
                    ElementProjects.create(getApplication(), dir, src, doc, e)?.let { made[e.id] = it }
                    _ui.update { it.copy(creatingElements = it.creatingElements - e.id) }
                }
            }
            result.onFailure { Log.e(EXPORT_TAG, "creating element projects failed", it) }
            withContext(Dispatchers.Main) {
                val names = list.filter { it.id in made }.map { it.name }
                val msg = when {
                    result.isFailure -> "Could not create the project: ${result.exceptionOrNull()?.message ?: "error"}" +
                        if (made.isNotEmpty()) " (${made.size} created)" else ""
                    names.size == 1 -> "Project for “${names[0]}” created"
                    else -> "${names.size} projects created"
                }
                // which project each element became (saved with the document)
                _ui.update { u ->
                    u.copy(
                        creatingElements = emptySet(),
                        message = msg,
                        doc = u.doc.copy(elements = u.doc.elements.map { e -> made[e.id]?.let { e.copy(projectId = it) } ?: e }),
                    )
                }
                if (made.isNotEmpty()) commit()
            }
        }
    }

    /** Whether the project made from an element still exists. */
    fun projectExists(id: String): Boolean = File(WorkFiles.projectDir(getApplication(), id), "manifest.json").exists()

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
    /** [elements]: every element (with an area) saved as a sticker of its own, same settings. */
    fun export(width: Int? = null, square: Boolean = false, fromEditor: Boolean = false, share: Boolean = false, elements: Boolean = false) {
        val dir = projectDir ?: return
        if (_ui.value.exporting) return
        _ui.update { it.copy(exporting = true, exportProgress = 0f, exportStep = "Loading full-resolution image…", exportResult = null) }
        viewModelScope.launch(Dispatchers.Default) {
            val ui0 = _ui.value
            val doc = ui0.doc
            val prefs = appPrefs.settings.value
            val format = prefs.exportFormat
            // what is saved: the whole sticker, or each element on its own (name, doc, its outline)
            val jobs: List<Triple<String?, EditorDoc, Ui>> = if (!elements) listOf(Triple(null, doc, ui0)) else {
                doc.elements.mapNotNull { e ->
                    val shape = ui0.elementShapes[e.id]?.takeIf { it.bounds != null } ?: return@mapNotNull null
                    // its own rotation (Up arrow), else the project's
                    val d = doc.copy(clip = e.shapes, rotation = e.rotation ?: doc.rotation)
                    Triple(e.name, d, ui0.copy(doc = d, outline = shape.outline))
                }
            }
            val t0 = System.nanoTime()
            fun ms() = (System.nanoTime() - t0) / 1_000_000
            var size = 0 to 0
            var reduced = false
            // the preset thumbnails are not needed meanwhile: free their pipeline (rebuilt later)
            thumbJob?.cancel()
            thumbMutex.withLock {
                thumbPipeline?.close()
                thumbPipeline = null
                thumbKey = null
            }
            val saved = ArrayList<Uri>()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            // One pipeline for all stickers: the photo is decoded and processed (paper, colors,
            // detail, ink, segmentation, selection, retouching) once; each element only redoes
            // what depends on its cut (mask, border, edge fix) and the render. Worked at the
            // resolution the most demanding sticker needs.
            val workEdge = jobs.maxOfOrNull { exportEdge(it.third, width, square) } ?: StickerPipeline.EXPORT_MAX
            val previewEdge = max(ui0.imageW, ui0.imageH)
            val fromPreview = fromEditor || workEdge <= previewEdge
            val sizes = listOf(workEdge, workEdge * 3 / 4, workEdge / 2).filter { it >= MIN_EXPORT_EDGE }.ifEmpty { listOf(workEdge) }
            var sizeIndex = 0
            var shared: StickerPipeline? = null
            var gpu: GpuRenderer? = null
            Log.i(EXPORT_TAG, "export ${dir.name}: ${jobs.size} sticker(s), width=$width, square=$square, working edge $workEdge px" +
                if (fromPreview) " (from the preview, $previewEdge px)" else "")
            val result = runCatching {
                require(jobs.isNotEmpty()) { "No element has an area yet" }
                try {
                jobs.forEachIndexed { index, (name, jobDoc, _) ->
                    // progress of this sticker within all of them
                    fun step(p: Float, s: String) = _ui.update {
                        it.copy(
                            exportProgress = (index + p) / jobs.size,
                            exportStep = if (name == null) s else "$name (${index + 1} / ${jobs.size}): $s",
                        )
                    }
                    val eff = jobDoc.effective()
                    var out: Bitmap? = null
                    if (fromPreview) {
                        // the preview already has everything prepared at a resolution that is enough
                        step(0.5f, "Rendering from the preview…")
                        out = mutex.withLock {
                            val p = pipeline ?: return@withLock null
                            renderer.render(p.prepare(eff), eff.settings)
                        }
                    }
                    // out of memory: the shared pipeline is rebuilt smaller and the sticker retried
                    while (out == null) {
                        try {
                            val p = shared ?: run {
                                val full = BitmapIO.decode(File(dir, Project.SOURCE), sizes[sizeIndex])
                                Log.i(EXPORT_TAG, "source ${full.width}x${full.height} (${ms()} ms), " + memInfo())
                                StickerPipeline(full, lowMemory = true)
                            }.also { shared = it }
                            step(0.1f, if (index == 0) "Cutting out and applying edits…" else "Cutting out…")
                            val layers = p.prepare(eff)
                            Log.i(EXPORT_TAG, "layers prepared (${ms()} ms), " + memInfo())
                            step(0.75f, "Rendering…")
                            out = (gpu ?: GpuRenderer().also { gpu = it }).render(layers, eff.settings)
                        } catch (e: OutOfMemoryError) {
                            Log.w(EXPORT_TAG, "out of memory at ${sizes[sizeIndex]} px (${memInfo()}), retrying smaller", e)
                            shared?.close(); shared = null
                            if (sizeIndex >= sizes.lastIndex) throw e
                            sizeIndex++
                            reduced = true
                            System.gc()
                        }
                    }
                    out!!
                    Log.i(EXPORT_TAG, "rendered ${out.width}x${out.height} (${ms()} ms)")
                    step(0.85f, "Trimming and scaling…")
                    // trimmed before rotating (a smaller bitmap to rotate), and again after it
                    var trimmed = trimTransparent(out, padding = 8)
                    if (jobDoc.transformed) {
                        trimmed = trimTransparent(rotateBitmap(trimmed, jobDoc.rotation, jobDoc.flipH, jobDoc.flipV), padding = 8)
                        Log.i(EXPORT_TAG, "rotated by ${jobDoc.rotation}°, flipH=${jobDoc.flipH}, flipV=${jobDoc.flipV}")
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
                    val suffix = if (square) "_${final.width}sq" else width?.let { "_$it" } ?: ""
                    val part = name?.let { "_" + it.replace(Regex("[^A-Za-z0-9_-]"), "_") } ?: ""
                    val fileName = "sticker_$stamp$part$suffix"
                    saved += if (share) BitmapIO.saveForShare(getApplication(), final, fileName, format, prefs.exportQuality)
                    else BitmapIO.exportToGallery(getApplication(), final, fileName, format, prefs.exportQuality)
                }
                } finally {
                    shared?.close()
                    gpu?.close()
                }
                saved.toList()
            }
            result.onSuccess {
                Log.i(EXPORT_TAG, "saved $it (${ms()} ms)")
                if (reduced) _ui.update { u -> u.copy(message = "Not enough memory for full resolution: saved at a lower resolution") }
            }
                .onFailure { Log.e(EXPORT_TAG, "export failed after ${ms()} ms", it) }
            // the preview pipeline was prepared for single elements: back to the whole sticker
            if (elements) requestRender()
            val uris = result.getOrNull().orEmpty()
            _ui.update {
                it.copy(
                    exporting = false,
                    exportProgress = 1f,
                    exportedUri = (if (share || uris.size != 1) null else uris[0]) ?: it.exportedUri,
                    exportedMime = if (result.isSuccess && !share) format.mime else it.exportedMime,
                    shareRequest = if (share && uris.isNotEmpty()) uris to format.mime else null,
                    // shared: only a failure is reported
                    exportResult = if (share && result.isSuccess) null else ExportResult(
                        uris.firstOrNull(), size.first, size.second,
                        result.exceptionOrNull()?.let { e -> e.message ?: e.javaClass.simpleName },
                        format,
                        count = uris.size,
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

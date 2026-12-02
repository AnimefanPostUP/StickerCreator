package com.subspace.stickercreator.ui.scan

import android.graphics.Bitmap
import androidx.compose.material.icons.filled.Compare
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.ui.graphics.drawscope.DrawScope
import com.subspace.stickercreator.ui.common.CompareHandle
import com.subspace.stickercreator.ui.common.CompareState
import com.subspace.stickercreator.ui.common.drawCompare
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AddAPhoto
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.FitScreen
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.subspace.stickercreator.ui.common.CameraPane
import com.subspace.stickercreator.ui.common.CompactSlider
import com.subspace.stickercreator.ui.common.CompactToggle
import com.subspace.stickercreator.ui.common.CropPane
import com.subspace.stickercreator.ui.common.PreviewBackground
import com.subspace.stickercreator.ui.common.ZoomState
import com.subspace.stickercreator.ui.common.drawPreviewBackground
import com.subspace.stickercreator.ui.common.fitRect
import com.subspace.stickercreator.ui.common.zoomAndTools

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScanScreen(
    projectId: String,
    onFinished: (projectId: String) -> Unit,
    onBack: () -> Unit,
    vm: ScanViewModel = viewModel(),
) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    LaunchedEffect(projectId) { vm.open(projectId) }

    if (ui.loading) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        return
    }

    if (ui.phase == ScanViewModel.Phase.CAMERA) {
        BackHandler { if (ui.hasReference) vm.closeCamera() else onBack() }
        CameraPane(
            title = if (ui.hasReference) "Shot ${ui.frames + 2}" else "Reference shot",
            hint = if (ui.hasReference && ui.detailMode) "Detail mode: move closer to a part of the drawing (keep some lines in view); sharper areas are merged in."
            else if (ui.hasReference) "Change the light or the angle a bit, keep the whole drawing in view."
            else "Lay the paper flat and fit the whole drawing in the frame. This shot defines the geometry.",
            busy = ui.busy,
            onShot = vm::onShot,
            onCancel = { if (ui.hasReference) vm.closeCamera() else onBack() },
            referenceRotation = ui.referenceRotation,
        )
        return
    }

    if (ui.phase == ScanViewModel.Phase.CROP && ui.cropSource != null) {
        BackHandler { vm.skipCrop() }
        CropPane(
            bitmap = ui.cropSource!!,
            busy = ui.busy,
            onApply = { turns, r -> vm.applyCrop(turns, r.l, r.t, r.r, r.b) },
            onSkip = vm::skipCrop,
        )
        return
    }

    val zoom = remember { ZoomState() }
    var showCoverage by remember { mutableStateOf(false) }
    var compare by remember { mutableStateOf(false) }
    /** false: before vs after the latest shot; true: reference picture vs stacked result. */
    var vsReference by remember { mutableStateOf(false) }
    val compareState = remember { CompareState() }
    val before = if (vsReference || ui.previous == null) ui.reference else ui.previous

    Column(Modifier.fillMaxSize()) {
        TopAppBar(
            title = { Text("Refine · ${ui.frames + 1} shots", fontSize = 18.sp) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back") } },
            actions = {
                IconToggleButton(compare, { compare = it }, enabled = ui.reference != null) {
                    Icon(Icons.Filled.Compare, "Compare before / after")
                }
                IconToggleButton(showCoverage, { showCoverage = it }, enabled = ui.coverage != null) {
                    Icon(Icons.Filled.GridOn, "Show coverage")
                }
                IconButton(onClick = zoom::reset, enabled = zoom.isZoomed) { Icon(Icons.Filled.FitScreen, "Fit") }
            },
        )
        Box(Modifier.weight(1f).fillMaxWidth().background(MaterialTheme.colorScheme.surfaceVariant)) {
            ResultView(
                ui, zoom, showCoverage,
                compare = if (compare) compareState else null,
                before = before,
                beforeLabel = if (vsReference || ui.previous == null) "Reference" else "Before last shot",
                afterLabel = if (ui.frames > 0) "Stacked · ${ui.frames + 1} shots" else "Reference",
            )
            if (compare) {
                Row(
                    Modifier.align(Alignment.BottomCenter).padding(8.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    FilterChip(
                        selected = !vsReference, onClick = { vsReference = false },
                        enabled = ui.previous != null,
                        label = { Text("Last shot", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface),
                    )
                    FilterChip(
                        selected = vsReference || ui.previous == null, onClick = { vsReference = true },
                        label = { Text("Stack vs reference", fontSize = 12.sp) },
                        colors = FilterChipDefaults.filterChipColors(containerColor = MaterialTheme.colorScheme.surface),
                    )
                }
            }
            if (ui.busy) CircularProgressIndicator(Modifier.align(Alignment.Center))
        }
        Surface(tonalElevation = 2.dp) {
            Column(
                Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (ui.message.isNotEmpty()) Text(ui.message, fontSize = 12.sp)
                Text(
                    buildString {
                        append("${ui.frames} extra shots stacked")
                        if (ui.rejected > 0) append(" · ${ui.rejected} rejected")
                        if (ui.tiltCorrected > 0f) append(" · angle corrected %.0f°".format(ui.tiltCorrected))
                    },
                    fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                CompactSlider(
                    "Glare rejection", ui.glare, 0f..1f, 0.6f,
                    onChange = vm::setGlareLive, onCommit = vm::commitGlare,
                )
                CompactToggle("Detail mode: close-ups add detail", ui.detailMode, vm::setDetailMode)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = vm::discardLast, enabled = ui.frames > 0 && !ui.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.AutoMirrored.Filled.Undo, null, Modifier.size(18.dp))
                        Text(" Discard last", fontSize = 13.sp)
                    }
                    FilledTonalButton(onClick = vm::openCamera, enabled = !ui.busy, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Filled.AddAPhoto, null, Modifier.size(18.dp))
                        Text(" Add shot", fontSize = 13.sp)
                    }
                    Button(
                        onClick = { ui.projectId?.let(onFinished) }, enabled = !ui.busy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.Check, null, Modifier.size(18.dp))
                        Text(" Finish", fontSize = 13.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultView(
    ui: ScanViewModel.Ui,
    zoom: ZoomState,
    showCoverage: Boolean,
    compare: CompareState?,
    before: Bitmap?,
    beforeLabel: String,
    afterLabel: String,
) {
    var size by remember { mutableStateOf(IntSize.Zero) }
    val bmp = ui.result
    val image = remember(bmp) { bmp?.asImageBitmap() }
    val beforeImage = remember(before) { before?.asImageBitmap() }
    fun display() = zoom.display(fitRect(size, bmp?.width ?: 1, bmp?.height ?: 1))
    Box(Modifier.fillMaxSize().clipToBounds()) {
    Canvas(
        Modifier.fillMaxSize().clipToBounds()
            .onSizeChanged { size = it }
            .zoomAndTools(zoom, toolActive = false),
    ) {
        if (bmp == null || image == null) return@Canvas
        val d = zoom.display(fitRect(size, bmp.width, bmp.height))
        drawPreviewBackground(d, PreviewBackground.CHECKER_LIGHT, 0f)
        val drawAfter: DrawScope.() -> Unit = {
            drawImage(
                image,
                dstOffset = IntOffset(d.left.toInt(), d.top.toInt()),
                dstSize = IntSize(d.width.toInt(), d.height.toInt()),
            )
        }
        if (compare != null && beforeImage != null) drawCompare(compare, d, beforeImage, drawAfter) else drawAfter()
        val cov = ui.coverage
        if (showCoverage && cov != null) {
            val g = ScanViewModel.COVERAGE_GRID
            val cw = d.width / g
            val ch = d.height / g
            for (y in 0 until g) for (x in 0 until g) {
                val t = ((cov[y * g + x] - 1f) / 5f).coerceIn(0f, 1f) // 1 shot = red, 6+ = green
                drawRect(
                    Color(red = 1f - t, green = t, blue = 0.1f, alpha = 0.3f),
                    topLeft = Offset(d.left + x * cw, d.top + y * ch), size = Size(cw - 1f, ch - 1f),
                )
            }
        }
    }
    if (compare != null && beforeImage != null && bmp != null && size.width > 0) {
        CompareHandle(compare, size.width, { display() }, beforeLabel, afterLabel, labelTop = 8.dp)
    }
    }
}

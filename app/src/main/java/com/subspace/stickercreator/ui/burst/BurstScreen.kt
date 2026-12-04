package com.subspace.stickercreator.ui.burst

import com.subspace.stickercreator.ui.common.CameraScrims
import com.subspace.stickercreator.ui.common.px
import com.subspace.stickercreator.ui.common.uprightResolution
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.material3.Switch
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import com.subspace.stickercreator.scan.Project
import com.subspace.stickercreator.ui.common.CropPane
import com.subspace.stickercreator.ui.common.CropRect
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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BurstMode
import androidx.compose.material.icons.filled.Close
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.subspace.stickercreator.scan.MotionStabilityMonitor
import com.subspace.stickercreator.ui.common.LevelMenu
import com.subspace.stickercreator.ui.common.VisualLevelingPanel
import com.subspace.stickercreator.ui.common.LevelingPanel
import com.subspace.stickercreator.ui.common.levelText
import com.subspace.stickercreator.ui.common.CameraPermissionGate
import com.subspace.stickercreator.ui.common.CameraRig
import com.subspace.stickercreator.ui.common.CameraView
import com.subspace.stickercreator.ui.common.StabilityBadge

/** Detail burst: hold still, capture a series of frames, merge them into a high-resolution picture. */
@Composable
fun BurstScreen(onDone: (projectId: String) -> Unit, onBack: () -> Unit, vm: BurstViewModel = viewModel()) {
    val ui by vm.ui.collectAsStateWithLifecycle()
    val ctx = LocalContext.current
    val monitor = remember { MotionStabilityMonitor(ctx) }
    val motion by monitor.state.collectAsStateWithLifecycle()
    var rig by remember { mutableStateOf<CameraRig?>(null) }
    var customDialog by remember { mutableStateOf(false) }
    var leveling by remember { mutableStateOf(false) }
    var visualLeveling by remember { mutableStateOf(false) }
    DisposableEffect(Unit) {
        monitor.start()
        onDispose { monitor.stop() }
    }
    LaunchedEffect(ui.phase, ui.projectId) {
        if (ui.phase == BurstViewModel.Phase.DONE) ui.projectId?.let(onDone)
    }
    val working = ui.phase == BurstViewModel.Phase.TARGET || ui.phase == BurstViewModel.Phase.CAPTURING ||
        ui.phase == BurstViewModel.Phase.PROCESSING
    BackHandler(enabled = working) { /* finish first; the burst is quick */ }
    // After the target shot: back = start over instead of leaving the screen
    BackHandler(enabled = ui.phase == BurstViewModel.Phase.ADJUST || ui.phase == BurstViewModel.Phase.AIM) { vm.reset() }
    BackHandler(enabled = leveling || visualLeveling) { leveling = false; visualLeveling = false }

    CameraPermissionGate {
        val preview = ui.targetPreview
        if (ui.phase == BurstViewModel.Phase.ADJUST && preview != null) {
            CropPane(
                bitmap = preview,
                busy = false,
                onApply = { _, rect -> vm.confirmBox(rect) },
                onSkip = { vm.confirmBox(CropRect.FULL) },
                title = "Target box: only this area is processed",
                sourceSize = ui.imageW to ui.imageH,
                resultInfo = { cw, ch ->
                    val s = min(ui.upscale.toDouble(), Project.BURST_MAX.toDouble() / max(1, max(cw, ch))).coerceAtLeast(1.0)
                    "result ${px((cw * s).roundToInt(), (ch * s).roundToInt())} px"
                },
                applyLabel = "Use box",
                skipLabel = "Whole image",
                allowRotate = false,
            )
            return@CameraPermissionGate
        }
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (ui.phase != BurstViewModel.Phase.PROCESSING) {
                CameraView(Modifier.fillMaxSize(), highQuality = false, lensSwitchEnabled = ui.phase == BurstViewModel.Phase.READY) { rig = it }
                CameraScrims(top = 340.dp)
            }
            // target box over the preview (preview is FIT_CENTER, same aspect as the photos)
            val box = ui.box
            if (box != null && (ui.phase == BurstViewModel.Phase.AIM || ui.phase == BurstViewModel.Phase.CAPTURING)) {
                Canvas(Modifier.fillMaxSize()) {
                    val vw = size.width; val vh = size.height
                    val iw = if (vw / vh > ui.aspect) vh * ui.aspect else vw
                    val ih = if (vw / vh > ui.aspect) vh else vw / ui.aspect
                    val ox = (vw - iw) / 2; val oy = (vh - ih) / 2
                    val tl = Offset(ox + box.l * iw, oy + box.t * ih)
                    val sz = Size((box.r - box.l) * iw, (box.b - box.t) * ih)
                    drawRect(Color.Black.copy(alpha = 0.5f), tl, sz, style = Stroke(5f * density))
                    drawRect(Color(0xFF7CFFB2), tl, sz, style = Stroke(2.5f * density))
                }
            }

            Column(Modifier.statusBarsPadding().padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { if (ui.phase == BurstViewModel.Phase.AIM) vm.reset() else onBack() },
                        enabled = !working,
                    ) { Icon(Icons.Filled.Close, "Cancel", tint = Color.White) }
                    Text("Detail burst", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    LevelMenu(monitor, enabled = ui.phase == BurstViewModel.Phase.READY, onSensor = { leveling = true }, onVisual = { visualLeveling = true })
                    StabilityBadge(motion.score, motion.isStable)
                }
                Text(
                    if (ui.phase == BurstViewModel.Phase.AIM) ui.message
                    else "Fill the frame with the drawing and hold still. The first shot outlines the drawing; " +
                        "only that area is processed, which makes the burst much faster. Blurry frames are skipped; " +
                        "glare is removed afterwards with \"Remove glare\".",
                    color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp),
                )
                // resolution: photo, target box and the merged result
                run {
                    val (w, h) = if (ui.imageW > 0) ui.imageW to ui.imageH else rig?.uprightResolution() ?: (0 to 0)
                    val box = ui.box
                    val text = when {
                        w == 0 -> null
                        box == null || ui.imageW == 0 ->
                            "Photo ${px(w, h)} px  ·  result: box × ${ui.upscale} (≤ ${Project.BURST_MAX} px)" + levelText(motion)
                        else -> {
                            val bw = ((box.r - box.l) * w).roundToInt()
                            val bh = ((box.b - box.t) * h).roundToInt()
                            val s = min(ui.upscale.toDouble(), Project.BURST_MAX.toDouble() / max(1, max(bw, bh))).coerceAtLeast(1.0)
                            "Photo ${px(w, h)}  ·  box ${px(bw, bh)}  →  result ${px((bw * s).roundToInt(), (bh * s).roundToInt())} px"
                        }
                    }
                    if (text != null) {
                        Text(text, color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 4.dp))
                    }
                }
                if (ui.phase == BurstViewModel.Phase.READY) {
                    Row(
                        Modifier.padding(start = 12.dp, end = 12.dp, top = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Frames", color = Color.White, fontSize = 12.sp)
                        val chipColors = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.5f), labelColor = Color.White)
                        for (n in BurstViewModel.PRESETS) {
                            FilterChip(
                                selected = ui.count == n, onClick = { vm.setCount(n) },
                                label = { Text("$n", fontSize = 12.sp) },
                                colors = chipColors,
                            )
                        }
                        val custom = ui.count !in BurstViewModel.PRESETS
                        FilterChip(
                            selected = custom, onClick = { customDialog = true },
                            label = { Text(if (custom) "${ui.count} ✎" else "Custom", fontSize = 12.sp) },
                            colors = chipColors,
                        )
                    }
                    Row(
                        Modifier.padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Upscale", color = Color.White, fontSize = 12.sp)
                        val chipColors = FilterChipDefaults.filterChipColors(containerColor = Color.Black.copy(alpha = 0.5f), labelColor = Color.White)
                        for (n in 2..4) {
                            FilterChip(
                                selected = ui.upscale == n, onClick = { vm.setUpscale(n) },
                                label = { Text("x$n", fontSize = 12.sp) },
                                colors = chipColors,
                            )
                        }
                    }
                    if (ui.upscale > 2) {
                        Text(
                            "x${ui.upscale} needs more frames to add real detail (about ${ui.upscale * ui.upscale * 2}+); " +
                                "the result is limited to ${Project.BURST_MAX} px.",
                            color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp, modifier = Modifier.padding(horizontal = 12.dp),
                        )
                    }
                    Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("Adjust box first", color = Color.White, fontSize = 12.sp)
                        Switch(ui.manualBox, vm::setManualBox, Modifier.scale(0.7f))
                    }
                }
                if (customDialog) {
                    var text by remember { mutableStateOf(ui.count.toString()) }
                    val value = text.toIntOrNull()
                    val valid = value != null && value in BurstViewModel.MIN_COUNT..BurstViewModel.MAX_COUNT
                    AlertDialog(
                        onDismissRequest = { customDialog = false },
                        title = { Text("Number of frames") },
                        text = {
                            OutlinedTextField(
                                text, { t -> text = t.filter(Char::isDigit).take(3) },
                                singleLine = true,
                                isError = !valid,
                                supportingText = {
                                    Text("${BurstViewModel.MIN_COUNT}–${BurstViewModel.MAX_COUNT}, including the target shot. More frames: more detail and less noise, but slower.")
                                },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            )
                        },
                        confirmButton = {
                            TextButton(enabled = valid, onClick = { vm.setCount(value!!); customDialog = false }) { Text("OK") }
                        },
                        dismissButton = { TextButton(onClick = { customDialog = false }) { Text("Cancel") } },
                    )
                }
                if (ui.phase == BurstViewModel.Phase.FAILED) {
                    Text(ui.message, color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.padding(12.dp))
                }
            }

            when (ui.phase) {
                BurstViewModel.Phase.PROCESSING, BurstViewModel.Phase.DONE -> {
                    Surface(
                        Modifier.align(Alignment.Center).padding(32.dp),
                        color = MaterialTheme.colorScheme.surface, shape = MaterialTheme.shapes.large,
                    ) {
                        Column(Modifier.padding(20.dp).width(260.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Building high-resolution picture", style = MaterialTheme.typography.titleSmall)
                            LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.fillMaxWidth())
                            Text(ui.message, fontSize = 12.sp)
                        }
                    }
                }
                else -> {
                    Column(
                        Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        when (ui.phase) {
                            BurstViewModel.Phase.TARGET -> Text("Target shot – hold still", color = Color.White)
                            BurstViewModel.Phase.CAPTURING -> {
                                Text("Frame ${ui.captured} / ${ui.count} · merged ${ui.merged} – hold still", color = Color.White)
                                LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.width(220.dp))
                            }
                            else -> Unit
                        }
                        if (ui.phase == BurstViewModel.Phase.FAILED) {
                            Button(onClick = vm::reset) { Text("Try again") }
                        } else {
                            LargeFloatingActionButton(onClick = {
                                val r = rig ?: return@LargeFloatingActionButton
                                vm.shoot(r) { monitor.state.value }
                            }) {
                                if (working) CircularProgressIndicator(Modifier.size(32.dp))
                                else Icon(Icons.Filled.BurstMode, if (ui.phase == BurstViewModel.Phase.AIM) "Start burst" else "Target shot")
                            }
                        }
                    }
                }
            }
            if (leveling) LevelingPanel(monitor, onClose = { leveling = false })
            if (visualLeveling) VisualLevelingPanel(monitor, rig, onClose = { visualLeveling = false })
        }
    }
}

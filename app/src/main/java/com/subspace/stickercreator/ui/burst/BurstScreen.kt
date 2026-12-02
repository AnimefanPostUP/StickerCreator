package com.subspace.stickercreator.ui.burst

import androidx.activity.compose.BackHandler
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
    DisposableEffect(Unit) {
        monitor.start()
        onDispose { monitor.stop() }
    }
    LaunchedEffect(ui.phase, ui.projectId) {
        if (ui.phase == BurstViewModel.Phase.DONE) ui.projectId?.let(onDone)
    }
    val working = ui.phase == BurstViewModel.Phase.CAPTURING || ui.phase == BurstViewModel.Phase.PROCESSING
    BackHandler(enabled = working) { /* finish first; the burst is quick */ }

    CameraPermissionGate {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            if (ui.phase != BurstViewModel.Phase.PROCESSING) {
                CameraView(Modifier.fillMaxSize(), highQuality = false) { rig = it }
            }

            Column(Modifier.statusBarsPadding().padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onBack, enabled = !working) { Icon(Icons.Filled.Close, "Cancel", tint = Color.White) }
                    Text("Detail burst", color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    StabilityBadge(motion.score, motion.isStable)
                }
                Text(
                    "Fill the frame with the drawing and hold the phone as still as you can. The tiny natural " +
                        "shake between frames is what adds detail; blurry frames are skipped. Glare is removed " +
                        "afterwards with \"Remove glare\".",
                    color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 12.dp),
                )
                if (ui.phase == BurstViewModel.Phase.READY) {
                    Row(Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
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
                                    Text("${BurstViewModel.MIN_COUNT}–${BurstViewModel.MAX_COUNT}. More frames: more detail and less noise, but slower.")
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
                        if (ui.phase == BurstViewModel.Phase.CAPTURING) {
                            Text("Frame ${ui.captured} / ${ui.count} – hold still", color = Color.White)
                            LinearProgressIndicator(progress = { ui.progress }, modifier = Modifier.width(220.dp))
                        }
                        if (ui.phase == BurstViewModel.Phase.FAILED) {
                            Button(onClick = vm::reset) { Text("Try again") }
                        } else {
                            LargeFloatingActionButton(onClick = {
                                val r = rig ?: return@LargeFloatingActionButton
                                vm.start(r) { monitor.state.value }
                            }) {
                                if (working) CircularProgressIndicator(Modifier.size(32.dp))
                                else Icon(Icons.Filled.BurstMode, "Start burst")
                            }
                        }
                    }
                }
            }
        }
    }
}

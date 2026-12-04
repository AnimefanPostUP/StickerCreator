package com.subspace.stickercreator.ui.common

import androidx.compose.foundation.clickable
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.height
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import kotlinx.coroutines.Job
import kotlin.math.atan2
import kotlin.math.sin
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.scan.LensSource
import com.subspace.stickercreator.scan.LevelCal
import com.subspace.stickercreator.scan.MotionStabilityMonitor
import com.subspace.stickercreator.scan.UndistortCache
import com.subspace.stickercreator.scan.VisualLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The camera screens' leveling button (top right): a menu with the two ways to measure the
 * offset (sensor: the phone lies flat; visual: photos of the scene) and removing the offset in use.
 */
@Composable
fun LevelMenu(monitor: MotionStabilityMonitor, enabled: Boolean, onSensor: () -> Unit, onVisual: () -> Unit) {
    val ctx = LocalContext.current
    val app = remember { AppPrefs.get(ctx) }
    val prefs by app.settings.collectAsStateWithLifecycle()
    val motion by monitor.state.collectAsStateWithLifecycle()
    val sessionBias by monitor.sessionBias.collectAsStateWithLifecycle()
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }, enabled = enabled) {
            Icon(
                Icons.Filled.Straighten, "Leveling",
                tint = if (motion.calibration != LevelCal.NONE) Color(0xFF7CFFB2) else Color.White,
            )
        }
        DropdownMenu(open, { open = false }) {
            DropdownMenuItem(
                text = { MenuText("Sensor leveling", "Lay the phone flat, turn it once") },
                leadingIcon = { Icon(Icons.Filled.PhoneAndroid, null) },
                onClick = { open = false; onSensor() },
            )
            DropdownMenuItem(
                text = { MenuText("Visual leveling", "Photos of the scene from 2–3 positions") },
                leadingIcon = { Icon(Icons.Filled.ViewInAr, null) },
                onClick = { open = false; onVisual() },
            )
            HorizontalDivider()
            val session = sessionBias != null
            DropdownMenuItem(
                text = {
                    MenuText(
                        "Remove offset",
                        when {
                            session && prefs.levelCalibrated -> "This session's and the remembered one"
                            session -> "The one used for this session"
                            prefs.levelCalibrated -> "The remembered one (%.1f°)".format(LevelResult.offsetDeg(prefs.levelBiasX, prefs.levelBiasY))
                            else -> "None in use"
                        },
                    )
                },
                leadingIcon = { Icon(Icons.Filled.DeleteOutline, null) },
                enabled = session || prefs.levelCalibrated,
                onClick = {
                    open = false
                    monitor.sessionBias.value = null
                    app.update { it.copy(levelCalibrated = false, levelBiasX = 0f, levelBiasY = 0f) }
                },
            )
        }
    }
}

@Composable
private fun MenuText(title: String, sub: String) {
    Column {
        Text(title, fontSize = 14.sp)
        Text(sub, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private enum class VisualPhase { IDLE, HOLD, MOVE, DONE }

/** Good photo pairs to collect, and photos to try at most, in the continuous motion. */
private const val TARGET_PAIRS = 6
private const val MAX_TRIES = 30

/**
 * Visual leveling over the live camera: one photo while holding still (the reference, with its
 * gravity), then photos taken continuously while the phone is slowly moved around above the
 * drawing; each one that matches gives the table's true angle to the camera ([VisualLevel]),
 * compared with the gravity sensor. "Use" applies the difference.
 */
@Composable
fun VisualLevelingPanel(monitor: MotionStabilityMonitor, rig: CameraRig?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = remember { AppPrefs.get(ctx) }
    val prefs by app.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    // the screen is in view: vibration only
    val signal = rememberLevelSignal(sound = false)
    val undistort = remember { UndistortCache() }
    var first by remember { mutableStateOf<VisualLevel.Frame?>(null) }
    val normals = remember { mutableStateListOf<DoubleArray>() }
    var phase by remember { mutableStateOf(VisualPhase.IDLE) }
    var tries by remember { mutableIntStateOf(0) }
    var message by remember { mutableStateOf<String?>(null) }
    var job by remember { mutableStateOf<Job?>(null) }
    // live feedback: the last photo's tracked / lost points over the preview, fading out
    var track by remember { mutableStateOf<VisualLevel.Track?>(null) }
    val trackAlpha = remember { Animatable(0f) }
    LaunchedEffect(track) {
        if (track == null) return@LaunchedEffect
        trackAlpha.snapTo(1f)
        trackAlpha.animateTo(0f, tween(1800, easing = LinearEasing))
    }
    // includes this table's slope: by default only for this session
    var remember by remember { mutableStateOf(false) }
    DisposableEffect(Unit) { onDispose { job?.cancel(); first?.close() } }

    fun reset() {
        job?.cancel(); job = null
        first?.close(); first = null
        normals.clear(); tries = 0; message = null; track = null
        phase = VisualPhase.IDLE
    }

    fun start() {
        val r = rig ?: return
        reset()
        phase = VisualPhase.HOLD
        job = scope.launch {
            // 1. the reference: steady, its gravity is the one compared
            withTimeoutOrNull(4000) { monitor.state.first { it.isStable } }
            val m0 = monitor.state.value
            val g = m0.rawGravity
            if (g == null) { message = "No gravity sensor reading"; phase = VisualPhase.IDLE; return@launch }
            val ref = runCatching {
                val (bmp, rot) = r.captureBitmap()
                withContext(Dispatchers.Default) {
                    VisualLevel.prepare(bmp, rot, r.lens, undistort, g, m0.rotation).also { bmp.recycle() }
                }
            }.getOrElse { e -> message = "Capture failed: ${e.message}"; phase = VisualPhase.IDLE; return@launch }
            first = ref
            signal(false)
            phase = VisualPhase.MOVE
            // 2. photos during the motion, each matched with the reference
            while (normals.size < TARGET_PAIRS && tries < MAX_TRIES) {
                val rot = monitor.state.value.rotation
                val outcome = runCatching {
                    val (bmp, rr) = r.captureBitmap()
                    withContext(Dispatchers.Default) {
                        val f = VisualLevel.prepare(bmp, rr, r.lens, undistort, g, rot)
                        bmp.recycle()
                        VisualLevel.planeNormal(ref, f).also { f.close() }
                    }
                }
                tries++
                outcome.onSuccess { o ->
                    o.track?.let { track = it }
                    if (o.result != null) normals += o.result.normal else message = o.failure?.reason
                }.onFailure { e -> message = "Capture failed: ${e.message}" }
            }
            signal(true)
            phase = VisualPhase.DONE
            if (normals.isEmpty()) message = "No usable views: ${message ?: "try again"}"
        }
    }

    val a = first
    val result = if (a != null && normals.isNotEmpty()) VisualLevel.offset(a, normals.toList()) else null

    Box(Modifier.fillMaxSize()) {
        // tracked points over the (fit-center) preview: green = found again, red = lost
        track?.let { tr -> TrackOverlay(tr, trackAlpha.value, Modifier.fillMaxSize()) }
        // the preview stays visible above: aim with it
        Row(
            Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.6f), contentColor = Color.White) {
                Text("Visual leveling", Modifier.padding(horizontal = 12.dp, vertical = 6.dp), fontWeight = FontWeight.Medium)
            }
            Box(Modifier.weight(1f))
            IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
        }
        Surface(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
            shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp),
            color = Color.Black.copy(alpha = 0.85f), contentColor = Color.White,
        ) {
            Column(
                Modifier.navigationBarsPadding().padding(16.dp).heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                when (phase) {
                    VisualPhase.IDLE -> Steps(
                        "1.  Hold the phone above the drawing, tap Start.",
                        "2.  After the buzz, slowly move it about 10–15 cm – keep the drawing in view.",
                        "3.  Three buzzes: done.",
                    )
                    VisualPhase.HOLD -> Text("Hold still…", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                    VisualPhase.MOVE -> {
                        Text("Now move slowly around", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        LinearProgressIndicator(
                            progress = { normals.size / TARGET_PAIRS.toFloat() },
                            modifier = Modifier.fillMaxWidth(), color = Color(0xFF7CFFB2),
                        )
                        Text(
                            "Good views ${normals.size} / $TARGET_PAIRS" +
                                (track?.let { "  ·  points tracked ${it.found} / ${it.total}" } ?: ""),
                            fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f),
                        )
                    }
                    VisualPhase.DONE -> Unit
                }
                if (phase != VisualPhase.DONE) MoveGuideAnimation(Modifier.fillMaxWidth().height(96.dp))
                message?.takeIf { phase != VisualPhase.IDLE || first == null }?.let {
                    Text(it, fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f))
                }
                if (result != null && phase == VisualPhase.DONE) {
                    Text("Offset: %.1f°".format(result.offsetDeg), fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Text(
                        "${result.pairs} views" + (if (result.pairs > 1) ", agreeing within %.1f°".format(result.spreadDeg) else "") +
                            ". Includes this table's slope.",
                        fontSize = 11.sp, color = Color.White.copy(alpha = 0.75f),
                    )
                    // the remembered sensor offset has no table slope in it: the difference is the
                    // table (in this phone direction) plus how the camera sits in the phone
                    if (prefs.levelCalibrated) {
                        val d = LevelResult.offsetDeg(result.biasX - prefs.levelBiasX, result.biasY - prefs.levelBiasY)
                        Text(
                            "%.1f° different from the remembered sensor leveling (that one leaves out the table's slope)".format(d),
                            fontSize = 11.sp, color = Color.White.copy(alpha = 0.75f),
                        )
                    }
                    val lensSource = rig?.lens?.source
                    if (lensSource == LensSource.ESTIMATED || lensSource == LensSource.FOCAL_ONLY) {
                        Text(
                            "This camera does not report its exact lens data: the visual result can be off by a degree or more.",
                            fontSize = 11.sp, color = Color(0xFFFFD54F),
                        )
                    }
                    Row(
                        Modifier.clickable { remember = !remember }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(remember, onCheckedChange = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text("Remember calibration", fontSize = 14.sp)
                            Text(
                                if (remember) "Kept for all future photos" else "Only for this camera screen",
                                fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f),
                            )
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    when (phase) {
                        VisualPhase.IDLE -> Button(onClick = ::start, enabled = rig != null) { Text("Start") }
                        VisualPhase.HOLD, VisualPhase.MOVE -> {
                            CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
                            // enough already: stop early
                            if (normals.size >= 2) {
                                Button(onClick = { job?.cancel(); signal(true); phase = VisualPhase.DONE }) { Text("Finish") }
                            }
                            OutlinedButton(onClick = ::reset) { Text("Cancel", color = Color.White) }
                        }
                        VisualPhase.DONE -> {
                            OutlinedButton(onClick = ::start) { Text("Again", color = Color.White) }
                            if (result != null) {
                                Button(onClick = {
                                    if (remember) {
                                        app.update { it.copy(levelCalibrated = true, levelBiasX = result.biasX, levelBiasY = result.biasY) }
                                        monitor.sessionBias.value = null
                                    } else {
                                        monitor.sessionBias.value = floatArrayOf(result.biasX, result.biasY)
                                    }
                                    onClose()
                                }) { Text("Use") }
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * The tracking sample of the last photo, mapped onto the fit-center preview: green dots for
 * points found again, red rings where lost points should be. [alpha] fades it out until the next.
 */
@Composable
private fun TrackOverlay(track: VisualLevel.Track, alpha: Float, modifier: Modifier) {
    if (alpha <= 0f) return
    Canvas(modifier) {
        val aspect = track.width.toFloat() / track.height
        val vw = size.width; val vh = size.height
        val iw = if (vw / vh > aspect) vh * aspect else vw
        val ih = if (vw / vh > aspect) vh else vw / aspect
        val ox = (vw - iw) / 2; val oy = (vh - ih) / 2
        val sx = iw / track.width; val sy = ih / track.height
        for (p in track.points) {
            val c = Offset(ox + p.x * sx, oy + p.y * sy)
            if (c.x < ox || c.y < oy || c.x > ox + iw || c.y > oy + ih) continue
            if (p.found) {
                drawCircle(Color.Black.copy(alpha = 0.5f * alpha), 6f * density, c)
                drawCircle(Color(0xFF7CFFB2).copy(alpha = alpha), 4f * density, c)
            } else {
                drawCircle(Color(0xFFFF5252).copy(alpha = alpha), 5f * density, c, style = Stroke(2f * density))
            }
        }
    }
}

@Composable
private fun Steps(vararg lines: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        lines.forEach { Text(it, fontSize = 13.sp, lineHeight = 17.sp) }
    }
}

/**
 * Looping side view in outlines: the picture on the table, the camera above it looking down
 * (dashed view lines) and sliding from side to side while it keeps the picture in view.
 */
@Composable
private fun MoveGuideAnimation(modifier: Modifier) {
    val t by rememberInfiniteTransition(label = "guide").animateFloat(
        0f, 1f, infiniteRepeatable(tween(16000, easing = LinearEasing), RepeatMode.Restart), label = "t",
    )
    Canvas(modifier) {
        val line = Color.White.copy(alpha = 0.85f)
        val dim = Color.White.copy(alpha = 0.35f)
        val sw = 1.8f * density
        val cx = size.width / 2
        val tableY = size.height * 0.88f
        // table and the picture lying on it
        drawLine(dim, Offset(size.width * 0.12f, tableY), Offset(size.width * 0.88f, tableY), sw)
        val picW = size.height * 0.9f
        val picH = 5f * density
        val picTop = tableY - picH
        drawRect(line, Offset(cx - picW / 2, picTop), Size(picW, picH), style = Stroke(sw))
        // camera: slides from side to side above, turning towards the picture, but (like a hand)
        // not quite enough near the ends, so its view loses the far points there
        val camY = size.height * 0.22f
        val drop = picTop - camY
        // a small shift: 15% of the height above the sheet to each side (about 10–15 cm in practice)
        val amp = drop * 0.15f
        val camX = cx + amp * sin(2 * Math.PI * t).toFloat()
        // view direction, degrees from straight down, positive = towards +x (right)
        val aim = 0.6f * Math.toDegrees(atan2((cx - camX).toDouble(), drop.toDouble())).toFloat()
        val half = Math.toDegrees(atan2(picW * 0.55, drop.toDouble())).toFloat()
        // a clockwise turn swings the lens (under the body) left: aiming right is a counter-clockwise turn
        val lens = rotateAround(Offset(camX, camY + 7f * density), Offset(camX, camY), -aim)
        // view cone down to the table
        val dash = PathEffect.dashPathEffect(floatArrayOf(5f * density, 4f * density))
        for (edge in listOf(aim - half, aim + half)) {
            val x = lens.x + kotlin.math.tan(Math.toRadians(edge.toDouble())).toFloat() * (tableY - lens.y)
            drawLine(dim, lens, Offset(x, tableY), sw * 0.8f, pathEffect = dash)
        }
        // tracking points on the picture: green while in view, red rings once lost
        val n = 7
        for (i in 0 until n) {
            val p = Offset(cx - picW / 2 + picW * (i + 0.5f) / n, picTop)
            val dir = Math.toDegrees(atan2((p.x - lens.x).toDouble(), (p.y - lens.y).toDouble())).toFloat()
            if (kotlin.math.abs(dir - aim) < half) {
                drawCircle(Color(0xFF7CFFB2), 3.5f * density, p)
            } else {
                drawCircle(Color(0xFFFF5252), 3.5f * density, p, style = Stroke(1.5f * density))
            }
        }
        rotate(-aim, Offset(camX, camY)) {
            val bw = 30f * density; val bh = 14f * density
            drawRoundRect(line, Offset(camX - bw / 2, camY - bh / 2), Size(bw, bh), CornerRadius(3f * density), style = Stroke(sw))
            drawCircle(line, 4.5f * density, Offset(camX, camY + bh / 2), style = Stroke(sw))
        }
        // motion arrows above the camera
        val ay = camY - 16f * density
        for (d in listOf(-1f, 1f)) {
            val tip = Offset(camX + d * 22f * density, ay)
            drawLine(dim, Offset(camX + d * 10f * density, ay), tip, sw)
            drawLine(dim, tip, Offset(tip.x - d * 4f * density, ay - 4f * density), sw)
            drawLine(dim, tip, Offset(tip.x - d * 4f * density, ay + 4f * density), sw)
        }
    }
}

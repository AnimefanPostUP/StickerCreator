package com.subspace.stickercreator.ui.common

import android.media.AudioManager
import android.media.ToneGenerator
import android.os.VibrationAttributes
import android.os.VibrationEffect
import android.os.VibratorManager
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.foundation.clickable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.subspace.stickercreator.data.AppPrefs
import com.subspace.stickercreator.scan.LevelCal
import com.subspace.stickercreator.scan.MotionSnapshot
import com.subspace.stickercreator.scan.MotionStabilityMonitor
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.StateFlow
import kotlin.math.atan
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.hypot
import kotlin.math.min

/**
 * Result of the two-position leveling: the phone lay flat on a table, then the same, turned on
 * the spot by [turnDeg] (a quarter, half or three-quarter turn). The sensor's own offset b is the
 * same in both positions; the table's slope t turns with the phone (in device coordinates by
 * -turnDeg). From g1 = b + t and g2 = b + R(-turn) t both follow: t = (I - R)^-1 (g1 - g2),
 * b = g1 - t. For a half turn that is simply: b = the mean, t = half the difference.
 */
data class LevelResult(val biasX: Float, val biasY: Float, val sensorDeg: Float, val tableDeg: Float, val turnDeg: Float) {
    companion object {
        fun of(g1: FloatArray, g2: FloatArray, turnDeg: Float): LevelResult {
            val phi = Math.toRadians(-turnDeg.toDouble())
            val c = cos(phi); val s = sin(phi)
            val dx = (g1[0] - g2[0]).toDouble(); val dy = (g1[1] - g2[1]).toDouble()
            // (I - R)^-1 with R the rotation by phi: 1 / (2 (1 - cos)) * [[1 - c, -s], [s, 1 - c]]
            val det = 2 * (1 - c)
            val tx = ((1 - c) * dx - s * dy) / det
            val ty = (s * dx + (1 - c) * dy) / det
            val bx = (g1[0] - tx).toFloat()
            val by = (g1[1] - ty).toFloat()
            val gz = (kotlin.math.abs(g1[2]) + kotlin.math.abs(g2[2])) / 2
            fun deg(h: Float) = Math.toDegrees(atan((h / gz).toDouble())).toFloat()
            return LevelResult(bx, by, deg(hypot(bx, by)), deg(hypot(tx, ty).toFloat()), turnDeg)
        }

        /** Tilt (degrees) that a stored offset stands for. */
        fun offsetDeg(bx: Float, by: Float) = Math.toDegrees(atan((hypot(bx, by) / 9.81f).toDouble())).toFloat()
    }
}

/**
 * How far the phone turned about its own z axis (the table's normal while it lies flat) from
 * orientation [q1] to [q2] (game rotation vector quaternions [w, x, y, z], device -> world):
 * degrees, -180..180, counter-clockwise seen from the screen side positive.
 */
private fun turnAboutZ(q1: FloatArray, q2: FloatArray): Float {
    // relative rotation in the device's own frame: conj(q1) * q2
    val w1 = q1[0]; val x1 = -q1[1]; val y1 = -q1[2]; val z1 = -q1[3]
    val w2 = q2[0]; val x2 = q2[1]; val y2 = q2[2]; val z2 = q2[3]
    val w = w1 * w2 - x1 * x2 - y1 * y2 - z1 * z2
    val z = w1 * z2 + x1 * y2 - y1 * x2 + z1 * w2
    var a = Math.toDegrees(2 * atan2(z.toDouble(), w.toDouble())).toFloat()
    while (a > 180f) a -= 360f
    while (a <= -180f) a += 360f
    return a
}

/**
 * [deg] as a clean quarter / half / three-quarter turn (the phone is turned against an edge, so
 * the true angle is one of them; the sensor only tells which), null when it is none of them
 * (within 20°) or no turn at all.
 */
private fun quarterTurn(deg: Float): Float? {
    val n = Math.round(deg / 90f)
    if (n % 4 == 0 || kotlin.math.abs(deg - n * 90f) > 20f) return null
    return n * 90f
}

private enum class LevelStep { INTRO, FIRST, SECOND, RESULT }

/**
 * Lying nearly flat the measuring way: screen-down (TYPE_GRAVITY points out of the back), or
 * with [flatBack] on its back (screen up).
 */
private fun MotionSnapshot.lyingFlat(flatBack: Boolean): Boolean {
    val z = rawGravity?.get(2) ?: return false
    return if (flatBack) z > 9.0f else z < -9.0f
}

/** Samples (every 20 ms) averaged per measurement: about 1.5 s. */
private const val WINDOW = 75

/**
 * Largest spread (max - min, per axis, m/s²) of the gravity readings in the window that still
 * counts as lying still: about 0.6°. Sensor noise lying on a table is far below; a hand or a
 * bump is above. The shake detector is not used: its noise makes it flicker.
 */
private const val MAX_SPREAD = 0.1f

/**
 * Waits until the phone lies still and [accept]s (judged from the gravity readings themselves),
 * and returns the mean gravity of the last [WINDOW] readings and the orientation it had. A
 * reading too far off restarts the window from there (a sliding window, not from scratch).
 * [onProgress]: how full the window is (0..1) and the current spread.
 */
private suspend fun measureStill(
    flow: StateFlow<MotionSnapshot>,
    accept: (MotionSnapshot) -> Boolean,
    onProgress: (Float, Float?) -> Unit,
): Pair<FloatArray, FloatArray?> {
    val win = ArrayDeque<FloatArray>()
    while (true) {
        delay(20)
        val m = flow.value
        val g = m.rawGravity
        if (g == null || !accept(m)) {
            win.clear()
            onProgress(0f, null)
            continue
        }
        win.addLast(g.copyOf())
        if (win.size > WINDOW) win.removeFirst()
        // moved: drop the older readings until the rest fits together again
        while (win.size > 1 && spread(win) > MAX_SPREAD) win.removeFirst()
        onProgress(win.size / WINDOW.toFloat(), spread(win))
        if (win.size >= WINDOW) {
            val mean = FloatArray(3) { a -> (win.sumOf { it[a].toDouble() } / win.size).toFloat() }
            return mean to m.rotation
        }
    }
}

private fun spread(win: Collection<FloatArray>): Float =
    (0..2).maxOf { a -> win.maxOf { it[a] } - win.minOf { it[a] } }

/** Top-bar button of the camera screens that opens the leveling. */
@Composable
fun LevelButton(calibrated: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) {
        Icon(
            Icons.Filled.Straighten, "Leveling calibration",
            tint = if (calibrated) Color(0xFF7CFFB2) else Color.White,
        )
    }
}

/**
 * Leveling calibration over the camera: a live bubble level and the two measuring positions
 * (both automatic; it vibrates and beeps when each is done, as the screen faces the table). "Use" applies
 * the sensor offset to the photos' angle correction: remembered for good, or only for this
 * camera screen ([MotionStabilityMonitor.sessionBias]).
 */
@Composable
fun LevelingPanel(monitor: MotionStabilityMonitor, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val app = remember { AppPrefs.get(ctx) }
    val prefs by app.settings.collectAsStateWithLifecycle()
    val motionFlow = monitor.state
    val motion by motionFlow.collectAsStateWithLifecycle()
    val sessionBias by monitor.sessionBias.collectAsStateWithLifecycle()
    var step by remember { mutableStateOf(LevelStep.INTRO) }
    var result by remember { mutableStateOf<LevelResult?>(null) }
    // result: keep it for good, or only for this camera screen
    var remember by remember { mutableStateOf(true) }
    // measuring: how full the window is, and the current spread of the readings
    var progress by remember { mutableFloatStateOf(0f) }
    var jitter by remember { mutableStateOf<Float?>(null) }
    val onProgress: (Float, Float?) -> Unit = { p, j -> progress = p; jitter = j }
    val flatBack = prefs.levelFlatBack
    var flatBackWarning by remember { mutableStateOf(false) }
    val vibrator = remember { ctx.getSystemService(VibratorManager::class.java)?.defaultVibrator }
    // alarm stream: still audible when the phone is set to silent / vibrate (a short beep only)
    val tone = remember { runCatching { ToneGenerator(AudioManager.STREAM_ALARM, 80) }.getOrNull() }
    DisposableEffect(Unit) { onDispose { tone?.release() } }
    /** Vibration + beep. Once: position 1 measured, turn it. Three times: done, pick it up. */
    fun signal(done: Boolean) {
        vibrator?.takeIf { it.hasVibrator() }?.let { v ->
            val effect = if (done) VibrationEffect.createWaveform(longArrayOf(0, 150, 120, 150, 120, 150), -1)
                else VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE)
            // alarm usage: not muted by the touch-feedback setting like an unlabeled vibration
            runCatching { v.vibrate(effect, VibrationAttributes.createForUsage(VibrationAttributes.USAGE_ALARM)) }
        }
        runCatching { tone?.startTone(if (done) ToneGenerator.TONE_PROP_ACK else ToneGenerator.TONE_PROP_BEEP, if (done) 500 else 250) }
    }

    // the measuring runs as its own job: changing the step (position 1 -> 2) must not cancel it
    val scope = rememberCoroutineScope()
    var job by remember { mutableStateOf<Job?>(null) }
    fun stopMeasuring() { job?.cancel(); job = null }
    fun startMeasuring() {
        stopMeasuring()
        result = null
        progress = 0f; jitter = null
        step = LevelStep.FIRST
        val back = flatBack
        job = scope.launch {
            val (g1, rot1) = measureStill(motionFlow, { it.lyingFlat(back) }, onProgress)
            signal(done = false)
            progress = 0f; jitter = null
            step = LevelStep.SECOND
            // the turn is seen in the orientation; without it, any clearly different still position
            // the turn is seen in the orientation: a clean quarter or half turn (against an edge);
            // without a rotation sensor, a half turn is assumed
            fun turnOf(m: MotionSnapshot): Float? {
                val r1 = rot1 ?: return 180f
                val r2 = m.rotation ?: return 180f
                return quarterTurn(turnAboutZ(r1, r2))
            }
            val (g2, rot2) = measureStill(motionFlow, { m -> m.lyingFlat(back) && turnOf(m) != null }, onProgress)
            val turn = if (rot1 != null && rot2 != null) quarterTurn(turnAboutZ(rot1, rot2)) ?: 180f else 180f
            signal(done = true)
            result = LevelResult.of(g1, g2, turn)
            step = LevelStep.RESULT
        }
    }
    DisposableEffect(Unit) { onDispose { job?.cancel() } }
    val down = if (flatBack) "on its back (screen up)" else "screen-down"

    Surface(Modifier.fillMaxSize(), color = Color.Black.copy(alpha = 0.92f), contentColor = Color.White) {
        Column(
            Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp).verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("Leveling calibration", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                IconButton(onClick = onClose) { Icon(Icons.Filled.Close, "Close", tint = Color.White) }
            }
            BubbleLevel(motion.rawGravity, Modifier.size(180.dp))
            val raw = motion.rawGravity
            val rawTilt = raw?.let { g ->
                Math.toDegrees(atan((hypot(g[0], g[1]) / kotlin.math.abs(g[2]).coerceAtLeast(0.01f)).toDouble())).toFloat()
            }
            Text(
                buildString {
                    append(rawTilt?.let { "Sensor: %.1f° from flat".format(it) } ?: "No gravity sensor reading")
                    if (motion.calibration != LevelCal.NONE) motion.tiltDeg?.let { append("  ·  calibrated: %.1f°".format(it)) }
                },
                fontSize = 13.sp,
            )
            when (step) {
                LevelStep.INTRO -> {
                    Info(
                        "Measures this phone's tilt sensor offset, so the angle correction of your photos " +
                            "(it straightens a drawing shot at a slant) is exact.\n\n" +
                            (if (flatBack) "1. Tap Start and lay the phone on its back (screen up), flat on a table. Let go.\n"
                            else "1. Tap Start and lay the phone screen-down, flat on a table (on the glass, so the " +
                                "camera bump does not tilt it). Let go.\n") +
                            "2. When it vibrates / beeps, turn it a quarter turn (90°, either way) or a half turn (180°) on the same spot, still $down, and let go.\n" +
                            "3. When it vibrates / beeps three times, pick it up.\n\n" +
                            "The two positions cancel out the table's own slope; what remains is the sensor offset. " +
                            "The turn must be exact: lay the phone with one side against a straight edge (table edge, " +
                            "book, ruler) and turn it so another side touches the same edge.",
                    )
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            if (flatBack) app.update { it.copy(levelFlatBack = false) }
                            else if (prefs.levelFlatBackNoWarn) app.update { it.copy(levelFlatBack = true) }
                            else flatBackWarning = true
                        }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("Flat back mode", fontSize = 14.sp)
                            Text("Lay it on its back instead (flat phone back / case)", fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f))
                        }
                        Switch(flatBack, onCheckedChange = null)
                    }
                    val session = sessionBias
                    when {
                        session != null -> Text(
                            "Using a calibration for this session only: sensor offset %.1f°".format(LevelResult.offsetDeg(session[0], session[1])),
                            color = Color(0xFF7CFFB2), fontSize = 13.sp,
                        )
                        prefs.levelCalibrated -> Text(
                            "Calibrated (remembered): sensor offset %.1f°".format(LevelResult.offsetDeg(prefs.levelBiasX, prefs.levelBiasY)),
                            color = Color(0xFF7CFFB2), fontSize = 13.sp,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (session != null || prefs.levelCalibrated) {
                            OutlinedButton(onClick = {
                                // a session calibration goes first (back to the remembered one), then the remembered one
                                if (session != null) monitor.sessionBias.value = null
                                else app.update { it.copy(levelCalibrated = false, levelBiasX = 0f, levelBiasY = 0f) }
                            }) { Text(if (session != null) "Stop using" else "Reset calibration", color = Color.White) }
                        }
                        Button(onClick = { startMeasuring() }, enabled = raw != null) { Text("Start") }
                    }
                }
                LevelStep.FIRST, LevelStep.SECOND -> {
                    CircularProgressIndicator(Modifier.size(36.dp), color = Color.White)
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.width(220.dp), color = Color(0xFF7CFFB2))
                    Text(
                        when (val j = jitter) {
                            null -> if (step == LevelStep.FIRST) "Waiting: not lying $down yet"
                                else "Waiting: not turned by 90° or 180° yet (or not $down)"
                            else -> "Jitter %.3f m/s² (still below %.2f)".format(j, MAX_SPREAD)
                        },
                        fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f),
                    )
                    Text(
                        if (step == LevelStep.FIRST) "Position 1: lay the phone $down and let go…"
                        else "Done – now turn it 90° or 180° against the edge (still $down) and let go…",
                        fontSize = 15.sp, fontWeight = FontWeight.Medium,
                    )
                    Info("Measures automatically once it lies still (about 1.5 seconds; any movement restarts the bar).")
                    TextButton(onClick = { stopMeasuring(); step = LevelStep.INTRO }) { Text("Cancel", color = Color.White) }
                }
                LevelStep.RESULT -> {
                    val r = result ?: return@Column
                    Text("Sensor offset: %.1f°".format(r.sensorDeg), fontSize = 18.sp, fontWeight = FontWeight.Medium)
                    Info(
                        "Turned by %.0f°. Table slope: %.1f° (belongs to this table, not stored).".format(kotlin.math.abs(r.turnDeg), r.tableDeg) +
                            if (r.sensorDeg > 6f) "\nUnusually large: the phone may not have lain flat – redo it to be sure." else "",
                    )
                    Row(
                        Modifier.clickable { remember = !remember }.padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(remember, onCheckedChange = null)
                        Column(Modifier.padding(start = 8.dp)) {
                            Text("Remember calibration", fontSize = 14.sp)
                            Text(
                                if (remember) "Kept for all future photos" else "Only for this camera screen, then forgotten",
                                fontSize = 11.sp, color = Color.White.copy(alpha = 0.7f),
                            )
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { startMeasuring() }) { Text("Redo", color = Color.White) }
                        Button(onClick = {
                            if (remember) {
                                app.update { it.copy(levelCalibrated = true, levelBiasX = r.biasX, levelBiasY = r.biasY) }
                                monitor.sessionBias.value = null
                            } else {
                                monitor.sessionBias.value = floatArrayOf(r.biasX, r.biasY)
                            }
                            onClose()
                        }) { Text("Use") }
                    }
                    TextButton(onClick = { step = LevelStep.INTRO }) { Text("Discard", color = Color.White) }
                }
            }
        }
    }
    if (flatBackWarning) {
        FlatBackWarning(
            onConfirm = { noWarn ->
                flatBackWarning = false
                app.update { it.copy(levelFlatBack = true, levelFlatBackNoWarn = it.levelFlatBackNoWarn || noWarn) }
            },
            onDismiss = { flatBackWarning = false },
        )
    }
}

/**
 * Shown when the flat back mode is switched on (unless dismissed for good): it only works on a
 * phone whose back lies completely flat.
 */
@Composable
private fun FlatBackWarning(onConfirm: (dontShowAgain: Boolean) -> Unit, onDismiss: () -> Unit) {
    var dontShow by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Only for a flat back") },
        text = {
            Column {
                Text(
                    "Use this only if no camera sticks out of the back (e.g. with a case) and the phone lies " +
                        "100% flat on its back without rocking. Otherwise the calibration will be wrong; use " +
                        "the normal screen-down mode.",
                    fontSize = 14.sp,
                )
                Row(
                    Modifier.fillMaxWidth().clickable { dontShow = !dontShow }.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(dontShow, onCheckedChange = null)
                    Text("  Don't show again", fontSize = 14.sp)
                }
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(dontShow) }) { Text("Use flat back") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

@Composable
private fun Info(text: String) {
    Text(text, fontSize = 12.sp, lineHeight = 16.sp, color = Color.White.copy(alpha = 0.85f))
}

/** Round spirit level: the bubble sits in the middle when the phone lies flat (±10° at the rim). */
@Composable
private fun BubbleLevel(gravity: FloatArray?, modifier: Modifier) {
    Box(modifier, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val r = min(size.width, size.height) / 2 - 4f
            drawCircle(Color.White.copy(alpha = 0.08f), r, c)
            drawCircle(Color.White.copy(alpha = 0.6f), r, c, style = Stroke(2f))
            drawCircle(Color.White.copy(alpha = 0.6f), r * 0.1f, c, style = Stroke(1.5f))
            drawCircle(Color.White.copy(alpha = 0.3f), r * 0.5f, c, style = Stroke(1f))
            drawLine(Color.White.copy(alpha = 0.3f), Offset(c.x - r, c.y), Offset(c.x + r, c.y))
            drawLine(Color.White.copy(alpha = 0.3f), Offset(c.x, c.y - r), Offset(c.x, c.y + r))
            val g = gravity ?: return@Canvas
            // TYPE_GRAVITY points "up": its x / y lean towards the raised edge, where the bubble
            // floats (device y is up the screen, drawing y is down)
            val ax = Math.toDegrees(atan((g[0] / 9.81f).toDouble())).toFloat()
            val ay = Math.toDegrees(atan((g[1] / 9.81f).toDouble())).toFloat()
            var off = Offset(ax / 10f * r, -ay / 10f * r)
            if (off.getDistance() > r * 0.9f) off = off * (r * 0.9f / off.getDistance())
            val flat = hypot(ax, ay) < 1f
            drawCircle(if (flat) Color(0xFF7CFFB2) else Color(0xFFFFD54F), r * 0.12f, c + off)
        }
    }
}

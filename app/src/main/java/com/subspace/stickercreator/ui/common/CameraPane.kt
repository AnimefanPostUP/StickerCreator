package com.subspace.stickercreator.ui.common

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.unit.Dp
import com.subspace.stickercreator.scan.Project
import kotlin.math.max
import kotlin.math.roundToInt
import android.graphics.Bitmap
import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Camera
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFloatingActionButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.subspace.stickercreator.scan.LevelCal
import com.subspace.stickercreator.scan.LensCalibration
import com.subspace.stickercreator.scan.LensSource
import com.subspace.stickercreator.scan.MotionSnapshot
import com.subspace.stickercreator.scan.MotionStabilityMonitor
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/** Everything a capture handler needs: the raw sensor bitmap and how it was taken. */
class Shot(val raw: Bitmap, val rotation: Int, val motion: MotionSnapshot, val lens: LensCalibration)

/**
 * Full-screen camera with IMU stability feedback. Takes exactly one shot per [armed] session:
 * either the shutter button (waits up to 3 s for the phone to be still) or, with auto-shoot,
 * as soon as the phone is steady.
 *
 * @param referenceRotation orientation of the reference shot, to show the angle difference
 */
@Composable
fun CameraPane(
    title: String,
    hint: String,
    busy: Boolean,
    onShot: (Shot) -> Unit,
    onCancel: () -> Unit,
    referenceRotation: FloatArray? = null,
    allowAutoShoot: Boolean = true,
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val monitor = remember { MotionStabilityMonitor(ctx) }
    val motion by monitor.state.collectAsStateWithLifecycle()
    var rig by remember { mutableStateOf<CameraRig?>(null) }
    var shooting by remember { mutableStateOf(false) }
    var auto by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var openedAt by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    var leveling by remember { mutableStateOf(false) }
    var visualLeveling by remember { mutableStateOf(false) }
    val shot by rememberUpdatedState(onShot)

    BackHandler(enabled = leveling || visualLeveling) { leveling = false; visualLeveling = false }
    DisposableEffect(Unit) {
        monitor.start()
        onDispose { monitor.stop() }
    }

    fun shoot(waitForStill: Boolean) {
        val r = rig ?: return
        if (shooting || busy || leveling || visualLeveling) return
        shooting = true
        scope.launch {
            if (waitForStill) withTimeoutOrNull(3000) { monitor.state.first { it.isStable } }
            val m = monitor.state.value
            runCatching { r.captureBitmap() }
                .onSuccess { (bmp, rot) -> shot(Shot(bmp, rot, m, r.lens)) }
                .onFailure { error = "Capture failed: ${it.message}" }
            shooting = false
        }
    }

    // Auto-shoot: once, as soon as the phone is steady (with a short grace period after opening).
    LaunchedEffect(rig, auto, leveling, visualLeveling) {
        if (rig == null || !auto || leveling || visualLeveling) return@LaunchedEffect
        openedAt = SystemClock.elapsedRealtime()
        while (true) {
            delay(100)
            if (!shooting && !busy && monitor.state.value.isStable &&
                SystemClock.elapsedRealtime() - openedAt > 700
            ) {
                shoot(waitForStill = false)
                break
            }
        }
    }

    CameraPermissionGate {
        Box(Modifier.fillMaxSize().background(Color.Black)) {
            CameraView(Modifier.fillMaxSize(), highQuality = true, lensSwitchEnabled = !shooting && !busy) { rig = it }
            CameraScrims()

            Column(Modifier.statusBarsPadding().padding(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = onCancel) { Icon(Icons.Filled.Close, "Cancel", tint = Color.White) }
                    Text(title, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                    LevelMenu(monitor, enabled = !shooting && !busy, onSensor = { leveling = true }, onVisual = { visualLeveling = true })
                    StabilityBadge(motion.score, motion.isStable)
                }
                Text(hint, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp, end = 12.dp))
                val lensText = when (rig?.lens?.source) {
                    null -> ""
                    LensSource.HARDWARE -> "Lens: camera-corrected"
                    LensSource.CALIBRATED -> "Lens: undistorted (device calibration)"
                    LensSource.FOCAL_ONLY -> "Lens: focal length only"
                    LensSource.ESTIMATED -> "Lens: estimated"
                }
                val angle = motion.angleTo(referenceRotation)
                Text(
                    lensText + (angle?.let { "  ·  %.0f° from reference".format(it) } ?: "") + levelText(motion),
                    color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp,
                    modifier = Modifier.padding(start = 12.dp, top = 2.dp),
                )
                rig?.uprightResolution()?.let { (w, h) ->
                    val keep = Project.PROJECT_MAX
                    val kept = if (max(w, h) > keep) {
                        val s = keep.toFloat() / max(w, h)
                        px((w * s).roundToInt(), (h * s).roundToInt())
                    } else px(w, h)
                    Text(
                        "Photo ${px(w, h)} px  ·  kept ≤ $kept px (crop next: shown there)",
                        color = Color.White.copy(alpha = 0.8f), fontSize = 11.sp,
                        modifier = Modifier.padding(start = 12.dp, top = 2.dp),
                    )
                }
                error?.let { Text(it, color = Color(0xFFFF8A80), fontSize = 12.sp, modifier = Modifier.padding(12.dp)) }
            }

            Row(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(20.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                if (allowAutoShoot) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(96.dp)) {
                        Switch(auto, { auto = it })
                        Text("Auto when steady", color = Color.White, fontSize = 10.sp)
                    }
                } else {
                    Spacer(Modifier.width(96.dp))
                }
                LargeFloatingActionButton(onClick = { shoot(waitForStill = true) }) {
                    if (shooting || busy) CircularProgressIndicator(Modifier.size(32.dp))
                    else Icon(Icons.Filled.Camera, "Take photo")
                }
                Spacer(Modifier.width(96.dp))
            }
            if (leveling) LevelingPanel(monitor, onClose = { leveling = false })
            if (visualLeveling) VisualLevelingPanel(monitor, rig, onClose = { visualLeveling = false })
        }
    }
}

/** "  ·  tilt 4° (level calibrated)" for the camera info line; empty without a sensor reading. */
fun levelText(motion: MotionSnapshot): String {
    val t = motion.tiltDeg ?: return ""
    return "  ·  tilt %.0f°".format(t) + when (motion.calibration) {
        LevelCal.NONE -> ""
        LevelCal.SESSION -> "  ·  offset %.1f° (this session)".format(motion.calibrationDeg)
        LevelCal.SAVED -> "  ·  offset %.1f°".format(motion.calibrationDeg)
    }
}

/**
 * Dark gradients at the top and bottom of a camera preview, so the white text and controls stay
 * readable over bright paper.
 */
@Composable
fun CameraScrims(top: Dp = 280.dp, bottom: Dp = 240.dp) {
    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().height(top).background(
                Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.75f), 0.55f to Color.Black.copy(alpha = 0.45f), 1f to Color.Transparent),
            ),
        )
        Box(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(bottom).background(
                Brush.verticalGradient(0f to Color.Transparent, 0.5f to Color.Black.copy(alpha = 0.4f), 1f to Color.Black.copy(alpha = 0.7f)),
            ),
        )
    }
}

@Composable
fun StabilityBadge(score: Float, stable: Boolean) {
    Surface(shape = RoundedCornerShape(50), color = Color.Black.copy(alpha = 0.55f)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(if (stable) "Steady" else "Hold still", color = Color.White, fontSize = 11.sp)
            Spacer(Modifier.width(6.dp))
            LinearProgressIndicator(
                progress = { score },
                modifier = Modifier.width(56.dp).height(5.dp),
                color = if (stable) Color(0xFF4CAF50) else Color(0xFFFFA000),
            )
        }
    }
}

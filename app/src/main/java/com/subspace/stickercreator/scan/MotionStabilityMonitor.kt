package com.subspace.stickercreator.scan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import com.subspace.stickercreator.data.AppPrefs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/** Which leveling calibration the gravity is corrected with. */
enum class LevelCal { NONE, SESSION, SAVED }

/**
 * Snapshot of how still the phone is.
 * @param score 0 = shaking .. 1 = perfectly still
 * @param gravity gravity vector in device coordinates (m/s^2), for perspective correction; with
 *   the leveling calibration ([calibration]) already applied
 * @param rawGravity the same, as the sensor reports it (for the calibration itself)
 * @param rotation orientation quaternion [w, x, y, z] (game rotation vector), for angle diversity
 */
data class MotionSnapshot(
    val gyro: Float = 0f,
    val accel: Float = 0f,
    val score: Float = 0f,
    val stableForMs: Long = 0,
    val gravity: FloatArray? = null,
    val rotation: FloatArray? = null,
    val rawGravity: FloatArray? = null,
    val calibration: LevelCal = LevelCal.NONE,
    /** Size of the leveling offset in use, degrees (0 = none). */
    val calibrationDeg: Float = 0f,
) {
    val isStable get() = stableForMs >= STABLE_MS

    /** How far the camera's view is tilted from straight down / up (degrees), or null if unknown. */
    val tiltDeg: Float?
        get() {
            val g = gravity ?: return null
            val n = sqrt(g[0] * g[0] + g[1] * g[1] + g[2] * g[2])
            if (n < 1f) return null
            return Math.toDegrees(acos((abs(g[2]) / n).coerceIn(0f, 1f).toDouble())).toFloat()
        }

    /** Angle between this orientation and [other] in degrees, or null if unknown. */
    fun angleTo(other: FloatArray?): Float? {
        val a = rotation ?: return null
        val b = other ?: return null
        val dot = abs(a[0] * b[0] + a[1] * b[1] + a[2] * b[2] + a[3] * b[3]).coerceIn(0f, 1f)
        return Math.toDegrees(2.0 * acos(dot.toDouble())).toFloat()
    }

    companion object {
        const val STABLE_MS = 350L
    }
}

/**
 * Uses gyroscope + linear acceleration to measure camera shake. Frames are only captured
 * (automatically) while the phone is still, and each frame's stability becomes part of its
 * stacking weight.
 */
class MotionStabilityMonitor(context: Context) : SensorEventListener {
    private val sm = context.getSystemService(SensorManager::class.java)
    private val prefs = AppPrefs.get(context)
    private val gyroSensor = sm.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val linAccSensor = sm.getDefaultSensor(Sensor.TYPE_LINEAR_ACCELERATION)
    private val gravitySensor = sm.getDefaultSensor(Sensor.TYPE_GRAVITY)
    private val rotSensor = sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)

    private val _state = MutableStateFlow(MotionSnapshot())
    val state: StateFlow<MotionSnapshot> = _state.asStateFlow()

    val hasGyro get() = gyroSensor != null

    private var gyroEma = 0f
    private var accEma = 0f
    private var stableSince = 0L
    private var gravity: FloatArray? = null
    private var rawGravity: FloatArray? = null
    private var calibration = LevelCal.NONE
    private var calibrationDeg = 0f

    /**
     * Leveling offset (device x / y, m/s²) used only while this monitor lives (one camera
     * screen), instead of the remembered one; null = the remembered one, if any.
     */
    val sessionBias = MutableStateFlow<FloatArray?>(null)
    private var rotation: FloatArray? = null

    fun start() {
        listOfNotNull(gyroSensor, linAccSensor, gravitySensor, rotSensor).forEach {
            sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() = sm.unregisterListener(this)

    override fun onSensorChanged(e: SensorEvent) {
        when (e.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> gyroEma = 0.8f * gyroEma + 0.2f * mag(e.values)
            Sensor.TYPE_LINEAR_ACCELERATION -> accEma = 0.8f * accEma + 0.2f * mag(e.values)
            Sensor.TYPE_GRAVITY -> {
                val raw = e.values.copyOf(3)
                rawGravity = raw
                // the sensor offset (leveling calibration) is taken out: this screen's own, or the remembered one
                val s = prefs.settings.value
                val session = sessionBias.value
                val (bx, by) = when {
                    session != null -> { calibration = LevelCal.SESSION; session[0] to session[1] }
                    s.levelCalibrated -> { calibration = LevelCal.SAVED; s.levelBiasX to s.levelBiasY }
                    else -> { calibration = LevelCal.NONE; 0f to 0f }
                }
                calibrationDeg = Math.toDegrees(kotlin.math.atan((sqrt(bx * bx + by * by) / 9.81f).toDouble())).toFloat()
                gravity = floatArrayOf(raw[0] - bx, raw[1] - by, raw[2])
            }
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                val q = FloatArray(4)
                SensorManager.getQuaternionFromVector(q, e.values)
                rotation = q
            }
        }
        val now = SystemClock.elapsedRealtime()
        // Thresholds: ~3 deg/s rotation, ~0.25 m/s^2 translation shake. With hysteresis: still
        // starts below them, but only ends above twice them, so sensor noise flickering around
        // the threshold does not keep resetting the steady time.
        val calm = gyroEma < GYRO_STILL && accEma < ACC_STILL
        val moving = gyroEma > GYRO_STILL * 2 || accEma > ACC_STILL * 2
        if (stableSince == 0L) { if (calm) stableSince = now } else if (moving) stableSince = 0L
        val score = ((1f - gyroEma / GYRO_SHAKY).coerceIn(0f, 1f) * (1f - accEma / ACC_SHAKY).coerceIn(0f, 1f))
        _state.value = MotionSnapshot(
            gyro = gyroEma,
            accel = accEma,
            score = score,
            stableForMs = if (stableSince == 0L) 0 else now - stableSince,
            gravity = gravity,
            rotation = rotation,
            rawGravity = rawGravity,
            calibration = calibration,
            calibrationDeg = calibrationDeg,
        )
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun mag(v: FloatArray) = sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2])

    companion object {
        private const val GYRO_STILL = 0.05f
        private const val ACC_STILL = 0.25f
        private const val GYRO_SHAKY = 0.4f
        private const val ACC_SHAKY = 1.5f
    }
}

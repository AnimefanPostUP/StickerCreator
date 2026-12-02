package com.subspace.stickercreator.scan

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Snapshot of how still the phone is.
 * @param score 0 = shaking .. 1 = perfectly still
 * @param gravity gravity vector in device coordinates (m/s^2), for perspective correction
 * @param rotation orientation quaternion [w, x, y, z] (game rotation vector), for angle diversity
 */
data class MotionSnapshot(
    val gyro: Float = 0f,
    val accel: Float = 0f,
    val score: Float = 0f,
    val stableForMs: Long = 0,
    val gravity: FloatArray? = null,
    val rotation: FloatArray? = null,
) {
    val isStable get() = stableForMs >= STABLE_MS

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
            Sensor.TYPE_GRAVITY -> gravity = e.values.copyOf(3)
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                val q = FloatArray(4)
                SensorManager.getQuaternionFromVector(q, e.values)
                rotation = q
            }
        }
        val now = SystemClock.elapsedRealtime()
        // Thresholds: ~3 deg/s rotation, ~0.25 m/s^2 translation shake.
        val still = gyroEma < GYRO_STILL && accEma < ACC_STILL
        if (!still) stableSince = 0L else if (stableSince == 0L) stableSince = now
        val score = ((1f - gyroEma / GYRO_SHAKY).coerceIn(0f, 1f) * (1f - accEma / ACC_SHAKY).coerceIn(0f, 1f))
        _state.value = MotionSnapshot(
            gyro = gyroEma,
            accel = accEma,
            score = score,
            stableForMs = if (stableSince == 0L) 0 else now - stableSince,
            gravity = gravity,
            rotation = rotation,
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

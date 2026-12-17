package com.spherestudio.pano360.sensors

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.view.Surface
import com.spherestudio.pano360.planner.SphereTargetPlanner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.PI
import kotlin.math.asin
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

data class OrientationSample(
    val yawDeg: Float = 0f,
    val pitchDeg: Float = 0f,
    val rollDeg: Float = 0f,
    val angularVelocityDegPerSec: Float = 0f,
    val isSteady: Boolean = false,
    val sensorSource: String = "Initializing",
    val timestampNs: Long = 0L,
    val rotationMatrix: FloatArray = FloatArray(9).apply {
        this[0] = 1f; this[4] = 1f; this[8] = 1f
    }
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (other !is OrientationSample) return false
        return yawDeg == other.yawDeg &&
            pitchDeg == other.pitchDeg &&
            rollDeg == other.rollDeg &&
            angularVelocityDegPerSec == other.angularVelocityDegPerSec &&
            isSteady == other.isSteady &&
            timestampNs == other.timestampNs
    }

    override fun hashCode(): Int = timestampNs.hashCode()
}

/**
 * Tracks 3-DOF orientation using SensorManager, preferring TYPE_GAME_ROTATION_VECTOR
 * (free from magnetometer jumps indoors) and falling back to TYPE_ROTATION_VECTOR.
 * Remaps the rotation matrix for display rotation, applies exponential smoothing to
 * reticle angles, and tracks angular velocity for steady-hold auto-capture.
 */
class OrientationTracker(
    context: Context,
    private val reticleSmoothingAlpha: Float = 0.18f,
    private val steadyThresholdDegPerSec: Float = 3.5f
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val gameRotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
    private val rotationSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val _orientation = MutableStateFlow(OrientationSample())
    val orientation: StateFlow<OrientationSample> = _orientation.asStateFlow()

    @Volatile
    var displayRotation: Int = Surface.ROTATION_0

    private val rawMatrix = FloatArray(9)
    private val remappedMatrix = FloatArray(9)
    private val cameraRemappedMatrix = FloatArray(9)
    private val orientationAngles = FloatArray(3)

    private var hasInitializedReticle = false
    private var smoothedYawDeg = 0f
    private var smoothedPitchDeg = 0f
    private var smoothedRollDeg = 0f

    private var lastYawDeg = 0f
    private var lastPitchDeg = 0f
    private var lastTimestampNs = 0L
    private var smoothedAngularVel = 0f
    private var latestGyroMagDegPerSec: Float? = null

    fun start() {
        val primary = gameRotationSensor ?: rotationSensor
        if (primary != null) {
            sensorManager.registerListener(this, primary, SensorManager.SENSOR_DELAY_GAME)
        }
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME)
        }
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        hasInitializedReticle = false
        lastTimestampNs = 0L
    }

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_GYROSCOPE -> {
                val wx = event.values[0]
                val wy = event.values[1]
                val wz = event.values[2]
                val magRad = sqrt(wx * wx + wy * wy + wz * wz)
                latestGyroMagDegPerSec = magRad * (180f / PI.toFloat())
            }
            Sensor.TYPE_GAME_ROTATION_VECTOR,
            Sensor.TYPE_ROTATION_VECTOR -> {
                handleRotationVector(event)
            }
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit

    private fun handleRotationVector(event: SensorEvent) {
        SensorManager.getRotationMatrixFromVector(rawMatrix, event.values)

        // First remap for current screen orientation
        val (axisX, axisY) = when (displayRotation) {
            Surface.ROTATION_90 -> SensorManager.AXIS_Y to SensorManager.AXIS_MINUS_X
            Surface.ROTATION_180 -> SensorManager.AXIS_MINUS_X to SensorManager.AXIS_MINUS_Y
            Surface.ROTATION_270 -> SensorManager.AXIS_MINUS_Y to SensorManager.AXIS_X
            else -> SensorManager.AXIS_X to SensorManager.AXIS_Y
        }
        SensorManager.remapCoordinateSystem(rawMatrix, axisX, axisY, remappedMatrix)

        // Remap so pitch = 0° when rear camera looks at the horizon (Z-axis out of phone back)
        SensorManager.remapCoordinateSystem(
            remappedMatrix,
            SensorManager.AXIS_X,
            SensorManager.AXIS_Z,
            cameraRemappedMatrix
        )
        SensorManager.getOrientation(cameraRemappedMatrix, orientationAngles)

        val rawYaw = SphereTargetPlanner.normalizeAngleDeg(orientationAngles[0] * (180f / PI.toFloat()))
        // Android getOrientation pitch is negative when tilting up; invert so +pitch = looking upward
        val rawPitch = (-orientationAngles[1] * (180f / PI.toFloat())).coerceIn(-89.9f, 89.9f)
        val rawRoll = orientationAngles[2] * (180f / PI.toFloat())

        if (!hasInitializedReticle) {
            smoothedYawDeg = rawYaw
            smoothedPitchDeg = rawPitch
            smoothedRollDeg = rawRoll
            lastYawDeg = rawYaw
            lastPitchDeg = rawPitch
            lastTimestampNs = event.timestamp
            hasInitializedReticle = true
        } else {
            val yawDelta = SphereTargetPlanner.shortestSignedYawDeltaDeg(smoothedYawDeg, rawYaw)
            smoothedYawDeg = SphereTargetPlanner.normalizeAngleDeg(smoothedYawDeg + yawDelta * reticleSmoothingAlpha)
            smoothedPitchDeg += (rawPitch - smoothedPitchDeg) * reticleSmoothingAlpha
            val rollDelta = SphereTargetPlanner.shortestSignedYawDeltaDeg(smoothedRollDeg, rawRoll)
            smoothedRollDeg = normalizeSignedDeg(smoothedRollDeg + rollDelta * reticleSmoothingAlpha)

            val dtSec = ((event.timestamp - lastTimestampNs) / 1_000_000_000.0).toFloat()
            if (dtSec > 0.002f) {
                val angularDelta = SphereTargetPlanner.greatCircleDistanceDeg(
                    lastYawDeg, lastPitchDeg, rawYaw, rawPitch
                )
                val derivedVel = angularDelta / dtSec
                val instantVel = latestGyroMagDegPerSec ?: derivedVel
                smoothedAngularVel = smoothedAngularVel * 0.72f + instantVel * 0.28f
                lastYawDeg = rawYaw
                lastPitchDeg = rawPitch
                lastTimestampNs = event.timestamp
            }
        }

        val sourceLabel = if (event.sensor.type == Sensor.TYPE_GAME_ROTATION_VECTOR) {
            "Game Rotation Vector"
        } else {
            "Rotation Vector"
        }

        _orientation.value = OrientationSample(
            yawDeg = smoothedYawDeg,
            pitchDeg = smoothedPitchDeg,
            rollDeg = smoothedRollDeg,
            angularVelocityDegPerSec = smoothedAngularVel,
            isSteady = smoothedAngularVel <= steadyThresholdDegPerSec,
            sensorSource = sourceLabel,
            timestampNs = event.timestamp,
            rotationMatrix = buildCameraToWorldMatrix(smoothedYawDeg, smoothedPitchDeg, smoothedRollDeg)
        )
    }

    companion object {
        private fun normalizeSignedDeg(deg: Float): Float {
            var a = deg % 360f
            if (a > 180f) a -= 360f
            if (a < -180f) a += 360f
            return a
        }

        /**
         * Builds a deterministic 3x3 camera-to-world rotation matrix from yaw, pitch, roll (degrees)
         * matching the equirectangular stitcher coordinate convention:
         * +Y up, +Z forward at yaw=0, +X right at yaw=90.
         */
        fun buildCameraToWorldMatrix(yawDeg: Float, pitchDeg: Float, rollDeg: Float): FloatArray {
            val deg2rad = (PI / 180.0).toFloat()
            val y = yawDeg * deg2rad
            val p = pitchDeg * deg2rad
            val r = rollDeg * deg2rad

            val cy = cos(y); val sy = sin(y)
            val cp = cos(p); val sp = sin(p)
            val cr = cos(r); val sr = sin(r)

            // R = Ry(yaw) * Rx(-pitch) * Rz(roll)
            // Forward vector at (0,0,1) rotates to (cos(p)*sin(y), sin(p), cos(p)*cos(y))
            return floatArrayOf(
                cy * cr - sy * sp * sr,  -cy * sr - sy * sp * cr,  sy * cp,
                cp * sr,                  cp * cr,                 sp,
                -sy * cr - cy * sp * sr,  sy * sr - cy * sp * cr,  cy * cp
            )
        }
    }
}

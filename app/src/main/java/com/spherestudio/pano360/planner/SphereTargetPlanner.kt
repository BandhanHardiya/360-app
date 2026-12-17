package com.spherestudio.pano360.planner

import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.sin

enum class ElevationRing(val label: String, val defaultPitchDeg: Float) {
    HORIZON("Horizon", 0f),
    UPPER("Upper (+35°)", 35f),
    LOWER("Lower (-35°)", -35f),
    ZENITH("Zenith (+70°)", 70f),
    NADIR("Nadir (-70°)", -70f)
}

enum class SessionStatus {
    IDLE,
    CAPTURING,
    PAUSED,
    COMPLETED
}

data class SphereTarget(
    val id: String,
    val ring: ElevationRing,
    val indexInRing: Int,
    val yawDeg: Float,
    val pitchDeg: Float,
    val isCaptured: Boolean = false,
    val capturedFilePath: String? = null
)

data class CaptureSessionState(
    val sessionId: String,
    val status: SessionStatus = SessionStatus.IDLE,
    val targets: List<SphereTarget> = emptyList(),
    val activeTargetId: String? = null,
    val exposureLocked: Boolean = false,
    val whiteBalanceLocked: Boolean = false
) {
    val totalTargets: Int get() = targets.size
    val capturedCount: Int get() = targets.count { it.isCaptured }
    val remainingCount: Int get() = totalTargets - capturedCount
    val completionFraction: Float
        get() = if (totalTargets == 0) 0f else capturedCount.toFloat() / totalTargets.toFloat()
    val completionPercent: Int
        get() = (completionFraction * 100f).toInt().coerceIn(0, 100)
}

/**
 * Generates an evenly distributed spherical target grid across elevation rings
 * using the camera's horizontal/vertical FOV and desired overlap ratio (~25%).
 */
class SphereTargetPlanner(
    private val horizontalFovDeg: Float = 64f,
    private val verticalFovDeg: Float = 48f,
    private val targetOverlap: Float = 0.25f,
    private val includePolarRings: Boolean = false
) {

    fun generateTargets(): List<SphereTarget> {
        val effectiveHorizStep = max(18f, horizontalFovDeg * (1f - targetOverlap))
        val effectiveVertStep = max(20f, verticalFovDeg * (1f - targetOverlap))

        val ringPitchDeg = effectiveVertStep.coerceIn(30f, 42f)
        val rings = buildList {
            add(ElevationRing.HORIZON to 0f)
            add(ElevationRing.UPPER to ringPitchDeg)
            add(ElevationRing.LOWER to -ringPitchDeg)
            if (includePolarRings) {
                add(ElevationRing.ZENITH to (ringPitchDeg * 2f).coerceAtMost(75f))
                add(ElevationRing.NADIR to -(ringPitchDeg * 2f).coerceAtMost(75f))
            }
        }

        val targets = mutableListOf<SphereTarget>()
        for ((ring, pitchDeg) in rings) {
            val pitchRad = pitchDeg * (PI.toFloat() / 180f)
            val cosPitch = cos(pitchRad).coerceAtLeast(0.22f)
            // Shrink azimuthal step on higher/lower rings using cos(pitch) so overlap stays >= 25%
            val rawCount = ceil((360f * cosPitch) / effectiveHorizStep).toInt()
            val count = rawCount.coerceIn(4, 16)
            val yawStep = 360f / count
            // Stagger upper/lower rings by half a step to minimize tri-junction gaps
            val phaseOffset = if (ring == ElevationRing.UPPER || ring == ElevationRing.LOWER) yawStep * 0.5f else 0f

            for (i in 0 until count) {
                val yaw = normalizeAngleDeg(i * yawStep + phaseOffset)
                targets += SphereTarget(
                    id = "${ring.name.lowercase()}_$i",
                    ring = ring,
                    indexInRing = i,
                    yawDeg = yaw,
                    pitchDeg = pitchDeg
                )
            }
        }
        return targets
    }

    fun findNearestUncapturedTarget(
        targets: List<SphereTarget>,
        currentYawDeg: Float,
        currentPitchDeg: Float
    ): Pair<SphereTarget, Float>? {
        val uncaptured = targets.filterNot { it.isCaptured }
        if (uncaptured.isEmpty()) return null

        var bestTarget: SphereTarget? = null
        var bestAngularDist = Float.MAX_VALUE
        for (target in uncaptured) {
            val dist = greatCircleDistanceDeg(
                yaw1 = currentYawDeg,
                pitch1 = currentPitchDeg,
                yaw2 = target.yawDeg,
                pitch2 = target.pitchDeg
            )
            if (dist < bestAngularDist) {
                bestAngularDist = dist
                bestTarget = target
            }
        }
        return bestTarget?.let { it to bestAngularDist }
    }

    companion object {
        fun normalizeAngleDeg(deg: Float): Float {
            var angle = deg % 360f
            if (angle < 0f) angle += 360f
            return angle
        }

        fun shortestSignedYawDeltaDeg(fromDeg: Float, toDeg: Float): Float {
            var delta = (toDeg - fromDeg) % 360f
            if (delta > 180f) delta -= 360f
            if (delta < -180f) delta += 360f
            return delta
        }

        fun greatCircleDistanceDeg(
            yaw1: Float,
            pitch1: Float,
            yaw2: Float,
            pitch2: Float
        ): Float {
            val degToRad = (PI / 180.0).toFloat()
            val p1 = pitch1 * degToRad
            val p2 = pitch2 * degToRad
            val dYaw = shortestSignedYawDeltaDeg(yaw1, yaw2) * degToRad

            val v1x = cos(p1) * sin(0f)
            val v1y = sin(p1)
            val v1z = cos(p1) * cos(0f)

            val v2x = cos(p2) * sin(dYaw)
            val v2y = sin(p2)
            val v2z = cos(p2) * cos(dYaw)

            val dot = (v1x * v2x + v1y * v2y + v1z * v2z).coerceIn(-1f, 1f)
            return acos(dot) * (180f / PI.toFloat())
        }
    }
}

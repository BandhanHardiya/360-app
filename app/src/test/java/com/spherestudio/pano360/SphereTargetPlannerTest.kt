package com.spherestudio.pano360

import com.spherestudio.pano360.planner.ElevationRing
import com.spherestudio.pano360.planner.SphereTargetPlanner
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SphereTargetPlannerTest {

    @Test
    fun `generates horizon, upper, and lower rings with overlap coverage`() {
        val planner = SphereTargetPlanner(
            horizontalFovDeg = 64f,
            verticalFovDeg = 48f,
            targetOverlap = 0.25f
        )
        val targets = planner.generateTargets()

        val horizonCount = targets.count { it.ring == ElevationRing.HORIZON }
        val upperCount = targets.count { it.ring == ElevationRing.UPPER }
        val lowerCount = targets.count { it.ring == ElevationRing.LOWER }

        assertEquals(8, horizonCount)
        assertTrue(upperCount in 6..8)
        assertEquals(upperCount, lowerCount)
    }

    @Test
    fun `shortestSignedYawDelta handles 360 wraparound`() {
        val delta = SphereTargetPlanner.shortestSignedYawDeltaDeg(355f, 5f)
        assertEquals(10f, delta, 0.01f)
    }
}

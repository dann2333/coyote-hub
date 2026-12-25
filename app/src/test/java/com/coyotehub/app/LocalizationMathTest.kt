package com.coyotehub.app

import com.coyotehub.app.localization.AnchorObservation
import com.coyotehub.app.localization.LocalizationMath
import com.coyotehub.app.localization.LocalizationQuality
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.math.hypot

class LocalizationMathTest {

    @Test
    fun verifyTwoAnchorMirrorIntersection() {
        // Anchors at (0,0) and (4,0), true target at (2, 1.5) -> r = 2.5 to both
        val obs = listOf(
            AnchorObservation("a1", "A1", 0f, 0f, -65f, 2.5f, 1000L),
            AnchorObservation("a2", "A2", 4f, 0f, -65f, 2.5f, 1000L)
        )
        val res = LocalizationMath.solvePosition("dev1", "Test", obs, frontHalfPlaneOnly = false)
        assertEquals(LocalizationQuality.DualMirror, res.quality)
        assertNotNull(res.primaryPoint)
        assertNotNull(res.mirrorPoint)
        assertEquals(2.0f, res.primaryPoint!!.x, 0.05f)
        assertEquals(1.5f, kotlin.math.abs(res.primaryPoint!!.y), 0.05f)
        assertEquals(-res.primaryPoint!!.y, res.mirrorPoint!!.y, 0.05f)

        val front = LocalizationMath.solvePosition("dev1", "Test", obs, frontHalfPlaneOnly = true)
        assertEquals(LocalizationQuality.DualFrontLocked, front.quality)
        assertNull(front.mirrorPoint)
        assertEquals(1.5f, front.primaryPoint!!.y, 0.05f)
    }

    @Test
    fun verifyThreeAnchorWlsUniqueLock() {
        val tx = 1.6f
        val ty = 2.1f
        val a1 = AnchorObservation("a1", "A1", 0f, 0f, -60f, hypot(tx - 0f, ty - 0f), 1000L)
        val a2 = AnchorObservation("a2", "A2", 4f, 0f, -60f, hypot(tx - 4f, ty - 0f), 1000L)
        val a3 = AnchorObservation("a3", "A3", 2f, 4f, -60f, hypot(tx - 2f, ty - 4f), 1000L)

        val res = LocalizationMath.solvePosition("dev2", "Target", listOf(a1, a2, a3))
        assertEquals(LocalizationQuality.MultiLocked, res.quality)
        assertNotNull(res.primaryPoint)
        assertEquals(tx, res.primaryPoint!!.x, 0.08f)
        assertEquals(ty, res.primaryPoint!!.y, 0.08f)
        assertEquals(0f, res.rmseErrorM, 0.08f)
    }
}

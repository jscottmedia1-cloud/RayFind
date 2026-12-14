package com.example.RayFindAlpha

import com.example.RayFindAlpha.Trilateration.Reading
import com.example.RayFindAlpha.Trilateration.Result
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot

class TrilaterationTest {
    private val lat0 = 29.90
    private val lng0 = -81.40
    private val mLat = 6_371_008.8 * PI / 180
    private val mLng = mLat * cos(lat0 * PI / 180)

    /** Reading at (x, y) metres from the origin, with a perfect distance to the tower at (tx, ty). */
    private fun reading(x: Double, y: Double, tx: Double, ty: Double) =
        Reading(lat0 + y / mLat, lng0 + x / mLng, hypot(x - tx, y - ty))

    private fun errorM(r: Result.Ok, tx: Double, ty: Double) =
        hypot((r.lng - lng0) * mLng - tx, (r.lat - lat0) * mLat - ty)

    @Test fun findsTowerInsideTriangle() {
        val r = Trilateration.solve(listOf(reading(0.0, 0.0, 300.0, 400.0), reading(600.0, 0.0, 300.0, 400.0), reading(300.0, 900.0, 300.0, 400.0)))
        assertTrue(r is Result.Ok)
        assertEquals(0.0, errorM(r as Result.Ok, 300.0, 400.0), 1.0)
    }

    @Test fun findsTowerOutsideWalkedArea() {
        val r = Trilateration.solve(listOf(reading(0.0, 0.0, 2000.0, 1500.0), reading(600.0, 0.0, 2000.0, 1500.0), reading(300.0, 900.0, 2000.0, 1500.0)))
        assertEquals(0.0, errorM(r as Result.Ok, 2000.0, 1500.0), 1.0)
    }

    @Test fun straightRoadGivesMirrorAnswer() {
        val r = Trilateration.solve(listOf(reading(0.0, 0.0, 300.0, 400.0), reading(400.0, 0.0, 300.0, 400.0), reading(800.0, 0.0, 300.0, 400.0))) as Result.Ok
        assertNotNull("collinear readings should report the other-side position", r.mirror)
        val mirrorErr = hypot((r.mirror!!.second - lng0) * mLng - 300.0, (r.mirror!!.first - lat0) * mLat + 400.0)
        assertTrue(minOf(errorM(r, 300.0, 400.0), mirrorErr) < 1.0)
    }

    @Test fun refusesReadingsAtOneSpot() {
        val r = Trilateration.solve(listOf(reading(0.0, 0.0, 300.0, 400.0), reading(3.0, 2.0, 300.0, 400.0), reading(5.0, 1.0, 300.0, 400.0)))
        assertTrue(r is Result.Failed)
    }

    @Test fun needsThreeReadings() {
        assertTrue(Trilateration.solve(listOf(reading(0.0, 0.0, 1.0, 1.0), reading(100.0, 0.0, 1.0, 1.0))) is Result.Failed)
    }
}

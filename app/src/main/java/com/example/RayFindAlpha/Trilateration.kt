package com.example.RayFindAlpha

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Estimates where a cell transmits from, using 3 or more readings of the SAME cell.
 * Each reading is a GPS position plus a distance guess from signal strength (see ringRadiusMeters).
 *
 * Method: weighted least squares (Levenberg-Marquardt) on a flat local map around the readings.
 * Signal-based distances are off by a percentage rather than a fixed number of metres, so each
 * miss is measured relative to its ring (miss / radius). Several starting points are tried
 * because ring intersections can have two answers (one on each side of the readings).
 *
 * Plain Kotlin with no Android imports, so it can be unit-tested on a PC.
 */
object Trilateration {

    data class Reading(val lat: Double, val lng: Double, val radiusM: Double)

    sealed class Result {
        /**
         * @param fitErrorM how far, on average, the answer is from the edge of each ring. This shows
         *   how well the readings agree with each other. It is NOT the real accuracy: signal-based
         *   distances can easily be off by 50% or more.
         * @param mirror when the readings are close to a straight line, a second answer on the other
         *   side fits almost as well; it is given here so the user can check both.
         */
        data class Ok(
            val lat: Double,
            val lng: Double,
            val fitErrorM: Double,
            val mirror: Pair<Double, Double>? = null
        ) : Result()

        data class Failed(val reason: String) : Result()
    }

    private const val EARTH_R = 6_371_008.8
    private const val MIN_SPREAD_M = 15.0      // readings closer together than this can't give a direction

    fun solve(readings: List<Reading>): Result {
        if (readings.size < 3) return Result.Failed("Select at least 3 waypoints.")

        // ---- Flat local map (metres) centred on the readings ----
        val lat0 = readings.map { it.lat }.average()
        val lng0 = readings.map { it.lng }.average()
        val mPerDegLat = EARTH_R * PI / 180.0
        val mPerDegLng = mPerDegLat * cos(lat0 * PI / 180.0)
        val xs = readings.map { (it.lng - lng0) * mPerDegLng }.toDoubleArray()
        val ys = readings.map { (it.lat - lat0) * mPerDegLat }.toDoubleArray()
        val rs = readings.map { it.radiusM }.toDoubleArray()
        val n = readings.size

        var spread = 0.0
        for (i in 0 until n) for (j in i + 1 until n) spread = max(spread, hypot(xs[i] - xs[j], ys[i] - ys[j]))
        if (spread < MIN_SPREAD_M) {
            return Result.Failed("Waypoints are too close together. Take readings at least 50 m apart, ideally around the area.")
        }

        // Sum of squared relative misses at (x, y).
        fun cost(x: Double, y: Double): Double {
            var c = 0.0
            for (i in 0 until n) {
                val e = (hypot(x - xs[i], y - ys[i]) - rs[i]) / rs[i]
                c += e * e
            }
            return c
        }

        // Levenberg-Marquardt from one starting point.
        fun refine(sx: Double, sy: Double): DoubleArray {
            var x = sx; var y = sy
            var c = cost(x, y)
            var lambda = 1e-3
            repeat(200) {
                var a11 = 0.0; var a12 = 0.0; var a22 = 0.0; var g1 = 0.0; var g2 = 0.0
                for (i in 0 until n) {
                    val dx = x - xs[i]; val dy = y - ys[i]
                    val d = max(hypot(dx, dy), 1e-6)
                    val e = (d - rs[i]) / rs[i]
                    val jx = dx / (d * rs[i]); val jy = dy / (d * rs[i])
                    a11 += jx * jx; a12 += jx * jy; a22 += jy * jy
                    g1 += jx * e; g2 += jy * e
                }
                var improved = false
                while (lambda < 1e9) {
                    val b11 = a11 * (1 + lambda) + 1e-12; val b22 = a22 * (1 + lambda) + 1e-12
                    val det = b11 * b22 - a12 * a12
                    if (abs(det) < 1e-30) { lambda *= 10; continue }
                    val stepX = -(b22 * g1 - a12 * g2) / det
                    val stepY = -(b11 * g2 - a12 * g1) / det
                    val nc = cost(x + stepX, y + stepY)
                    if (nc < c) {
                        x += stepX; y += stepY
                        val done = hypot(stepX, stepY) < 0.01 || c - nc < 1e-12
                        c = nc; lambda = max(lambda / 10, 1e-9); improved = true
                        if (done) return doubleArrayOf(x, y, c)
                        break
                    }
                    lambda *= 10
                }
                if (!improved) return doubleArrayOf(x, y, c)
            }
            return doubleArrayOf(x, y, c)
        }

        // ---- Starting points: weighted centroid + every pairwise ring intersection ----
        val starts = mutableListOf<DoubleArray>()
        run {
            var wx = 0.0; var wy = 0.0; var ws = 0.0
            for (i in 0 until n) { val w = 1 / (rs[i] * rs[i]); wx += w * xs[i]; wy += w * ys[i]; ws += w }
            starts += doubleArrayOf(wx / ws, wy / ws)
        }
        for (i in 0 until n) for (j in i + 1 until n) {
            val dx = xs[j] - xs[i]; val dy = ys[j] - ys[i]
            val d = hypot(dx, dy)
            if (d < 1e-6) continue
            val ux = dx / d; val uy = dy / d
            // Distance along the line i->j to the chord; clamp so rings that don't touch still give a point.
            val a = ((rs[i] * rs[i] - rs[j] * rs[j] + d * d) / (2 * d)).coerceIn(-rs[i], rs[i])
            val h = sqrt(max(rs[i] * rs[i] - a * a, 0.0))
            val mx = xs[i] + a * ux; val my = ys[i] + a * uy
            starts += doubleArrayOf(mx - h * uy, my + h * ux)
            starts += doubleArrayOf(mx + h * uy, my - h * ux)
        }

        val solutions = starts.map { refine(it[0], it[1]) }.sortedBy { it[2] }
        val best = solutions.first()

        // A second, clearly separate answer that fits about as well means the readings can't tell sides apart.
        val meanR = rs.average()
        val mirror = solutions.firstOrNull {
            hypot(it[0] - best[0], it[1] - best[1]) > max(0.25 * meanR, 30.0) &&
                it[2] <= best[2] * 1.5 + 0.01 * n
        }

        var sq = 0.0
        for (i in 0 until n) { val m = hypot(best[0] - xs[i], best[1] - ys[i]) - rs[i]; sq += m * m }
        val fitError = sqrt(sq / n)

        fun toLatLng(p: DoubleArray) = Pair(lat0 + p[1] / mPerDegLat, lng0 + p[0] / mPerDegLng)
        val (lat, lng) = toLatLng(best)
        return Result.Ok(lat, lng, fitError, mirror?.let { toLatLng(it) })
    }
}

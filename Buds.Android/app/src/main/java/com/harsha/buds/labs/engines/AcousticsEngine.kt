package com.harsha.buds.labs.engines

import kotlin.math.abs
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt

data class RoomPath(
    val order: Int,
    val distanceM: Float,
    val delayMs: Float,
    val amplitude: Float,
    val points: List<Pair<Float, Float>> // 2D top-down ray vertices in meters
)

data class RoomSimResult(
    val volumeM3: Float,
    val surfaceAreaM2: Float,
    val sabineRt60Sec: Float,
    val eyringRt60Sec: Float,
    val paths: List<RoomPath>
)

/**
 * Acoustics calculation & shoebox Image-Source Method (ISM) room simulation engine.
 * All microphone levels are strictly relative dBFS (uncalibrated).
 */
object AcousticsEngine {
    const val SPEED_OF_SOUND_MPS = 343.0f

    /** Approximate IEC 61672-1 A-weighting correction in dB at frequency [freqHz]. */
    fun aWeightingDb(freqHz: Double): Double {
        val f = freqHz.coerceAtLeast(10.0)
        val f2 = f * f
        val num = 12194.0 * 12194.0 * f2 * f2
        val den = (f2 + 20.6 * 20.6) *
            sqrt((f2 + 107.7 * 107.7) * (f2 + 737.9 * 737.9)) *
            (f2 + 12194.0 * 12194.0)
        val ra = num / den
        return 20.0 * log10(ra.coerceAtLeast(1e-12)) + 2.0
    }

    /** Estimates approximate echo delay (ms) via autocorrelation peak above 20 ms. */
    fun estimateEchoDelayMs(samples: FloatArray, sampleRateHz: Int): Float? {
        val minLag = (sampleRateHz * 0.02f).toInt()
        val maxLag = minOf(samples.size / 2, (sampleRateHz * 0.25f).toInt())
        if (maxLag <= minLag) return null
        var e0 = 0.0
        val winLen = samples.size - maxLag
        for (i in 0 until winLen) e0 += samples[i] * samples[i]
        if (e0 < 1e-4) return null

        var bestLag = -1
        var bestNorm = 0.0
        var lag = minLag
        while (lag < maxLag) {
            var acc = 0.0
            var i = 0
            while (i < winLen) {
                acc += samples[i] * samples[i + lag]
                i += 2
            }
            val norm = abs(acc * 2.0) / e0
            if (norm > bestNorm) {
                bestNorm = norm
                bestLag = lag
            }
            lag += 2
        }
        return if (bestLag > 0 && bestNorm > 0.25) (bestLag * 1000f / sampleRateHz) else null
    }

    /**
     * Schroeder backward integration RT60 (T20) estimate from a captured impulse response buffer.
     * Returns pair of (rt60Sec, energyDecayCurveDb).
     */
    fun estimateRt60Schroeder(impulse: FloatArray, sampleRateHz: Int): Pair<Float?, FloatArray> {
        if (impulse.size < 128) return null to FloatArray(0)
        // Find peak onset
        var peakIdx = 0
        var peakVal = 0f
        for (i in impulse.indices) {
            val a = abs(impulse[i])
            if (a > peakVal) { peakVal = a; peakIdx = i }
        }
        val tailLen = impulse.size - peakIdx
        if (tailLen < 64 || peakVal < 1e-4f) return null to FloatArray(0)

        val energy = DoubleArray(tailLen)
        var acc = 0.0
        for (i in tailLen - 1 downTo 0) {
            val s = impulse[peakIdx + i].toDouble()
            acc += s * s
            energy[i] = acc
        }
        val total = energy[0].coerceAtLeast(1e-12)
        val edcDb = FloatArray(tailLen) { i ->
            (10.0 * log10((energy[i] / total).coerceAtLeast(1e-10))).toFloat().coerceAtLeast(-80f)
        }

        val iMinus5 = edcDb.indexOfFirst { it <= -5f }
        val iMinus25 = edcDb.indexOfFirst { it <= -25f }
        val rt60 = if (iMinus5 in 0 until iMinus25) {
            val dt20 = (iMinus25 - iMinus5).toFloat() / sampleRateHz
            (dt20 * 3f).coerceIn(0.05f, 12f)
        } else null
        return rt60 to edcDb
    }

    /**
     * Simplified shoebox room simulation (Sabine, Eyring, and direct + 1st-order wall reflections).
     */
    fun simulateRoom(
        lengthM: Float,
        widthM: Float,
        heightM: Float,
        absorption: Float,
        srcX: Float,
        srcY: Float,
        lstX: Float,
        lstY: Float
    ): RoomSimResult {
        val l = lengthM.coerceIn(2f, 30f)
        val w = widthM.coerceIn(2f, 30f)
        val h = heightM.coerceIn(2f, 15f)
        val a = absorption.coerceIn(0.03f, 0.95f)
        val sx = srcX.coerceIn(0.2f, l - 0.2f)
        val sy = srcY.coerceIn(0.2f, w - 0.2f)
        val lx = lstX.coerceIn(0.2f, l - 0.2f)
        val ly = lstY.coerceIn(0.2f, w - 0.2f)

        val vol = l * w * h
        val area = 2f * (l * w + l * h + w * h)
        val sabine = (0.161f * vol / (area * a)).coerceIn(0.05f, 20f)
        val eyring = (0.161f * vol / (-area * ln(1.0 - a).toFloat())).coerceIn(0.05f, 20f)

        val paths = mutableListOf<RoomPath>()

        fun addPath(order: Int, dist: Float, pts: List<Pair<Float, Float>>) {
            val refl = Math.pow((1.0 - a).toDouble(), order.toDouble()).toFloat()
            val amp = (refl / max(0.25f, dist)).coerceIn(0f, 1f)
            paths.add(RoomPath(order, dist, dist / SPEED_OF_SOUND_MPS * 1000f, amp, pts))
        }

        // Direct path
        val dx = lx - sx; val dy = ly - sy
        addPath(0, sqrt(dx * dx + dy * dy), listOf(sx to sy, lx to ly))

        // 1st-order wall reflections (4 vertical walls)
        val reflectionCoeff = sqrt(1.0 - a).toFloat()
        // Left wall (x=0)
        val imgLX = -sx
        val dL = sqrt((lx - imgLX) * (lx - imgLX) + (ly - sy) * (ly - sy))
        val tL = (-imgLX) / (lx - imgLX)
        val hitLY = sy + tL * (ly - sy)
        paths.add(RoomPath(1, dL, dL / SPEED_OF_SOUND_MPS * 1000f, (reflectionCoeff / max(0.25f, dL)).coerceIn(0f, 1f), listOf(sx to sy, 0f to hitLY, lx to ly)))

        // Right wall (x=l)
        val imgRX = 2f * l - sx
        val dR = sqrt((lx - imgRX) * (lx - imgRX) + (ly - sy) * (ly - sy))
        val tR = (l - imgRX) / (lx - imgRX)
        val hitRY = sy + tR * (ly - sy)
        paths.add(RoomPath(1, dR, dR / SPEED_OF_SOUND_MPS * 1000f, (reflectionCoeff / max(0.25f, dR)).coerceIn(0f, 1f), listOf(sx to sy, l to hitRY, lx to ly)))

        // Top wall (y=0)
        val imgTY = -sy
        val dT = sqrt((lx - sx) * (lx - sx) + (ly - imgTY) * (ly - imgTY))
        val tT = (-imgTY) / (ly - imgTY)
        val hitTX = sx + tT * (lx - sx)
        paths.add(RoomPath(1, dT, dT / SPEED_OF_SOUND_MPS * 1000f, (reflectionCoeff / max(0.25f, dT)).coerceIn(0f, 1f), listOf(sx to sy, hitTX to 0f, lx to ly)))

        // Bottom wall (y=w)
        val imgBY = 2f * w - sy
        val dB = sqrt((lx - sx) * (lx - sx) + (ly - imgBY) * (ly - imgBY))
        val tB = (w - imgBY) / (ly - imgBY)
        val hitBX = sx + tB * (lx - sx)
        paths.add(RoomPath(1, dB, dB / SPEED_OF_SOUND_MPS * 1000f, (reflectionCoeff / max(0.25f, dB)).coerceIn(0f, 1f), listOf(sx to sy, hitBX to w, lx to ly)))

        return RoomSimResult(vol, area, sabine, eyring, paths.sortedBy { it.delayMs })
    }
}

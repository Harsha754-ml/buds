package com.harsha.buds.labs.engines

import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

data class BleAdvEntry(
    val address: String,
    val name: String,
    val rssiDbm: Int,
    val txPowerDbm: Int?,
    val serviceUuids: List<String>,
    val manufacturerIds: List<Int>,
    val lastSeenMs: Long,
    val rssiHistory: List<Int>
) {
    /** Approximate log-distance path loss estimate (NEVER an exact physical distance). */
    fun approxDistanceMeters(pathLossExponent: Float = 2.5f): Float {
        val ref = (txPowerDbm ?: -59).toDouble()
        val exp = (ref - rssiDbm) / (10.0 * pathLossExponent.coerceIn(1.5f, 4.5f))
        return 10.0.pow(exp).toFloat().coerceIn(0.1f, 100f)
    }
}

data class WifiNetworkEntry(
    val ssid: String,
    val bssidRedacted: String,
    val levelDbm: Int,
    val frequencyMhz: Int,
    val channel: Int,
    val bandLabel: String,
    val lastSeenTimestampMs: Long
)

data class GnssSatelliteEntry(
    val svid: Int,
    val constellation: String,
    val cn0DbHz: Float,
    val elevationDeg: Float,
    val azimuthDeg: Float,
    val usedInFix: Boolean
)

enum class SdrModulation(val label: String) {
    CW("CW Tone"),
    AM("AM"),
    FM("FM"),
    BPSK("BPSK"),
    QPSK("QPSK")
}

data class SdrFrame(
    val iSamples: FloatArray,
    val qSamples: FloatArray,
    val spectrumDbfs: FloatArray,
    val demodulated: FloatArray,
    val sourceLabel: String
)

/**
 * Wireless helpers & completely software-based Virtual SDR workbench.
 * Never presents simulated SDR waveforms as physical radio reception.
 */
object WirelessEngine {
    fun wifiFreqToChannel(freqMhz: Int): Pair<Int, String> = when {
        freqMhz in 2412..2472 -> ((freqMhz - 2407) / 5) to "2.4 GHz"
        freqMhz == 2484 -> 14 to "2.4 GHz"
        freqMhz in 5170..5825 -> ((freqMhz - 5000) / 5) to "5 GHz"
        freqMhz in 5955..7115 -> ((freqMhz - 5950) / 5) to "6 GHz"
        else -> 0 to "${freqMhz} MHz"
    }

    /** Synthesizes baseband complex IQ samples for the Virtual SDR workbench (SIMULATION). */
    fun synthesizeSdr(
        modulation: SdrModulation,
        sampleRateHz: Int = 48_000,
        fftSize: Int = 512,
        carrierOffsetHz: Float = 4000f,
        messageHz: Float = 600f,
        snrDb: Float = 24f,
        timeOffsetSec: Double = 0.0,
        seed: Long = 101L
    ): SdrFrame {
        val iBuf = FloatArray(fftSize)
        val qBuf = FloatArray(fftSize)
        val demod = FloatArray(fftSize)
        val rng = Random(seed)
        val noiseAmp = 10.0.pow((-snrDb.coerceIn(0f, 60f) / 20.0)).toFloat() * 0.5f

        var fmPhase = 0.0
        val symLen = 16
        for (n in 0 until fftSize) {
            val t = timeOffsetSec + n.toDouble() / sampleRateHz
            val msg = sin(2.0 * PI * messageHz * t)
            val baseI: Double
            val baseQ: Double
            when (modulation) {
                SdrModulation.CW -> { baseI = 0.8; baseQ = 0.0 }
                SdrModulation.AM -> {
                    val env = 0.5 * (1.0 + 0.7 * msg)
                    baseI = env; baseQ = 0.0
                }
                SdrModulation.FM -> {
                    fmPhase += 2.0 * PI * (2400.0 * msg) / sampleRateHz
                    baseI = cos(fmPhase) * 0.8; baseQ = sin(fmPhase) * 0.8
                }
                SdrModulation.BPSK -> {
                    val sym = ((n + (timeOffsetSec * sampleRateHz).toInt()) / symLen)
                    val bit = if ((sym * 1103515245 + 12345) and 1 == 0) 1.0 else -1.0
                    baseI = bit * 0.75; baseQ = 0.0
                }
                SdrModulation.QPSK -> {
                    val sym = ((n + (timeOffsetSec * sampleRateHz).toInt()) / symLen)
                    val bi = if ((sym * 2654435761L and 1L) == 0L) 1.0 else -1.0
                    val bq = if (((sym + 7) * 1597334677L and 1L) == 0L) 1.0 else -1.0
                    baseI = bi * 0.55; baseQ = bq * 0.55
                }
            }
            val wc = 2.0 * PI * carrierOffsetHz * t
            val c = cos(wc); val s = sin(wc)
            val ni = (rng.nextFloat() * 2f - 1f) * noiseAmp
            val nq = (rng.nextFloat() * 2f - 1f) * noiseAmp
            iBuf[n] = (baseI * c - baseQ * s + ni).toFloat()
            qBuf[n] = (baseI * s + baseQ * c + nq).toFloat()
        }

        // Demodulate envelope / instantaneous frequency for educational visualization
        var prevPhase = 0.0
        for (n in 0 until fftSize) {
            val ii = iBuf[n].toDouble(); val qq = qBuf[n].toDouble()
            demod[n] = when (modulation) {
                SdrModulation.AM, SdrModulation.CW -> sqrt(ii * ii + qq * qq).toFloat()
                SdrModulation.FM -> {
                    val p = atan2(qq, ii)
                    var d = p - prevPhase
                    if (d > PI) d -= 2.0 * PI
                    if (d < -PI) d += 2.0 * PI
                    prevPhase = p
                    (d / PI).toFloat()
                }
                SdrModulation.BPSK, SdrModulation.QPSK -> ii.toFloat()
            }
        }

        val win = DspEngine.buildWindow(fftSize, WindowFunction.HANN)
        val spec = DspEngine.complexSpectrumDbfs(iBuf, qBuf, win)
        return SdrFrame(iBuf, qBuf, spec, demod, "Simulated (${modulation.label})")
    }

    /** Parses raw unsigned 8-bit IQ bytes (standard RTL-SDR u8 format) into float [-1, 1]. */
    fun parseU8Iq(bytes: ByteArray, maxPairs: Int = 512): SdrFrame {
        val pairs = minOf(bytes.size / 2, maxPairs).let { DspEngine.nextPowerOfTwo(it.coerceAtLeast(16)).coerceAtMost(maxPairs) }
        val actual = minOf(pairs, bytes.size / 2)
        val iBuf = FloatArray(pairs)
        val qBuf = FloatArray(pairs)
        for (n in 0 until actual) {
            iBuf[n] = ((bytes[n * 2].toInt() and 0xFF) - 127.5f) / 127.5f
            qBuf[n] = ((bytes[n * 2 + 1].toInt() and 0xFF) - 127.5f) / 127.5f
        }
        val win = DspEngine.buildWindow(pairs, WindowFunction.HANN)
        val spec = DspEngine.complexSpectrumDbfs(iBuf, qBuf, win)
        val demod = FloatArray(pairs) { n -> sqrt(iBuf[n] * iBuf[n] + qBuf[n] * qBuf[n]) }
        return SdrFrame(iBuf, qBuf, spec, demod, "Imported IQ (u8)")
    }
}

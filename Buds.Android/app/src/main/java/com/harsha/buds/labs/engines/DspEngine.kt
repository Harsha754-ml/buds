package com.harsha.buds.labs.engines

import java.security.MessageDigest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

enum class WindowFunction(val label: String) {
    RECTANGULAR("Rectangular"),
    HANN("Hann"),
    HAMMING("Hamming"),
    BLACKMAN("Blackman")
}

enum class BiquadType(val label: String) {
    LOW_PASS("Low-pass"),
    HIGH_PASS("High-pass"),
    BAND_PASS("Band-pass"),
    NOTCH("Notch"),
    LOW_SHELF("Low shelf"),
    HIGH_SHELF("High shelf"),
    PEAKING("Peaking EQ")
}

enum class WaveformType(val label: String) {
    SINE("Sine"),
    SQUARE("Square"),
    TRIANGLE("Triangle"),
    SAWTOOTH("Sawtooth"),
    WHITE_NOISE("White noise"),
    PINK_NOISE("Pink noise"),
    SWEEP("Log sweep"),
    MULTI_TONE("Multi-tone")
}

data class BiquadCoeffs(
    val b0: Double,
    val b1: Double,
    val b2: Double,
    val a1: Double,
    val a2: Double
) {
    /** BIBO stability criterion for normalized Direct Form II biquad poles. */
    val isStable: Boolean
        get() = b0.isFinite() && b1.isFinite() && b2.isFinite() && a1.isFinite() && a2.isFinite() &&
            abs(a2) < 1.0 && abs(a1) < (1.0 + a2)

    fun processSample(x: Double, z1: DoubleArray, z2: DoubleArray): Double {
        val y = b0 * x + z1[0]
        z1[0] = b1 * x - a1 * y + z2[0]
        z2[0] = b2 * x - a2 * y
        return if (y.isFinite()) y else 0.0
    }

    /** Exact frequency response magnitude (dB) and phase (degrees) at [freqHz]. */
    fun responseAt(freqHz: Double, sampleRateHz: Double): Pair<Double, Double> {
        val omega = (2.0 * PI * freqHz / sampleRateHz).coerceIn(0.0, PI)
        val c1 = cos(omega)
        val s1 = -sin(omega)
        val c2 = cos(2.0 * omega)
        val s2 = -sin(2.0 * omega)

        val numRe = b0 + b1 * c1 + b2 * c2
        val numIm = b1 * s1 + b2 * s2
        val denRe = 1.0 + a1 * c1 + a2 * c2
        val denIm = a1 * s1 + a2 * s2

        val denMagSq = denRe * denRe + denIm * denIm
        if (denMagSq < 1e-24) return 0.0 to 0.0
        val re = (numRe * denRe + numIm * denIm) / denMagSq
        val im = (numIm * denRe - numRe * denIm) / denMagSq
        val mag = sqrt(re * re + im * im).coerceAtLeast(1e-12)
        val magDb = 20.0 * log10(mag)
        val phaseDeg = atan2(im, re) * (180.0 / PI)
        return magDb to phaseDeg
    }
}

data class AudioStats(
    val peakLinear: Float,
    val peakDbfs: Float,
    val rmsLinear: Float,
    val rmsDbfs: Float,
    val crestFactorDb: Float,
    val dominantFreqHz: Float,
    val pitchHz: Float?,
    val spectralCentroidHz: Float,
    val bandEnergiesDb: FloatArray // 7 octave bands: sub, bass, low-mid, mid, high-mid, presence, brilliance
)

data class FingerprintEntry(
    val id: String,
    val label: String,
    val hash: String,
    val peakBins: List<Int>
)

data class ProcessingResult(
    val samples: FloatArray,
    val maxGainReductionDb: Float,
    val peakAfterDbfs: Float
)

/**
 * Pure Kotlin DSP engine with zero external dependencies.
 * Suitable for direct unit testing and real-time analysis buffers.
 */
object DspEngine {
    const val MIN_DBFS = -120f

    fun linearToDbfs(linear: Float): Float =
        if (!linear.isFinite() || linear <= 1e-6f) MIN_DBFS
        else max(MIN_DBFS, 20f * log10(linear))

    fun nextPowerOfTwo(n: Int): Int {
        var v = 1
        while (v < n && v < 1 shl 20) v = v shl 1
        return v
    }

    fun buildWindow(size: Int, type: WindowFunction): FloatArray {
        val w = FloatArray(size)
        if (size <= 1) {
            if (size == 1) w[0] = 1f
            return w
        }
        val denom = (size - 1).toDouble()
        for (i in 0 until size) {
            val r = i / denom
            w[i] = when (type) {
                WindowFunction.RECTANGULAR -> 1f
                WindowFunction.HANN -> (0.5 * (1.0 - cos(2.0 * PI * r))).toFloat()
                WindowFunction.HAMMING -> (0.54 - 0.46 * cos(2.0 * PI * r)).toFloat()
                WindowFunction.BLACKMAN -> (0.42 - 0.5 * cos(2.0 * PI * r) + 0.08 * cos(4.0 * PI * r)).toFloat()
            }
        }
        return w
    }

    fun coherentGain(window: FloatArray): Double {
        if (window.isEmpty()) return 1.0
        var sum = 0.0
        for (v in window) sum += v
        return (sum / window.size).coerceAtLeast(1e-6)
    }

    /** In-place radix-2 Cooley-Tukey FFT. [real] and [imag] lengths must be equal powers of 2. */
    fun fftInPlace(real: DoubleArray, imag: DoubleArray, inverse: Boolean = false) {
        val n = real.size
        require(n > 0 && (n and (n - 1)) == 0 && imag.size == n) { "FFT size must be a power of 2" }

        // Bit-reversal permutation
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val tr = real[i]; real[i] = real[j]; real[j] = tr
                val ti = imag[i]; imag[i] = imag[j]; imag[j] = ti
            }
        }

        val sign = if (inverse) 1.0 else -1.0
        var len = 2
        while (len <= n) {
            val half = len shr 1
            val angle = sign * (2.0 * PI / len)
            val wStepRe = cos(angle)
            val wStepIm = sin(angle)
            var start = 0
            while (start < n) {
                var wRe = 1.0
                var wIm = 0.0
                for (k in 0 until half) {
                    val uRe = real[start + k]
                    val uIm = imag[start + k]
                    val vIdx = start + k + half
                    val vRe = real[vIdx] * wRe - imag[vIdx] * wIm
                    val vIm = real[vIdx] * wIm + imag[vIdx] * wRe

                    real[start + k] = uRe + vRe
                    imag[start + k] = uIm + vIm
                    real[vIdx] = uRe - vRe
                    imag[vIdx] = uIm - vIm

                    val nextWRe = wRe * wStepRe - wIm * wStepIm
                    wIm = wRe * wStepIm + wIm * wStepRe
                    wRe = nextWRe
                }
                start += len
            }
            len = len shl 1
        }

        if (inverse) {
            val invN = 1.0 / n
            for (i in 0 until n) {
                real[i] *= invN
                imag[i] *= invN
            }
        }
    }

    /**
     * Computes single-sided magnitude spectrum in dBFS (0 dBFS = full-scale sine peak).
     */
    fun magnitudeSpectrumDbfs(
        samples: FloatArray,
        fftSize: Int,
        window: FloatArray,
        realScratch: DoubleArray? = null,
        imagScratch: DoubleArray? = null
    ): FloatArray {
        val n = fftSize
        val re = realScratch ?: DoubleArray(n)
        val im = imagScratch ?: DoubleArray(n)
        val copyLen = minOf(samples.size, n)
        for (i in 0 until copyLen) {
            val s = samples[i]
            val clean = if (s.isFinite()) s.toDouble() else 0.0
            val w = if (i < window.size) window[i].toDouble() else 1.0
            re[i] = clean * w
            im[i] = 0.0
        }
        for (i in copyLen until n) {
            re[i] = 0.0
            im[i] = 0.0
        }

        fftInPlace(re, im, inverse = false)

        val cg = coherentGain(window)
        val half = n / 2 + 1
        val out = FloatArray(half)
        val norm = 2.0 / (n * cg)
        for (k in 0 until half) {
            val scale = if (k == 0 || k == n / 2) norm * 0.5 else norm
            val mag = sqrt(re[k] * re[k] + im[k] * im[k]) * scale
            out[k] = linearToDbfs(mag.toFloat())
        }
        return out
    }

    /** Complex FFT shifted so DC sits at the center bin (used by Virtual SDR). */
    fun complexSpectrumDbfs(iSamples: FloatArray, qSamples: FloatArray, window: FloatArray): FloatArray {
        val n = nextPowerOfTwo(minOf(iSamples.size, qSamples.size))
        val re = DoubleArray(n)
        val im = DoubleArray(n)
        for (idx in 0 until n) {
            val w = if (idx < window.size) window[idx].toDouble() else 1.0
            re[idx] = iSamples[idx].toDouble() * w
            im[idx] = qSamples[idx].toDouble() * w
        }
        fftInPlace(re, im, inverse = false)
        val cg = coherentGain(window)
        val norm = 1.0 / (n * cg)
        val out = FloatArray(n)
        val half = n / 2
        for (k in 0 until n) {
            val src = (k + half) % n
            val mag = sqrt(re[src] * re[src] + im[src] * im[src]) * norm
            out[k] = linearToDbfs(mag.toFloat())
        }
        return out
    }

    /** Quadratic peak interpolation in FFT spectrum for sub-bin frequency estimation. */
    fun peakFrequencyHz(spectrumDbfs: FloatArray, sampleRateHz: Float, fftSize: Int): Float {
        if (spectrumDbfs.size < 4) return 0f
        var bestIdx = 1
        var bestDb = spectrumDbfs[1]
        for (i in 2 until spectrumDbfs.lastIndex) {
            if (spectrumDbfs[i] > bestDb) {
                bestDb = spectrumDbfs[i]
                bestIdx = i
            }
        }
        if (bestDb < -85f) return 0f
        val y0 = spectrumDbfs[bestIdx - 1]
        val y1 = spectrumDbfs[bestIdx]
        val y2 = spectrumDbfs[bestIdx + 1]
        val denom = (y0 - 2f * y1 + y2)
        val delta = if (abs(denom) > 1e-6f) 0.5f * (y0 - y2) / denom else 0f
        val bin = (bestIdx + delta.coerceIn(-0.5f, 0.5f))
        return (bin * sampleRateHz / fftSize).coerceAtLeast(0f)
    }

    /** Normalized autocorrelation pitch detector (returns null if unvoiced / quiet). */
    fun detectPitchHz(samples: FloatArray, sampleRateHz: Float, minHz: Float = 65f, maxHz: Float = 1200f): Float? {
        if (samples.size < 256) return null
        var energy = 0.0
        for (s in samples) {
            if (s.isFinite()) energy += s * s
        }
        val rms = sqrt(energy / samples.size)
        if (rms < 0.008) return null

        val minLag = max(2, (sampleRateHz / maxHz).toInt())
        val maxLag = minOf(samples.size / 2, (sampleRateHz / minHz).toInt())
        if (maxLag <= minLag) return null

        var bestLag = -1
        var bestCorr = 0.0
        val winLen = samples.size - maxLag
        for (lag in minLag..maxLag) {
            var num = 0.0
            var d1 = 0.0
            var d2 = 0.0
            var i = 0
            while (i < winLen) {
                val a = samples[i].toDouble()
                val b = samples[i + lag].toDouble()
                num += a * b
                d1 += a * a
                d2 += b * b
                i += 2 // stride 2 for mobile speed
            }
            val denom = sqrt(d1 * d2)
            val corr = if (denom > 1e-9) num / denom else 0.0
            if (corr > bestCorr) {
                bestCorr = corr
                bestLag = lag
            }
        }
        return if (bestLag > 0 && bestCorr > 0.65) sampleRateHz / bestLag else null
    }

    fun analyzeFrame(samples: FloatArray, spectrumDbfs: FloatArray, sampleRateHz: Float, fftSize: Int): AudioStats {
        var peak = 0f
        var sumSq = 0.0
        for (s in samples) {
            if (!s.isFinite()) continue
            val a = abs(s)
            if (a > peak) peak = a
            sumSq += s.toDouble() * s.toDouble()
        }
        val rms = if (samples.isNotEmpty()) sqrt(sumSq / samples.size).toFloat() else 0f
        val peakDb = linearToDbfs(peak)
        val rmsDb = linearToDbfs(rms)
        val crestDb = (peakDb - rmsDb).coerceAtLeast(0f)

        val domFreq = peakFrequencyHz(spectrumDbfs, sampleRateHz, fftSize)
        val pitch = detectPitchHz(samples, sampleRateHz)

        var magSum = 0.0
        var weightedSum = 0.0
        val bandEdges = floatArrayOf(20f, 60f, 250f, 500f, 2000f, 4000f, 8000f, 20000f)
        val bandEnergy = DoubleArray(7)
        val bandCount = IntArray(7)

        for (k in 1 until spectrumDbfs.size) {
            val freq = k * sampleRateHz / fftSize
            val lin = 10.0.pow((spectrumDbfs[k] / 20.0))
            magSum += lin
            weightedSum += lin * freq
            for (b in 0 until 7) {
                if (freq >= bandEdges[b] && freq < bandEdges[b + 1]) {
                    bandEnergy[b] += lin * lin
                    bandCount[b]++
                    break
                }
            }
        }
        val centroid = if (magSum > 1e-9) (weightedSum / magSum).toFloat() else 0f
        val bandDbs = FloatArray(7) { b ->
            val avg = if (bandCount[b] > 0) sqrt(bandEnergy[b] / bandCount[b]).toFloat() else 0f
            linearToDbfs(avg)
        }
        return AudioStats(peak, peakDb, rms, rmsDb, crestDb, domFreq, pitch, centroid, bandDbs)
    }

    /** Computes stereo balance (-1 = L, +1 = R) and Pearson correlation (-1..+1). */
    fun stereoMetrics(left: FloatArray, right: FloatArray): Pair<Float, Float> {
        val n = minOf(left.size, right.size)
        if (n == 0) return 0f to 0f
        var eL = 0.0; var eR = 0.0; var lr = 0.0
        for (i in 0 until n) {
            val l = left[i].toDouble(); val r = right[i].toDouble()
            eL += l * l; eR += r * r; lr += l * r
        }
        val rmsL = sqrt(eL / n)
        val rmsR = sqrt(eR / n)
        val balance = if (rmsL + rmsR > 1e-7) ((rmsR - rmsL) / (rmsR + rmsL)).toFloat() else 0f
        val corr = if (eL > 1e-12 && eR > 1e-12) (lr / sqrt(eL * eR)).toFloat().coerceIn(-1f, 1f) else 0f
        return balance to corr
    }

    /** RBJ Audio EQ Cookbook biquad coefficient calculator. */
    fun designBiquad(
        type: BiquadType,
        cutoffHz: Double,
        sampleRateHz: Double,
        q: Double = 0.7071,
        gainDb: Double = 0.0
    ): BiquadCoeffs {
        val sr = sampleRateHz.coerceAtLeast(8000.0)
        val fc = cutoffHz.coerceIn(10.0, sr * 0.49)
        val safeQ = q.coerceIn(0.1, 20.0)
        val w0 = 2.0 * PI * fc / sr
        val cosW = cos(w0)
        val sinW = sin(w0)
        val alpha = sinW / (2.0 * safeQ)
        val a = 10.0.pow(gainDb.coerceIn(-24.0, 24.0) / 40.0)

        var b0 = 1.0; var b1 = 0.0; var b2 = 0.0
        var a0 = 1.0; var a1 = 0.0; var a2 = 0.0

        when (type) {
            BiquadType.LOW_PASS -> {
                b0 = (1.0 - cosW) / 2.0; b1 = 1.0 - cosW; b2 = b0
                a0 = 1.0 + alpha; a1 = -2.0 * cosW; a2 = 1.0 - alpha
            }
            BiquadType.HIGH_PASS -> {
                b0 = (1.0 + cosW) / 2.0; b1 = -(1.0 + cosW); b2 = b0
                a0 = 1.0 + alpha; a1 = -2.0 * cosW; a2 = 1.0 - alpha
            }
            BiquadType.BAND_PASS -> {
                b0 = alpha; b1 = 0.0; b2 = -alpha
                a0 = 1.0 + alpha; a1 = -2.0 * cosW; a2 = 1.0 - alpha
            }
            BiquadType.NOTCH -> {
                b0 = 1.0; b1 = -2.0 * cosW; b2 = 1.0
                a0 = 1.0 + alpha; a1 = -2.0 * cosW; a2 = 1.0 - alpha
            }
            BiquadType.PEAKING -> {
                b0 = 1.0 + alpha * a; b1 = -2.0 * cosW; b2 = 1.0 - alpha * a
                a0 = 1.0 + alpha / a; a1 = -2.0 * cosW; a2 = 1.0 - alpha / a
            }
            BiquadType.LOW_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha)
                b1 = 2.0 * a * ((a - 1.0) - (a + 1.0) * cosW)
                b2 = a * ((a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha)
                a0 = (a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha
                a1 = -2.0 * ((a - 1.0) + (a + 1.0) * cosW)
                a2 = (a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha
            }
            BiquadType.HIGH_SHELF -> {
                val twoSqrtAAlpha = 2.0 * sqrt(a) * alpha
                b0 = a * ((a + 1.0) + (a - 1.0) * cosW + twoSqrtAAlpha)
                b1 = -2.0 * a * ((a - 1.0) + (a + 1.0) * cosW)
                b2 = a * ((a + 1.0) + (a - 1.0) * cosW - twoSqrtAAlpha)
                a0 = (a + 1.0) - (a - 1.0) * cosW + twoSqrtAAlpha
                a1 = 2.0 * ((a - 1.0) - (a + 1.0) * cosW)
                a2 = (a + 1.0) - (a - 1.0) * cosW - twoSqrtAAlpha
            }
        }
        return BiquadCoeffs(b0 / a0, b1 / a0, b2 / a0, a1 / a0, a2 / a0)
    }

    /** Synthesizes safe bounded waveform samples with linear fade-in/out to prevent clicks. */
    fun generateSignal(
        type: WaveformType,
        sampleRateHz: Int,
        durationSec: Float,
        freqHz: Float,
        sweepEndHz: Float = 4000f,
        amplitude: Float = 0.25f,
        seed: Long = 42L
    ): FloatArray {
        val safeAmp = amplitude.coerceIn(0f, 0.5f) // safety ceiling (-6 dBFS)
        val count = (sampleRateHz * durationSec.coerceIn(0.05f, 10f)).toInt().coerceAtLeast(1)
        val out = FloatArray(count)
        val rng = Random(seed)
        val fadeSamples = minOf(count / 4, (sampleRateHz * 0.025f).toInt())

        // Voss-McCartney pink noise state
        var b0 = 0.0; var b1 = 0.0; var b2 = 0.0; var b3 = 0.0; var b4 = 0.0; var b5 = 0.0; var b6 = 0.0
        var phase = 0.0
        val f0 = freqHz.coerceIn(20f, sampleRateHz * 0.45f).toDouble()
        val f1 = sweepEndHz.coerceIn(20f, sampleRateHz * 0.45f).toDouble()

        for (i in 0 until count) {
            val t = i.toDouble() / sampleRateHz
            val instFreq = if (type == WaveformType.SWEEP) {
                f0 * (f1 / f0).pow(i.toDouble() / max(1, count - 1))
            } else f0

            val raw: Double = when (type) {
                WaveformType.SINE, WaveformType.SWEEP -> sin(phase)
                WaveformType.SQUARE -> if (sin(phase) >= 0.0) 1.0 else -1.0
                WaveformType.TRIANGLE -> (2.0 / PI) * kotlin.math.asin(sin(phase))
                WaveformType.SAWTOOTH -> {
                    val p = (phase / (2.0 * PI)) % 1.0
                    2.0 * p - 1.0
                }
                WaveformType.WHITE_NOISE -> rng.nextDouble() * 2.0 - 1.0
                WaveformType.PINK_NOISE -> {
                    val white = rng.nextDouble() * 2.0 - 1.0
                    b0 = 0.99886 * b0 + white * 0.0555179
                    b1 = 0.99332 * b1 + white * 0.0750759
                    b2 = 0.96900 * b2 + white * 0.1538520
                    b3 = 0.86650 * b3 + white * 0.3104856
                    b4 = 0.55000 * b4 + white * 0.5329522
                    b5 = -0.7616 * b5 - white * 0.0168980
                    val pink = (b0 + b1 + b2 + b3 + b4 + b5 + b6 + white * 0.5362) * 0.11
                    b6 = white * 0.115926
                    pink.coerceIn(-1.0, 1.0)
                }
                WaveformType.MULTI_TONE -> (
                    0.5 * sin(2.0 * PI * f0 * t) +
                        0.3 * sin(2.0 * PI * f0 * 1.5 * t) +
                        0.2 * sin(2.0 * PI * f0 * 2.0 * t)
                    )
            }
            phase += 2.0 * PI * instFreq / sampleRateHz
            if (phase > 2.0 * PI * 1000.0) phase %= (2.0 * PI)

            val env = if (fadeSamples > 0) {
                minOf(1.0, i.toDouble() / fadeSamples, (count - 1 - i).toDouble() / fadeSamples)
            } else 1.0

            val sample = (raw * safeAmp * env).toFloat()
            out[i] = if (sample.isFinite()) sample.coerceIn(-0.98f, 0.98f) else 0f
        }
        return out
    }

    /** Feed-forward compressor + noise gate + bass shelf + optional delay echo + brickwall limiter. */
    fun processChain(
        input: FloatArray,
        sampleRateHz: Int,
        thresholdDb: Float = -18f,
        ratio: Float = 4f,
        gateDb: Float = -45f,
        makeupGainDb: Float = 0f,
        bassBoostDb: Float = 0f,
        echoDelayMs: Float = 0f,
        echoFeedback: Float = 0.35f
    ): ProcessingResult {
        val out = FloatArray(input.size)
        val bassFilter = designBiquad(BiquadType.LOW_SHELF, 120.0, sampleRateHz.toDouble(), 0.707, bassBoostDb.toDouble())
        val z1 = DoubleArray(1); val z2 = DoubleArray(1)
        val delaySamples = ((echoDelayMs / 1000f) * sampleRateHz).roundToInt().coerceIn(0, sampleRateHz)
        val delayBuf = if (delaySamples > 0) FloatArray(delaySamples) else null
        var delayIdx = 0

        var env = 0.0
        var maxGr = 0f
        var peakOut = 0f
        val makeupLin = 10.0.pow(makeupGainDb.coerceIn(-12.0.toFloat(), 18.0.toFloat()) / 20.0)

        for (i in input.indices) {
            val dry = if (input[i].isFinite()) input[i].toDouble() else 0.0
            val absIn = abs(dry)
            env = if (absIn > env) 0.08 * absIn + 0.92 * env else 0.002 * absIn + 0.998 * env
            val levelDb = if (env > 1e-6) 20.0 * log10(env) else -120.0

            val gateMul = if (levelDb < gateDb) ((levelDb - (gateDb - 10.0)) / 10.0).coerceIn(0.0, 1.0) else 1.0
            val compDb = if (levelDb > thresholdDb) {
                ((thresholdDb + (levelDb - thresholdDb) / ratio.coerceAtLeast(1f)) - levelDb)
            } else 0.0
            if (compDb < maxGr) maxGr = compDb.toFloat()
            val compLin = 10.0.pow(compDb / 20.0)

            var s = dry * gateMul * compLin * makeupLin
            if (bassBoostDb != 0f) s = bassFilter.processSample(s, z1, z2)

            if (delayBuf != null && delaySamples > 0) {
                val delayed = delayBuf[delayIdx].toDouble()
                delayBuf[delayIdx] = (s + delayed * echoFeedback.coerceIn(0f, 0.7f)).toFloat()
                delayIdx = (delayIdx + 1) % delaySamples
                s += delayed * 0.45
            }

            // Soft limiter ceiling at 0.95 (-0.45 dBFS)
            val limited = kotlin.math.tanh(s / 0.95) * 0.95
            val f = limited.toFloat()
            out[i] = if (f.isFinite()) f else 0f
            if (abs(out[i]) > peakOut) peakOut = abs(out[i])
        }
        return ProcessingResult(out, abs(maxGr), linearToDbfs(peakOut))
    }

    /** Estimates BPM from onset energy flux autocorrelation (60..180 BPM). */
    fun estimateBpm(samples: FloatArray, sampleRateHz: Int): Float? {
        val hop = 512
        val frames = samples.size / hop
        if (frames < 32) return null
        val energy = FloatArray(frames)
        for (f in 0 until frames) {
            var sum = 0f
            val base = f * hop
            for (i in 0 until hop) {
                val s = samples[base + i]
                sum += s * s
            }
            energy[f] = sqrt(sum / hop)
        }
        val flux = FloatArray(frames)
        var fluxSum = 0f
        for (f in 1 until frames) {
            flux[f] = max(0f, energy[f] - energy[f - 1])
            fluxSum += flux[f]
        }
        if (fluxSum < 1e-4f) return null

        val hopRate = sampleRateHz.toFloat() / hop
        val minLag = (hopRate * 60f / 180f).roundToInt().coerceAtLeast(2)
        val maxLag = (hopRate * 60f / 60f).roundToInt().coerceAtMost(frames / 2)
        if (maxLag <= minLag) return null

        var bestLag = minLag
        var bestVal = -1.0
        for (lag in minLag..maxLag) {
            var acc = 0.0
            for (i in 0 until frames - lag) {
                acc += flux[i] * flux[i + lag]
            }
            if (acc > bestVal) {
                bestVal = acc
                bestLag = lag
            }
        }
        return (hopRate * 60f / bestLag).coerceIn(60f, 180f)
    }

    /** Generates a deterministic local spectral-peak constellation fingerprint. */
    fun computeFingerprint(label: String, spectrumDbfs: FloatArray): FingerprintEntry {
        val peaks = mutableListOf<Int>()
        for (i in 2 until spectrumDbfs.size - 2) {
            val v = spectrumDbfs[i]
            if (v > -65f &&
                v > spectrumDbfs[i - 1] && v > spectrumDbfs[i + 1] &&
                v > spectrumDbfs[i - 2] && v > spectrumDbfs[i + 2]
            ) {
                peaks.add(i)
            }
        }
        val top = peaks.sortedByDescending { spectrumDbfs[it] }.take(8).sorted()
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(top.joinToString(",").toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
            .take(16)
        return FingerprintEntry(id = digest, label = label, hash = digest, peakBins = top)
    }

    /** Matches a fingerprint against a local catalog using Jaccard bin overlap (±2 bins tolerance). */
    fun matchLocalFingerprint(query: FingerprintEntry, catalog: List<FingerprintEntry>): Pair<FingerprintEntry, Float>? {
        if (query.peakBins.isEmpty() || catalog.isEmpty()) return null
        var best: FingerprintEntry? = null
        var bestScore = 0f
        for (entry in catalog) {
            if (entry.peakBins.isEmpty()) continue
            val hits = query.peakBins.count { qb -> entry.peakBins.any { eb -> abs(qb - eb) <= 2 } }
            val score = hits.toFloat() / max(query.peakBins.size, entry.peakBins.size)
            if (score > bestScore) {
                bestScore = score
                best = entry
            }
        }
        return best?.let { it to bestScore }
    }

    fun spectralFlatness(spectrumDbfs: FloatArray): Float {
        if (spectrumDbfs.isEmpty()) return 0f
        var logSum = 0.0
        var linSum = 0.0
        var count = 0
        for (i in 1 until spectrumDbfs.size) {
            val p = 10.0.pow((spectrumDbfs[i] / 10.0)).coerceAtLeast(1e-12)
            logSum += ln(p)
            linSum += p
            count++
        }
        if (count == 0 || linSum <= 0.0) return 0f
        val geo = kotlin.math.exp(logSum / count)
        val arith = linSum / count
        return (geo / arith).toFloat().coerceIn(0f, 1f)
    }
}

package com.harsha.buds.labs.engines

import android.content.Context
import java.io.File
import java.security.MessageDigest
import kotlin.math.sqrt

data class BenchmarkResult(
    val workload: String,
    val elapsedMs: Double,
    val throughputLabel: String,
    val executionProvider: String = "CPU (Kotlin/ART)"
)

data class VadResult(
    val isSpeechLikely: Boolean,
    val energyDbfs: Float,
    val zeroCrossingRate: Float,
    val spectralFlatness: Float,
    val label: String // Strictly classical/heuristic label
)

data class LocalModelEntry(
    val fileName: String,
    val sizeBytes: Long,
    val sha256Short: String,
    val format: String
)

/**
 * Honest on-device AI Lab engine:
 * - Real CPU wall-clock benchmarks (never claiming NPU without confirmed provider)
 * - Classical signal-based VAD & spectral heuristic (no fabricated ML probabilities)
 * - Local model storage manager with SHA-256 integrity hashing
 */
object AiEngine {
    fun modelsDir(context: Context): File =
        File(context.filesDir, "labs_models").apply { mkdirs() }

    fun listModels(context: Context): List<LocalModelEntry> =
        modelsDir(context).listFiles()?.filter { it.isFile }?.map { f ->
            LocalModelEntry(
                fileName = f.name,
                sizeBytes = f.length(),
                sha256Short = sha256File(f).take(16),
                format = f.extension.uppercase().ifBlank { "BIN" }
            )
        }?.sortedBy { it.fileName }.orEmpty()

    fun sha256Bytes(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256File(file: File): String = runCatching {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        md.digest().joinToString("") { "%02x".format(it) }
    }.getOrDefault("error")

    /** Runs a real FP32 dense matrix multiply benchmark on CPU. */
    fun benchmarkMatMul(n: Int = 128): BenchmarkResult {
        val dim = n.coerceIn(32, 256)
        val a = FloatArray(dim * dim) { (it % 17) * 0.01f }
        val b = FloatArray(dim * dim) { (it % 13) * 0.01f }
        val c = FloatArray(dim * dim)
        val start = System.nanoTime()
        for (i in 0 until dim) {
            val rowA = i * dim
            for (k in 0 until dim) {
                val aik = a[rowA + k]
                val rowB = k * dim
                for (j in 0 until dim) {
                    c[rowA + j] += aik * b[rowB + j]
                }
            }
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
        val flops = 2.0 * dim * dim * dim
        val gflops = if (elapsedMs > 0.0) (flops / (elapsedMs / 1000.0)) / 1e9 else 0.0
        // Consume result to prevent dead-code elimination
        val guard = c[0]
        return BenchmarkResult(
            workload = "MatMul ${dim}×${dim} FP32 (chk=${"%.2f".format(guard)})",
            elapsedMs = elapsedMs,
            throughputLabel = "${"%.2f".format(gflops)} GFLOP/s"
        )
    }

    /** Runs a real 1024-point FFT throughput benchmark. */
    fun benchmarkFft(iterations: Int = 200, fftSize: Int = 1024): BenchmarkResult {
        val n = DspEngine.nextPowerOfTwo(fftSize)
        val re = DoubleArray(n) { kotlin.math.sin(2.0 * Math.PI * 10.0 * it / n) }
        val im = DoubleArray(n)
        val start = System.nanoTime()
        repeat(iterations) {
            DspEngine.fftInPlace(re, im, inverse = false)
            DspEngine.fftInPlace(re, im, inverse = true)
        }
        val elapsedMs = (System.nanoTime() - start) / 1_000_000.0
        val perFftMs = elapsedMs / (iterations * 2)
        return BenchmarkResult(
            workload = "FFT/IFFT N=$n (${iterations * 2} runs)",
            elapsedMs = elapsedMs,
            throughputLabel = "${"%.3f".format(perFftMs)} ms/FFT"
        )
    }

    /** Classical Voice Activity Detection + spectral heuristic (NOT a neural classifier). */
    fun analyzeVadAndEvent(samples: FloatArray, sampleRateHz: Int = 44100, thresholdDbfs: Float = -42f): VadResult {
        if (samples.isEmpty()) return VadResult(false, -120f, 0f, 0f, "Silence")
        var sumSq = 0.0
        var zc = 0
        for (i in samples.indices) {
            val s = samples[i]
            sumSq += s * s
            if (i > 0 && ((samples[i - 1] >= 0f && s < 0f) || (samples[i - 1] < 0f && s >= 0f))) zc++
        }
        val rms = sqrt(sumSq / samples.size).toFloat()
        val dbfs = DspEngine.linearToDbfs(rms)
        val zcr = zc.toFloat() / samples.size
        val n = minOf(512, DspEngine.nextPowerOfTwo(samples.size)).coerceAtLeast(64)
        val win = DspEngine.buildWindow(n, WindowFunction.HANN)
        val spec = DspEngine.magnitudeSpectrumDbfs(samples, n, win)
        val sfm = DspEngine.spectralFlatness(spec)

        val speechLikely = dbfs > thresholdDbfs && zcr in 0.02f..0.28f && sfm < 0.55f
        val heuristicLabel = when {
            dbfs < thresholdDbfs -> "Silence / Low noise"
            sfm > 0.65f -> "Broadband noise (heuristic)"
            speechLikely -> "Speech-like energy (heuristic)"
            zcr < 0.03f -> "Low-freq / Hum (heuristic)"
            else -> "Tonal / Music-like (heuristic)"
        }
        return VadResult(speechLikely, dbfs, zcr, sfm, heuristicLabel)
    }
}

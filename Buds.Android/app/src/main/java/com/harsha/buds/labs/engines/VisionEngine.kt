package com.harsha.buds.labs.engines

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

enum class VisionFilter(val label: String) {
    ORIGINAL("Original"),
    GRAYSCALE("Grayscale"),
    OTSU("Otsu Threshold"),
    GAUSSIAN_BLUR("Gaussian Blur"),
    SOBEL("Sobel Edges"),
    CANNY("Canny Edges"),
    ERODE("Erosion"),
    DILATE("Dilation"),
    HSV_SEGMENT("Color Seg"),
    HARRIS("Harris Corners"),
    MOTION_DIFF("Motion Diff")
}

data class VisionStats(
    val meanLuma: Float,
    val sharpnessLaplacian: Float,
    val cornerCount: Int,
    val edgeRatio: Float,
    val histogram: IntArray // 32 bins
)

data class VisionResult(
    val processedArgb: IntArray,
    val corners: List<Pair<Int, Int>>,
    val stats: VisionStats
)

/**
 * Zero-dependency classical computer vision engine running on compact ARGB frames.
 * Designed to avoid unnecessary allocations and run cleanly in unit tests.
 */
object VisionEngine {
    /** Generates a crisp deterministic calibration test pattern (never presented as camera feed). */
    fun generateCalibrationTarget(width: Int, height: Int, shiftPx: Int = 0): IntArray {
        val out = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val xs = (x + shiftPx) % width
                val checker = (((xs / 20) + (y / 20)) and 1) == 0
                val dx = x - width / 2
                val dy = y - height / 2
                val r = sqrt((dx * dx + dy * dy).toFloat())
                val color = when {
                    abs(r - min(width, height) * 0.28f) < 5f -> rgb(208, 249, 103) // lime ring
                    r < min(width, height) * 0.16f -> rgb(60, 140, 210) // blue center disk
                    checker -> rgb(210, 216, 222)
                    else -> rgb(38, 44, 52)
                }
                out[y * width + x] = color
            }
        }
        return out
    }

    fun toGrayscale(argb: IntArray): IntArray = IntArray(argb.size) { i ->
        val c = argb[i]
        val r = (c shr 16) and 0xFF
        val g = (c shr 8) and 0xFF
        val b = c and 0xFF
        ((77 * r + 150 * g + 29 * b) shr 8).coerceIn(0, 255)
    }

    /** Laplacian variance sharpness metric (used by Vision & Gaussian Splatting Capture QA). */
    fun laplacianVariance(gray: IntArray, width: Int, height: Int): Float {
        if (width < 3 || height < 3) return 0f
        var sum = 0.0
        var sumSq = 0.0
        var count = 0
        for (y in 1 until height - 1) {
            val row = y * width
            for (x in 1 until width - 1) {
                val lap = gray[row - width + x] + gray[row + width + x] +
                    gray[row + x - 1] + gray[row + x + 1] - 4 * gray[row + x]
                sum += lap
                sumSq += lap.toDouble() * lap.toDouble()
                count++
            }
        }
        if (count == 0) return 0f
        val mean = sum / count
        return (sumSq / count - mean * mean).coerceAtLeast(0.0).toFloat()
    }

    fun otsuThreshold(gray: IntArray): Int {
        val hist = IntArray(256)
        for (v in gray) hist[v.coerceIn(0, 255)]++
        val total = gray.size
        var sum = 0.0
        for (i in 0..255) sum += i * hist[i]
        var sumB = 0.0; var wB = 0; var maxVar = -1.0; var thresh = 128
        for (t in 0..255) {
            wB += hist[t]
            if (wB == 0) continue
            val wF = total - wB
            if (wF == 0) break
            sumB += t * hist[t]
            val mB = sumB / wB
            val mF = (sum - sumB) / wF
            val varBetween = wB.toDouble() * wF.toDouble() * (mB - mF) * (mB - mF)
            if (varBetween > maxVar) { maxVar = varBetween; thresh = t }
        }
        return thresh
    }

    fun gaussianBlur3x3(gray: IntArray, width: Int, height: Int): IntArray {
        val out = gray.copyOf()
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val v = gray[i - width - 1] + 2 * gray[i - width] + gray[i - width + 1] +
                    2 * gray[i - 1] + 4 * gray[i] + 2 * gray[i + 1] +
                    gray[i + width - 1] + 2 * gray[i + width] + gray[i + width + 1]
                out[i] = (v shr 4).coerceIn(0, 255)
            }
        }
        return out
    }

    fun sobelMagnitude(gray: IntArray, width: Int, height: Int): IntArray {
        val out = IntArray(gray.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val gx = -gray[i - width - 1] + gray[i - width + 1] -
                    2 * gray[i - 1] + 2 * gray[i + 1] -
                    gray[i + width - 1] + gray[i + width + 1]
                val gy = -gray[i - width - 1] - 2 * gray[i - width] - gray[i - width + 1] +
                    gray[i + width - 1] + 2 * gray[i + width] + gray[i + width + 1]
                out[i] = sqrt((gx * gx + gy * gy).toFloat()).toInt().coerceIn(0, 255)
            }
        }
        return out
    }

    fun cannyEdges(gray: IntArray, width: Int, height: Int, lowThresh: Int = 35, highThresh: Int = 85): IntArray {
        val smooth = gaussianBlur3x3(gray, width, height)
        val mag = IntArray(gray.size)
        val dir = IntArray(gray.size) // 0=0deg,1=45,2=90,3=135
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val gx = -smooth[i - width - 1] + smooth[i - width + 1] - 2 * smooth[i - 1] + 2 * smooth[i + 1] - smooth[i + width - 1] + smooth[i + width + 1]
                val gy = -smooth[i - width - 1] - 2 * smooth[i - width] - smooth[i - width + 1] + smooth[i + width - 1] + 2 * smooth[i + width] + smooth[i + width + 1]
                mag[i] = sqrt((gx * gx + gy * gy).toFloat()).toInt().coerceIn(0, 255)
                val angle = (kotlin.math.atan2(gy.toFloat(), gx.toFloat()) * 180f / Math.PI.toFloat() + 180f) % 180f
                dir[i] = when {
                    angle < 22.5f || angle >= 157.5f -> 0
                    angle < 67.5f -> 1
                    angle < 112.5f -> 2
                    else -> 3
                }
            }
        }
        val out = IntArray(gray.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                val m = mag[i]
                val (n1, n2) = when (dir[i]) {
                    0 -> mag[i - 1] to mag[i + 1]
                    1 -> mag[i - width + 1] to mag[i + width - 1]
                    2 -> mag[i - width] to mag[i + width]
                    else -> mag[i - width - 1] to mag[i + width + 1]
                }
                if (m >= n1 && m >= n2) {
                    if (m >= highThresh) out[i] = 255
                    else if (m >= lowThresh && (mag[i - 1] >= highThresh || mag[i + 1] >= highThresh || mag[i - width] >= highThresh || mag[i + width] >= highThresh)) {
                        out[i] = 255
                    }
                }
            }
        }
        return out
    }

    fun morphology(gray: IntArray, width: Int, height: Int, dilate: Boolean): IntArray {
        val out = gray.copyOf()
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                var best = if (dilate) 0 else 255
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val v = gray[(y + dy) * width + (x + dx)]
                        best = if (dilate) max(best, v) else min(best, v)
                    }
                }
                out[y * width + x] = best
            }
        }
        return out
    }

    /** Lightweight Harris corner detector returning top corner pixel coordinates. */
    fun detectHarrisCorners(gray: IntArray, width: Int, height: Int, maxCorners: Int = 60, threshold: Float = 1e6f): List<Pair<Int, Int>> {
        val ix = FloatArray(gray.size)
        val iy = FloatArray(gray.size)
        for (y in 1 until height - 1) {
            for (x in 1 until width - 1) {
                val i = y * width + x
                ix[i] = (gray[i + 1] - gray[i - 1]).toFloat()
                iy[i] = (gray[i + width] - gray[i - width]).toFloat()
            }
        }
        val candidates = mutableListOf<Triple<Int, Int, Float>>()
        val step = 2
        var y = 3
        while (y < height - 3) {
            var x = 3
            while (x < width - 3) {
                var sxx = 0f; var syy = 0f; var sxy = 0f
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        val idx = (y + dy) * width + (x + dx)
                        val gx = ix[idx]; val gy = iy[idx]
                        sxx += gx * gx; syy += gy * gy; sxy += gx * gy
                    }
                }
                val det = sxx * syy - sxy * sxy
                val trace = sxx + syy
                val resp = det - 0.04f * trace * trace
                if (resp > threshold) candidates.add(Triple(x, y, resp))
                x += step
            }
            y += step
        }
        val sorted = candidates.sortedByDescending { it.third }
        val picked = mutableListOf<Pair<Int, Int>>()
        for ((cx, cy, _) in sorted) {
            if (picked.size >= maxCorners) break
            if (picked.none { (px, py) -> abs(px - cx) < 8 && abs(py - cy) < 8 }) {
                picked.add(cx to cy)
            }
        }
        return picked
    }

    fun apply(
        argb: IntArray,
        width: Int,
        height: Int,
        filter: VisionFilter,
        thresholdParam: Int = 85,
        prevGray: IntArray? = null
    ): VisionResult {
        val gray = toGrayscale(argb)
        val hist = IntArray(32)
        var lumaSum = 0L
        for (v in gray) {
            hist[(v shr 3).coerceIn(0, 31)]++
            lumaSum += v
        }
        val sharpness = laplacianVariance(gray, width, height)
        var corners: List<Pair<Int, Int>> = emptyList()
        var edgePixels = 0

        val out = when (filter) {
            VisionFilter.ORIGINAL -> argb.copyOf()
            VisionFilter.GRAYSCALE -> IntArray(gray.size) { rgb(gray[it], gray[it], gray[it]) }
            VisionFilter.OTSU -> {
                val t = otsuThreshold(gray)
                IntArray(gray.size) { val b = if (gray[it] >= t) 255 else 0; rgb(b, b, b) }
            }
            VisionFilter.GAUSSIAN_BLUR -> {
                val blur = gaussianBlur3x3(gray, width, height)
                IntArray(blur.size) { rgb(blur[it], blur[it], blur[it]) }
            }
            VisionFilter.SOBEL -> {
                val sob = sobelMagnitude(gray, width, height)
                IntArray(sob.size) {
                    if (sob[it] > thresholdParam) edgePixels++
                    rgb(sob[it], sob[it], sob[it])
                }
            }
            VisionFilter.CANNY -> {
                val edges = cannyEdges(gray, width, height, (thresholdParam * 0.45f).toInt().coerceAtLeast(15), thresholdParam.coerceAtLeast(35))
                IntArray(edges.size) {
                    val e = edges[it]
                    if (e > 0) { edgePixels++; rgb(208, 249, 103) } else rgb(10, 13, 18)
                }
            }
            VisionFilter.ERODE -> {
                val e = morphology(gray, width, height, dilate = false)
                IntArray(e.size) { rgb(e[it], e[it], e[it]) }
            }
            VisionFilter.DILATE -> {
                val d = morphology(gray, width, height, dilate = true)
                IntArray(d.size) { rgb(d[it], d[it], d[it]) }
            }
            VisionFilter.HSV_SEGMENT -> {
                // Highlight green/lime/cyan saturated regions cleanly
                IntArray(argb.size) { i ->
                    val c = argb[i]
                    val r = (c shr 16) and 0xFF
                    val g = (c shr 8) and 0xFF
                    val b = c and 0xFF
                    val mx = max(r, max(g, b)); val mn = min(r, min(g, b))
                    val sat = if (mx > 0) (mx - mn).toFloat() / mx else 0f
                    if (sat > (thresholdParam / 255f).coerceIn(0.15f, 0.8f)) c else rgb(gray[i] / 3, gray[i] / 3, gray[i] / 3)
                }
            }
            VisionFilter.HARRIS -> {
                corners = detectHarrisCorners(gray, width, height, threshold = (thresholdParam * 12000f).coerceAtLeast(2e5f))
                val copy = argb.copyOf()
                for ((cx, cy) in corners) {
                    for (dy in -2..2) for (dx in -2..2) {
                        val px = cx + dx; val py = cy + dy
                        if (px in 0 until width && py in 0 until height) {
                            copy[py * width + px] = rgb(208, 249, 103)
                        }
                    }
                }
                copy
            }
            VisionFilter.MOTION_DIFF -> {
                val prev = prevGray ?: gray
                IntArray(gray.size) { i ->
                    val d = abs(gray[i] - prev[i])
                    if (d > (thresholdParam / 3).coerceAtLeast(10)) {
                        edgePixels++
                        rgb(255, 107, 107)
                    } else rgb(gray[i] / 3, gray[i] / 3, gray[i] / 3)
                }
            }
        }
        val stats = VisionStats(
            meanLuma = if (gray.isNotEmpty()) lumaSum.toFloat() / gray.size else 0f,
            sharpnessLaplacian = sharpness,
            cornerCount = corners.size,
            edgeRatio = if (gray.isNotEmpty()) edgePixels.toFloat() / gray.size else 0f,
            histogram = hist
        )
        return VisionResult(out, corners, stats)
    }

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}

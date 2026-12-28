package com.harsha.buds.labs.engines

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

data class GaussianSplat(
    val x: Float,
    val y: Float,
    val z: Float,
    val r: Float,
    val g: Float,
    val b: Float,
    val opacity: Float,
    val scale: Float
)

data class SplatScene(
    val name: String,
    val sourceLabel: String,
    val splats: List<GaussianSplat>,
    val declaredVertices: Int,
    val estimatedMemoryKb: Int,
    val isSyntheticDemo: Boolean
)

sealed interface SplatParseResult {
    data class Success(val scene: SplatScene) : SplatParseResult
    data class Error(val message: String) : SplatParseResult
}

/**
 * Real ASCII/Binary-LE `.ply` and Antimatter15 `.splat` parser + memory guard.
 * Clearly distinguishes synthetic demo scenes from user-imported physical reconstructions.
 */
object GaussianSplattingEngine {
    const val MAX_SPLATS = 50_000
    private const val SH_C0 = 0.28209479f

    private fun sigmoid(x: Float): Float = (1.0 / (1.0 + exp(-x.coerceIn(-20f, 20f).toDouble()))).toFloat()

    /** Generates a synthetic torus+spheres Gaussian cloud strictly for viewer testing (SIMULATION). */
    fun generateSyntheticDemoScene(count: Int = 1800, seed: Long = 2026L): SplatScene {
        val rng = SeededRng(seed)
        val splats = ArrayList<GaussianSplat>(count)
        for (i in 0 until count) {
            val u = rng.nextFloat() * Math.PI.toFloat() * 2f
            val v = rng.nextFloat() * Math.PI.toFloat() * 2f
            val major = 1.1f
            val minor = 0.36f + rng.nextFloat() * 0.08f
            val x = (major + minor * cos(v)) * cos(u)
            val y = minor * sin(v)
            val z = (major + minor * cos(v)) * sin(u)
            val t = (cos(u) * 0.5f + 0.5f)
            val r = 0.25f + 0.56f * t
            val g = 0.72f + 0.25f * (sin(v) * 0.5f + 0.5f)
            val b = 0.85f - 0.45f * t
            splats.add(GaussianSplat(x, y, z, r, g, b, opacity = 0.88f, scale = 0.07f))
        }
        return SplatScene(
            name = "Synthetic Torus Cloud",
            sourceLabel = "SIMULATION (Built-in test scene)",
            splats = splats,
            declaredVertices = count,
            estimatedMemoryKb = (count * 32) / 1024,
            isSyntheticDemo = true
        )
    }

    /** Parses a `.ply` byte array (supports `ascii` and `binary_little_endian 1.0`). */
    fun parsePly(bytes: ByteArray, name: String = "Imported PLY", maxSplats: Int = MAX_SPLATS): SplatParseResult {
        if (bytes.size < 20) return SplatParseResult.Error("File is too small to be a valid PLY.")
        val headerEndMarker = "end_header\n".toByteArray(Charsets.US_ASCII)
        val crlfMarker = "end_header\r\n".toByteArray(Charsets.US_ASCII)
        var headerEnd = indexOf(bytes, headerEndMarker)
        var markerLen = headerEndMarker.size
        if (headerEnd < 0) {
            headerEnd = indexOf(bytes, crlfMarker)
            markerLen = crlfMarker.size
        }
        if (headerEnd < 0) return SplatParseResult.Error("Missing PLY `end_header` marker.")

        val headerText = String(bytes, 0, headerEnd, Charsets.US_ASCII)
        val lines = headerText.lines().map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.firstOrNull() != "ply") return SplatParseResult.Error("Invalid PLY magic header.")

        var format = ""
        var vertexCount = 0
        var inVertex = false
        val props = mutableListOf<Pair<String, String>>() // (name, type)

        for (line in lines) {
            val parts = line.split(Regex("\\s+"))
            when (parts[0]) {
                "format" -> format = parts.getOrNull(1).orEmpty()
                "element" -> {
                    inVertex = parts.getOrNull(1) == "vertex"
                    if (inVertex) vertexCount = parts.getOrNull(2)?.toIntOrNull() ?: 0
                }
                "property" -> if (inVertex && parts.size >= 3) {
                    props.add(parts[2] to parts[1])
                }
            }
        }
        if (vertexCount <= 0) return SplatParseResult.Error("PLY declares zero vertices.")
        if (props.none { it.first == "x" } || props.none { it.first == "y" } || props.none { it.first == "z" }) {
            return SplatParseResult.Error("PLY is missing required x/y/z vertex properties.")
        }
        val bodyOffset = headerEnd + markerLen
        val stride = maxOf(1, (vertexCount + maxSplats - 1) / maxSplats)
        val parsed = ArrayList<GaussianSplat>(minOf(vertexCount, maxSplats))

        val idxX = props.indexOfFirst { it.first == "x" }
        val idxY = props.indexOfFirst { it.first == "y" }
        val idxZ = props.indexOfFirst { it.first == "z" }
        val idxR = props.indexOfFirst { it.first == "f_dc_0" || it.first == "red" }
        val idxG = props.indexOfFirst { it.first == "f_dc_1" || it.first == "green" }
        val idxB = props.indexOfFirst { it.first == "f_dc_2" || it.first == "blue" }
        val idxOp = props.indexOfFirst { it.first == "opacity" }
        val idxScale = props.indexOfFirst { it.first == "scale_0" }
        val isShColor = props.getOrNull(idxR)?.first == "f_dc_0"

        when (format) {
            "ascii" -> {
                val body = String(bytes, bodyOffset, bytes.size - bodyOffset, Charsets.US_ASCII)
                val rows = body.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.iterator()
                var v = 0
                while (v < vertexCount && rows.hasNext()) {
                    val row = rows.next()
                    if (v % stride == 0 && parsed.size < maxSplats) {
                        val tok = row.split(Regex("\\s+"))
                        if (tok.size > maxOf(idxX, idxY, idxZ)) {
                            val x = tok[idxX].toFloatOrNull() ?: 0f
                            val y = tok[idxY].toFloatOrNull() ?: 0f
                            val z = tok[idxZ].toFloatOrNull() ?: 0f
                            if (x.isFinite() && y.isFinite() && z.isFinite()) {
                                val r = decodeColor(tok.getOrNull(idxR)?.toFloatOrNull(), isShColor)
                                val g = decodeColor(tok.getOrNull(idxG)?.toFloatOrNull(), isShColor)
                                val b = decodeColor(tok.getOrNull(idxB)?.toFloatOrNull(), isShColor)
                                val op = tok.getOrNull(idxOp)?.toFloatOrNull()?.let { sigmoid(it) } ?: 0.9f
                                val sc = tok.getOrNull(idxScale)?.toFloatOrNull()?.let { exp(it.coerceIn(-6f, 1f).toDouble()).toFloat() } ?: 0.05f
                                parsed.add(GaussianSplat(x, y, z, r, g, b, op, sc))
                            }
                        }
                    }
                    v++
                }
            }
            "binary_little_endian" -> {
                val propOffsets = IntArray(props.size)
                var recordSize = 0
                for (i in props.indices) {
                    propOffsets[i] = recordSize
                    recordSize += byteSize(props[i].second)
                }
                if (recordSize <= 0) return SplatParseResult.Error("Unsupported PLY binary property types.")
                val availableVertices = (bytes.size - bodyOffset) / recordSize
                val safeCount = minOf(vertexCount, availableVertices)
                val buf = ByteBuffer.wrap(bytes, bodyOffset, safeCount * recordSize).order(ByteOrder.LITTLE_ENDIAN)

                fun readVal(base: Int, pIdx: Int): Float? {
                    if (pIdx < 0) return null
                    val off = base + propOffsets[pIdx]
                    return when (props[pIdx].second) {
                        "float", "float32" -> buf.getFloat(off)
                        "double", "float64" -> buf.getDouble(off).toFloat()
                        "uchar", "uint8" -> (buf.get(off).toInt() and 0xFF).toFloat()
                        "int", "int32" -> buf.getInt(off).toFloat()
                        else -> 0f
                    }
                }
                var v = 0
                while (v < safeCount && parsed.size < maxSplats) {
                    val base = v * recordSize
                    val x = readVal(base, idxX) ?: 0f
                    val y = readVal(base, idxY) ?: 0f
                    val z = readVal(base, idxZ) ?: 0f
                    if (x.isFinite() && y.isFinite() && z.isFinite()) {
                        val r = decodeColor(readVal(base, idxR), isShColor)
                        val g = decodeColor(readVal(base, idxG), isShColor)
                        val b = decodeColor(readVal(base, idxB), isShColor)
                        val op = readVal(base, idxOp)?.let { sigmoid(it) } ?: 0.9f
                        val sc = readVal(base, idxScale)?.let { exp(it.coerceIn(-6f, 1f).toDouble()).toFloat() } ?: 0.05f
                        parsed.add(GaussianSplat(x, y, z, r, g, b, op, sc))
                    }
                    v += stride
                }
            }
            else -> return SplatParseResult.Error("Unsupported PLY format: '$format' (supported: ascii, binary_little_endian).")
        }

        if (parsed.isEmpty()) return SplatParseResult.Error("No finite vertices could be decoded from PLY.")
        return SplatParseResult.Success(
            SplatScene(
                name = name,
                sourceLabel = "Local PLY ($format)",
                splats = parsed,
                declaredVertices = vertexCount,
                estimatedMemoryKb = (parsed.size * 32) / 1024,
                isSyntheticDemo = false
            )
        )
    }

    /** Parses Antimatter15 compact 32-byte `.splat` format. */
    fun parseSplatBinary(bytes: ByteArray, name: String = "Imported .splat", maxSplats: Int = MAX_SPLATS): SplatParseResult {
        if (bytes.size < 32 || bytes.size % 32 != 0) {
            return SplatParseResult.Error("Invalid .splat byte length (must be a non-zero multiple of 32 bytes).")
        }
        val total = bytes.size / 32
        val stride = maxOf(1, (total + maxSplats - 1) / maxSplats)
        val buf = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = ArrayList<GaussianSplat>(minOf(total, maxSplats))
        var i = 0
        while (i < total && out.size < maxSplats) {
            val base = i * 32
            val x = buf.getFloat(base)
            val y = buf.getFloat(base + 4)
            val z = buf.getFloat(base + 8)
            val s0 = buf.getFloat(base + 12)
            val r = (buf.get(base + 24).toInt() and 0xFF) / 255f
            val g = (buf.get(base + 25).toInt() and 0xFF) / 255f
            val b = (buf.get(base + 26).toInt() and 0xFF) / 255f
            val a = (buf.get(base + 27).toInt() and 0xFF) / 255f
            if (x.isFinite() && y.isFinite() && z.isFinite()) {
                out.add(GaussianSplat(x, y, z, r, g, b, a, s0.coerceIn(0.01f, 0.25f)))
            }
            i += stride
        }
        return if (out.isEmpty()) SplatParseResult.Error("No valid splats decoded.")
        else SplatParseResult.Success(SplatScene(name, "Local .splat", out, total, (out.size * 32) / 1024, false))
    }

    private fun decodeColor(raw: Float?, isSh: Boolean): Float {
        if (raw == null || !raw.isFinite()) return 0.7f
        return if (isSh) (0.5f + SH_C0 * raw).coerceIn(0f, 1f)
        else (if (raw > 1.01f) raw / 255f else raw).coerceIn(0f, 1f)
    }

    private fun byteSize(type: String): Int = when (type) {
        "float", "float32", "int", "int32", "uint", "uint32" -> 4
        "double", "float64" -> 8
        "short", "int16", "ushort", "uint16" -> 2
        "char", "int8", "uchar", "uint8" -> 1
        else -> 0
    }

    private fun indexOf(haystack: ByteArray, needle: ByteArray): Int {
        outer@ for (i in 0..haystack.size - needle.size) {
            for (j in needle.indices) {
                if (haystack[i + j] != needle[j]) continue@outer
            }
            return i
        }
        return -1
    }
}

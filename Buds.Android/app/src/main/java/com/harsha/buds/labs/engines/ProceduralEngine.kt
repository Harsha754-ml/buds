package com.harsha.buds.labs.engines

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

enum class NoiseAlgorithm(val label: String) {
    VALUE("Value"),
    PERLIN("Perlin"),
    SIMPLEX("Simplex"),
    FBM("fBm"),
    DOMAIN_WARP("Domain Warp"),
    WORLEY("Worley"),
    TERRAIN("Terrain + Erosion")
}

enum class GeometryMode(val label: String) {
    MANDELBROT("Mandelbrot"),
    JULIA("Julia"),
    VORONOI("Voronoi"),
    L_SYSTEM("L-System")
}

enum class SimMode(val label: String) {
    GAME_OF_LIFE("Game of Life"),
    REACTION_DIFFUSION("Reaction-Diffusion"),
    BOIDS("Boids"),
    PARTICLES("Particles"),
    FLUID_2D("2D Fluid")
}

/** Deterministic 64-bit SplitMix64 PRNG for reproducible scientific generation. */
class SeededRng(seed: Long) {
    private var state = seed

    fun nextLong(): Long {
        state += -0x61c8864680b583ebL
        var z = state
        z = (z xor (z ushr 30)) * -0x40a7b892e31b1a47L
        z = (z xor (z ushr 27)) * -0x6b2fb644ecceee15L
        return z xor (z ushr 31)
    }

    fun nextFloat(): Float = ((nextLong() ushr 40).toDouble() / (1L shl 24)).toFloat()
    fun nextDouble(): Double = (nextLong() ushr 11).toDouble() / (1L shl 53)
}

data class Boid(var x: Float, var y: Float, var vx: Float, var vy: Float)
data class Particle(var x: Float, var y: Float, var vx: Float, var vy: Float)
data class LSegment(val x0: Float, val y0: Float, val x1: Float, val y1: Float)

object ProceduralEngine {
    private fun hash2(ix: Int, iy: Int, seed: Int): Int {
        var h = ix * 374761393 + iy * 668265263 + seed * 1442695041
        h = (h xor (h ushr 13)) * 1274126177
        return h xor (h ushr 16)
    }

    private fun hash01(ix: Int, iy: Int, seed: Int): Float =
        (hash2(ix, iy, seed) and 0x7FFFFFFF) / 2147483647f

    private fun fade(t: Float): Float = t * t * t * (t * (t * 6f - 15f) + 10f)
    private fun lerp(a: Float, b: Float, t: Float): Float = a + (b - a) * t

    fun valueNoise2D(x: Float, y: Float, seed: Int): Float {
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = fade(x - ix); val fy = fade(y - iy)
        val v00 = hash01(ix, iy, seed)
        val v10 = hash01(ix + 1, iy, seed)
        val v01 = hash01(ix, iy + 1, seed)
        val v11 = hash01(ix + 1, iy + 1, seed)
        return lerp(lerp(v00, v10, fx), lerp(v01, v11, fx), fy)
    }

    private fun gradDot(ix: Int, iy: Int, dx: Float, dy: Float, seed: Int): Float {
        val h = hash2(ix, iy, seed) and 7
        val gx = when (h) { 0, 1, 7 -> 1f; 3, 4, 5 -> -1f; else -> 0f }
        val gy = when (h) { 1, 2, 3 -> 1f; 5, 6, 7 -> -1f; else -> 0f }
        return gx * dx + gy * dy
    }

    fun perlin2D(x: Float, y: Float, seed: Int): Float {
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        val fx = x - ix; val fy = y - iy
        val u = fade(fx); val v = fade(fy)
        val n00 = gradDot(ix, iy, fx, fy, seed)
        val n10 = gradDot(ix + 1, iy, fx - 1f, fy, seed)
        val n01 = gradDot(ix, iy + 1, fx, fy - 1f, seed)
        val n11 = gradDot(ix + 1, iy + 1, fx - 1f, fy - 1f, seed)
        return (lerp(lerp(n00, n10, u), lerp(n01, n11, u), v) * 0.5f + 0.5f).coerceIn(0f, 1f)
    }

    /** 2D Simplex noise normalized to [0, 1]. */
    fun simplex2D(x: Float, y: Float, seed: Int): Float {
        val f2 = 0.3660254f // (sqrt(3)-1)/2
        val g2 = 0.21132487f // (3-sqrt(3))/6
        val s = (x + y) * f2
        val i = floor(x + s).toInt()
        val j = floor(y + s).toInt()
        val t = (i + j) * g2
        val x0 = x - (i - t)
        val y0 = y - (j - t)
        val i1 = if (x0 > y0) 1 else 0
        val j1 = if (x0 > y0) 0 else 1
        val x1 = x0 - i1 + g2
        val y1 = y0 - j1 + g2
        val x2 = x0 - 1f + 2f * g2
        val y2 = y0 - 1f + 2f * g2

        fun corner(cx: Int, cy: Int, dx: Float, dy: Float): Float {
            val tt = 0.5f - dx * dx - dy * dy
            if (tt < 0f) return 0f
            val t2 = tt * tt
            return t2 * t2 * gradDot(cx, cy, dx, dy, seed)
        }
        val n = corner(i, j, x0, y0) + corner(i + i1, j + j1, x1, y1) + corner(i + 1, j + 1, x2, y2)
        return (n * 35f * 0.5f + 0.5f).coerceIn(0f, 1f)
    }

    fun worley2D(x: Float, y: Float, seed: Int): Float {
        val ix = floor(x).toInt(); val iy = floor(y).toInt()
        var minDist = 10f
        for (dy in -1..1) {
            for (dx in -1..1) {
                val px = ix + dx + hash01(ix + dx, iy + dy, seed)
                val py = iy + dy + hash01(ix + dx, iy + dy, seed + 7919)
                val d = sqrt((px - x) * (px - x) + (py - y) * (py - y))
                if (d < minDist) minDist = d
            }
        }
        return minDist.coerceIn(0f, 1f)
    }

    fun fbm2D(x: Float, y: Float, seed: Int, octaves: Int = 4, persistence: Float = 0.5f, lacunarity: Float = 2f): Float {
        var amp = 1f; var freq = 1f; var sum = 0f; var norm = 0f
        for (o in 0 until octaves.coerceIn(1, 8)) {
            sum += amp * perlin2D(x * freq, y * freq, seed + o * 31)
            norm += amp
            amp *= persistence
            freq *= lacunarity
        }
        return (sum / max(1e-5f, norm)).coerceIn(0f, 1f)
    }

    fun generateField(
        algorithm: NoiseAlgorithm,
        size: Int,
        seed: Int,
        scale: Float,
        octaves: Int = 4,
        erosionDrops: Int = 400
    ): FloatArray {
        val field = FloatArray(size * size)
        val sc = scale.coerceIn(1f, 20f)
        for (y in 0 until size) {
            for (x in 0 until size) {
                val nx = (x.toFloat() / size) * sc
                val ny = (y.toFloat() / size) * sc
                val v = when (algorithm) {
                    NoiseAlgorithm.VALUE -> valueNoise2D(nx, ny, seed)
                    NoiseAlgorithm.PERLIN -> perlin2D(nx, ny, seed)
                    NoiseAlgorithm.SIMPLEX -> simplex2D(nx, ny, seed)
                    NoiseAlgorithm.FBM, NoiseAlgorithm.TERRAIN -> fbm2D(nx, ny, seed, octaves)
                    NoiseAlgorithm.DOMAIN_WARP -> {
                        val wx = fbm2D(nx, ny, seed, 3)
                        val wy = fbm2D(nx + 5.2f, ny + 1.3f, seed + 17, 3)
                        fbm2D(nx + 2.2f * wx, ny + 2.2f * wy, seed + 99, octaves)
                    }
                    NoiseAlgorithm.WORLEY -> worley2D(nx, ny, seed)
                }
                field[y * size + x] = v
            }
        }
        if (algorithm == NoiseAlgorithm.TERRAIN && erosionDrops > 0) {
            applyHydraulicErosion(field, size, seed.toLong(), erosionDrops)
        }
        return field
    }

    /** Simplified particle-based droplet hydraulic erosion. */
    private fun applyHydraulicErosion(map: FloatArray, size: Int, seed: Long, droplets: Int) {
        val rng = SeededRng(seed)
        val maxSteps = 28
        for (d in 0 until droplets.coerceIn(0, 2000)) {
            var px = rng.nextFloat() * (size - 2) + 1f
            var py = rng.nextFloat() * (size - 2) + 1f
            var dirX = 0f; var dirY = 0f
            var speed = 1f; var water = 1f; var sediment = 0f
            for (step in 0 until maxSteps) {
                val ix = px.toInt().coerceIn(1, size - 2)
                val iy = py.toInt().coerceIn(1, size - 2)
                val idx = iy * size + ix
                val gx = map[idx + 1] - map[idx - 1]
                val gy = map[idx + size] - map[idx - size]
                dirX = dirX * 0.4f - gx * 0.6f
                dirY = dirY * 0.4f - gy * 0.6f
                val len = sqrt(dirX * dirX + dirY * dirY)
                if (len < 1e-4f) break
                dirX /= len; dirY /= len
                val nx = (px + dirX).coerceIn(1f, size - 2.01f)
                val ny = (py + dirY).coerceIn(1f, size - 2.01f)
                val nIdx = ny.toInt() * size + nx.toInt()
                val dh = map[nIdx] - map[idx]
                val cap = max(-dh, 0.01f) * speed * water * 4f
                if (sediment > cap || dh > 0f) {
                    val dep = if (dh > 0f) min(dh, sediment) else (sediment - cap) * 0.25f
                    sediment -= dep
                    map[idx] = (map[idx] + dep).coerceIn(0f, 1f)
                } else {
                    val erode = min((cap - sediment) * 0.25f, -dh.coerceAtMost(0f) + 0.01f)
                    sediment += erode
                    map[idx] = (map[idx] - erode).coerceIn(0f, 1f)
                }
                speed = sqrt(max(0.05f, speed * speed + dh))
                water *= 0.96f
                px = nx; py = ny
            }
        }
    }

    /** Generates Mandelbrot or Julia normalized iteration counts [0, 1]. */
    fun generateFractal(
        isJulia: Boolean,
        size: Int,
        maxIter: Int,
        zoom: Float = 1f,
        juliaRe: Double = -0.7,
        juliaIm: Double = 0.27015
    ): FloatArray {
        val out = FloatArray(size * size)
        val span = 3.0 / zoom.coerceIn(0.5f, 50f)
        val cxOff = if (isJulia) 0.0 else -0.5
        for (py in 0 until size) {
            val y0 = (py.toDouble() / size - 0.5) * span
            for (px in 0 until size) {
                val x0 = (px.toDouble() / size - 0.5) * span + cxOff
                var zr = if (isJulia) x0 else 0.0
                var zi = if (isJulia) y0 else 0.0
                val cr = if (isJulia) juliaRe else x0
                val ci = if (isJulia) juliaIm else y0
                var iter = 0
                while (zr * zr + zi * zi <= 4.0 && iter < maxIter) {
                    val tmp = zr * zr - zi * zi + cr
                    zi = 2.0 * zr * zi + ci
                    zr = tmp
                    iter++
                }
                out[py * size + px] = iter.toFloat() / maxIter
            }
        }
        return out
    }

    /** Generates nearest-site Voronoi cell ID field normalized to [0, 1]. */
    fun generateVoronoi(size: Int, sites: Int, seed: Long): FloatArray {
        val rng = SeededRng(seed)
        val count = sites.coerceIn(4, 64)
        val sx = FloatArray(count) { rng.nextFloat() * size }
        val sy = FloatArray(count) { rng.nextFloat() * size }
        val out = FloatArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                var bestIdx = 0
                var bestDist = Float.MAX_VALUE
                for (i in 0 until count) {
                    val dx = x - sx[i]; val dy = y - sy[i]
                    val d = dx * dx + dy * dy
                    if (d < bestDist) { bestDist = d; bestIdx = i }
                }
                out[y * size + x] = bestIdx.toFloat() / count
            }
        }
        return out
    }

    /** Expands a plant L-System string and interprets turtle drawing segments. */
    fun generateLSystem(iterations: Int = 3, angleDeg: Float = 24f): List<LSegment> {
        var str = "F"
        repeat(iterations.coerceIn(1, 4)) {
            val sb = StringBuilder()
            for (c in str) {
                if (c == 'F') sb.append("FF+[+F-F-F]-[-F+F+F]") else sb.append(c)
            }
            str = sb.toString()
        }
        val stack = ArrayDeque<Triple<Float, Float, Float>>()
        var x = 0f; var y = 0f; var angle = -90f
        val step = 1f / (iterations.coerceIn(1, 4) * iterations.coerceIn(1, 4) + 1f)
        val segs = mutableListOf<LSegment>()
        for (c in str) {
            when (c) {
                'F' -> {
                    val rad = angle * (PI / 180.0).toFloat()
                    val nx = x + cos(rad) * step
                    val ny = y + sin(rad) * step
                    segs.add(LSegment(x, y, nx, ny))
                    x = nx; y = ny
                }
                '+' -> angle += angleDeg
                '-' -> angle -= angleDeg
                '[' -> stack.addLast(Triple(x, y, angle))
                ']' -> stack.removeLastOrNull()?.let { (sx, sy, sa) -> x = sx; y = sy; angle = sa }
            }
        }
        return segs
    }

    /** One Conway's Game of Life generation on a toroidal grid. */
    fun stepGameOfLife(grid: BooleanArray, size: Int): BooleanArray {
        val next = BooleanArray(size * size)
        for (y in 0 until size) {
            for (x in 0 until size) {
                var n = 0
                for (dy in -1..1) {
                    for (dx in -1..1) {
                        if (dx == 0 && dy == 0) continue
                        val nx = (x + dx + size) % size
                        val ny = (y + dy + size) % size
                        if (grid[ny * size + nx]) n++
                    }
                }
                val alive = grid[y * size + x]
                next[y * size + x] = (alive && (n == 2 || n == 3)) || (!alive && n == 3)
            }
        }
        return next
    }

    /** One Gray-Scott reaction-diffusion step (simplified explicit Euler PDE). */
    fun stepReactionDiffusion(
        u: FloatArray, v: FloatArray,
        uNext: FloatArray, vNext: FloatArray,
        size: Int,
        feed: Float = 0.055f,
        kill: Float = 0.062f,
        du: Float = 1.0f,
        dv: Float = 0.5f,
        dt: Float = 1.0f
    ) {
        for (y in 0 until size) {
            val ym = (y - 1 + size) % size
            val yp = (y + 1) % size
            for (x in 0 until size) {
                val xm = (x - 1 + size) % size
                val xp = (x + 1) % size
                val i = y * size + x
                val uc = u[i]; val vc = v[i]
                val lapU = u[y * size + xm] + u[y * size + xp] + u[ym * size + x] + u[yp * size + x] - 4f * uc
                val lapV = v[y * size + xm] + v[y * size + xp] + v[ym * size + x] + v[yp * size + x] - 4f * vc
                val uvv = uc * vc * vc
                uNext[i] = (uc + (du * lapU - uvv + feed * (1f - uc)) * dt).coerceIn(0f, 1f)
                vNext[i] = (vc + (dv * lapV + uvv - (feed + kill) * vc) * dt).coerceIn(0f, 1f)
            }
        }
    }

    fun stepBoids(boids: MutableList<Boid>, speedLimit: Float = 0.018f, attractX: Float? = null, attractY: Float? = null) {
        val n = boids.size
        for (i in 0 until n) {
            val b = boids[i]
            var sepX = 0f; var sepY = 0f
            var aliX = 0f; var aliY = 0f
            var cohX = 0f; var cohY = 0f
            var neighbors = 0
            for (j in 0 until n) {
                if (i == j) continue
                val o = boids[j]
                val dx = o.x - b.x; val dy = o.y - b.y
                val dSq = dx * dx + dy * dy
                if (dSq < 0.025f && dSq > 1e-6f) {
                    neighbors++
                    aliX += o.vx; aliY += o.vy
                    cohX += o.x; cohY += o.y
                    if (dSq < 0.0025f) {
                        sepX -= dx / dSq
                        sepY -= dy / dSq
                    }
                }
            }
            if (neighbors > 0) {
                aliX /= neighbors; aliY /= neighbors
                cohX = cohX / neighbors - b.x
                cohY = cohY / neighbors - b.y
                b.vx += sepX * 0.00018f + (aliX - b.vx) * 0.04f + cohX * 0.01f
                b.vy += sepY * 0.00018f + (aliY - b.vy) * 0.04f + cohY * 0.01f
            }
            if (attractX != null && attractY != null) {
                b.vx += (attractX - b.x) * 0.0025f
                b.vy += (attractY - b.y) * 0.0025f
            }
            val sp = sqrt(b.vx * b.vx + b.vy * b.vy)
            if (sp > speedLimit) {
                b.vx = b.vx / sp * speedLimit
                b.vy = b.vy / sp * speedLimit
            }
            b.x = (b.x + b.vx + 1f) % 1f
            b.y = (b.y + b.vy + 1f) % 1f
        }
    }

    /** Simplified 2D dye advection + diffusion step for interactive fluid demo. */
    fun stepFluidDye(
        dye: FloatArray, nextDye: FloatArray,
        vx: FloatArray, vy: FloatArray,
        size: Int, viscosity: Float = 0.08f
    ) {
        val diff = viscosity.coerceIn(0.01f, 0.22f)
        for (y in 0 until size) {
            val ym = max(0, y - 1); val yp = min(size - 1, y + 1)
            for (x in 0 until size) {
                val xm = max(0, x - 1); val xp = min(size - 1, x + 1)
                val i = y * size + x
                val sx = (x - vx[i]).coerceIn(0f, (size - 1).toFloat())
                val sy = (y - vy[i]).coerceIn(0f, (size - 1).toFloat())
                val adv = dye[sy.toInt() * size + sx.toInt()]
                val avg = (dye[y * size + xm] + dye[y * size + xp] + dye[ym * size + x] + dye[yp * size + x]) * 0.25f
                nextDye[i] = ((adv * (1f - diff) + avg * diff) * 0.992f).coerceIn(0f, 1f)
            }
        }
    }

    /** Generates deterministic ARGB bitmap pixels for a scalar field [0, 1]. */
    fun colorizeField(field: FloatArray, size: Int, terrainPalette: Boolean): IntArray {
        val pixels = IntArray(size * size)
        for (i in field.indices) {
            val v = field[i].coerceIn(0f, 1f)
            val color = if (terrainPalette) {
                when {
                    v < 0.34f -> rgb((12 + v * 60).toInt(), (32 + v * 120).toInt(), (85 + v * 210).toInt())
                    v < 0.42f -> rgb(194, 178, 128) // sand
                    v < 0.68f -> rgb((34 + v * 70).toInt(), (110 + v * 75).toInt(), (45 + v * 30).toInt())
                    v < 0.84f -> rgb((110 + v * 60).toInt(), (108 + v * 50).toInt(), (102 + v * 45).toInt())
                    else -> rgb(232, 238, 240) // snow
                }
            } else {
                val r = (v * 208).toInt().coerceIn(0, 255)
                val g = (v * 249).toInt().coerceIn(0, 255)
                val b = (40 + (1f - abs(v - 0.5f) * 2f) * 140).toInt().coerceIn(0, 255)
                rgb(r, g, b)
            }
            pixels[i] = color
        }
        return pixels
    }

    private fun rgb(r: Int, g: Int, b: Int): Int =
        (0xFF shl 24) or ((r and 0xFF) shl 16) or ((g and 0xFF) shl 8) or (b and 0xFF)
}

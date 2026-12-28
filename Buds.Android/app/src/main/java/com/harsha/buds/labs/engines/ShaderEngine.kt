package com.harsha.buds.labs.engines

import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicBoolean
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

data class ShaderPreset(
    val id: String,
    val title: String,
    val category: String,
    val fragmentSource: String
)

object ShaderLibrary {
    const val VERTEX_SHADER = """
        attribute vec2 aPos;
        varying vec2 vUv;
        void main() {
            vUv = aPos * 0.5 + 0.5;
            gl_Position = vec4(aPos, 0.0, 1.0);
        }
    """

    val PRESETS: List<ShaderPreset> = listOf(
        ShaderPreset(
            id = "sdf_raymarch",
            title = "SDF Raymarch Sphere",
            category = "Mathematical",
            fragmentSource = """
                precision mediump float;
                uniform float uTime;
                uniform vec2 uResolution;
                uniform vec2 uTouch;
                uniform vec2 uTilt;
                uniform float uAudioAmp;
                uniform float uParamA;
                uniform float uParamB;

                float sdTorus(vec3 p, vec2 t) {
                    vec2 q = vec2(length(p.xz) - t.x, p.y);
                    return length(q) - t.y;
                }
                float map(vec3 p) {
                    float c = cos(uTime * 0.5 + uTouch.x * 3.14);
                    float s = sin(uTime * 0.5 + uTouch.x * 3.14);
                    p.xz = mat2(c, -s, s, c) * p.xz;
                    float ct = cos(uTilt.y * 0.8 + uTouch.y * 2.0);
                    float st = sin(uTilt.y * 0.8 + uTouch.y * 2.0);
                    p.yz = mat2(ct, -st, st, ct) * p.yz;
                    float pulse = 0.08 * sin(p.x * 6.0 + uTime * 2.0) * (uParamA + uAudioAmp);
                    return sdTorus(p, vec2(0.85, 0.28 + 0.1 * uParamB)) + pulse;
                }
                vec3 calcNormal(vec3 p) {
                    vec2 e = vec2(0.005, 0.0);
                    return normalize(vec3(
                        map(p + e.xyy) - map(p - e.xyy),
                        map(p + e.yxy) - map(p - e.yxy),
                        map(p + e.yyx) - map(p - e.yyx)
                    ));
                }
                void main() {
                    vec2 uv = (gl_FragCoord.xy - 0.5 * uResolution) / min(uResolution.x, uResolution.y);
                    vec3 ro = vec3(0.0, 0.0, 2.7);
                    vec3 rd = normalize(vec3(uv, -1.4));
                    float t = 0.0;
                    for (int i = 0; i < 48; i++) {
                        float d = map(ro + rd * t);
                        if (d < 0.004 || t > 8.0) break;
                        t += d;
                    }
                    vec3 col = vec3(0.04, 0.05, 0.07);
                    if (t < 8.0) {
                        vec3 p = ro + rd * t;
                        vec3 n = calcNormal(p);
                        float diff = max(dot(n, normalize(vec3(0.6, 0.8, 0.5))), 0.0);
                        float rim = pow(1.0 - max(dot(n, -rd), 0.0), 3.0);
                        col = vec3(0.14, 0.22, 0.09) + diff * vec3(0.81, 0.97, 0.40) + rim * vec3(0.49, 0.88, 0.71);
                    }
                    gl_FragColor = vec4(col, 1.0);
                }
            """.trimIndent()
        ),
        ShaderPreset(
            id = "domain_warp",
            title = "Domain-Warped fBm",
            category = "Mathematical",
            fragmentSource = """
                precision mediump float;
                uniform float uTime;
                uniform vec2 uResolution;
                uniform vec2 uTouch;
                uniform float uAudioAmp;
                uniform float uParamA;
                uniform float uParamB;

                float hash(vec2 p) { return fract(sin(dot(p, vec2(127.1, 311.7))) * 43758.5453123); }
                float noise(vec2 p) {
                    vec2 i = floor(p); vec2 f = fract(p);
                    f = f * f * (3.0 - 2.0 * f);
                    return mix(mix(hash(i), hash(i + vec2(1.0, 0.0)), f.x),
                               mix(hash(i + vec2(0.0, 1.0)), hash(i + vec2(1.0, 1.0)), f.x), f.y);
                }
                float fbm(vec2 p) {
                    float v = 0.0; float a = 0.5;
                    for (int i = 0; i < 4; i++) { v += a * noise(p); p *= 2.05; a *= 0.5; }
                    return v;
                }
                void main() {
                    vec2 uv = gl_FragCoord.xy / max(uResolution.y, 1.0);
                    float t = uTime * (0.15 + uParamB * 0.4);
                    vec2 q = vec2(fbm(uv * 2.5 + uTouch), fbm(uv * 2.5 + vec2(5.2, 1.3)));
                    float f = fbm(uv * (2.0 + uParamA * 3.0) + 2.5 * q + vec2(t, -t * 0.6));
                    vec3 col = mix(vec3(0.05, 0.08, 0.12), vec3(0.49, 0.88, 0.71), f);
                    col = mix(col, vec3(0.81, 0.97, 0.40), smoothstep(0.55, 0.9, f + uAudioAmp * 0.4));
                    gl_FragColor = vec4(col, 1.0);
                }
            """.trimIndent()
        ),
        ShaderPreset(
            id = "audio_rings",
            title = "Audio-Reactive Harmonic Field",
            category = "Audio Reactive",
            fragmentSource = """
                precision mediump float;
                uniform float uTime;
                uniform vec2 uResolution;
                uniform vec2 uTouch;
                uniform float uAudioAmp;
                uniform float uParamA;
                uniform float uParamB;

                void main() {
                    vec2 uv = (gl_FragCoord.xy - 0.5 * uResolution) / min(uResolution.x, uResolution.y);
                    vec2 center = (uTouch - 0.5) * 0.6;
                    float d = length(uv - center);
                    float freq = 10.0 + uParamA * 30.0;
                    float wave = sin(d * freq - uTime * (2.0 + uParamB * 4.0));
                    float ring = exp(-d * 2.2) * (0.5 + 0.5 * wave) * (0.5 + uAudioAmp * 2.0);
                    vec3 col = vec3(0.03, 0.05, 0.07) + ring * vec3(0.81, 0.97, 0.40);
                    col += smoothstep(0.02, 0.0, abs(d - (0.35 + uAudioAmp * 0.35))) * vec3(0.49, 0.88, 0.71);
                    gl_FragColor = vec4(col, 1.0);
                }
            """.trimIndent()
        ),
        ShaderPreset(
            id = "julia_gpu",
            title = "GPU Julia Set",
            category = "Mathematical",
            fragmentSource = """
                precision highp float;
                uniform float uTime;
                uniform vec2 uResolution;
                uniform vec2 uTouch;
                uniform float uParamA;
                uniform float uParamB;

                void main() {
                    vec2 z = (gl_FragCoord.xy - 0.5 * uResolution) / min(uResolution.x, uResolution.y) * 2.6;
                    vec2 c = vec2(-0.7885 * cos(uTime * 0.15 + uTouch.x * 3.14),
                                  0.7885 * sin(uTime * 0.15 + uTouch.y * 3.14));
                    float iter = 0.0;
                    for (int i = 0; i < 48; i++) {
                        if (dot(z, z) > 4.0) break;
                        z = vec2(z.x * z.x - z.y * z.y, 2.0 * z.x * z.y) + c;
                        iter += 1.0;
                    }
                    float n = iter / 48.0;
                    vec3 col = vec3(0.05 + n * 0.76, 0.08 + n * 0.89, 0.12 + sqrt(n) * 0.4 * (0.5 + uParamB));
                    if (iter >= 47.0) col = vec3(0.03, 0.04, 0.05);
                    gl_FragColor = vec4(col, 1.0);
                }
            """.trimIndent()
        )
    )
}

/**
 * Safe GLSL ES 2.0 renderer with live compile error reporting, uniform updates, and PNG readback.
 */
class BudsShaderRenderer(
    initialFragment: String,
    private val onCompileStatus: (Boolean, String) -> Unit,
    private val onFrameCaptured: (Bitmap) -> Unit
) : GLSurfaceView.Renderer {
    @Volatile var fragmentSource: String = initialFragment
    @Volatile var touchX: Float = 0.5f
    @Volatile var touchY: Float = 0.5f
    @Volatile var tiltX: Float = 0f
    @Volatile var tiltY: Float = 0f
    @Volatile var audioAmp: Float = 0f
    @Volatile var paramA: Float = 0.5f
    @Volatile var paramB: Float = 0.5f
    @Volatile var isPaused: Boolean = false

    private val needsRecompile = AtomicBoolean(true)
    private val capturePending = AtomicBoolean(false)

    private var program = 0
    private var width = 1
    private var height = 1
    private var startTimeNs = System.nanoTime()
    private var elapsedSec = 0f
    private var lastFrameNs = System.nanoTime()

    private val quadBuffer: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, 1f, -1f, -1f, 1f, 1f, 1f))
            position(0)
        }

    fun requestCompile(source: String) {
        fragmentSource = source
        needsRecompile.set(true)
    }

    fun requestCapture() {
        capturePending.set(true)
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.04f, 0.05f, 0.07f, 1f)
        needsRecompile.set(true)
        compileIfNeeded()
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        width = w.coerceAtLeast(1)
        height = h.coerceAtLeast(1)
        GLES20.glViewport(0, 0, width, height)
    }

    override fun onDrawFrame(gl: GL10?) {
        compileIfNeeded()
        val now = System.nanoTime()
        if (!isPaused) {
            elapsedSec += ((now - lastFrameNs) / 1_000_000_000f).coerceIn(0f, 0.1f)
        }
        lastFrameNs = now

        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
        if (program == 0) return

        GLES20.glUseProgram(program)
        val posLoc = GLES20.glGetAttribLocation(program, "aPos")
        if (posLoc >= 0) {
            GLES20.glEnableVertexAttribArray(posLoc)
            GLES20.glVertexAttribPointer(posLoc, 2, GLES20.GL_FLOAT, false, 0, quadBuffer)
        }

        fun setF(name: String, v: Float) {
            val loc = GLES20.glGetUniformLocation(program, name)
            if (loc >= 0) GLES20.glUniform1f(loc, v)
        }
        fun setV2(name: String, x: Float, y: Float) {
            val loc = GLES20.glGetUniformLocation(program, name)
            if (loc >= 0) GLES20.glUniform2f(loc, x, y)
        }

        setF("uTime", elapsedSec)
        setV2("uResolution", width.toFloat(), height.toFloat())
        setV2("uTouch", touchX, touchY)
        setV2("uTilt", tiltX, tiltY)
        setF("uAudioAmp", audioAmp)
        setF("uParamA", paramA)
        setF("uParamB", paramB)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        if (capturePending.compareAndSet(true, false)) {
            captureBitmap()
        }
    }

    private fun compileIfNeeded() {
        if (!needsRecompile.compareAndSet(true, false)) return
        val vs = compileShader(GLES20.GL_VERTEX_SHADER, ShaderLibrary.VERTEX_SHADER)
        if (vs.first == 0) {
            onCompileStatus(false, "Vertex shader error: ${vs.second}")
            return
        }
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, fragmentSource)
        if (fs.first == 0) {
            GLES20.glDeleteShader(vs.first)
            onCompileStatus(false, fs.second)
            return
        }
        val nextProg = GLES20.glCreateProgram()
        GLES20.glAttachShader(nextProg, vs.first)
        GLES20.glAttachShader(nextProg, fs.first)
        GLES20.glLinkProgram(nextProg)
        val linkStatus = IntArray(1)
        GLES20.glGetProgramiv(nextProg, GLES20.GL_LINK_STATUS, linkStatus, 0)
        GLES20.glDeleteShader(vs.first)
        GLES20.glDeleteShader(fs.first)
        if (linkStatus[0] == 0) {
            val log = GLES20.glGetProgramInfoLog(nextProg)
            GLES20.glDeleteProgram(nextProg)
            onCompileStatus(false, "Link error: $log")
            return
        }
        if (program != 0) GLES20.glDeleteProgram(program)
        program = nextProg
        onCompileStatus(true, "Compiled OK (GLES 2.0)")
    }

    private fun compileShader(type: Int, src: String): Pair<Int, String> {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        val status = IntArray(1)
        GLES20.glGetShaderiv(shader, GLES20.GL_COMPILE_STATUS, status, 0)
        if (status[0] == 0) {
            val log = GLES20.glGetShaderInfoLog(shader).ifBlank { "Unknown GLSL compile error" }
            GLES20.glDeleteShader(shader)
            return 0 to log
        }
        return shader to ""
    }

    private fun captureBitmap() {
        val buf = ByteBuffer.allocateDirect(width * height * 4).order(ByteOrder.LITTLE_ENDIAN)
        GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
        val pixels = IntArray(width * height)
        for (y in 0 until height) {
            for (x in 0 until width) {
                val srcIdx = ((height - 1 - y) * width + x) * 4
                val r = buf.get(srcIdx).toInt() and 0xFF
                val g = buf.get(srcIdx + 1).toInt() and 0xFF
                val b = buf.get(srcIdx + 2).toInt() and 0xFF
                val a = buf.get(srcIdx + 3).toInt() and 0xFF
                pixels[y * width + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        val bmp = Bitmap.createBitmap(pixels, width, height, Bitmap.Config.ARGB_8888)
        onFrameCaptured(bmp)
    }

    fun release() {
        if (program != 0) {
            GLES20.glDeleteProgram(program)
            program = 0
        }
    }
}

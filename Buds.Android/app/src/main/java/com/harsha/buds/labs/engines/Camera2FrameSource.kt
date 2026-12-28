package com.harsha.buds.labs.engines

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.ImageFormat
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.media.Image
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread

/**
 * Shared zero-dependency Camera2 frame source with backpressure (acquireLatestImage drops stale frames).
 * Outputs compact downsampled ARGB IntArrays suitable for classical CV, VO, and blur QA.
 */
class Camera2FrameSource(
    private val context: Context,
    private val targetWidth: Int = 240,
    private val targetHeight: Int = 180,
    private val onFrame: (argb: IntArray, width: Int, height: Int) -> Unit,
    private val onError: (String) -> Unit
) {
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var device: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var active = false
    private var lastEmitMs = 0L

    @SuppressLint("MissingPermission")
    fun start(useFront: Boolean = false) {
        if (active) return
        active = true
        val cm = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: run {
            onError("Camera service unavailable.")
            active = false
            return
        }
        val desiredFacing = if (useFront) CameraCharacteristics.LENS_FACING_FRONT else CameraCharacteristics.LENS_FACING_BACK
        val camId = cm.cameraIdList.firstOrNull { id ->
            runCatching { cm.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == desiredFacing }.getOrDefault(false)
        } ?: cm.cameraIdList.firstOrNull() ?: run {
            onError("No camera available on this device.")
            active = false
            return
        }

        val ht = HandlerThread("BudsCamera2").apply { start() }
        thread = ht
        val h = Handler(ht.looper)
        handler = h

        val imgReader = ImageReader.newInstance(320, 240, ImageFormat.YUV_420_888, 2)
        reader = imgReader
        imgReader.setOnImageAvailableListener({ r ->
            val img = r.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val now = System.currentTimeMillis()
                if (now - lastEmitMs < 65L) return@setOnImageAvailableListener // ~15 fps cap
                lastEmitMs = now
                val argb = yuvToArgbDownsampled(img, targetWidth, targetHeight)
                onFrame(argb, targetWidth, targetHeight)
            } catch (_: Throwable) {
                // Drop frame safely
            } finally {
                img.close()
            }
        }, h)

        runCatching {
            cm.openCamera(camId, object : CameraDevice.StateCallback() {
                override fun onOpened(cam: CameraDevice) {
                    if (!active) { cam.close(); return }
                    device = cam
                    val surface = imgReader.surface
                    runCatching {
                        @Suppress("DEPRECATION")
                        cam.createCaptureSession(listOf(surface), object : CameraCaptureSession.StateCallback() {
                            override fun onConfigured(s: CameraCaptureSession) {
                                if (!active) { s.close(); return }
                                session = s
                                val req = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                                    addTarget(surface)
                                }
                                runCatching { s.setRepeatingRequest(req.build(), null, h) }
                            }

                            override fun onConfigureFailed(s: CameraCaptureSession) {
                                onError("Camera2 session configuration failed.")
                            }
                        }, h)
                    }.onFailure { onError("Camera session error: ${it.message}") }
                }

                override fun onDisconnected(cam: CameraDevice) {
                    cam.close()
                    onError("Camera disconnected.")
                }

                override fun onError(cam: CameraDevice, error: Int) {
                    cam.close()
                    onError("Camera error code $error.")
                }
            }, h)
        }.onFailure {
            onError("Failed to open camera: ${it.message ?: it.javaClass.simpleName}")
            stop()
        }
    }

    fun stop() {
        active = false
        runCatching { session?.stopRepeating() }
        runCatching { session?.close() }
        session = null
        runCatching { device?.close() }
        device = null
        runCatching { reader?.close() }
        reader = null
        runCatching { thread?.quitSafely() }
        thread = null
        handler = null
    }

    private fun yuvToArgbDownsampled(image: Image, outW: Int, outH: Int): IntArray {
        val yPlane = image.planes[0]
        val uPlane = image.planes[1]
        val vPlane = image.planes[2]
        val yBuf = yPlane.buffer
        val uBuf = uPlane.buffer
        val vBuf = vPlane.buffer
        val yRowStride = yPlane.rowStride
        val uvRowStride = uPlane.rowStride
        val uvPixStride = uPlane.pixelStride
        val srcW = image.width
        val srcH = image.height
        val out = IntArray(outW * outH)

        for (y in 0 until outH) {
            val sy = (y * srcH) / outH
            val yRow = sy * yRowStride
            val uvRow = (sy / 2) * uvRowStride
            for (x in 0 until outW) {
                val sx = (x * srcW) / outW
                val yy = (yBuf.get(yRow + sx).toInt() and 0xFF)
                val uvIdx = uvRow + (sx / 2) * uvPixStride
                val uu = (uBuf.get(uvIdx).toInt() and 0xFF) - 128
                val vv = (vBuf.get(uvIdx).toInt() and 0xFF) - 128
                val r = (yy + (1.370705f * vv)).toInt().coerceIn(0, 255)
                val g = (yy - (0.337633f * uu) - (0.698001f * vv)).toInt().coerceIn(0, 255)
                val b = (yy + (1.732446f * uu)).toInt().coerceIn(0, 255)
                out[y * outW + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
        return out
    }
}

package com.harsha.buds.labs.engines

import android.annotation.SuppressLint
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Lifecycle-safe AudioRecord capture and AudioTrack playback helpers for DSP & Acoustics Labs.
 * Never allocates per sample and stops/releases immediately on cancellation.
 */
object AudioCaptureEngine {
    const val DEFAULT_SAMPLE_RATE = 44_100

    @SuppressLint("MissingPermission")
    suspend fun captureLoop(
        sampleRateHz: Int = DEFAULT_SAMPLE_RATE,
        frameSize: Int = 2048,
        runningFlag: AtomicBoolean,
        onError: (String) -> Unit,
        onFrame: (FloatArray) -> Unit
    ) = withContext(Dispatchers.IO) {
        val minBuf = AudioRecord.getMinBufferSize(
            sampleRateHz,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT
        )
        if (minBuf <= 0) {
            onError("AudioRecord unsupported for $sampleRateHz Hz mono PCM.")
            return@withContext
        }

        val recorder = runCatching {
            AudioRecord(
                MediaRecorder.AudioSource.MIC,
                sampleRateHz,
                AudioFormat.CHANNEL_IN_MONO,
                AudioFormat.ENCODING_PCM_16BIT,
                maxOf(minBuf * 2, frameSize * 4)
            )
        }.getOrElse {
            onError("Microphone open failed: ${it.message ?: it.javaClass.simpleName}")
            return@withContext
        }

        if (recorder.state != AudioRecord.STATE_INITIALIZED) {
            runCatching { recorder.release() }
            onError("AudioRecord failed to initialize (check permission or active call).")
            return@withContext
        }

        val shortBuf = ShortArray(frameSize)
        val floatBuf = FloatArray(frameSize)
        try {
            recorder.startRecording()
            while (currentCoroutineContext().isActive && runningFlag.get()) {
                val read = recorder.read(shortBuf, 0, frameSize)
                if (read > 0) {
                    for (i in 0 until read) floatBuf[i] = shortBuf[i] / 32768f
                    for (i in read until frameSize) floatBuf[i] = 0f
                    onFrame(floatBuf)
                } else if (read < 0) {
                    onError("AudioRecord read error code $read")
                    break
                }
            }
        } catch (_: CancellationException) {
            throw CancellationException()
        } catch (t: Throwable) {
            onError("Capture interrupted: ${t.message ?: t.javaClass.simpleName}")
        } finally {
            runCatching { recorder.stop() }
            runCatching { recorder.release() }
        }
    }

    suspend fun playMonoBuffer(
        samples: FloatArray,
        sampleRateHz: Int = DEFAULT_SAMPLE_RATE,
        onComplete: () -> Unit = {}
    ) = withContext(Dispatchers.IO) {
        if (samples.isEmpty()) return@withContext
        val pcm = ShortArray(samples.size) { i ->
            (samples[i].coerceIn(-0.98f, 0.98f) * 32767f).toInt().toShort()
        }
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setSampleRate(sampleRateHz)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(pcm.size * 2)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build()
        }.getOrNull() ?: return@withContext

        try {
            track.write(pcm, 0, pcm.size)
            track.play()
            val expectedMs = (samples.size * 1000L) / sampleRateHz + 80L
            val start = System.currentTimeMillis()
            while (currentCoroutineContext().isActive && System.currentTimeMillis() - start < expectedMs) {
                kotlinx.coroutines.delay(30L)
            }
        } finally {
            runCatching { track.pause() }
            runCatching { track.flush() }
            runCatching { track.stop() }
            runCatching { track.release() }
            withContext(Dispatchers.Main) { onComplete() }
        }
    }
}

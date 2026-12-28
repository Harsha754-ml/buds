package com.harsha.buds.labs.core

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.core.content.FileProvider
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared recording, bounded storage, and export utilities for Buds Labs.
 */
object RecordingExportEngine {
    const val MAX_STORAGE_BYTES = 200L * 1024L * 1024L // 200 MB soft cap

    fun recordingsDir(context: Context): File =
        File(context.filesDir, "labs_recordings").apply { mkdirs() }

    fun exportsDir(context: Context): File =
        File(context.cacheDir, "labs_exports").apply { mkdirs() }

    fun totalRecordingsBytes(context: Context): Long =
        recordingsDir(context).walkTopDown().filter { it.isFile }.sumOf { it.length() }

    fun listRecordings(context: Context): List<File> =
        recordingsDir(context).listFiles()?.filter { it.isFile }?.sortedByDescending { it.lastModified() }.orEmpty()

    fun deleteAllRecordings(context: Context): Int {
        var count = 0
        recordingsDir(context).listFiles()?.forEach {
            if (it.deleteRecursively()) count++
        }
        exportsDir(context).listFiles()?.forEach { it.deleteRecursively() }
        return count
    }

    fun deleteFile(file: File): Boolean = runCatching { file.delete() }.getOrDefault(false)

    private fun timestamp(): String =
        SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())

    fun saveTextRecording(
        context: Context,
        experimentId: String,
        content: String,
        format: ExportFormat
    ): Result<File> = runCatching {
        if (totalRecordingsBytes(context) > MAX_STORAGE_BYTES) {
            error("Local Labs storage limit (200 MB) reached. Delete old recordings first.")
        }
        val file = File(recordingsDir(context), "${experimentId}_${timestamp()}.${format.extension}")
        file.writeText(content)
        file
    }

    fun writeExportAndShare(
        context: Context,
        baseName: String,
        content: ByteArray,
        format: ExportFormat
    ): Result<File> = runCatching {
        val safeName = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
        val file = File(exportsDir(context), "${safeName}_${timestamp()}.${format.extension}")
        file.writeBytes(content)
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(send, "Export ${format.label}").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        file
    }

    fun saveBitmapPng(context: Context, baseName: String, bitmap: Bitmap, share: Boolean): Result<File> = runCatching {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        val bytes = baos.toByteArray()
        if (share) {
            writeExportAndShare(context, baseName, bytes, ExportFormat.PNG).getOrThrow()
        } else {
            val file = File(recordingsDir(context), "${baseName}_${timestamp()}.png")
            FileOutputStream(file).use { it.write(bytes) }
            file
        }
    }

    fun buildMetadataJson(
        experimentId: String,
        measurementType: String,
        sampleRateHz: Number? = null,
        units: String = "",
        calibrationStatus: String = "Uncalibrated",
        parameters: Map<String, String> = emptyMap()
    ): String {
        val obj = JSONObject()
            .put("experimentId", experimentId)
            .put("schemaVersion", 1)
            .put("timestampUtc", timestamp())
            .put("measurementType", measurementType)
            .put("calibrationStatus", calibrationStatus)
        if (sampleRateHz != null) obj.put("sampleRateHz", sampleRateHz)
        if (units.isNotBlank()) obj.put("units", units)
        if (parameters.isNotEmpty()) {
            val pObj = JSONObject()
            parameters.forEach { (k, v) -> pObj.put(k, v) }
            obj.put("parameters", pObj)
        }
        return obj.toString(2)
    }

    /** Encodes mono 16-bit PCM float samples [-1, 1] into a standard RIFF WAVE byte array. */
    fun encodeMonoWav(samples: FloatArray, sampleRateHz: Int): ByteArray {
        val numSamples = samples.size
        val dataSize = numSamples * 2
        val buf = ByteBuffer.allocate(44 + dataSize).order(ByteOrder.LITTLE_ENDIAN)
        buf.put("RIFF".toByteArray(Charsets.US_ASCII))
        buf.putInt(36 + dataSize)
        buf.put("WAVE".toByteArray(Charsets.US_ASCII))
        buf.put("fmt ".toByteArray(Charsets.US_ASCII))
        buf.putInt(16) // PCM chunk size
        buf.putShort(1) // PCM format
        buf.putShort(1) // Mono
        buf.putInt(sampleRateHz)
        buf.putInt(sampleRateHz * 2) // Byte rate
        buf.putShort(2) // Block align
        buf.putShort(16) // Bits per sample
        buf.put("data".toByteArray(Charsets.US_ASCII))
        buf.putInt(dataSize)
        for (s in samples) {
            val clamped = s.coerceIn(-1f, 1f)
            buf.putShort((clamped * 32767f).toInt().toShort())
        }
        return buf.array()
    }
}

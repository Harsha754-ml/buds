package com.harsha.buds.labs.core

import android.app.ActivityManager
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Environment
import android.os.StatFs
import android.telephony.TelephonyManager

data class HardwareSensorInfo(
    val type: Int,
    val name: String,
    val vendor: String,
    val maxRange: Float,
    val resolution: Float,
    val minDelayUs: Int,
    val powerMa: Float
)

data class CameraSummary(
    val id: String,
    val lensFacing: String,
    val supportsDepth: Boolean,
    val maxResolutionLabel: String
)

data class DeviceCapabilitiesSnapshot(
    val capabilities: Map<LabCapability, Boolean>,
    val sensors: List<HardwareSensorInfo>,
    val cameras: List<CameraSummary>,
    val glEsVersion: String,
    val hasSpatializer: Boolean,
    val freeStorageMb: Long,
    val totalRamMb: Long,
    val cpuCores: Int,
    val supportedAbis: List<String>,
    val apiLevel: Int
) {
    fun hasAll(required: Set<LabCapability>): Boolean =
        required.all { capabilities[it] == true }

    fun missing(required: Set<LabCapability>): List<LabCapability> =
        required.filter { capabilities[it] != true }

    val availableCount: Int get() = capabilities.values.count { it }
}

object CapabilityRegistry {
    fun probe(context: Context): DeviceCapabilitiesSnapshot {
        val pm = context.packageManager
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val cameraManager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
        val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
        val btManager = context.getSystemService(Context.BLUETOOTH_SERVICE) as? BluetoothManager
        val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val locationManager = context.getSystemService(Context.LOCATION_SERVICE) as? LocationManager
        val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager

        val rawSensors = runCatching { sensorManager?.getSensorList(Sensor.TYPE_ALL).orEmpty() }.getOrDefault(emptyList())
        val sensors = rawSensors.map {
            HardwareSensorInfo(
                type = it.type,
                name = it.name,
                vendor = it.vendor,
                maxRange = it.maximumRange,
                resolution = it.resolution,
                minDelayUs = it.minDelay,
                powerMa = it.power
            )
        }
        val sensorTypes = rawSensors.map { it.type }.toSet()

        val cameras = runCatching {
            cameraManager?.cameraIdList.orEmpty().map { id ->
                val chars = cameraManager!!.getCameraCharacteristics(id)
                val facing = when (chars.get(CameraCharacteristics.LENS_FACING)) {
                    CameraCharacteristics.LENS_FACING_FRONT -> "Front"
                    CameraCharacteristics.LENS_FACING_BACK -> "Rear"
                    CameraCharacteristics.LENS_FACING_EXTERNAL -> "External"
                    else -> "Unknown"
                }
                val caps = chars.get(CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES)?.toSet().orEmpty()
                val supportsDepth = CameraCharacteristics.REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT in caps
                val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
                val maxSize = map?.getOutputSizes(android.graphics.ImageFormat.YUV_420_888)
                    ?.maxByOrNull { it.width * it.height }
                val resLabel = maxSize?.let { "${it.width}×${it.height}" } ?: "Unknown"
                CameraSummary(id, facing, supportsDepth, resLabel)
            }
        }.getOrDefault(emptyList())

        val reqGl = runCatching { activityManager?.deviceConfigurationInfo?.reqGlEsVersion ?: 0 }.getOrDefault(0)
        val glMajor = (reqGl shr 16) and 0xFFFF
        val glMinor = reqGl and 0xFFFF
        val glString = if (reqGl > 0) "GLES $glMajor.$glMinor" else "Unknown"

        val hasSpatializer = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            runCatching {
                audioManager?.spatializer?.immersiveAudioLevel !=
                    android.media.Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE
            }.getOrDefault(false)
        } else false

        val hasArCore = runCatching {
            Class.forName("com.google.ar.core.ArCoreApk")
            true
        }.getOrDefault(false)

        val hasOnnxRuntime = runCatching {
            Class.forName("ai.onnxruntime.OrtEnvironment")
            true
        }.getOrDefault(false)

        val memInfo = ActivityManager.MemoryInfo()
        runCatching { activityManager?.getMemoryInfo(memInfo) }
        val totalRamMb = memInfo.totalMem / (1024L * 1024L)

        val freeStorageMb = runCatching {
            val stat = StatFs(context.filesDir.absolutePath.ifBlank { Environment.getDataDirectory().absolutePath })
            stat.availableBytes / (1024L * 1024L)
        }.getOrDefault(0L)

        val capMap = mapOf(
            LabCapability.MICROPHONE to pm.hasSystemFeature(PackageManager.FEATURE_MICROPHONE),
            LabCapability.AUDIO_OUTPUT to true,
            LabCapability.CAMERA to cameras.isNotEmpty(),
            LabCapability.GLES2 to (glMajor >= 2),
            LabCapability.BLUETOOTH to (btManager?.adapter != null),
            LabCapability.BLUETOOTH_LE to pm.hasSystemFeature(PackageManager.FEATURE_BLUETOOTH_LE),
            LabCapability.WIFI to (wifiManager != null && pm.hasSystemFeature(PackageManager.FEATURE_WIFI)),
            LabCapability.CELLULAR to (telephonyManager != null && pm.hasSystemFeature(PackageManager.FEATURE_TELEPHONY)),
            LabCapability.GNSS to (locationManager != null && pm.hasSystemFeature(PackageManager.FEATURE_LOCATION_GPS)),
            LabCapability.ACCELEROMETER to (Sensor.TYPE_ACCELEROMETER in sensorTypes),
            LabCapability.GYROSCOPE to (Sensor.TYPE_GYROSCOPE in sensorTypes),
            LabCapability.MAGNETOMETER to (Sensor.TYPE_MAGNETIC_FIELD in sensorTypes),
            LabCapability.ROTATION_VECTOR to (Sensor.TYPE_ROTATION_VECTOR in sensorTypes || Sensor.TYPE_GAME_ROTATION_VECTOR in sensorTypes),
            LabCapability.ARCORE to hasArCore,
            LabCapability.ONNX_RUNTIME to hasOnnxRuntime
        )

        return DeviceCapabilitiesSnapshot(
            capabilities = capMap,
            sensors = sensors,
            cameras = cameras,
            glEsVersion = glString,
            hasSpatializer = hasSpatializer,
            freeStorageMb = freeStorageMb,
            totalRamMb = totalRamMb,
            cpuCores = Runtime.getRuntime().availableProcessors(),
            supportedAbis = Build.SUPPORTED_ABIS.toList(),
            apiLevel = Build.VERSION.SDK_INT
        )
    }
}

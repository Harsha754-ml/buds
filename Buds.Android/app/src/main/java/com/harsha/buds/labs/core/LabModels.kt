package com.harsha.buds.labs.core

enum class LabCategory(
    val id: String,
    val title: String,
    val shortTitle: String,
    val subtitle: String,
    val subCategories: List<String>
) {
    DSP(
        id = "dsp",
        title = "DSP Lab",
        shortTitle = "DSP",
        subtitle = "FFT spectrum, filters, audio effects, signal generator & beat analysis",
        subCategories = listOf("Live Analysis", "Filters", "Processing", "Signal Gen", "Music Intel")
    ),
    SHADER(
        id = "shader",
        title = "Shader Lab",
        shortTitle = "Shaders",
        subtitle = "Real-time GLSL ES fragment shaders, raymarching, audio & sensor uniforms",
        subCategories = listOf("Mathematical", "Audio Reactive", "Interactive", "Custom")
    ),
    PROCEDURAL(
        id = "procedural",
        title = "Procedural Generation Lab",
        shortTitle = "Procedural",
        subtitle = "Deterministic noise, terrain erosion, fractals, L-systems, boids & fluids",
        subCategories = listOf("Noise", "Terrain", "Geometry", "Simulation")
    ),
    WIRELESS(
        id = "wireless",
        title = "Wireless Lab",
        shortTitle = "Wireless",
        subtitle = "Protocol Lab, BLE ads, Wi-Fi freshness, Cellular, GNSS sky plot & Virtual SDR",
        subCategories = listOf("Protocol Lab", "Bluetooth", "Wi-Fi", "Cellular", "GNSS", "Virtual SDR")
    ),
    SPATIAL(
        id = "spatial",
        title = "Spatial & Robotics Lab",
        shortTitle = "Spatial",
        subtitle = "Visual odometry, A*/Dijkstra pathfinding, LiDAR robot sim & sensor fusion",
        subCategories = listOf("Navigation", "Robot Sim", "Tracking", "Sensor Fusion")
    ),
    GAUSSIAN(
        id = "gaussian",
        title = "Gaussian Splatting Lab",
        shortTitle = "Splatting",
        subtitle = "PLY/splat validator & 3D viewer, guided multi-angle capture & blur QA",
        subCategories = listOf("3D Viewer", "Capture", "Feasibility")
    ),
    ACOUSTICS(
        id = "acoustics",
        title = "Acoustics Lab",
        shortTitle = "Acoustics",
        subtitle = "Uncalibrated dBFS meter, RT60, echo, speaker tests & room reflection sim",
        subCategories = listOf("Environment", "Measurement", "Room Sim", "Speaker Tests")
    ),
    SENSORS(
        id = "sensors",
        title = "Sensor Lab",
        shortTitle = "Sensors",
        subtitle = "Dynamic hardware sensor discovery, live charts, stats, fusion & vibration FFT",
        subCategories = listOf("Live Sensors", "Orientation", "Vibration", "Battery")
    ),
    VISION(
        id = "vision",
        title = "Computer Vision Lab",
        shortTitle = "Vision",
        subtitle = "Classical CV kernels, corners, optical flow, motion & live Camera2 split view",
        subCategories = listOf("Image Proc", "Features", "Tracking", "Camera Tools")
    ),
    AI(
        id = "ai",
        title = "On-Device AI Lab",
        shortTitle = "AI",
        subtitle = "CPU benchmarks, classical VAD, spectral heuristics & local model manager",
        subCategories = listOf("Audio Intel", "Benchmark", "Models")
    )
}

enum class FeatureClassification(val label: String) {
    SUPPORTED("Supported"),
    DEVICE_DEPENDENT("Device dependent"),
    EXPERIMENTAL("Experimental"),
    SIMULATION("Simulation"),
    UNAVAILABLE("Unavailable")
}

enum class LabCapability(val label: String) {
    MICROPHONE("Microphone"),
    AUDIO_OUTPUT("Audio output"),
    CAMERA("Camera"),
    GLES2("OpenGL ES 2.0"),
    BLUETOOTH("Bluetooth"),
    BLUETOOTH_LE("Bluetooth LE"),
    WIFI("Wi-Fi"),
    CELLULAR("Cellular"),
    GNSS("GNSS / GPS"),
    ACCELEROMETER("Accelerometer"),
    GYROSCOPE("Gyroscope"),
    MAGNETOMETER("Magnetometer"),
    ROTATION_VECTOR("Rotation vector"),
    ARCORE("ARCore"),
    ONNX_RUNTIME("Optional ML runtime")
}

enum class ExportFormat(val extension: String, val mimeType: String, val label: String) {
    CSV("csv", "text/csv", "CSV"),
    JSON("json", "application/json", "JSON"),
    PNG("png", "image/png", "PNG"),
    WAV("wav", "audio/wav", "WAV"),
    PLY("ply", "application/octet-stream", "PLY")
}

data class LearnContent(
    val overview: String,
    val principles: String,
    val equation: String? = null,
    val inputsAndOutputs: String,
    val parameters: String,
    val limitations: String,
    val references: List<String> = emptyList()
)

data class ExperimentSpec(
    val id: String,
    val title: String,
    val category: LabCategory,
    val subCategory: String,
    val description: String,
    val classification: FeatureClassification,
    val requiredCapabilities: Set<LabCapability> = emptySet(),
    val optionalCapabilities: Set<LabCapability> = emptySet(),
    val requiredPermissions: List<String> = emptyList(),
    val exportFormats: List<ExportFormat> = emptyList(),
    val defaultParamsSummary: String = "",
    val lifecycleNote: String = "Releases hardware and background workers on Stop or leaving screen.",
    val learn: LearnContent
)

enum class ExperimentRunState(val label: String) {
    IDLE("Idle"),
    RUNNING("Running"),
    PAUSED("Paused"),
    ERROR("Error")
}

data class MeasurementMetric(
    val label: String,
    val value: String,
    val unit: String = ""
)

data class LabPreset(
    val id: String,
    val experimentId: String,
    val name: String,
    val schemaVersion: Int = 1,
    val updatedAtMs: Long,
    val parameters: Map<String, String>
)

data class RecordingMetadata(
    val id: String,
    val experimentId: String,
    val fileName: String,
    val format: ExportFormat,
    val sizeBytes: Long,
    val createdAtMs: Long,
    val measurementType: String,
    val calibrationStatus: String = "Uncalibrated"
)

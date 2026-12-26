package com.harsha.buds.domain

import android.bluetooth.BluetoothClass
import com.harsha.buds.protocol.RcspCodec
import java.util.UUID

enum class DeviceCategory(val label: String) {
    EARBUDS("Earbuds"),
    HEADPHONES("Headphones"),
    HEADSET("Headset"),
    SPEAKER("Speaker"),
    HEARING_DEVICE("Hearing device"),
    NON_AUDIO("Other peripheral")
}

enum class ConnectionState(val label: String) {
    BLUETOOTH_UNAVAILABLE("Bluetooth unavailable"),
    BLUETOOTH_DISABLED("Bluetooth off"),
    PERMISSION_DENIED("Permission required"),
    DISCONNECTED("Paired · disconnected"),
    CONNECTING("Connecting…"),
    CONNECTED("Connected")
}

enum class AudioRouteKind(val label: String) {
    UNKNOWN("Route unconfirmed"),
    NONE("No active audio route"),
    BUILT_IN_SPEAKER("Phone speaker"),
    WIRED("Wired output"),
    USB("USB audio"),
    BLUETOOTH_MEDIA("Bluetooth media"),
    BLUETOOTH_COMMUNICATION("Bluetooth call")
}

data class AudioRoute(
    val kind: AudioRouteKind = AudioRouteKind.UNKNOWN,
    val outputName: String = "Route unconfirmed",
    val matchedAddress: String? = null,
    val confirmed: Boolean = false
)

enum class BatteryComponent { AGGREGATE, LEFT, RIGHT, CASE, UNKNOWN }

enum class BatterySource(val label: String) {
    OS_SYSTEM_API("OS battery API"),
    OS_BROADCAST("OS battery event"),
    BLE_BATTERY_SERVICE("BLE Battery (0x180F)"),
    RCSP_PROTOCOL("RCSP control channel"),
    UNKNOWN("Unavailable")
}

enum class BatteryFreshness(val label: String) {
    LIVE("Live"),
    RECENT("Recent"),
    STALE("Stale"),
    UNAVAILABLE("Unavailable")
}

enum class BatteryConfidence(val label: String) {
    VERIFIED("Verified"),
    STANDARD("Standard"),
    CACHED("Cached"),
    EXPERIMENTAL("Experimental"),
    UNKNOWN("Unknown")
}

data class BatteryReading(
    val deviceId: String,
    val component: BatteryComponent,
    val percent: Int?,
    val charging: Boolean? = null,
    val source: BatterySource,
    val observedAtMs: Long,
    val measuredAtMs: Long? = null,
    val freshness: BatteryFreshness = if (percent != null) BatteryFreshness.LIVE else BatteryFreshness.UNAVAILABLE,
    val confidence: BatteryConfidence = BatteryConfidence.UNKNOWN,
    val instanceLabel: String? = null
) {
    val isAvailable: Boolean get() = percent != null && percent in 0..100

    fun evaluatedFreshness(
        nowMs: Long,
        liveWindowMs: Long = 120_000L,
        staleAfterMs: Long = 600_000L
    ): BatteryFreshness {
        if (!isAvailable) return BatteryFreshness.UNAVAILABLE
        val age = (nowMs - (measuredAtMs ?: observedAtMs)).coerceAtLeast(0L)
        return when {
            freshness == BatteryFreshness.STALE -> BatteryFreshness.STALE
            age <= liveWindowMs -> BatteryFreshness.LIVE
            age <= staleAfterMs -> BatteryFreshness.RECENT
            else -> BatteryFreshness.STALE
        }
    }

    fun formatPercent(unavailable: String = "—"): String =
        if (isAvailable) "$percent%" else unavailable
}

enum class CapabilityStatus(val label: String) {
    VERIFIED("Verified"),
    AVAILABLE("Available"),
    EXPERIMENTAL("Experimental"),
    UNKNOWN("Unknown"),
    UNSUPPORTED("Unsupported")
}

data class DeviceCapabilities(
    val aggregateBattery: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val splitBattery: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val caseBattery: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val chargingStatus: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val codecInfo: CapabilityStatus = CapabilityStatus.UNKNOWN,
    val noiseControl: CapabilityStatus = CapabilityStatus.UNSUPPORTED,
    val touchControl: CapabilityStatus = CapabilityStatus.UNSUPPORTED,
    val inEarDetection: CapabilityStatus = CapabilityStatus.UNSUPPORTED,
    val hardwareEqualizer: CapabilityStatus = CapabilityStatus.UNSUPPORTED,
    val systemEqualizer: CapabilityStatus = CapabilityStatus.AVAILABLE,
    val routeLocatorSound: CapabilityStatus = CapabilityStatus.AVAILABLE,
    val nativeLocate: CapabilityStatus = CapabilityStatus.UNSUPPORTED,
    val diagnostics: CapabilityStatus = CapabilityStatus.AVAILABLE
)

enum class SupportLevel(val label: String) {
    HARDWARE_VERIFIED("Hardware verified"),
    PROTOCOL_VERIFIED("Protocol verified"),
    EXPERIMENTAL("Experimental"),
    UNSUPPORTED("Unsupported"),
    UNKNOWN("Unknown")
}

data class CompatibilityEntry(
    val id: String,
    val manufacturer: String,
    val model: String,
    val matchPatterns: List<String>,
    val supportLevel: SupportLevel,
    val rcspSupported: Boolean,
    val transport: String,
    val knownLimitations: String
)

enum class ProbeStage(val label: String) {
    IDLE("Idle"),
    INSPECTING_DEVICE("Inspecting device"),
    READING_STANDARD_BATTERY("Reading standard battery"),
    CHECKING_SUPPORTED_SERVICES("Checking supported services"),
    READING_VERIFIED_PROTOCOL("Reading verified protocol"),
    COMPLETED("Completed"),
    TIMED_OUT("Timed out"),
    UNSUPPORTED("Unsupported"),
    CANCELLED("Cancelled")
}

data class GattServiceSnapshot(
    val uuid: String,
    val name: String,
    val characteristics: List<GattCharacteristicSnapshot>
)

data class GattCharacteristicSnapshot(
    val uuid: String,
    val name: String,
    val properties: List<String>,
    val lastValueSummary: String? = null
)

data class ProbeSession(
    val generation: Long,
    val deviceId: String,
    val stage: ProbeStage = ProbeStage.IDLE,
    val summary: String = "No probe run yet for this device.",
    val errorDetail: String? = null,
    val startedAtMs: Long? = null,
    val finishedAtMs: Long? = null,
    val adapterResults: List<String> = emptyList(),
    val gattServices: List<GattServiceSnapshot> = emptyList(),
    val explicitLabOverride: Boolean = false
) {
    val isActive: Boolean
        get() = stage in setOf(
            ProbeStage.INSPECTING_DEVICE,
            ProbeStage.READING_STANDARD_BATTERY,
            ProbeStage.CHECKING_SUPPORTED_SERVICES,
            ProbeStage.READING_VERIFIED_PROTOCOL
        )
}

data class DeviceIdentity(
    val id: String,
    val address: String,
    val rawName: String,
    val alias: String? = null,
    val manufacturerLabel: String,
    val category: DeviceCategory,
    val isFavorite: Boolean = false
) {
    val displayName: String get() = alias?.takeIf { it.isNotBlank() } ?: rawName
    val isAudioDevice: Boolean get() = category != DeviceCategory.NON_AUDIO
}

data class DeviceSnapshot(
    val identity: DeviceIdentity,
    val connectionState: ConnectionState,
    val isA2dpConnected: Boolean = false,
    val isHfpConnected: Boolean = false,
    val isActiveMediaRoute: Boolean = false,
    val isActiveCommRoute: Boolean = false,
    val aggregateBattery: BatteryReading? = null,
    val leftBattery: BatteryReading? = null,
    val rightBattery: BatteryReading? = null,
    val caseBattery: BatteryReading? = null,
    val bleBatteryInstances: List<BatteryReading> = emptyList(),
    val lastRefreshAttemptMs: Long? = null,
    val lastBatterySuccessMs: Long? = null,
    val uuids: Set<UUID> = emptySet(),
    val capabilities: DeviceCapabilities = DeviceCapabilities(),
    val compatibility: CompatibilityEntry = CompatibilityRegistry.GENERIC_OS,
    val majorClass: Int? = null,
    val minorClass: Int? = null
) {
    val hasSplitBattery: Boolean
        get() = leftBattery?.isAvailable == true || rightBattery?.isAvailable == true || caseBattery?.isAvailable == true

    val profileLabels: List<String>
        get() = buildList {
            if (isA2dpConnected || RcspCodec.UUID_A2DP_SINK in uuids) add("A2DP")
            if (isHfpConnected || RcspCodec.UUID_HFP in uuids) add("HFP")
            if (RcspCodec.UUID_LE_AUDIO in uuids) add("LE Audio")
            if (RcspCodec.UUID_BLE_BATTERY_SERVICE in uuids) add("GATT 0x180F")
            if (RcspCodec.UUID_RCSP in uuids) add("RCSP")
            if (RcspCodec.UUID_SPP in uuids) add("SPP")
            if (RcspCodec.UUID_FAST_PAIR in uuids) add("Fast Pair")
        }
}

data class DiagnosticEvent(
    val id: Long,
    val timestampMs: Long,
    val timeLabel: String,
    val tag: String,
    val message: String,
    val deviceId: String? = null
)

object CompatibilityRegistry {
    val GENERIC_OS = CompatibilityEntry(
        id = "generic-os-bluetooth",
        manufacturer = "Generic",
        model = "Any HFP / A2DP Bluetooth Audio Device",
        matchPatterns = emptyList(),
        supportLevel = SupportLevel.PROTOCOL_VERIFIED,
        rcspSupported = false,
        transport = "OS Bluetooth / AudioManager",
        knownLimitations = "Capabilities depend on headset firmware and OS support."
    )

    val ENTRIES: List<CompatibilityEntry> = listOf(
        CompatibilityEntry(
            id = "xiaomi-redmi-buds-4-active",
            manufacturer = "Xiaomi / Redmi",
            model = "Redmi Buds 4 Active",
            matchPatterns = listOf("redmi buds 4 active"),
            supportLevel = SupportLevel.EXPERIMENTAL,
            rcspSupported = true,
            transport = "RFCOMM RCSP (0000fd2d) + OS battery",
            knownLimitations = "Initial physical verification target. ANC and vendor EQ are not implemented."
        ),
        CompatibilityEntry(
            id = "xiaomi-generic-rcsp",
            manufacturer = "Xiaomi / Redmi / POCO",
            model = "RCSP-compatible series",
            matchPatterns = listOf("redmi buds", "xiaomi buds", "poco pods", "poco buds", "mi true wireless"),
            supportLevel = SupportLevel.EXPERIMENTAL,
            rcspSupported = false,
            transport = "RFCOMM RCSP (0000fd2d) when advertised",
            knownLimitations = "Probes RCSP only when 0000fd2d is advertised or explicitly enabled in Lab."
        ),
        CompatibilityEntry(
            id = "samsung-galaxy-buds",
            manufacturer = "Samsung",
            model = "Galaxy Buds series",
            matchPatterns = listOf("galaxy buds"),
            supportLevel = SupportLevel.UNKNOWN,
            rcspSupported = false,
            transport = "OS HFP / BLE Battery Service",
            knownLimitations = "Samsung proprietary RFCOMM protocol is not implemented (GalaxyBudsClient is GPL-3.0; not copied)."
        ),
        CompatibilityEntry(
            id = "apple-airpods",
            manufacturer = "Apple",
            model = "AirPods series",
            matchPatterns = listOf("airpods"),
            supportLevel = SupportLevel.UNKNOWN,
            rcspSupported = false,
            transport = "OS HFP / BLE Battery Service",
            knownLimitations = "Apple Continuity passive BLE decoding is not implemented."
        ),
        CompatibilityEntry(
            id = "nothing-cmf",
            manufacturer = "Nothing / CMF",
            model = "Ear / CMF Buds series",
            matchPatterns = listOf("nothing ear", "cmf buds"),
            supportLevel = SupportLevel.UNKNOWN,
            rcspSupported = false,
            transport = "OS HFP / Fast Pair-derived OS battery",
            knownLimitations = "Proprietary vendor control protocol is not implemented."
        ),
        CompatibilityEntry(
            id = "sony-headphones",
            manufacturer = "Sony",
            model = "WH / WF / LinkBuds series",
            matchPatterns = listOf("wh-1000", "wf-1000", "linkbuds", "sony "),
            supportLevel = SupportLevel.UNKNOWN,
            rcspSupported = false,
            transport = "OS HFP / BLE Battery Service",
            knownLimitations = "Sony proprietary MDR protocol is not implemented."
        ),
        GENERIC_OS
    )

    fun match(deviceName: String?): CompatibilityEntry {
        if (deviceName.isNullOrBlank()) return GENERIC_OS
        val lower = deviceName.lowercase()
        return ENTRIES.firstOrNull { entry -> entry.matchPatterns.any { it in lower } } ?: GENERIC_OS
    }

    /**
     * Strict safety gate: never send RCSP commands to arbitrary generic SPP devices.
     */
    fun canProbeRcsp(
        deviceName: String?,
        uuids: Set<UUID>,
        explicitLabOverride: Boolean = false
    ): Boolean {
        if (explicitLabOverride) return true
        if (RcspCodec.UUID_RCSP in uuids) return true
        return match(deviceName).rcspSupported
    }

    fun classifyCategory(
        name: String?,
        majorClass: Int?,
        minorClass: Int?,
        uuids: Set<UUID>
    ): DeviceCategory {
        val lower = name?.lowercase().orEmpty()
        return when {
            listOf("hearing", "aid").any { it in lower } -> DeviceCategory.HEARING_DEVICE
            listOf("speaker", "soundlink", "boombox", "flip ", "charge ", "pill", "jbl go", "soundbar").any { it in lower } ->
                DeviceCategory.SPEAKER
            minorClass == BluetoothClass.Device.AUDIO_VIDEO_LOUDSPEAKER ||
                minorClass == BluetoothClass.Device.AUDIO_VIDEO_PORTABLE_AUDIO -> DeviceCategory.SPEAKER
            listOf("bud", "earbud", "airpod", "pod", "tws", "in-ear", "airdopes", "freebud", "linkbud", "ear (", "ear(").any { it in lower } ->
                DeviceCategory.EARBUDS
            listOf("headphone", "wh-", "quietcomfort", "solo", "studio", "momentum", "over-ear", "tune 7", "major ", "rockerz").any { it in lower } ->
                DeviceCategory.HEADPHONES
            minorClass == BluetoothClass.Device.AUDIO_VIDEO_HEADPHONES -> DeviceCategory.HEADPHONES
            minorClass == BluetoothClass.Device.AUDIO_VIDEO_WEARABLE_HEADSET ||
                minorClass == BluetoothClass.Device.AUDIO_VIDEO_HANDSFREE -> DeviceCategory.EARBUDS
            majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO -> DeviceCategory.HEADSET
            RcspCodec.UUID_A2DP_SINK in uuids ||
                RcspCodec.UUID_HFP in uuids ||
                RcspCodec.UUID_LE_AUDIO in uuids ||
                RcspCodec.UUID_RCSP in uuids ||
                RcspCodec.UUID_FAST_PAIR in uuids -> DeviceCategory.HEADSET
            listOf("headset", "earphone", "neckband", "bullets").any { it in lower } -> DeviceCategory.HEADSET
            else -> DeviceCategory.NON_AUDIO
        }
    }

    fun redactAddress(address: String, redact: Boolean): String {
        if (!redact || address.isBlank()) return address
        return if (address.length >= 8) "${address.take(2)}:**:**:**:${address.takeLast(2)}" else "[REDACTED]"
    }

    fun redactName(name: String, redact: Boolean): String {
        if (!redact || name.isBlank()) return name
        return "Device-${name.hashCode().toUInt().toString(16).take(4).uppercase()}"
    }
}

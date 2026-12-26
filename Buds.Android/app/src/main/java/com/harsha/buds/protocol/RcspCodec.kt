package com.harsha.buds.protocol

import android.bluetooth.BluetoothClass
import java.util.UUID

data class BatterySlot(val percent: Int?, val charging: Boolean = false) {
    val isAvailable: Boolean get() = percent != null
    fun format(unavailable: String = "—"): String =
        if (percent != null) "$percent%${if (charging) " ⚡" else ""}" else unavailable
}

data class SplitBatteryReport(
    val left: BatterySlot,
    val right: BatterySlot,
    val case: BatterySlot
) {
    val hasAny: Boolean get() = left.isAvailable || right.isAvailable || case.isAvailable
    fun summary(): String = "L ${left.format()}  ·  R ${right.format()}  ·  Case ${case.format()}"
}

data class RcspFrame(val flags: Int, val opcode: Int, val body: ByteArray) {
    override fun equals(other: Any?): Boolean =
        other is RcspFrame && flags == other.flags && opcode == other.opcode && body.contentEquals(other.body)

    override fun hashCode(): Int = 31 * (31 * flags + opcode) + body.contentHashCode()
}

/**
 * Pure Kotlin port of Buds.Core RCSP frame codec, attribute parser, and universal device classifier.
 */
object RcspCodec {
    const val PREAMBLE_0: Byte = 0xFE.toByte()
    const val PREAMBLE_1: Byte = 0xDC.toByte()
    const val PREAMBLE_2: Byte = 0xBA.toByte()
    const val TERMINATOR: Byte = 0xEF.toByte()
    const val OVERHEAD_BYTES = 8
    const val MAX_BODY_LENGTH = 512

    const val FLAG_REQUEST_WITH_RESPONSE = 0xC0
    const val FLAG_COMMAND_BIT = 0x80
    const val FLAG_RESPONSE = 0x00

    const val OPCODE_GET_DEVICE_INFO = 0x02
    const val OPCODE_SYS_INFO_NOTIFY = 0x0E
    const val OPCODE_VENDOR_NOTIFY = 0xF4
    const val ATTR_BATTERY_TRIPLE = 0x07

    val UUID_RCSP: UUID = UUID.fromString("0000fd2d-0000-1000-8000-00805f9b34fb")
    val UUID_SPP: UUID = UUID.fromString("00001101-0000-1000-8000-00805f9b34fb")
    val UUID_BLE_BATTERY_SERVICE: UUID = UUID.fromString("0000180f-0000-1000-8000-00805f9b34fb")
    val UUID_BLE_BATTERY_LEVEL_CHAR: UUID = UUID.fromString("00002a19-0000-1000-8000-00805f9b34fb")
    val UUID_FAST_PAIR: UUID = UUID.fromString("0000fe2c-0000-1000-8000-00805f9b34fb")
    val UUID_A2DP_SINK: UUID = UUID.fromString("0000110b-0000-1000-8000-00805f9b34fb")
    val UUID_HFP: UUID = UUID.fromString("0000111e-0000-1000-8000-00805f9b34fb")
    val UUID_LE_AUDIO: UUID = UUID.fromString("0000184e-0000-1000-8000-00805f9b34fb")

    val CANDIDATE_RFCOMM_UUIDS = listOf(UUID_RCSP, UUID_SPP)

    fun encode(frame: RcspFrame): ByteArray {
        require(frame.body.size <= MAX_BODY_LENGTH) { "Body length exceeds $MAX_BODY_LENGTH bytes." }
        val result = ByteArray(frame.body.size + OVERHEAD_BYTES)
        result[0] = PREAMBLE_0
        result[1] = PREAMBLE_1
        result[2] = PREAMBLE_2
        result[3] = frame.flags.toByte()
        result[4] = frame.opcode.toByte()
        result[5] = ((frame.body.size ushr 8) and 0xFF).toByte()
        result[6] = (frame.body.size and 0xFF).toByte()
        System.arraycopy(frame.body, 0, result, 7, frame.body.size)
        result[result.lastIndex] = TERMINATOR
        return result
    }

    fun createDeviceInfoRequest(sequence: Int = 1): RcspFrame =
        RcspFrame(
            FLAG_REQUEST_WITH_RESPONSE,
            OPCODE_GET_DEVICE_INFO,
            byteArrayOf(sequence.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte(), 0xFF.toByte())
        )

    fun createNotificationAck(incoming: RcspFrame): RcspFrame? {
        if ((incoming.opcode == OPCODE_SYS_INFO_NOTIFY || incoming.opcode == OPCODE_VENDOR_NOTIFY) &&
            (incoming.flags and FLAG_COMMAND_BIT) != 0 &&
            incoming.body.isNotEmpty()
        ) {
            return RcspFrame(FLAG_RESPONSE, incoming.opcode, byteArrayOf(0x00, incoming.body[0]))
        }
        return null
    }

    /**
     * Extracts a single complete frame from [data] starting at 0..<[length].
     * Returns pair(frameOrNull, bytesConsumed).
     */
    fun tryRead(data: ByteArray, length: Int): Pair<RcspFrame?, Int> {
        var offset = 0
        while (length - offset >= 3) {
            val start = indexOfByte(data, PREAMBLE_0, offset, length)
            if (start < 0) return null to length
            offset = start
            if (length - offset < 3) return null to offset
            if (data[offset + 1] != PREAMBLE_1 || data[offset + 2] != PREAMBLE_2) {
                offset++
                continue
            }
            if (length - offset < 7) return null to offset
            val flags = data[offset + 3].toInt() and 0xFF
            val opcode = data[offset + 4].toInt() and 0xFF
            val bodyLen = ((data[offset + 5].toInt() and 0xFF) shl 8) or (data[offset + 6].toInt() and 0xFF)
            if (bodyLen > MAX_BODY_LENGTH) {
                offset++
                continue
            }
            val total = bodyLen + OVERHEAD_BYTES
            if (length - offset < total) return null to offset
            if (data[offset + 7 + bodyLen] != TERMINATOR) {
                offset++
                continue
            }
            val body = data.copyOfRange(offset + 7, offset + 7 + bodyLen)
            return RcspFrame(flags, opcode, body) to (offset + total)
        }
        return null to offset
    }

    fun tryParseAttributes(data: ByteArray, startOffset: Int = 0): Map<Int, ByteArray>? {
        val map = LinkedHashMap<Int, ByteArray>()
        var i = startOffset
        while (i < data.size) {
            val count = data[i].toInt() and 0xFF
            if (count < 1 || data.size - i < count + 1) return null
            val key = data[i + 1].toInt() and 0xFF
            if (map.containsKey(key)) return null
            val value = if (count == 1) ByteArray(0) else data.copyOfRange(i + 2, i + 1 + count)
            map[key] = value
            i += count + 1
        }
        return map
    }

    fun decodeBatteryByte(raw: Byte): BatterySlot {
        val v = raw.toInt() and 0xFF
        if (v == 255 || (v and 0x7F) > 100) return BatterySlot(null, false)
        return BatterySlot(v and 0x7F, (v and 0x80) != 0)
    }

    fun parseDeviceInfoBattery(frame: RcspFrame, expectedSeq: Int): Pair<SplitBatteryReport?, String?>? {
        if (frame.opcode != OPCODE_GET_DEVICE_INFO ||
            (frame.flags and FLAG_COMMAND_BIT) != 0 ||
            frame.body.size < 2 ||
            (frame.body[1].toInt() and 0xFF) != expectedSeq
        ) {
            return null
        }
        if (frame.body[0].toInt() != 0) {
            return null to "Device rejected device-info request."
        }
        val attrs = tryParseAttributes(frame.body, 2)
            ?: return null to "Unrecognized RCSP response."
        val triple = attrs[ATTR_BATTERY_TRIPLE]
        if (triple == null || triple.size < 3) {
            return null to "Control channel replied without split battery levels."
        }
        return SplitBatteryReport(
            left = decodeBatteryByte(triple[0]),
            right = decodeBatteryByte(triple[1]),
            case = decodeBatteryByte(triple[2])
        ) to null
    }

    private fun indexOfByte(data: ByteArray, target: Byte, from: Int, to: Int): Int {
        for (i in from until to) {
            if (data[i] == target) return i
        }
        return -1
    }
}

object DeviceClassifier {
    private val audioKeywords = listOf(
        "bud", "earbud", "earphone", "headphone", "headset", "pod", "airpod",
        "tws", "audio", "sound", "wireless", "neckband", "anc", "studio",
        "in-ear", "over-ear", "freebud", "livebud", "pixel bud", "linkbud",
        "redmi", "xiaomi", "poco", "mi true", "mi ear",
        "apple", "beats", "powerbeats", "solo",
        "samsung", "galaxy", "akg",
        "sony", "wh-", "wf-", "wi-",
        "bose", "quietcomfort", "qc", "soundlink",
        "sennheiser", "momentum",
        "jbl", "tune", "wave", "live ", "tour", "reflect",
        "oneplus", "nord bud", "bullets",
        "nothing", "cmf",
        "realme", "oppo", "enco", "vivo",
        "anker", "soundcore", "liberty",
        "boat", "airdopes", "rockerz", "nirvana",
        "noise", "boult", "mivi", "ptron", "triggr",
        "jabra", "elite", "evolve",
        "marshall", "minor", "motif", "major ",
        "huawei", "honor", "edifier", "moondrop", "kz ", "fiio", "audio-technica",
        "skullcandy", "razer", "hyperx", "steelseries", "corsair", "logitech", "shokz"
    )

    fun isLikelyAudioDevice(
        name: String?,
        majorClass: Int?,
        uuids: Set<UUID>
    ): Boolean {
        if (majorClass == BluetoothClass.Device.Major.AUDIO_VIDEO) return true
        if (RcspCodec.UUID_A2DP_SINK in uuids ||
            RcspCodec.UUID_HFP in uuids ||
            RcspCodec.UUID_LE_AUDIO in uuids ||
            RcspCodec.UUID_RCSP in uuids ||
            RcspCodec.UUID_FAST_PAIR in uuids
        ) return true
        if (name.isNullOrBlank()) return false
        val lower = name.lowercase()
        return audioKeywords.any { it in lower }
    }

    fun detectBrandLabel(name: String?): String {
        if (name.isNullOrBlank()) return "Universal Audio"
        val n = name.lowercase()
        return when {
            listOf("redmi", "xiaomi", "poco", "mi true", "mi ear").any { it in n } -> "Xiaomi / Redmi"
            listOf("airpod", "beats", "powerbeats").any { it in n } -> "Apple / Beats"
            listOf("galaxy", "samsung").any { it in n } -> "Samsung Galaxy"
            listOf("sony", "wh-", "wf-", "linkbud").any { it in n } -> "Sony Audio"
            listOf("nothing", "cmf").any { it in n } -> "Nothing / CMF"
            listOf("oneplus", "bullets").any { it in n } -> "OnePlus"
            "realme" in n -> "realme"
            listOf("oppo", "enco").any { it in n } -> "OPPO"
            listOf("bose", "quietcomfort").any { it in n } -> "Bose"
            listOf("sennheiser", "momentum").any { it in n } -> "Sennheiser"
            "jbl" in n -> "JBL"
            listOf("soundcore", "anker").any { it in n } -> "Soundcore"
            listOf("boat", "airdopes", "rockerz").any { it in n } -> "boAt"
            "noise" in n -> "Noise"
            "jabra" in n -> "Jabra"
            "pixel bud" in n -> "Google Pixel"
            listOf("huawei", "freebud").any { it in n } -> "Huawei"
            "marshall" in n -> "Marshall"
            "skullcandy" in n -> "Skullcandy"
            "edifier" in n -> "Edifier"
            "boult" in n -> "Boult"
            "mivi" in n -> "Mivi"
            else -> "Universal Audio"
        }
    }
}

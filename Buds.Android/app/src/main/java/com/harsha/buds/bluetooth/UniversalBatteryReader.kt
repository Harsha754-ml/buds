package com.harsha.buds.bluetooth

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.content.Context
import android.os.Build
import com.harsha.buds.protocol.RcspCodec
import com.harsha.buds.protocol.SplitBatteryReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class ProbeOutcome(
    val message: String,
    val source: String? = null,
    val aggregatePercent: Int? = null,
    val splitBattery: SplitBatteryReport? = null
)

/**
 * Multi-layer universal battery reader for ANY Bluetooth earphone/headphone on Android:
 * 1. Hidden Android system API `BluetoothDevice.getBatteryLevel()` (HFP/Fast Pair/AT+IPHONEACCEV cache).
 * 2. Hidden `BluetoothDevice.isConnected()` helper for accurate ACL state across brands.
 * 3. Standard BLE GATT Battery Service (0x180F / 0x2A19) read-only fallback.
 * 4. RFCOMM RCSP (0000fd2d) and SPP (00001101) secure + insecure fallback for split L/R/Case levels.
 */
object UniversalBatteryReader {
    private val cachedWorkingUuid = ConcurrentHashMap<String, UUID>()

    private val getBatteryMethod by lazy {
        runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel") }.getOrNull()
    }

    private val isConnectedMethod by lazy {
        runCatching { BluetoothDevice::class.java.getMethod("isConnected") }.getOrNull()
    }

    /**
     * Reads Android's internal cached Bluetooth battery level (0..100) via reflection.
     * Works universally for almost every modern earphone brand reporting battery over HFP or Fast Pair.
     */
    fun readSystemBatteryLevel(device: BluetoothDevice): Int? {
        return try {
            val value = getBatteryMethod?.invoke(device) as? Int ?: return null
            if (value in 0..100) value else null
        } catch (_: Throwable) {
            null
        }
    }

    /** Reads Android's internal ACL connected state via reflection, returning null if unavailable. */
    fun readIsConnected(device: BluetoothDevice): Boolean? {
        return try {
            isConnectedMethod?.invoke(device) as? Boolean
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Reads standard BLE GATT Battery Service (0x180F / 0x2A19) with strict timeout and cleanup.
     */
    @SuppressLint("MissingPermission")
    suspend fun readBleGattBattery(
        context: Context,
        device: BluetoothDevice,
        timeoutMs: Long = 6500L
    ): Int? = withContext(Dispatchers.IO) {
        withTimeoutOrNull(timeoutMs) {
            suspendCancellableCoroutine { cont ->
                val finished = AtomicBoolean(false)
                var gattRef: BluetoothGatt? = null

                fun finish(value: Int?) {
                    if (finished.compareAndSet(false, true)) {
                        runCatching { gattRef?.disconnect() }
                        runCatching { gattRef?.close() }
                        if (cont.isActive) cont.resume(value)
                    }
                }

                val callback = object : BluetoothGattCallback() {
                    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                        if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                            finish(null)
                            return
                        }
                        if (newState == BluetoothProfile.STATE_CONNECTED) {
                            if (!gatt.discoverServices()) finish(null)
                        }
                    }

                    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            finish(null)
                            return
                        }
                        val service = gatt.getService(RcspCodec.UUID_BLE_BATTERY_SERVICE)
                        val characteristic = service?.getCharacteristic(RcspCodec.UUID_BLE_BATTERY_LEVEL_CHAR)
                        if (characteristic == null || !gatt.readCharacteristic(characteristic)) {
                            finish(null)
                        }
                    }

                    @Deprecated("Deprecated in API 33")
                    override fun onCharacteristicRead(
                        gatt: BluetoothGatt,
                        characteristic: BluetoothGattCharacteristic,
                        status: Int
                    ) {
                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            finish(null)
                            return
                        }
                        @Suppress("DEPRECATION")
                        val raw = characteristic.value
                        val level = raw?.firstOrNull()?.let { it.toInt() and 0xFF }
                        finish(if (level != null && level in 0..100) level else null)
                    }

                    override fun onCharacteristicRead(
                        gatt: BluetoothGatt,
                        characteristic: BluetoothGattCharacteristic,
                        value: ByteArray,
                        status: Int
                    ) {
                        if (status != BluetoothGatt.GATT_SUCCESS) {
                            finish(null)
                            return
                        }
                        val level = value.firstOrNull()?.let { it.toInt() and 0xFF }
                        finish(if (level != null && level in 0..100) level else null)
                    }
                }

                cont.invokeOnCancellation {
                    if (finished.compareAndSet(false, true)) {
                        runCatching { gattRef?.disconnect() }
                        runCatching { gattRef?.close() }
                    }
                }

                gattRef = try {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                    } else {
                        device.connectGatt(context, false, callback)
                    }
                } catch (_: Throwable) {
                    finish(null)
                    null
                }
            }
        }
    }

    /**
     * Performs a read-only RFCOMM split-battery probe (RCSP + SPP, secure + insecure socket fallback),
     * then falls back to BLE GATT (0x180F) and system HFP battery so EVERY device gets the richest data possible.
     */
    @SuppressLint("MissingPermission")
    suspend fun probeUniversal(
        context: Context,
        device: BluetoothDevice
    ): ProbeOutcome = withContext(Dispatchers.IO) {
        val address = device.address
        val uuids = prioritizedUuids(address)

        // Step 1: Attempt RFCOMM RCSP / SPP read-only split-battery query (for L/R/Case telemetry)
        val rfcommResult = withTimeoutOrNull(6500L) {
            tryRfcommSplitBattery(device, address, uuids)
        }
        if (rfcommResult != null && (rfcommResult.splitBattery != null || rfcommResult.source == "RFCOMM")) {
            return@withContext rfcommResult
        }

        // Step 2: Attempt BLE GATT Battery Service (0x180F / 0x2A19)
        val gattLevel = readBleGattBattery(context, device, timeoutMs = 5500L)
        if (gattLevel != null) {
            return@withContext ProbeOutcome(
                message = "BLE GATT Battery Service reported $gattLevel%.",
                source = "BLE GATT 0x180F",
                aggregatePercent = gattLevel
            )
        }

        // Step 3: Return system HFP / Fast Pair API level if available
        val sysLevel = readSystemBatteryLevel(device)
        if (sysLevel != null) {
            return@withContext ProbeOutcome(
                message = "System HFP / Fast Pair API reported $sysLevel% (single aggregate level).",
                source = "System API (HFP)",
                aggregatePercent = sysLevel
            )
        }

        ProbeOutcome(
            message = "No battery channel responded. Make sure the earbuds are active & out of the case."
        )
    }

    @SuppressLint("MissingPermission")
    private fun tryRfcommSplitBattery(
        device: BluetoothDevice,
        address: String,
        uuids: List<UUID>
    ): ProbeOutcome? {
        for (uuid in uuids) {
            for (insecure in listOf(false, true)) {
                val socket = try {
                    if (insecure) device.createInsecureRfcommSocketToServiceRecord(uuid)
                    else device.createRfcommSocketToServiceRecord(uuid)
                } catch (_: Throwable) {
                    continue
                }

                try {
                    socket.connect()
                    val out = socket.outputStream
                    val input = socket.inputStream
                    val seq = 1
                    out.write(RcspCodec.encode(RcspCodec.createDeviceInfoRequest(seq)))
                    out.flush()

                    val scratch = ByteArray(8192)
                    var buffered = 0
                    val temp = ByteArray(512)
                    val deadline = System.currentTimeMillis() + 3000L

                    while (buffered < scratch.size && System.currentTimeMillis() < deadline) {
                        if (input.available() <= 0) {
                            Thread.sleep(40L)
                            continue
                        }
                        val read = input.read(temp, 0, minOf(temp.size, scratch.size - buffered))
                        if (read <= 0) break
                        System.arraycopy(temp, 0, scratch, buffered, read)
                        buffered += read

                        var offset = 0
                        while (offset < buffered) {
                            val (frame, consumed) = RcspCodec.tryRead(scratch.copyOfRange(offset, buffered), buffered - offset)
                            if (consumed > 0) offset += consumed
                            if (frame == null) break

                            val ack = RcspCodec.createNotificationAck(frame)
                            if (ack != null) {
                                out.write(RcspCodec.encode(ack))
                                out.flush()
                            }

                            val parsed = RcspCodec.parseDeviceInfoBattery(frame, seq)
                            if (parsed != null) {
                                cachedWorkingUuid[address] = uuid
                                val (report, error) = parsed
                                if (report != null && report.hasAny) {
                                    val best = listOfNotNull(report.left.percent, report.right.percent).minOrNull()
                                    return ProbeOutcome(
                                        message = report.summary(),
                                        source = "RFCOMM RCSP",
                                        aggregatePercent = best,
                                        splitBattery = report
                                    )
                                }
                                return ProbeOutcome(
                                    message = error ?: "Control channel responded without split levels.",
                                    source = "RFCOMM"
                                )
                            }
                        }

                        if (offset > 0) {
                            val remaining = buffered - offset
                            if (remaining > 0) System.arraycopy(scratch, offset, scratch, 0, remaining)
                            buffered = remaining
                        }
                    }
                } catch (_: IOException) {
                    // Try next socket mode / UUID cleanly.
                } catch (_: Throwable) {
                    // Ignore unsupported UUIDs cleanly.
                } finally {
                    runCatching { socket.close() }
                }
            }
        }
        return null
    }

    private fun prioritizedUuids(address: String): List<UUID> {
        val preferred = cachedWorkingUuid[address] ?: return RcspCodec.CANDIDATE_RFCOMM_UUIDS
        return listOf(preferred) + RcspCodec.CANDIDATE_RFCOMM_UUIDS.filter { it != preferred }
    }
}

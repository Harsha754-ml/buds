package com.harsha.buds.bluetooth.adapters

import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.content.Context
import android.os.Build
import com.harsha.buds.domain.BatteryComponent
import com.harsha.buds.domain.BatteryConfidence
import com.harsha.buds.domain.BatteryFreshness
import com.harsha.buds.domain.BatteryReading
import com.harsha.buds.domain.BatterySource
import com.harsha.buds.domain.CompatibilityRegistry
import com.harsha.buds.domain.GattCharacteristicSnapshot
import com.harsha.buds.domain.GattServiceSnapshot
import com.harsha.buds.protocol.RcspCodec
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.IOException
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

data class AdapterProbeResult(
    val adapterName: String,
    val statusNote: String,
    val readings: List<BatteryReading> = emptyList(),
    val gattServices: List<GattServiceSnapshot> = emptyList(),
    val timedOut: Boolean = false,
    val unsupported: Boolean = false
)

interface ProtocolAdapter {
    val name: String
    suspend fun probe(
        context: Context,
        device: BluetoothDevice,
        uuids: Set<UUID>,
        explicitLabOverride: Boolean
    ): AdapterProbeResult
}

/**
 * Compatibility wrapper around Android's undocumented BluetoothDevice.getBatteryLevel() and isConnected()
 * methods. Never attempts to bypass Android hidden API restrictions — gracefully returns null if blocked.
 */
object GenericOsBatteryAdapter : ProtocolAdapter {
    override val name: String = "OS Bluetooth API"

    private val getBatteryMethod by lazy {
        runCatching { BluetoothDevice::class.java.getMethod("getBatteryLevel") }.getOrNull()
    }

    private val isConnectedMethod by lazy {
        runCatching { BluetoothDevice::class.java.getMethod("isConnected") }.getOrNull()
    }

    fun readBattery(device: BluetoothDevice): BatteryReading? {
        val raw = runCatching { getBatteryMethod?.invoke(device) as? Int }.getOrNull() ?: return null
        if (raw !in 0..100) return null
        val now = System.currentTimeMillis()
        return BatteryReading(
            deviceId = device.address,
            component = BatteryComponent.AGGREGATE,
            percent = raw,
            charging = null,
            source = BatterySource.OS_SYSTEM_API,
            observedAtMs = now,
            measuredAtMs = null,
            freshness = BatteryFreshness.LIVE,
            confidence = BatteryConfidence.CACHED
        )
    }

    fun readIsConnected(device: BluetoothDevice): Boolean? =
        runCatching { isConnectedMethod?.invoke(device) as? Boolean }.getOrNull()

    override suspend fun probe(
        context: Context,
        device: BluetoothDevice,
        uuids: Set<UUID>,
        explicitLabOverride: Boolean
    ): AdapterProbeResult {
        val reading = readBattery(device)
        return if (reading != null) {
            AdapterProbeResult(
                adapterName = name,
                statusNote = "OS reported ${reading.percent}% (cached/HFP-derived).",
                readings = listOf(reading)
            )
        } else {
            AdapterProbeResult(
                adapterName = name,
                statusNote = "No OS battery percentage available.",
                unsupported = true
            )
        }
    }
}

private val KnownGattNames = mapOf(
    "00001800" to "Generic Access",
    "00001801" to "Generic Attribute",
    "0000180a" to "Device Information",
    "0000180f" to "Battery Service",
    "00002a19" to "Battery Level",
    "00002a29" to "Manufacturer Name",
    "00002a24" to "Model Number",
    "00002a26" to "Firmware Revision",
    "0000fe2c" to "Google Fast Pair",
    "0000184e" to "Audio Stream Control"
)

/**
 * Standard Bluetooth SIG BLE Battery Service (0x180F / 0x2A19) adapter.
 * - Supports multiple Battery Service instances without guessing which is Left/Right/Case.
 * - Guarantees exact-once gatt.close() and handles late callbacks safely.
 * - Collects read-only service/characteristic metadata for Protocol Lab.
 */
object BleBatteryServiceAdapter : ProtocolAdapter {
    override val name: String = "BLE Battery Service (0x180F)"

    @SuppressLint("MissingPermission")
    override suspend fun probe(
        context: Context,
        device: BluetoothDevice,
        uuids: Set<UUID>,
        explicitLabOverride: Boolean
    ): AdapterProbeResult = withContext(Dispatchers.IO) {
        val result = withTimeoutOrNull(8_000L) {
            inspectAndRead(context, device)
        }
        result ?: AdapterProbeResult(
            adapterName = name,
            statusNote = "BLE GATT connection timed out (device may be Classic-only).",
            timedOut = true
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun inspectAndRead(context: Context, device: BluetoothDevice): AdapterProbeResult =
        suspendCancellableCoroutine { cont ->
            val closed = AtomicBoolean(false)
            val completed = AtomicBoolean(false)
            var gattRef: BluetoothGatt? = null

            val batteryQueue = ArrayDeque<Pair<Int, BluetoothGattCharacteristic>>()
            val collectedReadings = mutableListOf<BatteryReading>()
            var serviceSnapshots: List<GattServiceSnapshot> = emptyList()
            var activeIndex = 0

            fun closeOnce() {
                if (closed.compareAndSet(false, true)) {
                    runCatching { gattRef?.disconnect() }
                    runCatching { gattRef?.close() }
                }
            }

            fun finish(result: AdapterProbeResult) {
                if (completed.compareAndSet(false, true)) {
                    closeOnce()
                    if (cont.isActive) cont.resume(result)
                }
            }

            fun readNextBattery(gatt: BluetoothGatt) {
                val next = batteryQueue.removeFirstOrNull()
                if (next == null) {
                    val note = when {
                        collectedReadings.isNotEmpty() ->
                            "Read ${collectedReadings.size} Battery Service instance(s): " +
                                collectedReadings.joinToString { "${it.instanceLabel}: ${it.percent}%" }
                        serviceSnapshots.isNotEmpty() ->
                            "Discovered ${serviceSnapshots.size} GATT service(s); no Battery Service (0x180F)."
                        else -> "No readable GATT services found."
                    }
                    finish(
                        AdapterProbeResult(
                            adapterName = name,
                            statusNote = note,
                            readings = collectedReadings.toList(),
                            gattServices = serviceSnapshots,
                            unsupported = collectedReadings.isEmpty()
                        )
                    )
                    return
                }
                activeIndex = next.first
                val ok = runCatching { gatt.readCharacteristic(next.second) }.getOrDefault(false)
                if (!ok) readNextBattery(gatt)
            }

            fun handleBatteryValue(gatt: BluetoothGatt, value: ByteArray?, status: Int) {
                if (completed.get()) return
                if (status == BluetoothGatt.GATT_SUCCESS && value != null && value.isNotEmpty()) {
                    val raw = value[0].toInt() and 0xFF
                    if (raw in 0..100) {
                        val now = System.currentTimeMillis()
                        collectedReadings += BatteryReading(
                            deviceId = device.address,
                            component = BatteryComponent.UNKNOWN,
                            percent = raw,
                            charging = null,
                            source = BatterySource.BLE_BATTERY_SERVICE,
                            observedAtMs = now,
                            measuredAtMs = now,
                            freshness = BatteryFreshness.LIVE,
                            confidence = BatteryConfidence.STANDARD,
                            instanceLabel = "Battery #$activeIndex"
                        )
                    }
                }
                readNextBattery(gatt)
            }

            val callback = object : BluetoothGattCallback() {
                override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                    if (completed.get()) return
                    if (status != BluetoothGatt.GATT_SUCCESS || newState == BluetoothProfile.STATE_DISCONNECTED) {
                        finish(
                            AdapterProbeResult(
                                adapterName = name,
                                statusNote = "GATT disconnected (status=$status).",
                                gattServices = serviceSnapshots,
                                unsupported = true
                            )
                        )
                        return
                    }
                    if (newState == BluetoothProfile.STATE_CONNECTED) {
                        val started = runCatching { gatt.discoverServices() }.getOrDefault(false)
                        if (!started) {
                            finish(
                                AdapterProbeResult(
                                    adapterName = name,
                                    statusNote = "Could not start GATT service discovery.",
                                    unsupported = true
                                )
                            )
                        }
                    }
                }

                override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                    if (completed.get()) return
                    if (status != BluetoothGatt.GATT_SUCCESS) {
                        finish(
                            AdapterProbeResult(
                                adapterName = name,
                                statusNote = "GATT service discovery failed (status=$status).",
                                unsupported = true
                            )
                        )
                        return
                    }

                    var batteryInstance = 0
                    serviceSnapshots = gatt.services.map { svc ->
                        val shortSvc = svc.uuid.toString().substring(0, 8).lowercase()
                        val charSnaps = svc.characteristics.map { ch ->
                            val shortCh = ch.uuid.toString().substring(0, 8).lowercase()
                            if (svc.uuid == RcspCodec.UUID_BLE_BATTERY_SERVICE &&
                                ch.uuid == RcspCodec.UUID_BLE_BATTERY_LEVEL_CHAR
                            ) {
                                batteryInstance++
                                batteryQueue.addLast(batteryInstance to ch)
                            }
                            GattCharacteristicSnapshot(
                                uuid = ch.uuid.toString(),
                                name = KnownGattNames[shortCh] ?: "Characteristic 0x${shortCh.takeLast(4).uppercase()}",
                                properties = decodeProperties(ch.properties)
                            )
                        }
                        GattServiceSnapshot(
                            uuid = svc.uuid.toString(),
                            name = KnownGattNames[shortSvc] ?: "Service 0x${shortSvc.takeLast(4).uppercase()}",
                            characteristics = charSnaps
                        )
                    }

                    readNextBattery(gatt)
                }

                @Deprecated("Deprecated in API 33")
                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    status: Int
                ) {
                    @Suppress("DEPRECATION")
                    handleBatteryValue(gatt, characteristic.value, status)
                }

                override fun onCharacteristicRead(
                    gatt: BluetoothGatt,
                    characteristic: BluetoothGattCharacteristic,
                    value: ByteArray,
                    status: Int
                ) {
                    handleBatteryValue(gatt, value, status)
                }
            }

            cont.invokeOnCancellation { closeOnce() }

            gattRef = try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE)
                } else {
                    device.connectGatt(context, false, callback)
                }
            } catch (t: Throwable) {
                finish(
                    AdapterProbeResult(
                        adapterName = name,
                        statusNote = "GATT open failed: ${t.message ?: t.javaClass.simpleName}",
                        unsupported = true
                    )
                )
                null
            }
            if (gattRef == null) {
                finish(
                    AdapterProbeResult(
                        adapterName = name,
                        statusNote = "BLE GATT handle unavailable.",
                        unsupported = true
                    )
                )
            }
        }

    private fun decodeProperties(props: Int): List<String> = buildList {
        if (props and BluetoothGattCharacteristic.PROPERTY_READ != 0) add("Read")
        if (props and BluetoothGattCharacteristic.PROPERTY_WRITE != 0) add("Write")
        if (props and BluetoothGattCharacteristic.PROPERTY_WRITE_NO_RESPONSE != 0) add("WriteNoResp")
        if (props and BluetoothGattCharacteristic.PROPERTY_NOTIFY != 0) add("Notify")
        if (props and BluetoothGattCharacteristic.PROPERTY_INDICATE != 0) add("Indicate")
    }
}

/**
 * Gated read-only Xiaomi/Redmi/POCO RCSP RFCOMM adapter.
 * - Never sends RCSP frames to arbitrary generic SPP devices.
 * - Uses secure RFCOMM socket by default; insecure fallback only for explicit lab/RCSP UUID match.
 * - Aborts blocking BluetoothSocket.connect() immediately on cancellation or timeout by closing the socket.
 */
object RcspProtocolAdapter : ProtocolAdapter {
    override val name: String = "Xiaomi RCSP (RFCOMM)"

    @SuppressLint("MissingPermission")
    override suspend fun probe(
        context: Context,
        device: BluetoothDevice,
        uuids: Set<UUID>,
        explicitLabOverride: Boolean
    ): AdapterProbeResult = withContext(Dispatchers.IO) {
        val deviceName = runCatching { device.name }.getOrNull()
        if (!CompatibilityRegistry.canProbeRcsp(deviceName, uuids, explicitLabOverride)) {
            return@withContext AdapterProbeResult(
                adapterName = name,
                statusNote = "Skipped: RCSP UUID (0000fd2d) not advertised and model not verified for RCSP.",
                unsupported = true
            )
        }

        val candidateUuids = if (explicitLabOverride && RcspCodec.UUID_RCSP !in uuids) {
            listOf(RcspCodec.UUID_RCSP, RcspCodec.UUID_SPP)
        } else {
            listOf(RcspCodec.UUID_RCSP)
        }

        for (uuid in candidateUuids) {
            currentCoroutineContext().ensureActive()
            val modes = if (uuid == RcspCodec.UUID_RCSP) listOf(false, true) else listOf(false)
            for (insecure in modes) {
                currentCoroutineContext().ensureActive()
                val attempt = runSingleSocketAttempt(device, uuid, insecure)
                if (attempt != null) return@withContext attempt
            }
        }

        AdapterProbeResult(
            adapterName = name,
            statusNote = "No RCSP split-battery response received on verified channel.",
            unsupported = true
        )
    }

    @SuppressLint("MissingPermission")
    private suspend fun runSingleSocketAttempt(
        device: BluetoothDevice,
        uuid: UUID,
        insecure: Boolean
    ): AdapterProbeResult? = suspendCancellableCoroutine { cont ->
        val finished = AtomicBoolean(false)
        var socketRef: BluetoothSocket? = null

        fun closeSocket() {
            runCatching { socketRef?.close() }
        }

        fun complete(result: AdapterProbeResult?) {
            if (finished.compareAndSet(false, true)) {
                closeSocket()
                if (cont.isActive) cont.resume(result)
            }
        }

        cont.invokeOnCancellation { closeSocket() }

        val worker = Thread({
            try {
                val socket = if (insecure) device.createInsecureRfcommSocketToServiceRecord(uuid)
                else device.createRfcommSocketToServiceRecord(uuid)
                socketRef = socket

                // Blocking connect — cancelled immediately if closeSocket() is called.
                socket.connect()
                if (finished.get()) return@Thread

                val out = socket.outputStream
                val input = socket.inputStream
                val seq = 1
                out.write(RcspCodec.encode(RcspCodec.createDeviceInfoRequest(seq)))
                out.flush()

                val scratch = ByteArray(8192)
                var buffered = 0
                val temp = ByteArray(512)
                val deadline = System.currentTimeMillis() + 3_500L

                while (!finished.get() && buffered < scratch.size && System.currentTimeMillis() < deadline) {
                    val read = input.read(temp, 0, minOf(temp.size, scratch.size - buffered))
                    if (read <= 0) break
                    System.arraycopy(temp, 0, scratch, buffered, read)
                    buffered += read

                    var offset = 0
                    while (offset < buffered) {
                        val (frame, consumed) = RcspCodec.tryRead(
                            scratch.copyOfRange(offset, buffered),
                            buffered - offset
                        )
                        if (consumed > 0) offset += consumed
                        if (frame == null) break

                        RcspCodec.createNotificationAck(frame)?.let { ack ->
                            out.write(RcspCodec.encode(ack))
                            out.flush()
                        }

                        val parsed = RcspCodec.parseDeviceInfoBattery(frame, seq)
                        if (parsed != null) {
                            val (report, error) = parsed
                            if (report != null && report.hasAny) {
                                val now = System.currentTimeMillis()
                                val readings = buildList {
                                    report.left.percent?.let {
                                        add(
                                            BatteryReading(
                                                deviceId = device.address,
                                                component = BatteryComponent.LEFT,
                                                percent = it,
                                                charging = report.left.charging,
                                                source = BatterySource.RCSP_PROTOCOL,
                                                observedAtMs = now,
                                                measuredAtMs = now,
                                                freshness = BatteryFreshness.LIVE,
                                                confidence = BatteryConfidence.EXPERIMENTAL
                                            )
                                        )
                                    }
                                    report.right.percent?.let {
                                        add(
                                            BatteryReading(
                                                deviceId = device.address,
                                                component = BatteryComponent.RIGHT,
                                                percent = it,
                                                charging = report.right.charging,
                                                source = BatterySource.RCSP_PROTOCOL,
                                                observedAtMs = now,
                                                measuredAtMs = now,
                                                freshness = BatteryFreshness.LIVE,
                                                confidence = BatteryConfidence.EXPERIMENTAL
                                            )
                                        )
                                    }
                                    report.case.percent?.let {
                                        add(
                                            BatteryReading(
                                                deviceId = device.address,
                                                component = BatteryComponent.CASE,
                                                percent = it,
                                                charging = report.case.charging,
                                                source = BatterySource.RCSP_PROTOCOL,
                                                observedAtMs = now,
                                                measuredAtMs = now,
                                                freshness = BatteryFreshness.LIVE,
                                                confidence = BatteryConfidence.EXPERIMENTAL
                                            )
                                        )
                                    }
                                }
                                complete(
                                    AdapterProbeResult(
                                        adapterName = name,
                                        statusNote = "Split telemetry: ${report.summary()}",
                                        readings = readings
                                    )
                                )
                                return@Thread
                            }
                            complete(
                                AdapterProbeResult(
                                    adapterName = name,
                                    statusNote = error ?: "RCSP responded without split battery fields.",
                                    unsupported = true
                                )
                            )
                            return@Thread
                        }
                    }

                    if (offset > 0) {
                        val remaining = buffered - offset
                        if (remaining > 0) System.arraycopy(scratch, offset, scratch, 0, remaining)
                        buffered = remaining
                    }
                }
                complete(null)
            } catch (_: IOException) {
                complete(null)
            } catch (_: Throwable) {
                complete(null)
            }
        }, "buds-rcsp-${device.address.takeLast(5)}")
        worker.isDaemon = true
        worker.start()

        // Watchdog timer that actually closes the blocking socket after 5s!
        Thread({
            try {
                Thread.sleep(5_000L)
                if (!finished.get()) {
                    complete(
                        AdapterProbeResult(
                            adapterName = name,
                            statusNote = "RCSP socket timed out (${uuid.toString().substring(4, 8)}).",
                            timedOut = true
                        )
                    )
                }
            } catch (_: InterruptedException) {
            }
        }, "buds-rcsp-watchdog").apply {
            isDaemon = true
            start()
        }
    }
}

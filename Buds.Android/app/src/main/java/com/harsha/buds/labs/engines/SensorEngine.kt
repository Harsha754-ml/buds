package com.harsha.buds.labs.engines

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.BatteryManager
import kotlin.math.atan2
import kotlin.math.sqrt

data class AxisStats(
    val min: Float,
    val max: Float,
    val mean: Float,
    val stdDev: Float
)

data class SensorSample(
    val timestampNs: Long,
    val values: FloatArray,
    val accuracy: Int
)

data class BatteryTelemetry(
    val percent: Int?,
    val voltageMv: Int?,
    val batteryTempC: Float?, // Strictly battery temperature — never ambient room temp
    val currentNowUa: Int?,
    val chargingStatus: String
)

/**
 * Dynamic hardware sensor discovery, statistics, complementary filter fusion, and battery telemetry.
 * Never fabricates sensors that the device does not physically expose.
 */
object SensorEngine {
    fun unitForSensor(type: Int): String = when (type) {
        Sensor.TYPE_ACCELEROMETER, Sensor.TYPE_LINEAR_ACCELERATION, Sensor.TYPE_GRAVITY -> "m/s²"
        Sensor.TYPE_GYROSCOPE -> "rad/s"
        Sensor.TYPE_MAGNETIC_FIELD -> "µT"
        Sensor.TYPE_LIGHT -> "lux"
        Sensor.TYPE_PRESSURE -> "hPa"
        Sensor.TYPE_PROXIMITY -> "cm"
        Sensor.TYPE_RELATIVE_HUMIDITY -> "%"
        Sensor.TYPE_AMBIENT_TEMPERATURE -> "°C"
        Sensor.TYPE_STEP_COUNTER, Sensor.TYPE_STEP_DETECTOR -> "steps"
        Sensor.TYPE_ROTATION_VECTOR, Sensor.TYPE_GAME_ROTATION_VECTOR -> "quat"
        Sensor.TYPE_HEART_RATE -> "bpm"
        else -> "units"
    }

    fun computeStats(samples: List<Float>): AxisStats {
        if (samples.isEmpty()) return AxisStats(0f, 0f, 0f, 0f)
        var minV = Float.POSITIVE_INFINITY
        var maxV = Float.NEGATIVE_INFINITY
        var sum = 0.0
        for (v in samples) {
            if (!v.isFinite()) continue
            if (v < minV) minV = v
            if (v > maxV) maxV = v
            sum += v
        }
        val mean = (sum / samples.size).toFloat()
        var varSum = 0.0
        for (v in samples) {
            if (!v.isFinite()) continue
            val d = v - mean
            varSum += d * d
        }
        val std = sqrt(varSum / samples.size).toFloat()
        return AxisStats(
            min = if (minV.isFinite()) minV else 0f,
            max = if (maxV.isFinite()) maxV else 0f,
            mean = mean,
            stdDev = std
        )
    }

    /** Complementary filter update combining gyro rad/s and accel m/s² into roll/pitch (degrees). */
    fun complementaryFilterStep(
        prevRollDeg: Float,
        prevPitchDeg: Float,
        ax: Float, ay: Float, az: Float,
        gx: Float, gy: Float,
        dtSec: Float,
        alpha: Float = 0.96f
    ): Pair<Float, Float> {
        val dt = dtSec.coerceIn(0f, 0.2f)
        val accRoll = Math.toDegrees(atan2(ay.toDouble(), az.toDouble())).toFloat()
        val accPitch = Math.toDegrees(atan2((-ax).toDouble(), sqrt((ay * ay + az * az).toDouble()))).toFloat()
        val roll = alpha * (prevRollDeg + Math.toDegrees(gx.toDouble()).toFloat() * dt) + (1f - alpha) * accRoll
        val pitch = alpha * (prevPitchDeg + Math.toDegrees(gy.toDouble()).toFloat() * dt) + (1f - alpha) * accPitch
        return roll to pitch
    }

    fun readBatteryTelemetry(context: Context): BatteryTelemetry {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
        val pct = if (level >= 0 && scale > 0) (level * 100) / scale else null
        val voltage = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, -1)?.takeIf { it > 0 }
        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, Int.MIN_VALUE) ?: Int.MIN_VALUE
        val tempC = if (tempTenths != Int.MIN_VALUE && tempTenths > -500 && tempTenths < 1200) tempTenths / 10f else null
        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val currentUa = runCatching {
            val c = bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW)
            if (c != null && c != Int.MIN_VALUE) c else null
        }.getOrNull()
        val status = when (intent?.getIntExtra(BatteryManager.EXTRA_STATUS, -1)) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not charging"
            else -> "Unknown"
        }
        return BatteryTelemetry(pct, voltage, tempC, currentUa, status)
    }

    fun registerListener(
        manager: SensorManager,
        sensor: Sensor,
        delayMode: Int,
        onEvent: (SensorSample) -> Unit
    ): SensorEventListener {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                onEvent(SensorSample(event.timestamp, event.values.copyOf(), event.accuracy))
            }

            override fun onAccuracyChanged(s: Sensor?, accuracy: Int) = Unit
        }
        manager.registerListener(listener, sensor, delayMode)
        return listener
    }

    /** Formats recorded sensor samples as timestamped CSV. */
    fun toCsv(sensorName: String, unit: String, samples: List<SensorSample>): String {
        val sb = StringBuilder()
        sb.appendLine("# sensor=$sensorName, unit=$unit, calibration=platform-reported")
        sb.appendLine("timestamp_ns,accuracy,v0,v1,v2,v3")
        for (s in samples) {
            sb.append(s.timestampNs).append(',').append(s.accuracy)
            for (i in 0..3) {
                sb.append(',')
                if (i < s.values.size) sb.append(s.values[i])
            }
            sb.appendLine()
        }
        return sb.toString()
    }
}

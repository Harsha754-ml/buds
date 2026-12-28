package com.harsha.buds.labs.core

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.core.content.ContextCompat

object PermissionCoordinator {
    fun hasPermission(context: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    fun hasAll(context: Context, permissions: List<String>): Boolean =
        permissions.all { hasPermission(context, it) }

    fun missingPermissions(context: Context, permissions: List<String>): List<String> =
        permissions.filterNot { hasPermission(context, it) }

    fun rationaleFor(permission: String): String = when (permission) {
        Manifest.permission.RECORD_AUDIO ->
            "Microphone access is used only while you actively run live audio analysis, acoustics, or VAD experiments. Nothing is uploaded or recorded unless you tap Record."
        Manifest.permission.CAMERA ->
            "Camera access is used only while you run Vision, Visual Odometry, or Guided Capture experiments. Frames are processed locally and dropped unless you explicitly capture or record."
        Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION ->
            "Location permission is required by Android to read nearby Wi-Fi scan results and GNSS satellite status. Coordinates are never uploaded or saved unless you opt in."
        Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT ->
            "Bluetooth permissions are used to discover nearby BLE advertisements and read connected Buds telemetry locally."
        Manifest.permission.READ_PHONE_STATE ->
            "Phone state permission lets Android expose cellular network type and signal metadata locally. Private identifiers like IMEI are never read."
        else -> "This permission is requested only for the active local experiment."
    }

    fun openAppSettings(context: Context) {
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", context.packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }
    }
}

-keep class com.harsha.buds.** { *; }
-dontwarn android.bluetooth.**
# Preserve reflective lookup of BluetoothDevice.getBatteryLevel()
-keepclassmembers class android.bluetooth.BluetoothDevice {
    public int getBatteryLevel();
}

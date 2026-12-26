-keep class com.harsha.buds.** { *; }
-dontwarn android.bluetooth.**
# Preserve reflective lookup of OS compatibility methods (never bypasses restrictions).
-keepclassmembers class android.bluetooth.BluetoothDevice {
    public int getBatteryLevel();
    public boolean isConnected();
}

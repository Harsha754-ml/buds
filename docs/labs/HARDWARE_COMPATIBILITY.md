# Buds Labs — Hardware Compatibility Matrix

Buds Labs **never** infers hardware capabilities from device marketing names. All checks run dynamically at runtime via `CapabilityRegistry`.

| Resource / API | Android Detection Mechanism | Minimum API | Fallback / Behavior When Absent |
|---|---|---|---|
| **Microphone (PCM)** | `PackageManager.FEATURE_MICROPHONE`, `AudioRecord.getMinBufferSize` | 26 | Mark Live DSP / Acoustics / VAD unavailable; allow File/Synthetic mode |
| **Audio Output / Routes** | `AudioManager.getDevices(GET_DEVICES_OUTPUTS)` | 26 | Safe fallback warning; never auto-play loud test tones |
| **Spatializer** | `AudioManager.spatializer.immersiveAudioLevel` | 32 (S_V2) | Report `Unavailable` |
| **System Equalizer** | `Equalizer(0, 0)` runtime instantiation check | 26 | Keep UI informative with ROM caveat |
| **Camera (Front/Rear)** | `CameraManager.cameraIdList`, `CameraCharacteristics` | 26 | Allow local image file analysis in Vision Lab |
| **Camera Depth Output** | `REQUEST_AVAILABLE_CAPABILITIES_DEPTH_OUTPUT` | 26 | Report `Unavailable`; do not fabricate depth |
| **OpenGL ES 2.0 / 3.0** | `ActivityManager.deviceConfigurationInfo.reqGlEsVersion` | 26 | Software Canvas fallback for Procedural/Splatting |
| **Bluetooth Classic / LE** | `BluetoothManager.adapter`, `FEATURE_BLUETOOTH_LE` | 26 | Wireless BT tools gated cleanly; SDR stays available |
| **Wi-Fi Scanner** | `WifiManager`, `FEATURE_WIFI` | 26 | Show scan age & Android 9+ foreground throttle (4 scans / 2 min) |
| **Cellular Telemetry** | `TelephonyManager`, `FEATURE_TELEPHONY` | 26 | Hide restricted/null signal fields gracefully |
| **GNSS Raw / Status** | `LocationManager`, `FEATURE_LOCATION_GPS` | 26 | Opt-in only; sky plot requires `ACCESS_FINE_LOCATION` |
| **Motion & Env Sensors** | `SensorManager.getSensorList(Sensor.TYPE_ALL)` | 26 | Display only physically exposed sensors; never fabricate temp/baro |
| **Battery Telemetry** | `BatteryManager` sticky broadcast & properties | 26 | Null-safe display; never report battery temp as ambient temp |
| **Haptics** | `Vibrator.hasVibrator()` | 26 | Silent fallback |
| **Storage / Memory** | `StatFs`, `ActivityManager.MemoryInfo` | 26 | Enforce bounded recording buffers and `.ply` memory limits |
| **ARCore / SLAM** | Runtime class/package probe (`com.google.ar.core`) | 26 | Marked `Unavailable` unless ARCore SDK is explicitly integrated |
| **NPU / ML Accelerators** | `HardwarePropertiesManager` / runtime info (no false claims) | 26 | CPU execution reported honestly; NPU never claimed unverified |

## Platform Strategy

### Android (Primary)
- Full sensor, camera, GLSL ES, Bluetooth, Wi-Fi, GNSS, and live audio lab suite.
- Runtime permissions requested strictly when entering a feature that requires them.

### Windows (`Buds` + `Buds.Core`)
- Shared portable algorithms live in `Buds.Core/Labs/` (`DspMath`, `ProceduralMath`, `SpatialMath`, `GaussianPlyValidator`) and are validated by `Buds.Core.Tests`.
- Mobile-only hardware tools (magnetometer, barometer, proximity, GNSS sky plot, mobile BLE advertising parser) are appropriately excluded or marked Android-only.

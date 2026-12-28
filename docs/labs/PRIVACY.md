# Buds Labs — Privacy & Permissions

## Core Guarantees
- **Offline-first & local-first**: zero mandatory accounts, zero analytics, zero ads, zero telemetry, zero cloud AI uploads.
- **Network access**: unchanged from core Buds — used strictly when the user explicitly taps **Check for updates** in Settings.
- **Just-in-time permissions**: nothing is requested on startup or app install.

## Permission Mapping
| Permission | Requested Only When | Data Handling |
|---|---|---|
| `BLUETOOTH_CONNECT` / `BLUETOOTH_SCAN` (`neverForLocation`) | User runs Bluetooth/BLE tools | Read-only; redacted by default on export |
| `RECORD_AUDIO` | User taps Start in Live DSP, Acoustics Meter, or AI VAD | Processed in memory; never saved unless user exports |
| `CAMERA` | User taps Start in Vision, Visual Odometry, or Guided Capture | Dropped automatically unless user taps Capture or Export |
| `ACCESS_FINE_LOCATION` | User opens Wi-Fi/GNSS Inspector and taps Start/Refresh | Coordinates never uploaded or stored automatically |
| `ACCESS_WIFI_STATE` / `READ_PHONE_STATE` | Reading radio metadata inside Wi-Fi/Cellular Inspector | Private hardware IDs (IMEI, full BSSID) are never read or exported |

## Local Data Control
- Presets: `filesDir/labs_presets/presets_v1.json`
- Recordings: `filesDir/labs_recordings/` (bounded 200 MB soft cap; clearable from **Settings → Labs local data**)
- Exports: `cacheDir/labs_exports/` (shared only through explicit Android `FileProvider` chooser)
- Local ML Models: `filesDir/labs_models/`

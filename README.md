# Buds

A lightweight, **universal Bluetooth earbuds & headphones companion** for **Windows** and **Android** — no brand lock-in, no accounts, no telemetry.

Works across **AirPods, Galaxy Buds, Sony, Redmi / Xiaomi / POCO, OnePlus, Nothing / CMF, JBL, Bose, Sennheiser, Soundcore, boAt, Noise, realme, OPPO, Jabra, Marshall**, and generic TWS earphones.

## What's New in v0.2.0

- **Universal earphone support** — removed the hardcoded Xiaomi/Redmi-only filter on Windows and Android. Devices are classified by Bluetooth Class of Device (`AUDIO_VIDEO`), audio service UUIDs, and broad brand keywords, with an optional toggle to show every paired Bluetooth device.
- **Multi-layer universal battery engine**
  - **Android**: hidden system `BluetoothDevice.getBatteryLevel()` reflection (HFP / `AT+IPHONEACCEV` / Fast Pair cache) → live `BATTERY_LEVEL_CHANGED` broadcasts → standard **BLE GATT Battery Service (`0x180F` / `0x2A19`)** → **RFCOMM RCSP / SPP** secure + insecure split-battery probe for Left / Right / Case levels.
  - **Windows**: `System.Devices.BatteryLife` → cached `DEVPKEY_Bluetooth_Battery` across **all** `BTHENUM` / `BTHLE` / `BTHLEDEVICE` device nodes (HFP prioritized) → **BLE GATT `0x180F` / `0x2A19`** → **RFCOMM RCSP / SPP** read-only split-battery probe.
- **Native Android App (`Buds.Android`)** built with Kotlin + Jetpack Compose + **Material Design 3 Expressive** (obsidian slate & acid-lime palette matched to `logo.png`):
  - **Devices**: animated battery gauge ring, split L/R/Case rings, active output volume slider & mute toggle, profile chips (`A2DP`, `HFP`, `LE Audio`, `Fast Pair`, `RCSP`, `GATT`), and filter chips (`All Audio`, `Connected`, `All Paired`).
  - **Sound**: live system `Equalizer` with 6 presets (`Flat`, `Bass+`, `Vocal`, `Rock`, `Bright`, `Night`), `BassBoost`, `Virtualizer` spatial stage, and stereo **Find My Buds** locator tone (Left / Both / Right).
  - **Lab**: real-time Bluetooth diagnostics, UUID inspector, SDP service discovery trigger, and timestamped live event log.
- **Windows WPF overhaul & performance fixes**:
  - Obsidian slate & acid-lime theme matching `logo.png`, custom high-contrast dark `ComboBox`, L/R/Case split battery cards, mute toggle, actual output device friendly name, and universal toggle.
  - Cached CoreAudio COM endpoint (eliminates COM churn on slider drag), cached device thumbnails, cached DevNode registry paths, race-safe async refresh, zero dropdown flicker, and fast `0xFE` preamble scanning in `Buds.Core`.

## Build & Run

### Core tests (.NET 8)

```bash
dotnet test Buds.Core.Tests/Buds.Core.Tests.csproj -c Release
```

### Windows App

Requires Windows 10 2004+ / Windows 11 and the [.NET 8 Desktop Runtime (x64)](https://dotnet.microsoft.com/download/dotnet/8.0).

```powershell
dotnet run --project Buds/Buds.csproj
dotnet publish Buds/Buds.csproj -c Release -r win-x64 --self-contained false -o publish
```

### Android App (API 26–35)

```bash
cd Buds.Android
gradle :app:assembleRelease --no-daemon
```

The release APK outputs to `Buds.Android/app/build/outputs/apk/release/app-release.apk`.

## Compatibility & Limits

- Standard single aggregate battery levels work on most earphones that report battery via HFP / Fast Pair / BLE GATT.
- Individual Left / Right / Case split levels require the device to expose a supported RFCOMM RCSP control channel (e.g., compatible Xiaomi/Redmi/POCO models) and are unverified on every hardware revision.
- ANC and proprietary vendor EQ modes are not implemented over vendor protocols; the Android Sound tab uses standard Android `AudioEffect` APIs (`Equalizer`, `BassBoost`, `Virtualizer`).
- Binaries are independently signed; Android may prompt to allow installs from unknown sources, and Windows SmartScreen may warn on unsigned executables.

## Privacy

Zero telemetry, zero analytics, zero internet permission on Android. Everything runs locally against OS Bluetooth and Audio APIs.

## License

MIT; see [LICENSE](LICENSE).

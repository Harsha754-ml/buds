# Buds

A local-first, offline-first, open-source companion for **universal Bluetooth earbuds and headphones** on **Android** and **Windows**.

No ads, no analytics, no telemetry, and no accounts. Network access is used **only** when you explicitly tap **Check for updates** (queries GitHub Releases).

## Architecture (1.0)

- **`shared/`**
  - `shared/protocol-spec.md` — frame format, battery byte encoding, BLE Battery Service (`0x180F` / `0x2A19`), and protocol-gating rules.
  - `shared/compatibility-registry.json` — explicit model support levels (`hardware_verified`, `protocol_verified`, `experimental`, `unsupported`, `unknown`). Initial hardware verification target: **Redmi Buds 4 Active**.
  - `shared/test-fixtures/rcsp-vectors.json` — cross-platform byte fixtures tested by both `Buds.Core.Tests` and `Buds.Android`.
- **`Buds.Core`** (C# / .NET 8) — shared domain models, fast-scanning RCSP `FrameCodec`, TLV attribute parser, `CompatibilityRegistry`, and strict RCSP safety gate.
- **`Buds.Android`** (Kotlin / Jetpack Compose / Material 3 / DataStore / ViewModel)
  - **Buds Design System** — dark obsidian (`#0D1014` / `#15191F` / `#191E24`) & lime (`#D0F967`) theme, light mode, system mode, optional dynamic color, tabular numerals, reduced-motion support, original bundled vector illustrations, adaptive bottom bar / navigation rail.
  - **Devices** — explicit differentiated connection states, active media route vs Bluetooth profile distinction, timestamped battery freshness, favorites, local display aliases, search/tabs, and capability bottom sheet.
  - **Sound** — smooth interactive EQ response curve with 0 dB line, 9 built-in + custom JSON presets, A/B compare, reset, verified readback vs configured gains, per-device sound profiles, Bass Boost, legacy Virtualizer, Android `Spatializer` status, and **safe Find My Buds** (earbuds-removed warning, gentle amplitude, fade-in/out, immediate coroutine cancellation, mono audio check).
  - **Lab** — staged read-only diagnostics, cancellation, explicit experimental RCSP override, GATT service/characteristic inspector, SDP discovery, searchable logs, and redacted text/JSON export.
  - **Settings & About** — appearance, reduced motion, auto-apply sound profiles, diagnostic redaction default, and version info (removed from main header).
- **`Buds`** (C# / .NET 8 / WPF MVVM) — shared `BudsDesignSystem.xaml` ResourceDictionary, `MainViewModel`, gated read-only diagnostics, cached CoreAudio COM endpoint with mute + friendly output name, and cached device thumbnails.

## Build & Test

### Core & Windows

```bash
dotnet test Buds.Core.Tests/Buds.Core.Tests.csproj -c Release
dotnet build Buds/Buds.csproj -c Release --no-self-contained
```

### Android

```bash
cd Buds.Android
gradle :app:testDebugUnitTest :app:assembleRelease --no-daemon
```

## Safety & Compatibility Notes

- Proprietary RCSP frames are **never** sent to arbitrary generic SPP (`00001101`) devices unless explicitly overridden inside Protocol Lab.
- Unavailable battery levels are strictly `null` (`—`), never `0%`. Split Left/Right/Case readings are never fabricated from aggregate OS battery percentages.
- Multiple BLE Battery Service (`0x180F`) instances are reported anonymously unless verified descriptors identify them.
- Referenced open-source projects (such as `timschneeb/GalaxyBudsClient`, GPL-3.0) are not copied into this MIT repository.

## License

MIT — see [LICENSE](LICENSE).

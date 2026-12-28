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

## Buds Labs

Buds now includes **Buds Labs**, a local-first, offline-first scientific, audio, graphics, wireless, computer vision, and robotics engineering platform integrated under the **Labs** tab — with **zero new third-party runtime dependencies**, **zero cloud uploads**, and **just-in-time permissions**:

1. **DSP Lab** — live `AudioRecord` waveform, radix-2 FFT spectrum (log/linear), waterfall spectrogram, 4 window functions, pitch/harmonics, RBJ biquad filter designer with stability verification, safe amplitude-capped signal generator (+ WAV export), compressor/limiter/echo processing, BPM estimation & local constellation fingerprinting.
2. **Shader Lab** — real-time GLSL ES 2.0 `GLSurfaceView` playground with SDF raymarching, domain-warped fBm, audio-reactive harmonic field, GPU Julia set, live source editor with compile error diagnostics, touch/accelerometer uniforms & PNG export.
3. **Procedural Generation Lab** — deterministic SplitMix64 noise (Value, Perlin, Simplex, fBm, Domain Warp, Worley), terrain + droplet hydraulic erosion, Mandelbrot/Julia fractals, Voronoi, L-Systems, Game of Life, Gray-Scott reaction-diffusion, Boids, particles & simplified 2D fluid.
4. **Wireless Lab** — preserves the full **Protocol Lab** (RCSP gating, GATT, SDP, redacted logs), plus passive BLE advertisement explorer, Wi-Fi channel/band freshness inspector, Cellular metadata, GNSS polar sky plot, and software-only **Virtual SDR** (CW/AM/FM/BPSK/QPSK IQ synthesis & u8 IQ parser).
5. **Spatial & Robotics Lab** — interactive occupancy grid with optimal **A\*** & **Dijkstra** pathfinding, virtual 2D raycast LiDAR robot simulator, and experimental Camera2 visual odometry.
6. **Gaussian Splatting Lab** — real ASCII/binary-LE `.ply` and 32-byte `.splat` parser/validator, memory-capped 3D orbit/pan/zoom viewer (+ synthetic demo cloud), and Phase B guided multi-angle capture with Laplacian blur QA. (Phase C on-device training is documented as `Unsupported`.)
7. **Acoustics Lab** — uncalibrated relative dBFS meter, A-weighting, noise floor, echo lag, Schroeder RT60 estimator, and simplified shoebox Image-Source Method room simulation (Sabine/Eyring).
8. **Sensor Lab** — dynamic `SensorManager.TYPE_ALL` discovery, multi-axis charts, min/max/mean/stddev stats, complementary filter fusion, vibration FFT peak detection, battery telemetry & CSV export.
9. **Computer Vision Lab** — classical CV pipeline (Grayscale, Otsu, Gaussian blur, Sobel, Canny, Erosion/Dilation, Saturation seg, Harris corners, Motion diff) with interactive original/processed split view & live Camera2 backpressure pipeline.
10. **On-Device AI Lab** — measured CPU MatMul & FFT benchmarks, classical signal-based VAD & heuristic spectral classifier (no fabricated ML confidence or NPU claims), and SHA-256 local model storage manager.

See [`docs/labs/IMPLEMENTATION_PLAN.md`](docs/labs/IMPLEMENTATION_PLAN.md), [`docs/labs/ARCHITECTURE.md`](docs/labs/ARCHITECTURE.md), [`docs/labs/FEATURE_MATRIX.md`](docs/labs/FEATURE_MATRIX.md), [`docs/labs/KNOWN_LIMITATIONS.md`](docs/labs/KNOWN_LIMITATIONS.md), and [`docs/labs/PRIVACY.md`](docs/labs/PRIVACY.md).

## Safety & Compatibility Notes

- Proprietary RCSP frames are **never** sent to arbitrary generic SPP (`00001101`) devices unless explicitly overridden inside Protocol Lab.
- Unavailable battery levels are strictly `null` (`—`), never `0%`. Split Left/Right/Case readings are never fabricated from aggregate OS battery percentages.
- Multiple BLE Battery Service (`0x180F`) instances are reported anonymously unless verified descriptors identify them.
- Referenced open-source projects (such as `timschneeb/GalaxyBudsClient`, GPL-3.0) are not copied into this MIT repository.
- Uncalibrated smartphone microphones report relative `dBFS`, never fabricated `dB SPL`. Simulations (Virtual SDR, Robot LiDAR, Room ISM, synthetic Gaussian demo) are explicitly labeled as simulations.

## License

MIT — see [LICENSE](LICENSE).

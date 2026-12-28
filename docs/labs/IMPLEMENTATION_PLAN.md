# Buds Labs — Implementation Plan

## 1. Repository Audit Summary

Audited branch: `main` at `d73d3c0` (clean working tree). Feature branch: `feat/buds-labs`.

### Existing Structure
- `shared/` — `protocol-spec.md`, `compatibility-registry.json`, `test-fixtures/rcsp-vectors.json`
- `Buds.Core/` — .NET 8 C# library (`DomainModels.cs`, `Attributes.cs`, `DeviceClassifier.cs`, `FrameCodec.cs`, `RcspProtocol.cs`)
- `Buds.Core.Tests/` — xUnit test suite (**baseline: 33/33 passed in 158 ms** on .NET 8 runtime / .NET 10 SDK)
- `Buds/` — .NET 8 WPF MVVM desktop companion (`EnableWindowsTargeting=true`, `BudsDesignSystem.xaml`, `MainViewModel.cs`, `WindowsBattery.cs`, `AudioVolume.cs`, `UpdateChecker.cs`)
- `Buds.Android/` — Kotlin 2.0.21 / AGP 8.5.2 / Compose BOM 2024.12.01 / Material 3 / DataStore / minSdk 26 / targetSdk 35 / compileSdk 35
  - Existing screens: `DevicesScreen`, `SoundScreen`, `LabScreen` (read-only Protocol Lab), `SettingsScreen`
  - Existing engines: `BudsBluetoothManager`, `ProtocolAdapters`, `AudioLabController`, `RcspCodec`, `BudsPreferencesRepository`, `GitHubUpdater`
  - Existing dependencies: zero third-party scientific/ML/vision bloat (only AndroidX, Compose, DataStore, Coroutines)
- `.github/workflows/release.yml` — builds Windows zip (`windows-latest`) and universal Android APK (`ubuntu-latest`) on push/PR/tag.

### Verified Reusable Assets
1. `BudsTheme.kt` — obsidian dark (`#0D1014` / `#15191F` / `#191E24`) & lime (`#D0F967`) tokens, light/system themes, dynamic color toggle, tabular numerals (`tnum`), reduced motion `LocalReducedMotion`.
2. `BudsDesignSystem.xaml` — matching Windows WPF ResourceDictionary tokens.
3. `CompatibilityRegistry` & `RcspCodec` — strict protocol safety gates (`0000fd2d` or registry match or explicit Lab override).
4. `AudioLabController` — EQ, BassBoost, legacy Virtualizer, Android `Spatializer`, safe locator tone with audio focus & fade-in/out & cancellation.
5. `LabScreen` — staged read-only Bluetooth diagnostics, GATT/SDP inspector, searchable event log, redacted text/JSON export.
6. `BudsPreferencesRepository` — DataStore persistence with versioned JSON preset codec.
7. `GitHubUpdater` & `FileProvider` (`res/xml/file_paths.xml`) — opt-in release update flow.

### Technical Debt / Constraints Observed
1. No `AGENTS.md` files exist in the repository.
2. `Buds.Android` had `LabScreen` as a single monolithic Protocol Lab screen; Buds Labs needs a directory and per-Lab destinations while preserving 100% of `LabScreen` inside Wireless Lab → Bluetooth / Protocol Diagnostics.
3. `ThemeMode` supports `SYSTEM`, `DARK`, `LIGHT`; extending with `TRUE_BLACK` (OLED `#000000`) fulfills Section 6.2 without creating a competing theme.
4. `AndroidManifest.xml` currently declares Bluetooth, `MODIFY_AUDIO_SETTINGS`, `VIBRATE`, `INTERNET`, and `REQUEST_INSTALL_PACKAGES`. New runtime permissions (`RECORD_AUDIO`, `CAMERA`, `ACCESS_FINE_LOCATION`, `ACCESS_COARSE_LOCATION`, `ACCESS_WIFI_STATE`, `CHANGE_WIFI_STATE`, `ACCESS_NETWORK_STATE`, `READ_PHONE_STATE`) will be declared strictly with runtime **just-in-time** requests only when an experiment needs them.
5. `file_paths.xml` only exposes `cache/updates/`; add `cache/labs_exports/` for user-initiated CSV/JSON/WAV/PNG/PLY sharing.
6. Core APK must stay lightweight and offline-first. Heavy external runtimes (OpenCV AAR, ARCore AAR, ONNX Runtime / Whisper weights, cloud backends) are **not** forcibly bundled; pure Kotlin/Android SDK/OpenGL ES 2.0/Camera2 implementations provide real, zero-bloat functionality, with honest capability status for optional external runtimes/models.

## 2. Phased Implementation Roadmap

### Phase 0 — Audit & Foundation
- Create `docs/labs/` baseline documentation (`IMPLEMENTATION_PLAN.md`, `ARCHITECTURE.md`, `FEATURE_MATRIX.md`, `HARDWARE_COMPATIBILITY.md`).
- Extend `BudsTheme.kt` with `TRUE_BLACK` OLED theme mode and centralized semantic chart/measurement tokens (`BudsLabTokens`).
- Update `BudsApp.kt` navigation to `Devices` · `Audio` · `Labs` · `Settings` (preserving `DevicesScreen`, `SoundScreen`, `LabScreen`, `SettingsScreen`).
- Implement `labs/core/`: `LabModels.kt`, `CapabilityRegistry.kt`, `ExperimentRegistry.kt`, `PermissionCoordinator.kt`, `PresetEngine.kt`, `RecordingExportEngine.kt`.
- Implement `labs/ui/components/`: `UniversalExperimentScaffold.kt`, `LabCharts.kt`, `LearnSheet.kt`, `PermissionGateCard.kt`.

### Phase 1 — DSP, Acoustics & Sensor Labs
- Pure Kotlin `DspEngine.kt`: Cooley-Tukey Radix-2 FFT/IFFT, 4 window functions (Rectangular, Hann, Hamming, Blackman), coherent gain normalization, pitch detection (autocorrelation/YIN-inspired), harmonics, peak/RMS/crest factor, band energies, stereo balance & Pearson correlation, RBJ biquad filters (LPF/HPF/BPF/Notch/LowShelf/HighShelf/Peaking) with pole stability verification & analytic magnitude/phase response, dynamics compressor/limiter/gain/noise-gate, signal generator (sine/square/triangle/saw/white/pink/sweep/multi-tone) with safety limiter & fades, onset/BPM detection, local constellation fingerprint matcher.
- `AcousticsEngine.kt`: uncalibrated dBFS meter, A-weighting curve, background noise floor / Leq(dBFS), Schroeder RT60 estimator, echo autocorrelation, 3D shoebox Image-Source Method room simulation (Sabine/Eyring RT60 + early reflections).
- `SensorEngine.kt`: dynamic `SensorManager.TYPE_ALL` discovery, live sampling, stats (min/max/mean/stddev), 3D orientation / complementary filter fusion, vibration FFT peak detection, battery telemetry, synchronized multi-sensor CSV/JSON recording.
- `AudioCaptureEngine.kt`: `AudioRecord` PCM capture with bounded ring buffer, graceful permission denial, zero allocations in hot loops, `AudioTrack` safe signal playback with explicit start/stop & fade.
- `Buds.Core/Labs/` shared C# DSP/math primitives (`DspMath.cs`, `ProceduralMath.cs`, `Pathfinding.cs`, `GaussianPlyParser.cs`).

### Phase 2 — Graphics (Shader Lab & Procedural Generation Lab)
- `ShaderEngine.kt`: real GLSL ES 2.0 `GLSurfaceView` renderer with live compile error reporting, uniforms (`uTime`, `uResolution`, `uTouch`, `uBands`, `uAmplitude`, `uTilt`, `uParamA`, `uParamB`), built-in presets (SDF Raymarch, Domain-Warped fBm, Mandelbrot/Julia, Audio-Reactive Plasma, Touch Ripple, Gyro Horizon, Custom Editor), bounded resolution scaling, PNG export, lifecycle release.
- `ProceduralEngine.kt`: deterministic seeded PRNG (`SplitMix64`), Value/Perlin/Simplex/fBm/DomainWarp/Worley noise, Terrain heightmap + hydraulic droplet erosion, Mandelbrot/Julia, Voronoi, L-Systems, Conway's Game of Life, Gray-Scott Reaction-Diffusion, Boids, Particle Physics, simplified 2D Eulerian grid fluid.

### Phase 3 — Wireless & Virtual SDR Lab
- Preserve existing Protocol Lab (`LabScreen`) inside Wireless Lab → Bluetooth / Protocol Diagnostics.
- `WirelessEngine.kt`: BLE advertisement scanner (UUIDs, manufacturer data, TX power, RSSI history ring buffer, approximate log-distance path loss caveat), Wi-Fi scan results with channel/band chart + scan age/freshness, Cellular read-only metadata, GNSS `GnssStatus` satellite list + sky plot (explicit opt-in), and software **Virtual SDR** (complex IQ synthesis, AM/FM/BPSK/QPSK mod/demod, FFT spectrum + waterfall, WAV/float32/u8 IQ file parser).

### Phase 4 — Computer Vision & On-Device AI Labs
- `VisionEngine.kt`: reusable-buffer classical CV pipeline (grayscale, Otsu/binary threshold, separable Gaussian blur, Sobel, Canny, erosion/dilation, luminance histogram, HSV segmentation, Harris corners, sparse Lucas-Kanade optical flow, frame-diff motion tracking, Laplacian blur variance). Native Camera2 frame acquisition with backpressure / stale-frame dropping and original/processed/split comparison view.
- `AiEngine.kt`: real on-device CPU compute micro-benchmark (matmul, conv2d, FFT throughput/latency), real Voice Activity Detection (energy + ZCR + spectral flatness), heuristic spectral audio event classifier (explicitly `EXPERIMENTAL`), local model file manager (import `.onnx`/`.tflite`, SHA-256 integrity, size, delete, offline manifest).

### Phase 5 — Spatial, Robotics & Gaussian Splatting Labs
- `SpatialEngine.kt`: visual odometry demo (Harris + SAD matching + median displacement), 3D point cloud projection & orbit math, Occupancy Grid + optimal A* & Dijkstra pathfinding, 2D differential-drive Robot Simulator with simulated raycast LiDAR & obstacle avoidance, runtime ARCore/AR framework capability probe.
- `GaussianSplattingEngine.kt`: real ASCII & binary little-endian `.ply` Gaussian Splat parser + `.splat` (32-byte) parser with strict validation & memory cap; interactive 3D orbit/pan/zoom splat renderer with quality stride & scene stats; sample synthetic test scene (explicitly `SIMULATION`); Phase B guided multi-angle camera capture session manager with Laplacian blur QA & metadata JSON export. Phase C mobile training documented honestly as `UNSUPPORTED`.

### Phase 6 — Stabilization, Verification & Docs
- Expand unit tests for DSP, filters, procedural determinism, noise, pathfinding, wireless parsers, CV kernels, `.ply` parser/validator, AI VAD/hasher, presets, and existing Buds regressions.
- Run `dotnet test Buds.Core.Tests/Buds.Core.Tests.csproj -c Release` and verify `Buds/Buds.csproj`.
- Run `gradle :app:testDebugUnitTest :app:assembleRelease --no-daemon` and measure APK size.
- Complete all 11 `docs/labs/*.md` documents and update `README.md`.
- Maintain clean Git commits on `feat/buds-labs`.

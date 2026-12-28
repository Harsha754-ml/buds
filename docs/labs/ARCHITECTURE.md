# Buds Labs — Architecture

## 1. Guiding Principles
1. **Zero disruption to core Buds**: Existing Bluetooth, RCSP gating, EQ, safe locator, updater, and device screens remain intact and fast when Labs are not opened.
2. **Lazy, lifecycle-aware engines**: No Lab engine allocates audio tracks, cameras, OpenGL contexts, sensors, or scanners until the user opens that specific experiment and taps **Start** (or live preview is explicitly enabled). Leaving a screen or pausing the activity stops and releases hardware resources.
3. **Strict scientific honesty**: Every experiment declares a `FeatureClassification` (`SUPPORTED`, `DEVICE_DEPENDENT`, `EXPERIMENTAL`, `SIMULATION`, `UNAVAILABLE`). Simulations never masquerade as physical measurements.
4. **Shared engines, thin screens**: Ten Labs reuse centralized core registries, permissions, presets, recording/export, charting, and `UniversalExperimentScaffold`.
5. **Cross-platform parity without bloat**: `Buds.Core` holds portable C# implementations (`Buds.Core.Labs`) tested on .NET 8 and consumable by Windows WPF (`Buds`); `Buds.Android` holds Kotlin/Android-native implementations with identical algorithms and schemas. No unnecessary new native toolchains or heavy AARs.

## 2. Conceptual & Actual Module Layout

```text
Buds (Repository)
├── shared/
│   ├── protocol-spec.md                # Existing RCSP / BLE Battery spec
│   ├── compatibility-registry.json     # Existing hardware registry
│   └── test-fixtures/rcsp-vectors.json # Existing cross-platform fixtures
│
├── Buds.Core/                          # C# / .NET 8
│   ├── (existing domain, codec, protocol files preserved)
│   └── Labs/                           # Shared portable algorithms & schemas
│       ├── DspMath.cs                  # FFT, windows, RBJ biquad, signal gen, acoustics
│       ├── ProceduralMath.cs           # Deterministic SplitMix64, Value/Perlin noise
│       ├── SpatialMath.cs              # Grid A* & Dijkstra pathfinding
│       └── GaussianPlyValidator.cs     # PLY/splat header parser & memory guard
│
├── Buds.Core.Tests/                    # xUnit tests (existing + Labs math tests)
│
├── Buds/                               # Windows WPF MVVM companion (preserved)
│
└── Buds.Android/app/src/main/java/com/harsha/buds/
    ├── (existing audio, bluetooth, data, domain, protocol, ui, update preserved)
    └── labs/
        ├── core/
        │   ├── LabModels.kt            # Categories, classification, ExperimentSpec, Preset, Session
        │   ├── CapabilityRegistry.kt   # Runtime hardware/API capability detector
        │   ├── ExperimentRegistry.kt   # Catalog of all 10 Labs + Learn Mode docs
        │   ├── PermissionCoordinator.kt# Just-in-time permission status & rationale
        │   ├── PresetEngine.kt         # Versioned JSON presets (save/rename/dup/import/export)
        │   └── RecordingExportEngine.kt# Bounded buffers, CSV/JSON/WAV/PNG/PLY, FileProvider share
        ├── engines/
        │   ├── DspEngine.kt            # Pure Kotlin FFT, windows, biquads, gen, BPM, fingerprint
        │   ├── AudioCaptureEngine.kt   # AudioRecord + ring buffer + safe AudioTrack playback
        │   ├── AcousticsEngine.kt      # dBFS, A-weight, noise floor, RT60, ISM room sim
        │   ├── SensorEngine.kt         # Dynamic TYPE_ALL discovery, stats, fusion, vibration FFT
        │   ├── ProceduralEngine.kt     # Noise, terrain+erosion, fractals, Voronoi, L-sys, CA, RD, boids, fluid
        │   ├── ShaderEngine.kt         # GLSL ES 2.0 renderer, presets, compiler diagnostics, PNG export
        │   ├── WirelessEngine.kt       # BLE adv/GATT, Wi-Fi freshness, Cellular, GNSS sky plot, Virtual SDR
        │   ├── VisionEngine.kt         # Classical CV kernels + Camera2 analyzer w/ backpressure
        │   ├── SpatialEngine.kt        # Visual odometry, 3D projection, A*/Dijkstra, Robot+LiDAR sim
        │   ├── GaussianSplattingEngine.kt # PLY/splat parser, 3D viewer renderer, guided capture QA
        │   └── AiEngine.kt             # CPU benchmarks, VAD, spectral heuristic, local model manager
        └── ui/
            ├── LabsHost.kt             # Internal navigation (Directory -> Lab -> Experiment)
            ├── LabsDirectoryScreen.kt  # Searchable directory, Favorites, capability summary
            ├── components/
            │   ├── UniversalExperimentScaffold.kt # Shared Header/Viz/Metrics/Controls/Actions/Learn
            │   ├── LabCharts.kt        # Waveform, Spectrum, Spectrogram, Filter, MultiAxis, SkyPlot
            │   ├── LearnSheet.kt       # Theory, equations, I/O, limits, references
            │   └── PermissionGateCard.kt
            └── screens/
                ├── DspLabScreen.kt
                ├── ShaderLabScreen.kt
                ├── ProceduralLabScreen.kt
                ├── WirelessLabScreen.kt # Embeds preserved existing Protocol LabScreen
                ├── SpatialLabScreen.kt
                ├── GaussianSplattingLabScreen.kt
                ├── AcousticsLabScreen.kt
                ├── SensorLabScreen.kt
                ├── VisionLabScreen.kt
                └── AiLabScreen.kt
```

## 3. Navigation Flow

Primary navigation in `BudsApp.kt`:
- **Devices** (`DevicesScreen` — unchanged core behavior; "Open Lab" routes to Wireless Lab → Protocol Diagnostics)
- **Audio** (`SoundScreen` — unchanged core EQ, presets, A/B compare, spatializer, safe Find My Buds)
- **Labs** (`LabsHost` — Directory → 10 independent Lab destinations → Individual experiments)
- **Settings** (`SettingsScreen` — now includes `TRUE_BLACK` OLED theme option & Labs local storage summary/clear)

## 4. Data & Threading Architecture
- **UI thread**: Compose state flows updated at display-appropriate rates (capped ~20–30 Hz for charts, never per audio sample).
- **Audio thread / IO**: `AudioRecord` reads into pre-allocated `ShortArray` / `FloatArray` ring buffers on `Dispatchers.IO`; FFT runs on reusable scratch arrays. `AudioTrack` signal playback uses smooth fade-in/out and strict amplitude ceiling (`<= 0.5f` default).
- **Camera thread**: `HandlerThread` for Camera2 `ImageReader` (`YUV_420_888`) with `acquireLatestImage()` to automatically drop stale frames instead of queueing.
- **GPU thread**: `GLSurfaceView` dedicated GL thread with `RENDERMODE_WHEN_DIRTY` when paused/static and `RENDERMODE_CONTINUOUSLY` only while actively running.
- **Persistence**: Preferences & favorite experiment IDs via existing `BudsPreferencesRepository` (DataStore); experiment presets via `filesDir/labs_presets/`; recordings via `filesDir/labs_recordings/`; exports via `cacheDir/labs_exports/` + `FileProvider`.

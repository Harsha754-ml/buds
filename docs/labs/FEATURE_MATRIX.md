# Buds Labs — Feature Matrix

Status values:
- `Implemented and tested` — real implementation + automated unit tests passing
- `Implemented, hardware test pending` — real platform integration implemented, compiles cleanly, awaiting physical device verification
- `Experimental` — functional heuristic/prototype with documented limitations
- `Simulation` — software-synthesized model/demo (never presented as physical measurement)
- `Unsupported` — intentionally omitted / platform-limited with documented rationale
- `Not implemented` — planned, not yet built

| Lab | Feature / Experiment | Classification | Status | Notes |
|---|---|---|---|---|
| **Core Buds** | Bluetooth devices, battery, RCSP gating, EQ, safe locator, updater | Supported | Implemented and tested | Preserved intact |
| **Core Labs** | Capability Registry, Experiment Registry, Permissions, Presets, Export | Supported | Implemented and tested | `labs/core/*` |
| **Core Labs** | Searchable directory, Favorites, Universal Experiment Screen, Learn Mode | Supported | Implemented and tested | `LabsDirectoryScreen`, `UniversalExperimentScaffold`, `LearnSheet` |
| **DSP Lab** | Live waveform, FFT spectrum (log/lin), waterfall spectrogram, 4 windows | Supported | Implemented, hardware test pending | `DspEngine` unit-tested; live `AudioRecord` awaits device test |
| **DSP Lab** | Pitch detection, harmonics, peak/RMS/crest, band energy, centroid | Supported | Implemented and tested | Pure Kotlin `DspEngine` |
| **DSP Lab** | Biquad filters (LP/HP/BP/Notch/Shelf/Peaking) + stability + response | Supported | Implemented and tested | Verified in both Kotlin & C# (`LabsCoreMath`) |
| **DSP Lab** | Signal generator (sine/sq/tri/saw/white/pink/sweep/multi-tone) + WAV | Supported | Implemented and tested | Safety ceiling `<= 50%` FS + fades |
| **DSP Lab** | Dynamics compressor/limiter/gate/bass/echo + BPM + local fingerprint | Supported | Implemented and tested | Local buffers only (no remote recognition DB) |
| **Shader Lab** | GLSL ES 2.0 playground (SDF, fBm warp, audio rings, Julia), touch/gyro, PNG | Device dependent | Implemented, hardware test pending | `GLSurfaceView` + live compiler error reporting |
| **Shader Lab** | Video export (MP4) | Unsupported | Unsupported | Avoids heavy MediaCodec/muxer bloat in core v1 |
| **Procedural Lab** | Noise (Value, Perlin, Simplex, fBm, Domain Warp, Worley) | Supported | Implemented and tested | Deterministic SplitMix64 seeded |
| **Procedural Lab** | Terrain heightmap + hydraulic droplet erosion | Simulation | Simulation | Simplified erosion model |
| **Procedural Lab** | Geometry (Voronoi, Mandelbrot, Julia, L-Systems) | Supported | Implemented and tested | Interactive parameters |
| **Procedural Lab** | Game of Life, Gray-Scott RD, Boids, Particles, 2D dye fluid | Simulation | Simulation | Educational simplified solvers |
| **Wireless Lab** | Preserved Protocol Lab (RCSP gating, GATT, SDP, redacted logs) | Supported | Implemented and tested | Embedded unchanged from existing `LabScreen` |
| **Wireless Lab** | BLE advertisement explorer, UUIDs, RSSI history, approx path-loss | Device dependent | Implemented, hardware test pending | Read-only; no unknown GATT writes |
| **Wireless Lab** | Wi-Fi channel/band map + scan age, Cellular metadata, GNSS sky plot | Device dependent | Implemented, hardware test pending | Explicit opt-in location; scan age shown |
| **Wireless Lab** | Virtual SDR (CW/AM/FM/BPSK/QPSK IQ synth, FFT, demod, u8 IQ parser) | Simulation | Simulation | Software-only; never presented as real RF |
| **Spatial Lab** | Occupancy grid + A*/Dijkstra + Robot Simulator + Virtual LiDAR | Simulation | Simulation | Optimal pathfinding verified in unit tests |
| **Spatial Lab** | Visual odometry (Harris + SAD matching + 2D trajectory) | Experimental | Experimental | Shift recovery unit-tested; live Camera2 drift expected |
| **Spatial Lab** | ARCore SLAM / hardware depth | Unavailable | Unsupported | ARCore AAR not bundled in core APK |
| **Gaussian Splatting** | Phase A: ASCII/Binary-LE `.ply` & 32-byte `.splat` parser + 3D viewer | Supported | Implemented and tested | Memory-capped (`50,000` splats) + stride control |
| **Gaussian Splatting** | Phase A: Synthetic sample Gaussian torus cloud | Simulation | Simulation | Clearly labeled built-in test scene |
| **Gaussian Splatting** | Phase B: Guided multi-angle capture + Laplacian blur QA | Device dependent | Implemented, hardware test pending | Camera2 local frame capture |
| **Gaussian Splatting** | Phase C: On-device Gaussian training / SfM reconstruction | Unavailable | Unsupported | Documented in `KNOWN_LIMITATIONS.md` |
| **Acoustics Lab** | Uncalibrated dBFS meter, A-weighting, noise floor, echo lag, Schroeder RT60 | Supported | Implemented and tested | Core math unit-tested; mic awaits device test |
| **Acoustics Lab** | 3D shoebox Room Acoustic Simulation (ISM + Sabine/Eyring RT60) | Simulation | Simulation | Simplified specular shoebox |
| **Sensor Lab** | Dynamic `TYPE_ALL` discovery, multi-axis chart, stats, vib FFT, CSV export | Device dependent | Implemented, hardware test pending | Stats/fusion/CSV unit-tested; never fabricates sensors |
| **Vision Lab** | Classical CV (Gray, Otsu, Blur, Sobel, Canny, Morph, HSV, Harris, Motion) | Supported | Implemented and tested | Original/Processed/Split view + Camera2 |
| **Vision Lab** | Neural object detection / segmentation / monocular depth | Unavailable | Unsupported | Optional models not bundled |
| **On-Device AI** | CPU benchmarks (MatMul FP32 + FFT/IFFT wall-clock) | Supported | Implemented and tested | Never claims unverified NPU acceleration |
| **On-Device AI** | Classical VAD + heuristic spectral event label | Experimental | Experimental | Non-neural; no fake ML probabilities |
| **On-Device AI** | Local model storage manager (import + SHA-256 verification) | Supported | Implemented and tested | Ready for optional `.onnx`/`.tflite` files |
| **On-Device AI** | Bundled Whisper / neural STT / NPU execution | Unavailable | Unsupported | Large weights excluded from core APK |

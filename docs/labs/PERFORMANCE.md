# Buds Labs — Performance Engineering

## Zero Overhead When Idle
- `LabsHost` initializes `CapabilityRegistry` only when the user opens the **Labs** tab.
- Individual Lab screens are composed lazily; entering the Directory creates zero `AudioRecord`, `AudioTrack`, `CameraDevice`, `GLSurfaceView`, `SensorEventListener`, `ScanCallback`, or `GnssStatus.Callback` instances.
- All active streams release cleanly inside `DisposableEffect { onDispose { ... } }`.

## Real-Time Audio
- `AudioCaptureEngine` reads into pre-allocated `ShortArray`/`FloatArray` buffers on `Dispatchers.IO`.
- `DspEngine.magnitudeSpectrumDbfs` accepts reusable `realScratch`/`imagScratch` arrays to minimize GC churn.
- UI snapshots are throttled (~45 ms for spectrum, ~80 ms for acoustics meter, ~120 ms for VAD) rather than updating Compose per sample.

## Camera & Computer Vision
- `Camera2FrameSource` runs on a dedicated `HandlerThread` (`BudsCamera2`).
- `ImageReader` uses `acquireLatestImage()` with `maxImages = 2` to drop stale frames automatically (zero unbounded queues).
- Frame emission is rate-capped (~15 fps max) and downsampled to compact analysis grids (120×90 to 240×180).

## GPU Shaders & 3D Splatting
- Shader Lab uses native GLSL ES 2.0 via `GLSurfaceView` with zero game engine overhead.
- Pausing freezes `uTime` without destroying the context; leaving the screen calls `release()`.
- Gaussian Splatting enforces `MAX_SPLATS = 50,000` on import and supports `1× / 2× / 4×` render stride.

## Storage Limits
- Soft cap of **200 MB** enforced by `RecordingExportEngine.MAX_STORAGE_BYTES` for `filesDir/labs_recordings/`.
- Users can inspect exact usage and clear recordings inside **Settings → Labs local data**.

## Benchmark Status
No physical device profiling numbers are fabricated. On-device CPU MatMul and FFT wall-clock benchmarks are available directly inside **On-Device AI Lab**.

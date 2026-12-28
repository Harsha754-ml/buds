# Buds Labs — Known Limitations

1. **Uncalibrated microphones**: Smartphone mics cannot measure true dB SPL without an external acoustic calibrator. All live DSP and Acoustics levels are strictly relative `dBFS`.
2. **No raw RF IQ hardware access**: Standard Android Bluetooth and Wi-Fi chips do not expose general-purpose raw RF IQ streams. **Virtual SDR** is explicitly a software simulation (or imported file analyzer).
3. **Approximate BLE distance**: RSSI fluctuates with orientation, multipath, and obstacles. Estimated meters are rough log-distance approximations, never exact distances.
4. **No arbitrary system-wide DSP capture**: Buds DSP processing and effects operate on Buds-owned buffers/local files and Android's existing session-0 `Equalizer` compatibility API (OEM-dependent). Internal earbud ANC mic streams are never accessed or claimed.
5. **Gaussian Splatting Phase C (on-device training)**: Full mobile 3DGS optimization and SfM pose reconstruction require significant VRAM/CUDA/compute throughput beyond typical mobile budgets. Phase A (`.ply`/`.splat` parser + viewer) and Phase B (guided capture + Laplacian blur QA) are implemented; Phase C training is honestly classified `Unsupported`.
6. **ARCore / hardware SLAM**: Marked `Unavailable` in the core APK because the ARCore AAR is not bundled to avoid binary bloat.
7. **On-device neural AI weights**: Large models (Whisper, YOLO, MiDaS, ONNX Runtime AAR) are excluded from the core APK to keep it small and offline-friendly. The AI Lab provides real CPU benchmarks, classical VAD, heuristic spectral classification, and a SHA-256 local model storage manager.
8. **Shader video export**: MP4 export is omitted in core v1; PNG frame capture via `glReadPixels` is implemented.
9. **Simplified simulations**: Hydraulic terrain erosion, 2D dye fluid, Gray-Scott reaction-diffusion, robot LiDAR, and shoebox room acoustics are interactive educational simulations — not validated physics/CFD/hydrology solvers.
10. **Windows desktop scope**: Mobile-only hardware experiments (accelerometer/magnetometer/barometer, Camera2 CV, GNSS sky plot, mobile BLE advertising scan) are Android-only; `Buds.Core.Labs` provides shared portable math for Windows.

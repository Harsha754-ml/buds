# Buds Labs — Testing Strategy

## Automated Test Suites
1. **`.NET Core` (`Buds.Core.Tests`)**:
   - Existing 33 tests covering RCSP framing, TLV attributes, battery decoding, compatibility registry, and protocol safety gates.
   - Added `LabsCoreMathTests.cs` covering FFT peak accuracy, all 7 RBJ biquad stability & peaking gain, Sabine RT60, deterministic noise, and PLY header validation.
2. **Android Unit Tests (`Buds.Android/app/src/test/`)**:
   - Existing `BudsCoreCompatibilityTest.kt` preserving cross-platform fixture compatibility, RCSP safety gating, EQ preset matching, redaction, and updater validation.
   - Added `BudsLabsEnginesTest.kt` covering:
     - Experiment registry uniqueness & 10-lab coverage
     - DSP FFT known-sine peak accuracy, silence, and NaN sanitization
     - Biquad stability & exact gain response
     - Signal generator safety ceiling (`<= 0.50`) & RIFF WAVE header
     - Dynamics limiter clipping prevention & constellation fingerprint matching
     - Acoustics Schroeder RT60 & ISM room simulation
     - Procedural deterministic seeding, bounds, L-Systems, Game of Life
     - Wireless Wi-Fi channel mapping, Virtual SDR modulation synthesis & u8 IQ parsing
     - Vision Gaussian blur sharpness drop, all filter modes, and VO shift detection
     - Spatial A* vs Dijkstra optimality, visited-node count & virtual LiDAR rays
     - Gaussian ASCII `.ply` parse, malformed header rejection, binary `.splat` parse
     - AI VAD silence rejection, benchmark timing validity, SHA-256 hashing, sensor stats, preset JSON round trip

## Hardware Verification Checklist (Manual)
Physical smartphone verification is still required for:
- Live `AudioRecord` mic capture under real ambient audio and route changes
- Safe `AudioTrack` signal playback over Bluetooth earbuds and speaker
- `GLSurfaceView` GLSL ES 2.0 compilation on varied GPU drivers (Adreno / Mali / PowerVR)
- Live Camera2 YUV frame streaming, rotation, and front/rear switching
- Real BLE advertising scan, Wi-Fi scan throttling, and GNSS sky plot outdoors
- Real `SensorManager.TYPE_ALL` enumeration and CSV export

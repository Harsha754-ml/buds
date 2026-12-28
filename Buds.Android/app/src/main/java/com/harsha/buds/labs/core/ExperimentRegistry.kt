package com.harsha.buds.labs.core

import android.Manifest

/**
 * Central catalog of every Buds Labs experiment across all 10 Lab categories.
 */
object ExperimentRegistry {
    val ALL: List<ExperimentSpec> = listOf(
        // ── 1. DSP LAB ──────────────────────────────────────────────────────────
        ExperimentSpec(
            id = "dsp.spectrum",
            title = "Live Spectrum & Spectrogram",
            category = LabCategory.DSP,
            subCategory = "Live Analysis",
            description = "Real-time waveform, FFT spectrum analyzer (log/linear), waterfall spectrogram, pitch & harmonics.",
            classification = FeatureClassification.SUPPORTED,
            requiredCapabilities = setOf(LabCapability.MICROPHONE),
            requiredPermissions = listOf(Manifest.permission.RECORD_AUDIO),
            exportFormats = listOf(ExportFormat.CSV, ExportFormat.JSON),
            defaultParamsSummary = "44.1 kHz · N=2048 · Hann · -90 to 0 dBFS",
            learn = LearnContent(
                overview = "Transforms time-domain microphone PCM samples into the frequency domain via a radix-2 Cooley-Tukey Fast Fourier Transform (FFT).",
                principles = "Windowing reduces spectral leakage when a signal is not periodic inside the FFT frame. Coherent gain normalization preserves steady sine-wave peak levels in dBFS.",
                equation = "X[k] = Σ x[n]·w[n]·e^(-j2πkn/N),   f_k = k·f_s / N,   f_Nyquist = f_s / 2",
                inputsAndOutputs = "Input: mono 16-bit PCM from AudioRecord (or built-in synthetic test tone). Output: waveform, magnitude spectrum (dBFS), scrolling spectrogram, RMS/peak, pitch (Hz), band energies.",
                parameters = "FFT size trades frequency resolution (Δf = f_s/N) against time resolution. Rectangular has narrowest main lobe; Hann/Hamming/Blackman suppress sidelobes.",
                limitations = "Phone microphones are uncalibrated and typically roll off sub-bass (< 60 Hz) and ultrasonic frequencies. Readings are relative dBFS, not calibrated dB SPL.",
                references = listOf("Cooley & Tukey (1965), Math. Comput.", "Harris (1978), On the Use of Windows for Harmonic Analysis with the DFT")
            )
        ),
        ExperimentSpec(
            id = "dsp.filters",
            title = "Biquad Filter Designer",
            category = LabCategory.DSP,
            subCategory = "Filters",
            description = "RBJ Audio EQ biquads (LP/HP/BP/Notch/Shelf/Peaking/Parametric) with live frequency response & stability check.",
            classification = FeatureClassification.SUPPORTED,
            exportFormats = listOf(ExportFormat.JSON, ExportFormat.CSV),
            defaultParamsSummary = "Peaking EQ · 1000 Hz · +6 dB · Q=1.0 · fs=48 kHz",
            learn = LearnContent(
                overview = "Designs second-order IIR biquad filters using the Robert Bristow-Johnson (RBJ) Audio EQ Cookbook and evaluates the exact complex transfer function H(e^{jω}).",
                principles = "A biquad is BIBO-stable if and only if all poles lie strictly inside the unit circle (|a2| < 1 and |a1| < 1 + a2 for normalized Direct Form coefficients).",
                equation = "H(z) = (b0 + b1·z^-1 + b2·z^-2) / (1 + a1·z^-1 + a2·z^-2)",
                inputsAndOutputs = "Input: filter type, cutoff frequency, gain (dB), Q factor, sample rate. Output: normalized coefficients, pole stability verdict, exact magnitude (dB) and phase (deg) curves.",
                parameters = "Higher Q produces narrower bandwidth (stronger resonance). Shelf and peaking filters ignore gain when 0 dB (unity).",
                limitations = "Displays analytic mathematical response of local DSP coefficients. Does not claim universal system-wide OS or earbud firmware equalization.",
                references = listOf("Bristow-Johnson, Cookbook Formulae for Audio EQ Biquad Filter Coefficients")
            )
        ),
        ExperimentSpec(
            id = "dsp.generator",
            title = "Safe Signal Generator",
            category = LabCategory.DSP,
            subCategory = "Signal Gen",
            description = "Sine, square, triangle, sawtooth, white/pink noise, frequency sweep & multi-tone with soft limiter.",
            classification = FeatureClassification.SUPPORTED,
            requiredCapabilities = setOf(LabCapability.AUDIO_OUTPUT),
            exportFormats = listOf(ExportFormat.WAV),
            defaultParamsSummary = "440 Hz Sine · 25% amp cap · fade in/out",
            learn = LearnContent(
                overview = "Synthesizes precision test waveforms in float32 PCM with phase-continuous oscillators and Voss-McCartney pink noise filtering (-3 dB/octave).",
                principles = "Fade-in/fade-out envelopes prevent speaker clicks (DC/step discontinuities). Output amplitude is capped conservatively by default to protect hearing and transducers.",
                equation = "y_sine(t) = A · sin(2πft),   f_sweep(t) = f0 · (f1/f0)^(t/T)",
                inputsAndOutputs = "Input: waveform type, frequency, sweep range, safe gain, duration. Output: real-time AudioTrack playback (explicit Start only) or downloadable 16-bit WAV.",
                parameters = "Amplitude slider is capped at 0.50 (-6 dBFS) to prevent accidental max-volume blasts.",
                limitations = "Actual acoustic SPL depends heavily on OS media volume and connected headphones/speakers.",
                references = listOf("Smith, Mathematics of the Discrete Fourier Transform")
            )
        ),
        ExperimentSpec(
            id = "dsp.processing",
            title = "Local Audio Processor & Music Intel",
            category = LabCategory.DSP,
            subCategory = "Processing",
            description = "Compressor, limiter, noise gate, bass enhance, echo delay, BPM/onset detection & local fingerprint hash.",
            classification = FeatureClassification.SUPPORTED,
            optionalCapabilities = setOf(LabCapability.MICROPHONE),
            exportFormats = listOf(ExportFormat.JSON, ExportFormat.WAV),
            defaultParamsSummary = "Threshold -18 dBFS · Ratio 4:1 · Gate -45 dBFS",
            learn = LearnContent(
                overview = "Demonstrates real-time dynamics processing (feed-forward compressor, brickwall limiter, noise gate), delay-line echo, onset-flux BPM estimation, and constellation audio fingerprinting on local PCM buffers.",
                principles = "Onset strength measures positive frame-to-frame spectral flux. BPM estimates the dominant lag peak of the onset autocorrelation envelope between 60 and 180 BPM.",
                equation = "G_dB = min(0, (T + (L_in - T)/R) - L_in)  for L_in > T",
                inputsAndOutputs = "Input: locally synthesized multi-tone/beat signal, imported WAV, or optional mic recording. Output: processed waveform, gain reduction (dB), BPM estimate, local SHA-256 spectral-peak fingerprint.",
                parameters = "Ratio controls compression slope; threshold sets onset of gain reduction; echo delay & feedback shape discrete reflections.",
                limitations = "Processes Buds-owned audio buffers only. Does not claim global music recognition (no remote fingerprint database).",
                references = listOf("Wang (2003), An Industrial-Strength Audio Search Algorithm")
            )
        ),

        // ── 2. SHADER LAB ───────────────────────────────────────────────────────
        ExperimentSpec(
            id = "shader.playground",
            title = "GLSL ES Fragment Playground",
            category = LabCategory.SHADER,
            subCategory = "Interactive",
            description = "Real-time GPU shaders: SDF raymarch, domain warp, fractals, touch ripple, gyro tilt & live code editor.",
            classification = FeatureClassification.DEVICE_DEPENDENT,
            requiredCapabilities = setOf(LabCapability.GLES2),
            optionalCapabilities = setOf(LabCapability.ACCELEROMETER, LabCapability.MICROPHONE),
            exportFormats = listOf(ExportFormat.PNG, ExportFormat.JSON),
            defaultParamsSummary = "GLES 2.0 · 0.75× scale · Touch + Gyro uniforms",
            learn = LearnContent(
                overview = "Compiles and executes GLSL ES 2.0 fragment shaders directly on the device GPU via GLSurfaceView without any game engine overhead.",
                principles = "Every pixel runs the fragment program in parallel using uniforms: uTime, uResolution, uTouch, uTilt, uAudioAmp, uParamA, uParamB.",
                equation = "d_sphere(p, r) = ||p|| - r,   raymarch: p_{i+1} = p_i + d(p_i)·r̂",
                inputsAndOutputs = "Input: GLSL fragment source, interactive parameters, touch drag, optional accelerometer tilt. Output: live GPU surface, compiler diagnostics log, PNG snapshot.",
                parameters = "Resolution scale lowers fragment count on thermal-constrained devices. Compilation errors are caught cleanly without crashing.",
                limitations = "MP4 video export is omitted in core v1 to avoid heavy MediaCodec/muxer dependencies. Infinite loops in custom shaders are guarded by device GPU watchdog.",
                references = listOf("Inigo Quilez, Distance Functions", "OpenGL ES Shading Language 1.00 Specification")
            )
        ),

        // ── 3. PROCEDURAL GENERATION LAB ────────────────────────────────────────
        ExperimentSpec(
            id = "proc.noise_terrain",
            title = "Noise & Eroded Terrain",
            category = LabCategory.PROCEDURAL,
            subCategory = "Noise",
            description = "Deterministic Value, Perlin, Simplex, fBm, Domain Warp, Worley noise & droplet hydraulic erosion.",
            classification = FeatureClassification.SIMULATION,
            exportFormats = listOf(ExportFormat.PNG, ExportFormat.JSON),
            defaultParamsSummary = "Seed 1337 · 4 octaves · 96×96 grid",
            learn = LearnContent(
                overview = "Generates reproducible 2D scalar fields and topographic heightmaps from a 64-bit SplitMix64 seed.",
                principles = "Fractal Brownian Motion (fBm) sums octaves of coherent noise at geometrically increasing frequency (lacunarity) and decreasing amplitude (persistence). Hydraulic erosion simulates virtual rain droplets carrying sediment downhill.",
                equation = "fBm(p) = Σ persistence^i · noise(lacunarity^i · p)",
                inputsAndOutputs = "Input: algorithm, seed, scale, octaves, erosion droplets. Output: deterministic grayscale/hypsometric heightmap + elevation statistics.",
                parameters = "Same seed + parameters always yields identical output across runs.",
                limitations = "Simplified erosion model for interactive exploration — not a calibrated hydrological solver.",
                references = listOf("Perlin (2002), Improving Noise", "Worley (1996), A Cellular Texture Basis Function")
            )
        ),
        ExperimentSpec(
            id = "proc.geometry",
            title = "Fractals, Voronoi & L-Systems",
            category = LabCategory.PROCEDURAL,
            subCategory = "Geometry",
            description = "Mandelbrot & Julia escape-time fractals, Voronoi cellular diagrams, and recursive L-System flora.",
            classification = FeatureClassification.SUPPORTED,
            exportFormats = listOf(ExportFormat.PNG, ExportFormat.JSON),
            defaultParamsSummary = "Mandelbrot · 64 iter · Seeded Voronoi",
            learn = LearnContent(
                overview = "Explores mathematical complex dynamics, nearest-site spatial partitioning (Voronoi), and parallel string-rewriting grammars (L-Systems).",
                principles = "Mandelbrot iterates z_{n+1} = z_n² + c from z_0 = 0; Julia fixes c and varies z_0. L-Systems rewrite axioms using production rules interpreted by a 2D turtle.",
                equation = "z_{n+1} = z_n² + c,   escape when |z_n| > 2",
                inputsAndOutputs = "Input: fractal type, max iterations, Julia c parameter, Voronoi site count, L-system depth/angle. Output: rendered raster or vector geometry.",
                parameters = "Higher iteration counts sharpen fractal boundaries at the cost of CPU frame time.",
                limitations = "Double/float precision limits deep fractal zooms past ~10^6 magnification.",
                references = listOf("Prusinkiewicz & Lindenmayer (1990), The Algorithmic Beauty of Plants")
            )
        ),
        ExperimentSpec(
            id = "proc.simulation",
            title = "Emergent Systems & Fluid Sim",
            category = LabCategory.PROCEDURAL,
            subCategory = "Simulation",
            description = "Conway's Game of Life, Gray-Scott reaction-diffusion, Boids flocking, particle gravity & 2D Eulerian fluid.",
            classification = FeatureClassification.SIMULATION,
            exportFormats = listOf(ExportFormat.PNG, ExportFormat.JSON),
            defaultParamsSummary = "Real-time bounded grid · deterministic seed",
            learn = LearnContent(
                overview = "Runs discrete-time complex systems showing emergent patterns from simple local rules.",
                principles = "Gray-Scott integrates coupled PDEs for chemicals U and V via a 5-point/9-point Laplacian stencil. Boids combine separation, alignment, and cohesion steering vectors. The fluid solver uses simplified advection + divergence projection.",
                equation = "∂U/∂t = D_u∇²U - UV² + F(1-U),   ∂V/∂t = D_v∇²V + UV² - (F+k)V",
                inputsAndOutputs = "Input: simulation model, feed/kill or boid counts, viscosity/diffusion, speed. Output: live animated canvas & population/energy metrics.",
                parameters = "Touch canvas to perturb fluid dye, seed cells, or attract particles/boids.",
                limitations = "Simplified educational solvers — not validated computational fluid dynamics (CFD).",
                references = listOf("Reynolds (1987), Flocks, Herds, and Schools", "Pearson (1993), Complex Patterns in a Simple System")
            )
        ),

        // ── 4. WIRELESS LAB ─────────────────────────────────────────────────────
        ExperimentSpec(
            id = "wireless.protocol",
            title = "Protocol Lab (Buds Diagnostics)",
            category = LabCategory.WIRELESS,
            subCategory = "Protocol Lab",
            description = "Preserved read-only Buds diagnostics: OS battery, BLE 0x180F, gated RCSP probe, GATT/SDP inspector & logs.",
            classification = FeatureClassification.SUPPORTED,
            requiredCapabilities = setOf(LabCapability.BLUETOOTH),
            exportFormats = listOf(ExportFormat.JSON),
            defaultParamsSummary = "Read-only · RCSP strictly gated",
            learn = LearnContent(
                overview = "Runs staged read-only probes against paired Bluetooth earbuds while preserving strict RCSP safety gates.",
                principles = "Proprietary RCSP frames (FE DC BA ... EF) are never transmitted to arbitrary SPP devices unless the device advertises UUID 0000fd2d, matches the compatibility registry, or the user explicitly flips the Lab override.",
                equation = "Battery byte: charging = (b & 0x80) != 0,   percent = b & 0x7F (valid 0..100)",
                inputsAndOutputs = "Input: selected paired device. Output: staged adapter results, GATT services, SDP UUIDs, redacted text/JSON log export.",
                parameters = "Redaction masks Bluetooth MAC addresses and device names by default before export.",
                limitations = "Split L/R/Case battery is only displayed when genuinely reported by the device transport.",
                references = listOf("Buds shared/protocol-spec.md", "Bluetooth SIG GATT Battery Service 0x180F")
            )
        ),
        ExperimentSpec(
            id = "wireless.ble",
            title = "BLE Advertisement Explorer",
            category = LabCategory.WIRELESS,
            subCategory = "Bluetooth",
            description = "Read-only BLE scan, raw adv flags, service UUIDs, manufacturer IDs, RSSI history & approx path-loss.",
            classification = FeatureClassification.DEVICE_DEPENDENT,
            requiredCapabilities = setOf(LabCapability.BLUETOOTH_LE),
            requiredPermissions = listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT),
            exportFormats = listOf(ExportFormat.CSV, ExportFormat.JSON),
            defaultParamsSummary = "Passive scan · No unknown GATT writes",
            learn = LearnContent(
                overview = "Passively collects nearby Bluetooth Low Energy advertisement packets exposed by Android's BluetoothLeScanner.",
                principles = "Approximate free-space / indoor distance uses a simplified log-distance path loss model relative to TX power or calibrated 1 m RSSI.",
                equation = "d ≈ 10^((RSSI_1m - RSSI) / (10·n))",
                inputsAndOutputs = "Input: BLE scan callbacks. Output: device list, service UUIDs, manufacturer company IDs, RSSI time-series sparkline.",
                parameters = "Path-loss exponent n (2.0 free space to 3.5 indoor).",
                limitations = "RSSI fluctuates heavily with body shadowing, multipath, and antenna orientation. It is never an exact physical distance. Buds never writes to unknown GATT characteristics.",
                references = listOf("Bluetooth Core Specification — Advertising Data Types")
            )
        ),
        ExperimentSpec(
            id = "wireless.wifi_cell_gnss",
            title = "Wi-Fi, Cellular & GNSS Inspector",
            category = LabCategory.WIRELESS,
            subCategory = "Wi-Fi",
            description = "Wi-Fi channel/band plot with scan age freshness, read-only Cellular metadata & GNSS satellite sky plot.",
            classification = FeatureClassification.DEVICE_DEPENDENT,
            optionalCapabilities = setOf(LabCapability.WIFI, LabCapability.CELLULAR, LabCapability.GNSS),
            requiredPermissions = listOf(Manifest.permission.ACCESS_FINE_LOCATION),
            exportFormats = listOf(ExportFormat.CSV, ExportFormat.JSON),
            defaultParamsSummary = "Explicit opt-in · Scan age displayed",
            learn = LearnContent(
                overview = "Displays OS-exposed Wi-Fi spectrum occupancy (2.4/5/6 GHz), read-only Cellular link metadata, and live GNSS satellite constellations (GPS, GLONASS, Galileo, BeiDou) on a polar sky plot.",
                principles = "Android 9+ throttles foreground Wi-Fi scans to 4 per 2 minutes. Buds always displays scan age so cached results are never mistaken for live sweeps.",
                equation = "Polar sky projection: r = R · (1 - elevation° / 90°),   θ = azimuth° - 90°",
                inputsAndOutputs = "Input: OS radio/location callbacks (opt-in only). Output: channel bars, C/N0 table, polar sky plot, link speed.",
                parameters = "Location coordinates are only recorded if explicitly toggled by the user.",
                limitations = "Restricted hardware/SIM identifiers are never queried or fabricated. Hidden cellular fields are omitted.",
                references = listOf("Android Wi-Fi Scanning Throttling Docs", "Android GnssStatus API")
            )
        ),
        ExperimentSpec(
            id = "wireless.sdr",
            title = "Virtual SDR Workbench",
            category = LabCategory.WIRELESS,
            subCategory = "Virtual SDR",
            description = "Software-only IQ synthesis, AM/FM/BPSK/QPSK modulation & demodulation, FFT spectrum, waterfall & IQ import.",
            classification = FeatureClassification.SIMULATION,
            exportFormats = listOf(ExportFormat.CSV, ExportFormat.JSON),
            defaultParamsSummary = "Simulated IQ · fs=48 kHz · Complex FFT",
            learn = LearnContent(
                overview = "A complete software-defined radio signal lab operating on complex baseband IQ samples (I + jQ) synthesized locally or imported from raw files.",
                principles = "Standard smartphone Bluetooth/Wi-Fi chips do not expose raw arbitrary RF IQ streams. Virtual SDR lets you inspect quadrature constellations, sidebands, AM/FM modulation indices, and complex FFT waterfalls honestly as a simulation.",
                equation = "s_IQ(t) = I(t) + j·Q(t),   FM: φ(t) = 2πk_f ∫ m(τ)dτ",
                inputsAndOutputs = "Input: modulation scheme (CW/AM/FM/BPSK/QPSK), carrier offset, SNR (dB), or imported uint8/float32 IQ. Output: complex spectrum, waterfall, constellation, demodulated waveform.",
                parameters = "Adjust carrier offset, modulation depth/deviation, and AWGN noise level.",
                limitations = "SIMULATION ONLY (unless analyzing an imported IQ recording). Does NOT receive real over-the-air radio broadcasts.",
                references = listOf("Lyons, Understanding Digital Signal Processing — Quadrature Signals")
            )
        ),

        // ── 5. SPATIAL & ROBOTICS LAB ───────────────────────────────────────────
        ExperimentSpec(
            id = "spatial.robotics",
            title = "Robot Simulator & Pathfinding",
            category = LabCategory.SPATIAL,
            subCategory = "Robot Sim",
            description = "Interactive occupancy grid, A* & Dijkstra pathfinding, movable robot, obstacle painting & virtual raycast LiDAR.",
            classification = FeatureClassification.SIMULATION,
            exportFormats = listOf(ExportFormat.JSON),
            defaultParamsSummary = "20×20 grid · A* heuristic · 360° virtual LiDAR",
            learn = LearnContent(
                overview = "Simulates autonomous mobile robot mapping and navigation on a 2D occupancy grid using optimal graph search and raycast range sensing.",
                principles = "Dijkstra expands nodes by lowest accumulated cost g(n). A* adds an admissible heuristic h(n) (Euclidean/Octile) to minimize explored nodes while remaining optimal.",
                equation = "f(n) = g(n) + h(n)",
                inputsAndOutputs = "Input: tap grid to place obstacles, set start/goal, switch A* vs Dijkstra, adjust LiDAR range & speed. Output: explored frontier, shortest path, virtual laser rays, live robot pose.",
                parameters = "Sensor range, robot speed, and obstacle density.",
                limitations = "Pure virtual simulation — does not control physical robots or claim real LiDAR hardware.",
                references = listOf("Hart, Nilsson & Raphael (1968), A Formal Basis for the Heuristic Determination of Minimum Cost Paths")
            )
        ),
        ExperimentSpec(
            id = "spatial.vo",
            title = "Visual Odometry & Tracking",
            category = LabCategory.SPATIAL,
            subCategory = "Tracking",
            description = "Camera feature detection (Harris), SAD patch matching, optical flow translation & motion trajectory plot.",
            classification = FeatureClassification.EXPERIMENTAL,
            requiredCapabilities = setOf(LabCapability.CAMERA),
            requiredPermissions = listOf(Manifest.permission.CAMERA),
            exportFormats = listOf(ExportFormat.CSV, ExportFormat.JSON),
            defaultParamsSummary = "Monocular · Harris + SAD · 2D trajectory",
            learn = LearnContent(
                overview = "Estimates relative camera motion between consecutive frames by tracking high-response Harris corner patches and taking the robust median displacement vector.",
                principles = "Median filtering rejects outlier mismatches from moving objects or repetitive textures. Frame-to-frame deltas integrate into an unscaled 2D trajectory.",
                equation = "Δp = median{(x'_i - x_i, y'_i - y_i)},   P_t = P_{t-1} + Δp",
                inputsAndOutputs = "Input: live Camera2 grayscale frames (or synthetic motion test). Output: tracked feature overlay, flow vectors, integrated trajectory plot.",
                parameters = "Feature threshold and patch window radius.",
                limitations = "Experimental monocular demo: lacks metric scale, loop closure, and suffers drift. ARCore SLAM is reported Unavailable because the ARCore SDK is not bundled.",
                references = listOf("Harris & Stephens (1988), A Combined Corner and Edge Detector")
            )
        ),

        // ── 6. GAUSSIAN SPLATTING LAB ───────────────────────────────────────────
        ExperimentSpec(
            id = "gaussian.viewer",
            title = "PLY / Splat 3D Viewer & Validator",
            category = LabCategory.GAUSSIAN,
            subCategory = "3D Viewer",
            description = "Real ASCII/Binary-LE .ply & .splat parser, memory budget guard, orbit/pan/zoom 3D viewer & synthetic demo cloud.",
            classification = FeatureClassification.SUPPORTED,
            exportFormats = listOf(ExportFormat.JSON, ExportFormat.PLY),
            defaultParamsSummary = "Max 50k splats · Orbit/pan/zoom · Stride quality",
            learn = LearnContent(
                overview = "Parses real 3D Gaussian Splatting `.ply` (3DGS header: x,y,z, f_dc_0..2, opacity, scale_0..2, rot_0..3) and Antimatter15 `.splat` (32-byte records) files locally with strict memory caps.",
                principles = "Splat colors derive from zeroth-order spherical harmonic DC coefficients: C = 0.5 + C_0 · f_dc, where C_0 = 0.28209479. Opacity maps through sigmoid(α). Points are depth-sorted back-to-front for alpha compositing.",
                equation = "C_rgb = clamp(0.5 + 0.282095 · f_dc, 0, 1),   σ(x) = 1 / (1 + e^-x)",
                inputsAndOutputs = "Input: local `.ply`/`.splat` file (or clearly labeled synthetic sample cloud). Output: interactive 3D projected viewport, vertex/memory stats, header validation report.",
                parameters = "Quality stride (1×, 2×, 4×) keeps rendering responsive on constrained GPUs.",
                limitations = "Uses a lightweight projected ellipsoid/point alpha renderer rather than full tile-based CUDA EWA rasterization. On-device 3DGS training (Phase C) is unsupported due to mobile memory/VRAM/compute constraints.",
                references = listOf("Kerbl et al. (2023), 3D Gaussian Splatting for Real-Time Radiance Field Rendering")
            )
        ),
        ExperimentSpec(
            id = "gaussian.capture",
            title = "Guided Multi-Angle Capture",
            category = LabCategory.GAUSSIAN,
            subCategory = "Capture",
            description = "Phase B capture helper: camera pose checklist, real Laplacian blur QA score & local session metadata export.",
            classification = FeatureClassification.DEVICE_DEPENDENT,
            requiredCapabilities = setOf(LabCapability.CAMERA),
            requiredPermissions = listOf(Manifest.permission.CAMERA),
            exportFormats = listOf(ExportFormat.JSON, ExportFormat.PNG),
            defaultParamsSummary = "Laplacian sharpness QA · Local session folder",
            learn = LearnContent(
                overview = "Guides capturing overlapping multi-angle frames suitable for external desktop Gaussian Splatting / SfM reconstruction tools (e.g., COLMAP / Nerfstudio).",
                principles = "Blur assessment computes the variance of the 2D Laplacian operator over grayscale pixels. Higher variance indicates sharper edges; blurry frames are flagged immediately.",
                equation = "sharpness = Var(∇² I),   ∇² kernel = [0 1 0; 1 -4 1; 0 1 0]",
                inputsAndOutputs = "Input: Camera2 frames saved only when user taps Capture. Output: PNG frames + session metadata JSON stored in app-private storage.",
                parameters = "Blur threshold and target view angle ring.",
                limitations = "Phase C on-device SfM/Gaussian optimization is NOT performed on-device. Export the local capture session for offline desktop processing.",
                references = listOf("Pech-Pacheco et al. (2000), Diatom Autofocusing in Brightfield Microscopy")
            )
        ),

        // ── 7. ACOUSTICS LAB ────────────────────────────────────────────────────
        ExperimentSpec(
            id = "acoustics.meter",
            title = "Sound Level, Echo & RT60",
            category = LabCategory.ACOUSTICS,
            subCategory = "Measurement",
            description = "Uncalibrated dBFS meter, A-weighting estimate, noise floor, band distribution, echo lag & Schroeder RT60.",
            classification = FeatureClassification.SUPPORTED,
            requiredCapabilities = setOf(LabCapability.MICROPHONE),
            requiredPermissions = listOf(Manifest.permission.RECORD_AUDIO),
            exportFormats = listOf(ExportFormat.CSV, ExportFormat.JSON),
            defaultParamsSummary = "Relative dBFS · Uncalibrated warning shown",
            learn = LearnContent(
                overview = "Measures relative digital acoustic energy (RMS, Peak, Leq in dBFS), spectral band distribution, echo delay via autocorrelation, and reverberation time (RT60) via Schroeder backward integration on a captured impulse.",
                principles = "Schroeder integration squares the impulse tail and integrates backward to yield a smooth Energy Decay Curve (EDC). T20/T30 extrapolates the linear slope from -5..-25 dB or -5..-35 dB to -60 dB.",
                equation = "EDC(t) = ∫_t^∞ h²(τ)dτ,   RT60 = 3 × (t_{-25dB} - t_{-5dB}) [T20]",
                inputsAndOutputs = "Input: microphone PCM buffer. Output: live dBFS meter, min/avg/peak/floor, band chart, clap/impulse RT60 estimate.",
                parameters = "Integration window and weighting mode (Flat Z vs approximate A-weight).",
                limitations = "Uncalibrated smartphone microphones CANNOT report true dB SPL without an external calibrator. Always displays relative dBFS.",
                references = listOf("Schroeder (1965), New Method of Measuring Reverberation Time", "ISO 3382-1")
            )
        ),
        ExperimentSpec(
            id = "acoustics.room_sim",
            title = "3D Room Acoustic Simulation",
            category = LabCategory.ACOUSTICS,
            subCategory = "Room Sim",
            description = "Image-Source Method shoebox room simulator with early reflections, Sabine/Eyring RT60 & wall absorption.",
            classification = FeatureClassification.SIMULATION,
            exportFormats = listOf(ExportFormat.JSON, ExportFormat.CSV),
            defaultParamsSummary = "5.0×4.0×2.8 m · α=0.25 · ISM 1st/2nd order",
            learn = LearnContent(
                overview = "Models sound propagation inside a rectangular room using the Image-Source Method (ISM) for direct and early reflected acoustic paths.",
                principles = "Sabine and Eyring equations estimate reverberation time from room volume V and total surface absorption A = Σ S_i·α_i. Each reflection attenuates by (1 - α)^order and inverse distance 1/r.",
                equation = "RT60_Sabine = 0.161 · V / A,   RT60_Eyring = 0.161 · V / (-S · ln(1 - ᾱ))",
                inputsAndOutputs = "Input: room dimensions (L, W, H), average wall absorption α, source/listener coordinates. Output: 2D ray path diagram, simulated impulse echogram, Sabine & Eyring RT60.",
                parameters = "Room geometry, wall absorption coefficient (0.05 concrete to 0.85 acoustic foam), source & listener position.",
                limitations = "Simplified specular shoebox simulation. Omits diffraction, room modes below Schroeder frequency, and complex furniture.",
                references = listOf("Allen & Berkley (1979), Image Method for Efficiently Simulating Small-Room Acoustics")
            )
        ),

        // ── 8. SENSOR LAB ───────────────────────────────────────────────────────
        ExperimentSpec(
            id = "sensors.explorer",
            title = "Live Hardware Sensor Explorer",
            category = LabCategory.SENSORS,
            subCategory = "Live Sensors",
            description = "Dynamic discovery of all device sensors, multi-axis graphs, min/max/mean/std stats, fusion, vibration FFT & CSV export.",
            classification = FeatureClassification.DEVICE_DEPENDENT,
            exportFormats = listOf(ExportFormat.CSV, ExportFormat.JSON),
            defaultParamsSummary = "TYPE_ALL dynamic discovery · Bounded ring buffer",
            learn = LearnContent(
                overview = "Enumerates every hardware and virtual sensor reported by Android SensorManager.TYPE_ALL, displays native units/range/resolution/power, and records synchronized timestamped CSV/JSON logs.",
                principles = "When accelerometer and gyroscope are present, a complementary filter fuses high-frequency gyro integration with low-frequency gravity tilt to demonstrate orientation estimation without heavy Kalman overhead.",
                equation = "θ_fused = α·(θ_prev + ω·Δt) + (1-α)·atan2(a_y, a_z)",
                inputsAndOutputs = "Input: real Android SensorEvent streams + BatteryManager telemetry. Output: multi-axis time-series chart, summary statistics, dominant vibration FFT peak (Hz), 3D cube orientation.",
                parameters = "Configurable sampling rate (Normal / UI / Game) within OS limits.",
                limitations = "Never fabricates missing sensors. Battery temperature is labeled strictly as battery temperature, never ambient air temperature. Double-integrated acceleration is never shown as long-term position.",
                references = listOf("Android Sensors Overview Documentation")
            )
        ),

        // ── 9. COMPUTER VISION LAB ──────────────────────────────────────────────
        ExperimentSpec(
            id = "vision.classical",
            title = "Classical CV Pipeline & Camera2",
            category = LabCategory.VISION,
            subCategory = "Image Proc",
            description = "Gray, Otsu threshold, Gaussian blur, Sobel, Canny, morph, histogram, HSV seg, Harris corners & split comparison view.",
            classification = FeatureClassification.SUPPORTED,
            optionalCapabilities = setOf(LabCapability.CAMERA),
            requiredPermissions = listOf(Manifest.permission.CAMERA),
            exportFormats = listOf(ExportFormat.PNG, ExportFormat.JSON),
            defaultParamsSummary = "Reusable buffers · Original / Processed / Split",
            learn = LearnContent(
                overview = "Implements core classical computer vision operators in zero-dependency Kotlin over reusable pixel arrays, runnable on built-in test targets or live Camera2 YUV frames.",
                principles = "Canny chains Gaussian smoothing, Sobel gradients, non-maximum suppression, and dual-threshold hysteresis. Otsu finds the threshold maximizing between-class intensity variance.",
                equation = "G = √(G_x² + G_y²),   θ = atan2(G_y, G_x),   σ_B²(t) = w0·w1·(μ0 - μ1)²",
                inputsAndOutputs = "Input: live Camera2 stream (with stale-frame dropping) or synthetic calibration pattern. Output: original, processed, or interactive split-wipe comparison + luminance histogram.",
                parameters = "Filter mode, threshold/sigma, corner sensitivity, split slider.",
                limitations = "CPU-only Kotlin kernels run at reduced analysis resolution (e.g. 240×180 or 320×240) to sustain smooth frame rates without OpenCV AAR bloat.",
                references = listOf("Canny (1986), A Computational Approach to Edge Detection", "Otsu (1979), A Threshold Selection Method")
            )
        ),

        // ── 10. ON-DEVICE AI LAB ────────────────────────────────────────────────
        ExperimentSpec(
            id = "ai.suite",
            title = "AI Benchmark, VAD & Model Manager",
            category = LabCategory.AI,
            subCategory = "Benchmark",
            description = "Real CPU matmul/conv2d/FFT benchmark, classical Voice Activity Detection, spectral sound heuristic & SHA-256 model manager.",
            classification = FeatureClassification.EXPERIMENTAL,
            optionalCapabilities = setOf(LabCapability.MICROPHONE, LabCapability.ONNX_RUNTIME),
            requiredPermissions = listOf(Manifest.permission.RECORD_AUDIO),
            exportFormats = listOf(ExportFormat.JSON, ExportFormat.CSV),
            defaultParamsSummary = "CPU FP32 benchmark · No fake NPU claims",
            learn = LearnContent(
                overview = "Provides honest on-device compute benchmarking, classical signal-based Voice Activity Detection (VAD), and local model storage management with SHA-256 integrity verification.",
                principles = "VAD combines short-term frame energy (dBFS), zero-crossing rate (ZCR), and spectral flatness (geometric/arithmetic mean ratio). Benchmarks report actual wall-clock latency (ms) and throughput (GFLOPS/s).",
                equation = "SFM = exp((1/N) Σ ln P_k) / ((1/N) Σ P_k),   ZCR = (1/N) Σ |sgn(x_n) - sgn(x_{n-1})| / 2",
                inputsAndOutputs = "Input: CPU workloads, optional mic frames, or user-selected local `.onnx`/`.tflite` files. Output: measured timings, VAD active ratio, SHA-256 digest & size.",
                parameters = "Matrix dimension, VAD energy threshold.",
                limitations = "No large neural weights (Whisper/YOLO/MiDaS) are bundled in the core APK. NPU acceleration is never claimed unless an active runtime provider explicitly confirms it. Spectral event labels are heuristic only.",
                references = listOf("ONNX Runtime Mobile Docs", "ITU-T G.729 Annex B VAD Concepts")
            )
        )
    )

    fun byId(id: String): ExperimentSpec? = ALL.firstOrNull { it.id == id }
    fun byCategory(category: LabCategory): List<ExperimentSpec> = ALL.filter { it.category == category }
    fun search(query: String): List<ExperimentSpec> {
        val q = query.trim().lowercase()
        if (q.isEmpty()) return ALL
        return ALL.filter {
            it.title.lowercase().contains(q) ||
                it.description.lowercase().contains(q) ||
                it.category.title.lowercase().contains(q) ||
                it.subCategory.lowercase().contains(q)
        }
    }
}

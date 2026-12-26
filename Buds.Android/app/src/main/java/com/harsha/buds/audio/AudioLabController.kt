package com.harsha.buds.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFocusRequest
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.Spatializer
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import com.harsha.buds.data.CustomEqPreset
import com.harsha.buds.domain.AudioRoute
import com.harsha.buds.domain.AudioRouteKind
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

data class EqBandState(
    val index: Int,
    val centerHz: Int,
    val configuredMb: Int,
    val appliedMb: Int?
) {
    val label: String
        get() = if (centerHz >= 1000) {
            val k = centerHz / 1000f
            if (k % 1f == 0f) "${k.toInt()}k" else "${"%.1f".format(k)}k"
        } else "$centerHz"
}

enum class EqPreset(val id: String, val label: String, val offsets: FloatArray) {
    FLAT("flat", "Flat", floatArrayOf(0f, 0f, 0f, 0f, 0f)),
    BASS("bass", "Bass Boost", floatArrayOf(0.75f, 0.50f, 0.0f, -0.10f, 0.05f)),
    BALANCED("balanced", "Balanced", floatArrayOf(0.15f, 0.05f, 0.10f, 0.15f, 0.20f)),
    VOCAL("vocal", "Vocal", floatArrayOf(-0.20f, 0.05f, 0.55f, 0.45f, 0.10f)),
    ROCK("rock", "Rock", floatArrayOf(0.50f, 0.15f, -0.15f, 0.30f, 0.50f)),
    ELECTRONIC("electronic", "Electronic", floatArrayOf(0.65f, 0.35f, -0.10f, 0.25f, 0.55f)),
    ACOUSTIC("acoustic", "Acoustic", floatArrayOf(0.20f, 0.10f, 0.25f, 0.35f, 0.25f)),
    BRIGHT("bright", "Bright", floatArrayOf(-0.10f, 0.0f, 0.15f, 0.45f, 0.70f)),
    NIGHT("night", "Night", floatArrayOf(0.20f, 0.05f, -0.10f, -0.30f, -0.45f))
}

enum class PingChannel(val label: String) {
    LEFT("Left"),
    BOTH("Both"),
    RIGHT("Right")
}

data class AudioLabState(
    val volume: Int = 0,
    val maxVolume: Int = 15,
    val isMuted: Boolean = false,
    val isVolumeFixed: Boolean = false,
    val mediaRoute: AudioRoute = AudioRoute(),
    val commRoute: AudioRoute = AudioRoute(),
    val eqAvailable: Boolean = false,
    val eqEnabled: Boolean = false,
    val eqCompatibilityNote: String = "System-wide session-0 compatibility mode (OEM-dependent).",
    val lastEffectError: String? = null,
    val minLevelMb: Int = -1500,
    val maxLevelMb: Int = 1500,
    val bands: List<EqBandState> = emptyList(),
    val activePresetId: String = EqPreset.FLAT.id,
    val comparingOriginal: Boolean = false,
    val bassBoostAvailable: Boolean = false,
    val bassBoostEnabled: Boolean = false,
    val bassBoostApplied: Int = 0,
    val virtualizerAvailable: Boolean = false,
    val virtualizerEnabled: Boolean = false,
    val virtualizerApplied: Int = 0,
    val spatializerAvailable: Boolean = false,
    val spatializerEnabled: Boolean = false,
    val monoAudioEnabled: Boolean = false,
    val activePing: PingChannel? = null,
    val pingProgress: Float = 0f,
    val pingStatusNote: String? = null
) {
    val volumePercent: Int
        get() = if (maxVolume > 0) ((volume * 100f) / maxVolume).toInt().coerceIn(0, 100) else 0
}

class AudioLabController(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private val _state = MutableStateFlow(AudioLabState())
    val state: StateFlow<AudioLabState> = _state.asStateFlow()

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var pingJob: Job? = null
    private var activeTrack: AudioTrack? = null
    private var focusRequest: AudioFocusRequest? = null
    private var receiverRegistered = false
    private var deviceCallbackRegistered = false
    private var savedEditedGains: List<Int>? = null
    private var autoAppliedForAddress: String? = null

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            if (intent?.action == AudioManager.ACTION_AUDIO_BECOMING_NOISY) {
                stopPing("Stopped: audio route changed.")
            }
            refreshAudioState()
        }
    }

    private val audioDeviceCallback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
            refreshAudioState()
        }

        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
            stopPing("Stopped: output device disconnected.")
            refreshAudioState()
        }
    }

    private val focusListener = AudioManager.OnAudioFocusChangeListener { change ->
        if (change == AudioManager.AUDIOFOCUS_LOSS || change == AudioManager.AUDIOFOCUS_LOSS_TRANSIENT) {
            stopPing("Stopped: audio focus lost.")
        }
    }

    fun start() {
        registerReceivers()
        initEffects()
        refreshAudioState()
    }

    fun stop() {
        stopPing()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(volumeReceiver) }
            receiverRegistered = false
        }
        if (deviceCallbackRegistered) {
            runCatching { audioManager.unregisterAudioDeviceCallback(audioDeviceCallback) }
            deviceCallbackRegistered = false
        }
        releaseEffects()
    }

    private fun registerReceivers() {
        if (!receiverRegistered) {
            val filter = IntentFilter().apply {
                addAction("android.media.VOLUME_CHANGED_ACTION")
                addAction(AudioManager.ACTION_AUDIO_BECOMING_NOISY)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(volumeReceiver, filter, Context.RECEIVER_EXPORTED)
            } else {
                context.registerReceiver(volumeReceiver, filter)
            }
            receiverRegistered = true
        }
        if (!deviceCallbackRegistered) {
            audioManager.registerAudioDeviceCallback(audioDeviceCallback, Handler(Looper.getMainLooper()))
            deviceCallbackRegistered = true
        }
    }

    private fun initEffects() {
        if (equalizer != null) return
        var err: String? = null
        val eq = try {
            Equalizer(0, 0).apply { enabled = false }
        } catch (t: Throwable) {
            err = "System EQ unavailable on this device/ROM (${t.javaClass.simpleName})."
            null
        }
        equalizer = eq

        val range = eq?.let { runCatching { it.bandLevelRange }.getOrNull() }
        val minMb = range?.getOrNull(0)?.toInt() ?: -1500
        val maxMb = range?.getOrNull(1)?.toInt() ?: 1500
        val bands = if (eq != null) {
            (0 until eq.numberOfBands).map { i ->
                val idx = i.toShort()
                val hz = runCatching { eq.getCenterFreq(idx) / 1000 }.getOrDefault(0)
                val applied = runCatching { eq.getBandLevel(idx).toInt() }.getOrNull()
                EqBandState(i, hz, applied ?: 0, applied)
            }
        } else {
            emptyList()
        }

        val bb = runCatching { BassBoost(0, 0).apply { enabled = false } }.getOrNull()
        bassBoost = bb

        val virt = runCatching {
            @Suppress("DEPRECATION")
            Virtualizer(0, 0).apply { enabled = false }
        }.getOrNull()
        virtualizer = virt

        val spatialAvail = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2) {
            runCatching {
                audioManager.spatializer.immersiveAudioLevel != Spatializer.SPATIALIZER_IMMERSIVE_LEVEL_NONE
            }.getOrDefault(false)
        } else false

        val spatialOn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && spatialAvail) {
            runCatching { audioManager.spatializer.isEnabled }.getOrDefault(false)
        } else false

        val presetId = computePresetMatch(bands.map { it.appliedMb ?: it.configuredMb }, emptyList())

        @Suppress("DEPRECATION")
        val virtEnabled = virt?.enabled == true
        @Suppress("DEPRECATION")
        val virtApplied = runCatching { virt?.roundedStrength?.toInt() ?: 0 }.getOrDefault(0)

        _state.update {
            it.copy(
                eqAvailable = eq != null && bands.isNotEmpty(),
                eqEnabled = eq?.enabled == true,
                lastEffectError = err,
                minLevelMb = minMb,
                maxLevelMb = maxMb,
                bands = bands,
                activePresetId = presetId,
                bassBoostAvailable = bb != null,
                bassBoostEnabled = bb?.enabled == true,
                bassBoostApplied = runCatching { bb?.roundedStrength?.toInt() ?: 0 }.getOrDefault(0),
                virtualizerAvailable = virt != null,
                virtualizerEnabled = virtEnabled,
                virtualizerApplied = virtApplied,
                spatializerAvailable = spatialAvail,
                spatializerEnabled = spatialOn
            )
        }
    }

    private fun releaseEffects() {
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
    }

    fun refreshAudioState() {
        val currentVol = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        val maxVol = runCatching { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15)
        val muted = runCatching { audioManager.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(currentVol == 0)
        val fixed = runCatching { audioManager.isVolumeFixed }.getOrDefault(false)
        val mono = runCatching {
            Settings.System.getInt(context.contentResolver, "master_mono", 0) == 1
        }.getOrDefault(false)

        val mediaRoute = detectMediaRoute()
        val commRoute = detectCommRoute()

        val spatialOn = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S_V2 && _state.value.spatializerAvailable) {
            runCatching { audioManager.spatializer.isEnabled }.getOrDefault(false)
        } else false

        _state.update {
            it.copy(
                volume = currentVol,
                maxVolume = maxVol,
                isMuted = muted,
                isVolumeFixed = fixed,
                mediaRoute = mediaRoute,
                commRoute = commRoute,
                monoAudioEnabled = mono,
                spatializerEnabled = spatialOn
            )
        }
    }

    private fun detectMediaRoute(): AudioRoute {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build()
            val devices = runCatching { audioManager.getAudioDevicesForAttributes(attrs) }.getOrNull().orEmpty()
            val primary = devices.firstOrNull()
            if (primary != null) {
                return deviceInfoToRoute(primary, isMedia = true, confirmed = true)
            }
        }

        // Older Android versions cannot confirm exact active media routing solely from getDevices.
        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val bt = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && it.type == AudioDeviceInfo.TYPE_BLE_HEADSET)
        }
        return if (bt != null) {
            deviceInfoToRoute(bt, isMedia = true, confirmed = false)
        } else {
            AudioRoute(AudioRouteKind.BUILT_IN_SPEAKER, "Phone speaker (unconfirmed)", null, confirmed = false)
        }
    }

    private fun detectCommRoute(): AudioRoute {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            val dev = runCatching { audioManager.communicationDevice }.getOrNull()
            if (dev != null) return deviceInfoToRoute(dev, isMedia = false, confirmed = true)
        }
        return AudioRoute(AudioRouteKind.UNKNOWN, "No active call route", null, confirmed = false)
    }

    private fun deviceInfoToRoute(info: AudioDeviceInfo, isMedia: Boolean, confirmed: Boolean): AudioRoute {
        val name = info.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Audio output"
        val addr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            runCatching { info.address }.getOrNull()?.takeIf { it.isNotBlank() && it != "00:00:00:00:00:00" }
        } else null

        val kind = when (info.type) {
            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
            AudioDeviceInfo.TYPE_BLE_HEADSET,
            AudioDeviceInfo.TYPE_BLE_SPEAKER -> if (isMedia) AudioRouteKind.BLUETOOTH_MEDIA else AudioRouteKind.BLUETOOTH_COMMUNICATION
            AudioDeviceInfo.TYPE_BLUETOOTH_SCO -> AudioRouteKind.BLUETOOTH_COMMUNICATION
            AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> AudioRouteKind.WIRED
            AudioDeviceInfo.TYPE_USB_HEADSET,
            AudioDeviceInfo.TYPE_USB_DEVICE -> AudioRouteKind.USB
            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER -> AudioRouteKind.BUILT_IN_SPEAKER
            else -> AudioRouteKind.UNKNOWN
        }
        return AudioRoute(kind, name, addr, confirmed)
    }

    fun setVolumePercent(percent: Int) {
        if (_state.value.isVolumeFixed) return
        val max = _state.value.maxVolume
        val target = ((percent.coerceIn(0, 100) / 100f) * max).toInt()
        runCatching { audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0) }
        refreshAudioState()
    }

    fun toggleMute() {
        if (_state.value.isVolumeFixed) return
        val muteNow = !_state.value.isMuted
        runCatching {
            audioManager.adjustStreamVolume(
                AudioManager.STREAM_MUSIC,
                if (muteNow) AudioManager.ADJUST_MUTE else AudioManager.ADJUST_UNMUTE,
                0
            )
        }
        refreshAudioState()
    }

    fun setEqEnabled(enabled: Boolean) {
        val eq = equalizer ?: return
        val result = runCatching {
            eq.enabled = enabled
            eq.enabled
        }
        result.onSuccess { actual ->
            _state.update { it.copy(eqEnabled = actual, lastEffectError = null) }
        }.onFailure { t ->
            _state.update { it.copy(lastEffectError = "Could not toggle EQ: ${t.message ?: t.javaClass.simpleName}") }
        }
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int, customPresets: List<CustomEqPreset>) {
        val eq = equalizer ?: return
        val clamped = levelMb.coerceIn(_state.value.minLevelMb, _state.value.maxLevelMb)
        savedEditedGains = null
        val applied = runCatching {
            if (!eq.enabled) eq.enabled = true
            eq.setBandLevel(bandIndex.toShort(), clamped.toShort())
            eq.getBandLevel(bandIndex.toShort()).toInt()
        }
        applied.onSuccess { readBack ->
            _state.update { current ->
                val updated = current.bands.map {
                    if (it.index == bandIndex) it.copy(configuredMb = clamped, appliedMb = readBack) else it
                }
                val presetId = computePresetMatch(updated.map { it.appliedMb ?: it.configuredMb }, customPresets)
                current.copy(
                    eqEnabled = runCatching { eq.enabled }.getOrDefault(current.eqEnabled),
                    bands = updated,
                    activePresetId = presetId,
                    comparingOriginal = false,
                    lastEffectError = null
                )
            }
        }.onFailure { t ->
            _state.update { it.copy(lastEffectError = "Band update failed: ${t.message ?: t.javaClass.simpleName}") }
        }
    }

    fun applyBuiltInPreset(preset: EqPreset) {
        val eq = equalizer ?: return
        val minMb = _state.value.minLevelMb
        val maxMb = _state.value.maxLevelMb
        val currentBands = _state.value.bands
        savedEditedGains = null

        val targetGains = mapOffsetsToBands(preset.offsets, currentBands.size, minMb, maxMb)
        applyGainsInternal(eq, targetGains, preset.id)
    }

    fun applyCustomPreset(preset: CustomEqPreset) {
        val eq = equalizer ?: return
        val currentBands = _state.value.bands
        savedEditedGains = null

        val targetGains = currentBands.indices.map { i ->
            val raw = preset.gainsMb.getOrElse(i) { 0 }
            raw.coerceIn(_state.value.minLevelMb, _state.value.maxLevelMb)
        }
        applyGainsInternal(eq, targetGains, preset.id)
    }

    fun resetEqToFlat() {
        applyBuiltInPreset(EqPreset.FLAT)
    }

    fun toggleCompareOriginal() {
        val eq = equalizer ?: return
        val currentlyComparing = _state.value.comparingOriginal
        if (!currentlyComparing) {
            savedEditedGains = _state.value.bands.map { it.appliedMb ?: it.configuredMb }
            val zeros = List(_state.value.bands.size) { 0 }
            applyGainsInternal(eq, zeros, EqPreset.FLAT.id, keepComparing = true)
        } else {
            val restore = savedEditedGains ?: return
            savedEditedGains = null
            applyGainsInternal(eq, restore, "custom", keepComparing = false)
        }
    }

    private fun applyGainsInternal(eq: Equalizer, targetGains: List<Int>, presetId: String, keepComparing: Boolean = false) {
        var firstErr: String? = null
        val enabledNow = runCatching {
            eq.enabled = true
            eq.enabled
        }.getOrElse {
            firstErr = "Could not enable EQ: ${it.message}"
            false
        }

        val updated = _state.value.bands.mapIndexed { idx, band ->
            val target = targetGains.getOrElse(idx) { 0 }.coerceIn(_state.value.minLevelMb, _state.value.maxLevelMb)
            val readBack = runCatching {
                eq.setBandLevel(idx.toShort(), target.toShort())
                eq.getBandLevel(idx.toShort()).toInt()
            }.getOrElse {
                if (firstErr == null) firstErr = "EQ rejected band ${idx + 1}: ${it.message}"
                null
            }
            band.copy(configuredMb = target, appliedMb = readBack)
        }

        _state.update {
            it.copy(
                eqEnabled = enabledNow,
                bands = updated,
                activePresetId = if (firstErr == null) presetId else it.activePresetId,
                comparingOriginal = keepComparing,
                lastEffectError = firstErr
            )
        }
    }

    fun maybeAutoApplyProfile(
        autoApplyEnabled: Boolean,
        deviceAddress: String?,
        profiles: Map<String, String>,
        customPresets: List<CustomEqPreset>
    ) {
        if (!autoApplyEnabled || deviceAddress.isNullOrBlank() || !_state.value.eqAvailable) return
        if (deviceAddress == autoAppliedForAddress) return
        val route = _state.value.mediaRoute
        if (!route.confirmed || route.matchedAddress?.equals(deviceAddress, ignoreCase = true) != true) return

        val key = profiles[deviceAddress] ?: return
        val builtIn = EqPreset.entries.firstOrNull { it.id == key }
        if (builtIn != null) {
            applyBuiltInPreset(builtIn)
            autoAppliedForAddress = deviceAddress
            return
        }
        val custom = customPresets.firstOrNull { it.id == key }
        if (custom != null) {
            applyCustomPreset(custom)
            autoAppliedForAddress = deviceAddress
        }
    }

    fun setBassBoost(strength: Int) {
        val bb = bassBoost ?: return
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            bb.enabled = clamped > 0
            bb.setStrength(clamped.toShort())
            _state.update {
                it.copy(
                    bassBoostEnabled = bb.enabled,
                    bassBoostApplied = bb.roundedStrength.toInt(),
                    lastEffectError = null
                )
            }
        }.onFailure { t ->
            _state.update { it.copy(lastEffectError = "Bass boost failed: ${t.message}") }
        }
    }

    fun setVirtualizer(strength: Int) {
        val virt = virtualizer ?: return
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            @Suppress("DEPRECATION")
            virt.enabled = clamped > 0
            @Suppress("DEPRECATION")
            virt.setStrength(clamped.toShort())
            @Suppress("DEPRECATION")
            _state.update {
                it.copy(
                    virtualizerEnabled = virt.enabled,
                    virtualizerApplied = virt.roundedStrength.toInt(),
                    lastEffectError = null
                )
            }
        }.onFailure { t ->
            _state.update { it.copy(lastEffectError = "Virtualizer failed: ${t.message}") }
        }
    }

    /**
     * Safe active-route locator chirp:
     * - Conservative amplitude (30% of full scale), never raises system volume.
     * - Short duration (1.8s) with smooth fade-in / fade-out.
     * - Cancellation-aware coroutine (zero Thread.sleep) stopping and releasing AudioTrack immediately.
     * - Checks mono audio accessibility setting and warns if L/R isolation cannot be guaranteed.
     */
    fun playSafeLocator(channel: PingChannel) {
        if (_state.value.activePing == channel) {
            stopPing("Stopped by user.")
            return
        }
        stopPing()

        val route = _state.value.mediaRoute
        if (route.kind == AudioRouteKind.BUILT_IN_SPEAKER && route.confirmed) {
            _state.update {
                it.copy(pingStatusNote = "Refused: active route is the phone speaker, not your earbuds.")
            }
            return
        }

        val monoWarning = if (_state.value.monoAudioEnabled && channel != PingChannel.BOTH) {
            "Mono audio is ON — both earbuds will play."
        } else null

        if (!requestAudioFocus()) {
            _state.update { it.copy(pingStatusNote = "Could not acquire audio focus for locator sound.") }
            return
        }

        _state.update {
            it.copy(
                activePing = channel,
                pingProgress = 0f,
                pingStatusNote = monoWarning ?: "Playing gentle locator tone on ${channel.label.lowercase()}…"
            )
        }

        pingJob = scope.launch {
            val sampleRate = 44_100
            val durationMs = 1_800L
            val totalSamples = ((sampleRate * durationMs) / 1000L).toInt()
            val pcm = ShortArray(totalSamples * 2)

            // Conservative peak amplitude (~30% of full scale) with fade-in/fade-out.
            val maxAmplitude = 9_800.0
            for (i in 0 until totalSamples) {
                val t = i.toDouble() / sampleRate
                val cycle = t % 0.36
                val pulseEnv = if (cycle < 0.22) {
                    (minOf(cycle, 0.22 - cycle) / 0.02).coerceIn(0.0, 1.0)
                } else 0.0
                val globalFade = minOf(t / 0.08, ((durationMs / 1000.0) - t) / 0.08).coerceIn(0.0, 1.0)
                val freq = if ((t / 0.36).toInt() % 2 == 0) 1560.0 else 1960.0
                val sample = (sin(2.0 * PI * freq * t) * maxAmplitude * pulseEnv * globalFade).toInt().toShort()

                pcm[i * 2] = if (channel == PingChannel.LEFT || channel == PingChannel.BOTH) sample else 0
                pcm[i * 2 + 1] = if (channel == PingChannel.RIGHT || channel == PingChannel.BOTH) sample else 0
            }

            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val format = AudioFormat.Builder()
                .setSampleRate(sampleRate)
                .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build()

            try {
                val track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                activeTrack = track
                track.write(pcm, 0, pcm.size)
                track.play()

                val start = System.currentTimeMillis()
                while (true) {
                    val elapsed = System.currentTimeMillis() - start
                    if (elapsed >= durationMs) break
                    _state.update { it.copy(pingProgress = (elapsed.toFloat() / durationMs).coerceIn(0f, 1f)) }
                    delay(40L)
                }
                _state.update { it.copy(pingProgress = 1f, pingStatusNote = "Locator tone completed.") }
            } catch (_: CancellationException) {
                throw CancellationException()
            } catch (t: Throwable) {
                _state.update { it.copy(pingStatusNote = "Playback failed: ${t.message ?: t.javaClass.simpleName}") }
            } finally {
                stopAndReleaseTrack()
                abandonAudioFocus()
                _state.update {
                    if (it.activePing == channel) it.copy(activePing = null, pingProgress = 0f) else it
                }
            }
        }
    }

    fun stopPing(reason: String? = null) {
        pingJob?.cancel()
        pingJob = null
        stopAndReleaseTrack()
        abandonAudioFocus()
        _state.update {
            it.copy(
                activePing = null,
                pingProgress = 0f,
                pingStatusNote = reason ?: it.pingStatusNote
            )
        }
    }

    private fun stopAndReleaseTrack() {
        val track = activeTrack ?: return
        activeTrack = null
        runCatching { track.pause() }
        runCatching { track.flush() }
        runCatching { track.stop() }
        runCatching { track.release() }
    }

    private fun requestAudioFocus(): Boolean {
        val req = AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_MEDIA)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                    .build()
            )
            .setOnAudioFocusChangeListener(focusListener)
            .build()
        focusRequest = req
        return audioManager.requestAudioFocus(req) == AudioManager.AUDIOFOCUS_REQUEST_GRANTED
    }

    private fun abandonAudioFocus() {
        focusRequest?.let { runCatching { audioManager.abandonAudioFocusRequest(it) } }
        focusRequest = null
    }

    companion object {
        fun mapOffsetsToBands(offsets: FloatArray, bandCount: Int, minMb: Int, maxMb: Int): List<Int> {
            if (bandCount <= 0) return emptyList()
            return List(bandCount) { idx ->
                val ratio = if (offsets.isEmpty()) 0f else {
                    val mapped = ((idx.toFloat() / maxOf(1, bandCount - 1)) * (offsets.size - 1)).toInt()
                        .coerceIn(0, offsets.lastIndex)
                    offsets[mapped]
                }
                val raw = if (ratio >= 0f) (ratio * maxMb).toInt() else (-ratio * minMb).toInt()
                raw.coerceIn(minMb, maxMb)
            }
        }

        /**
         * Determines the active preset id from ACTUAL gains so "Flat" is never selected when gains are non-zero.
         */
        fun computePresetMatch(gainsMb: List<Int>, customPresets: List<CustomEqPreset>): String {
            if (gainsMb.isEmpty() || gainsMb.all { it == 0 }) return EqPreset.FLAT.id
            customPresets.firstOrNull { preset ->
                preset.gainsMb.size == gainsMb.size && preset.gainsMb.zip(gainsMb).all { (a, b) -> kotlin.math.abs(a - b) <= 25 }
            }?.let { return it.id }
            return "custom"
        }
    }
}

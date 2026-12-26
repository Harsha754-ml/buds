package com.harsha.buds.audio

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.Virtualizer
import android.os.Build
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.sin

data class EqBand(val index: Int, val centerHz: Int, val levelMb: Int) {
    val label: String
        get() = if (centerHz >= 1000) "${centerHz / 1000}k" else "${centerHz}"
}

enum class EqPreset(val label: String, val offsets: FloatArray) {
    FLAT("Flat", floatArrayOf(0f, 0f, 0f, 0f, 0f)),
    BASS("Bass+", floatArrayOf(0.8f, 0.5f, 0.0f, -0.1f, 0.1f)),
    VOCAL("Vocal", floatArrayOf(-0.2f, 0.1f, 0.6f, 0.5f, 0.1f)),
    ROCK("Rock", floatArrayOf(0.55f, 0.2f, -0.15f, 0.35f, 0.55f)),
    TREBLE("Bright", floatArrayOf(-0.1f, 0.0f, 0.2f, 0.5f, 0.8f)),
    NIGHT("Night", floatArrayOf(0.25f, 0.1f, -0.1f, -0.35f, -0.5f))
}

enum class PingChannel { LEFT, RIGHT, BOTH }

data class AudioLabState(
    val volume: Int = 0,
    val maxVolume: Int = 15,
    val isMuted: Boolean = false,
    val activeOutputName: String = "Device speaker",
    val isBluetoothOutputActive: Boolean = false,
    val fxAvailable: Boolean = false,
    val fxEnabled: Boolean = false,
    val minLevelMb: Int = -1500,
    val maxLevelMb: Int = 1500,
    val bands: List<EqBand> = emptyList(),
    val selectedPreset: EqPreset? = EqPreset.FLAT,
    val bassBoostStrength: Int = 0,
    val virtualizerStrength: Int = 0,
    val activePing: PingChannel? = null
) {
    val volumePercent: Int
        get() = if (maxVolume > 0) ((volume * 100f) / maxVolume).toInt().coerceIn(0, 100) else 0
}

/**
 * Hardware audio lab controller for ANY connected earphones:
 * - Real-time media volume & mute control with active output detection
 * - Global AudioEffect Equalizer, BassBoost, and Virtualizer (session 0)
 * - Stereo Left/Right/Both "Find My Buds" locator tone generator
 */
class AudioLabController(private val context: Context) {
    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    private val _state = MutableStateFlow(AudioLabState())
    val state: StateFlow<AudioLabState> = _state.asStateFlow()

    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var pingJob: Job? = null
    private var receiverRegistered = false

    private val volumeReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context?, intent: Intent?) {
            refreshAudioState()
        }
    }

    fun start() {
        registerVolumeReceiver()
        initAudioEffects()
        refreshAudioState()
    }

    fun stop() {
        stopPing()
        if (receiverRegistered) {
            runCatching { context.unregisterReceiver(volumeReceiver) }
            receiverRegistered = false
        }
        runCatching { equalizer?.release() }
        runCatching { bassBoost?.release() }
        runCatching { virtualizer?.release() }
        equalizer = null
        bassBoost = null
        virtualizer = null
    }

    private fun registerVolumeReceiver() {
        if (receiverRegistered) return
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

    private fun initAudioEffects() {
        try {
            val eq = Equalizer(0, 0)
            eq.enabled = false
            equalizer = eq

            val range = eq.bandLevelRange
            val minMb = range.getOrNull(0)?.toInt() ?: -1500
            val maxMb = range.getOrNull(1)?.toInt() ?: 1500
            val bands = (0 until eq.numberOfBands).map { i ->
                val idx = i.toShort()
                EqBand(
                    index = i,
                    centerHz = eq.getCenterFreq(idx) / 1000,
                    levelMb = eq.getBandLevel(idx).toInt()
                )
            }

            bassBoost = runCatching { BassBoost(0, 0).apply { enabled = false } }.getOrNull()
            virtualizer = runCatching {
                @Suppress("DEPRECATION")
                Virtualizer(0, 0).apply { enabled = false }
            }.getOrNull()

            _state.update {
                it.copy(
                    fxAvailable = true,
                    fxEnabled = eq.enabled,
                    minLevelMb = minMb,
                    maxLevelMb = maxMb,
                    bands = bands
                )
            }
        } catch (_: Throwable) {
            _state.update { it.copy(fxAvailable = false) }
        }
    }

    fun refreshAudioState() {
        val currentVol = runCatching { audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(0)
        val maxVol = runCatching { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }.getOrDefault(15)
        val muted = runCatching { audioManager.isStreamMute(AudioManager.STREAM_MUSIC) }.getOrDefault(currentVol == 0)

        val outputs = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
        val btDevice = outputs.firstOrNull {
            it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO ||
                (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    (it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLE_SPEAKER))
        }

        val outputName = if (btDevice != null) {
            btDevice.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth audio"
        } else {
            val wired = outputs.firstOrNull {
                it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                    it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                    it.type == AudioDeviceInfo.TYPE_USB_HEADSET
            }
            wired?.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Phone speaker"
        }

        _state.update {
            it.copy(
                volume = currentVol,
                maxVolume = maxVol,
                isMuted = muted,
                activeOutputName = outputName,
                isBluetoothOutputActive = btDevice != null
            )
        }
    }

    fun setVolumePercent(percent: Int) {
        val max = _state.value.maxVolume
        val target = ((percent.coerceIn(0, 100) / 100f) * max).toInt()
        runCatching {
            audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, target, 0)
        }
        refreshAudioState()
    }

    fun toggleMute() {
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

    fun setFxEnabled(enabled: Boolean) {
        runCatching { equalizer?.enabled = enabled }
        runCatching { bassBoost?.enabled = enabled && _state.value.bassBoostStrength > 0 }
        runCatching { virtualizer?.enabled = enabled && _state.value.virtualizerStrength > 0 }
        _state.update { it.copy(fxEnabled = enabled) }
    }

    fun setBandLevel(bandIndex: Int, levelMb: Int) {
        val clamped = levelMb.coerceIn(_state.value.minLevelMb, _state.value.maxLevelMb)
        runCatching {
            equalizer?.enabled = true
            equalizer?.setBandLevel(bandIndex.toShort(), clamped.toShort())
        }
        _state.update { current ->
            current.copy(
                fxEnabled = true,
                selectedPreset = null,
                bands = current.bands.map { if (it.index == bandIndex) it.copy(levelMb = clamped) else it }
            )
        }
    }

    fun applyPreset(preset: EqPreset) {
        val eq = equalizer ?: return
        val minMb = _state.value.minLevelMb
        val maxMb = _state.value.maxLevelMb
        val bandCount = _state.value.bands.size

        runCatching { eq.enabled = true }
        val updated = _state.value.bands.mapIndexed { idx, band ->
            val ratio = if (preset.offsets.isEmpty()) 0f else {
                val mapped = ((idx.toFloat() / maxOf(1, bandCount - 1)) * (preset.offsets.size - 1)).toInt()
                    .coerceIn(0, preset.offsets.lastIndex)
                preset.offsets[mapped]
            }
            val level = if (ratio >= 0f) (ratio * maxMb).toInt() else (-ratio * minMb).toInt()
            val clamped = level.coerceIn(minMb, maxMb)
            runCatching { eq.setBandLevel(idx.toShort(), clamped.toShort()) }
            band.copy(levelMb = clamped)
        }

        _state.update {
            it.copy(
                fxEnabled = true,
                selectedPreset = preset,
                bands = updated
            )
        }
    }

    fun setBassBoost(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            bassBoost?.enabled = clamped > 0
            bassBoost?.setStrength(clamped.toShort())
        }
        _state.update { it.copy(bassBoostStrength = clamped, fxEnabled = it.fxEnabled || clamped > 0) }
    }

    fun setVirtualizer(strength: Int) {
        val clamped = strength.coerceIn(0, 1000)
        runCatching {
            @Suppress("DEPRECATION")
            virtualizer?.enabled = clamped > 0
            @Suppress("DEPRECATION")
            virtualizer?.setStrength(clamped.toShort())
        }
        _state.update { it.copy(virtualizerStrength = clamped, fxEnabled = it.fxEnabled || clamped > 0) }
    }

    /**
     * Plays a pulsed stereo locator chirp panned strictly to LEFT, RIGHT, or BOTH channels
     * so you can check balance or find a misplaced earbud.
     */
    fun pingEarbud(channel: PingChannel) {
        if (_state.value.activePing == channel) {
            stopPing()
            return
        }
        stopPing()
        _state.update { it.copy(activePing = channel) }

        pingJob = scope.launch {
            val sampleRate = 44100
            val durationSamples = sampleRate * 2 // 2 seconds total
            val pcm = ShortArray(durationSamples * 2) // Stereo interleaved

            for (i in 0 until durationSamples) {
                val t = i.toDouble() / sampleRate
                // Pulsed chirp (240ms on, 140ms off) alternating 1850Hz & 2200Hz so it cuts through rooms.
                val cycle = t % 0.38
                val envelope = if (cycle < 0.24) {
                    val edge = minOf(cycle, 0.24 - cycle)
                    (edge / 0.015).coerceIn(0.0, 1.0)
                } else 0.0
                val freq = if ((t / 0.38).toInt() % 2 == 0) 1850.0 else 2200.0
                val sample = (sin(2.0 * PI * freq * t) * 26000.0 * envelope).toInt().toShort()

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

            var track: AudioTrack? = null
            try {
                track = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(format)
                    .setBufferSizeInBytes(pcm.size * 2)
                    .setTransferMode(AudioTrack.MODE_STATIC)
                    .build()
                track.write(pcm, 0, pcm.size)
                track.play()
                Thread.sleep(2150L)
            } catch (_: Throwable) {
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                _state.update { if (it.activePing == channel) it.copy(activePing = null) else it }
            }
        }
    }

    fun stopPing() {
        pingJob?.cancel()
        pingJob = null
        _state.update { it.copy(activePing = null) }
    }
}

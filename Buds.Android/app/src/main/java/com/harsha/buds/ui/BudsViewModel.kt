package com.harsha.buds.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.harsha.buds.audio.AudioLabController
import com.harsha.buds.audio.AudioLabState
import com.harsha.buds.audio.EqPreset
import com.harsha.buds.audio.PingChannel
import com.harsha.buds.bluetooth.BluetoothEngineState
import com.harsha.buds.bluetooth.BudsBluetoothManager
import com.harsha.buds.data.BudsPreferencesRepository
import com.harsha.buds.data.BudsUserPreferences
import com.harsha.buds.data.CustomEqPreset
import com.harsha.buds.data.ThemeMode
import com.harsha.buds.update.GitHubUpdater
import com.harsha.buds.update.ReleaseInfo
import com.harsha.buds.update.UpdateUiState
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.UUID

class BudsViewModel(application: Application) : AndroidViewModel(application) {
    val bluetooth = BudsBluetoothManager(application.applicationContext)
    val audio = AudioLabController(application.applicationContext)
    private val prefsRepo = BudsPreferencesRepository(application.applicationContext)

    val btState: StateFlow<BluetoothEngineState> = bluetooth.state
    val audioState: StateFlow<AudioLabState> = audio.state
    val prefs: StateFlow<BudsUserPreferences> = prefsRepo.preferences.stateIn(
        scope = viewModelScope,
        started = SharingStarted.Eagerly,
        initialValue = BudsUserPreferences()
    )

    private val _updateState = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val updateState: StateFlow<UpdateUiState> = _updateState.asStateFlow()
    private var downloadJob: Job? = null

    init {
        viewModelScope.launch {
            prefs.collect { p ->
                bluetooth.updateUserMetadata(
                    favorites = p.favoriteAddresses,
                    aliases = p.deviceAliases,
                    preferredDeviceId = p.lastSelectedAddress
                )
            }
        }
        viewModelScope.launch {
            audio.state.collect { a ->
                bluetooth.updateAudioRoutes(a.mediaRoute, a.commRoute)
                val p = prefs.value
                audio.maybeAutoApplyProfile(
                    autoApplyEnabled = p.autoApplySoundProfiles,
                    deviceAddress = bluetooth.state.value.selectedDevice?.identity?.address,
                    profiles = p.deviceSoundProfiles,
                    customPresets = p.customPresets
                )
            }
        }
    }

    fun startServices() {
        bluetooth.start()
        audio.start()
    }

    fun stopServices() {
        bluetooth.stop()
        audio.stop()
    }

    fun selectDevice(deviceId: String) {
        bluetooth.selectDevice(deviceId)
        viewModelScope.launch { prefsRepo.setLastSelectedAddress(deviceId) }
    }

    fun refreshAll() {
        bluetooth.refreshDevices()
        audio.refreshAudioState()
    }

    fun toggleFavorite(address: String) {
        viewModelScope.launch { prefsRepo.toggleFavorite(address) }
    }

    fun toggleFavoriteExperiment(experimentId: String) {
        viewModelScope.launch { prefsRepo.toggleFavoriteExperiment(experimentId) }
    }

    fun setAlias(address: String, alias: String?) {
        viewModelScope.launch { prefsRepo.setDeviceAlias(address, alias) }
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.setThemeMode(mode) }
    }

    fun setDynamicColors(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setDynamicColors(enabled) }
    }

    fun setReducedMotion(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setReducedMotion(enabled) }
    }

    fun setAutoApplyProfiles(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setAutoApplySoundProfiles(enabled) }
    }

    fun setRedactDiagnostics(enabled: Boolean) {
        viewModelScope.launch { prefsRepo.setRedactDiagnostics(enabled) }
    }

    fun setBandLevel(index: Int, levelMb: Int) {
        audio.setBandLevel(index, levelMb, prefs.value.customPresets)
    }

    fun applyBuiltInPreset(preset: EqPreset) = audio.applyBuiltInPreset(preset)
    fun applyCustomPreset(preset: CustomEqPreset) = audio.applyCustomPreset(preset)

    fun saveCustomPreset(name: String): CustomEqPreset? {
        val clean = name.trim().take(32)
        if (clean.isEmpty()) return null
        val gains = audio.state.value.bands.map { it.appliedMb ?: it.configuredMb }
        if (gains.isEmpty()) return null
        val created = CustomEqPreset(
            id = "custom_${UUID.randomUUID().toString().take(8)}",
            name = clean,
            gainsMb = gains
        )
        viewModelScope.launch {
            prefsRepo.saveCustomPresets(prefs.value.customPresets + created)
        }
        audio.applyCustomPreset(created)
        return created
    }

    fun renameCustomPreset(id: String, newName: String) {
        val clean = newName.trim().take(32)
        if (clean.isEmpty()) return
        viewModelScope.launch {
            val next = prefs.value.customPresets.map { if (it.id == id) it.copy(name = clean) else it }
            prefsRepo.saveCustomPresets(next)
        }
    }

    fun deleteCustomPreset(id: String) {
        viewModelScope.launch {
            prefsRepo.saveCustomPresets(prefs.value.customPresets.filterNot { it.id == id })
        }
    }

    fun exportPresetsJson(): String =
        BudsPreferencesRepository.encodeCustomPresets(prefs.value.customPresets)

    fun importPresetsJson(raw: String): Int {
        val imported = BudsPreferencesRepository.decodeCustomPresets(raw)
        if (imported.isEmpty()) return 0
        viewModelScope.launch {
            val existingIds = prefs.value.customPresets.map { it.id }.toSet()
            val merged = prefs.value.customPresets + imported.map { p ->
                if (p.id in existingIds) p.copy(id = "custom_${UUID.randomUUID().toString().take(8)}") else p
            }
            prefsRepo.saveCustomPresets(merged)
        }
        return imported.size
    }

    fun bindProfileToSelectedDevice(presetId: String?) {
        val addr = bluetooth.state.value.selectedDevice?.identity?.address ?: return
        viewModelScope.launch { prefsRepo.setDeviceSoundProfile(addr, presetId) }
    }

    fun playSafeLocator(channel: PingChannel) = audio.playSafeLocator(channel)
    fun stopLocator() = audio.stopPing("Stopped by user.")

    fun checkForUpdates() {
        if (_updateState.value is UpdateUiState.Checking || _updateState.value is UpdateUiState.Downloading) return
        _updateState.value = UpdateUiState.Checking
        viewModelScope.launch {
            _updateState.value = GitHubUpdater.checkForUpdate()
        }
    }

    fun downloadUpdate(release: ReleaseInfo) {
        downloadJob?.cancel()
        _updateState.value = UpdateUiState.Downloading(release, progress = 0f, bytesDownloaded = 0L)
        downloadJob = viewModelScope.launch {
            val result = GitHubUpdater.downloadApk(getApplication(), release) { progress, bytes ->
                _updateState.value = UpdateUiState.Downloading(release, progress, bytes)
            }
            result.onSuccess { file ->
                _updateState.value = UpdateUiState.ReadyToInstall(release, file)
                GitHubUpdater.launchApkInstaller(getApplication(), file)?.let { msg ->
                    _updateState.value = UpdateUiState.Error(msg)
                }
            }.onFailure { err ->
                if (err is kotlinx.coroutines.CancellationException) {
                    _updateState.value = UpdateUiState.UpdateAvailable(release)
                } else {
                    _updateState.value = UpdateUiState.Error(err.message ?: "APK download failed.")
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        val current = _updateState.value as? UpdateUiState.Downloading
        downloadJob?.cancel()
        downloadJob = null
        _updateState.value = if (current != null) UpdateUiState.UpdateAvailable(current.release) else UpdateUiState.Idle
    }

    fun installReadyUpdate() {
        val ready = _updateState.value as? UpdateUiState.ReadyToInstall ?: return
        GitHubUpdater.launchApkInstaller(getApplication(), ready.apkFile)?.let { msg ->
            _updateState.value = UpdateUiState.Error(msg)
        }
    }

    fun openReleasePage(url: String) {
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            getApplication<Application>().startActivity(intent)
        }
    }

    override fun onCleared() {
        downloadJob?.cancel()
        stopServices()
        super.onCleared()
    }
}

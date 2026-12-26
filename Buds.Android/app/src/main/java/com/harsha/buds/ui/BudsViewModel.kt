package com.harsha.buds.ui

import android.app.Application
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
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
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

    override fun onCleared() {
        stopServices()
        super.onCleared()
    }
}

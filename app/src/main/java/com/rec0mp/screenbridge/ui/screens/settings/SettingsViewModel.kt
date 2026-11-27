package com.rec0mp.screenbridge.ui.screens.settings

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.FrameRatePreset
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.core.model.VideoResolutionPreset
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class SettingsViewModel(
  private val appContainer: AppContainer,
) : ViewModel() {

  val settings: StateFlow<ConnectionSettings> =
    appContainer.settingsRepository.settings.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = ConnectionSettings(),
    )

  fun updateDeviceName(name: String) {
    viewModelScope.launch { appContainer.settingsRepository.updateDeviceName(name) }
  }

  fun updateTransportMode(mode: TransportMode) {
    viewModelScope.launch { appContainer.settingsRepository.updateTransportMode(mode) }
  }

  fun updatePorts(discoveryPort: Int, signalingPort: Int) {
    viewModelScope.launch {
      appContainer.settingsRepository.updatePorts(discoveryPort, signalingPort)
    }
  }

  fun updateResolution(preset: VideoResolutionPreset) {
    viewModelScope.launch { appContainer.settingsRepository.updateResolution(preset) }
  }

  fun updateFrameRate(preset: FrameRatePreset) {
    viewModelScope.launch { appContainer.settingsRepository.updateFrameRate(preset) }
  }

  fun updateMaxBitrateMbps(mbps: Int) {
    viewModelScope.launch { appContainer.settingsRepository.updateMaxBitrateMbps(mbps) }
  }

  fun updateHardwareH264(enabled: Boolean) {
    viewModelScope.launch { appContainer.settingsRepository.updateHardwareH264Preferred(enabled) }
  }

  fun updateAdaptiveFallback(enabled: Boolean) {
    viewModelScope.launch { appContainer.settingsRepository.updateAdaptiveFallbackEnabled(enabled) }
  }

  fun updateUseStunFallback(enabled: Boolean) {
    viewModelScope.launch { appContainer.settingsRepository.updateUseStunFallback(enabled) }
  }

  fun updateAutoFullscreenInDex(enabled: Boolean) {
    viewModelScope.launch { appContainer.settingsRepository.updateAutoFullscreenInDex(enabled) }
  }

  fun updateKeepScreenAwake(enabled: Boolean) {
    viewModelScope.launch { appContainer.settingsRepository.updateKeepScreenAwake(enabled) }
  }

  fun resetDefaults() {
    viewModelScope.launch { appContainer.settingsRepository.resetToDefaults() }
  }

  class Factory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      SettingsViewModel(appContainer) as T
  }
}

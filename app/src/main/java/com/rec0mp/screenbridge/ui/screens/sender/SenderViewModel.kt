package com.rec0mp.screenbridge.ui.screens.sender

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.core.model.PipelineActionResult
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.feature.media.capture.SenderCapabilities
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SenderUiState(
  val settings: ConnectionSettings = ConnectionSettings(),
  val capabilities: SenderCapabilities = SenderCapabilities(),
  val discoveryState: DiscoveryState = DiscoveryState.Idle,
  val pipelineResult: PipelineActionResult = PipelineActionResult.Idle,
)

class SenderViewModel(
  private val appContainer: AppContainer,
) : ViewModel() {

  val uiState: StateFlow<SenderUiState> =
    combine(
      appContainer.settingsRepository.settings,
      appContainer.discoveryEngine.discoveryState,
      appContainer.senderMediaPipeline.lastActionResult,
    ) { settings, discovery, pipelineResult ->
      SenderUiState(
        settings = settings,
        capabilities = appContainer.senderMediaPipeline.capabilities,
        discoveryState = discovery,
        pipelineResult = pipelineResult,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = SenderUiState(capabilities = appContainer.senderMediaPipeline.capabilities),
    )

  fun setTransportMode(mode: TransportMode) {
    viewModelScope.launch {
      appContainer.settingsRepository.updateTransportMode(mode)
    }
  }

  fun toggleCaptureInternalAudio(enabled: Boolean) {
    viewModelScope.launch {
      appContainer.settingsRepository.updateCaptureInternalAudio(enabled)
    }
  }

  fun scanForReceivers() {
    viewModelScope.launch {
      val current = uiState.value.settings
      appContainer.discoveryEngine.startDiscovery(
        transportMode = current.transportMode,
        discoveryPort = current.discoveryPort,
      )
    }
  }

  fun stopDiscovery() {
    viewModelScope.launch {
      appContainer.discoveryEngine.stopDiscovery()
    }
  }

  fun attemptStartMirroring() {
    viewModelScope.launch {
      val current = uiState.value.settings
      appContainer.webRtcEngine.initializePeerConnection(current)
      appContainer.senderMediaPipeline.prepareAndStart(current)
    }
  }

  fun dismissPipelineNotice() {
    viewModelScope.launch {
      appContainer.senderMediaPipeline.stop()
      appContainer.webRtcEngine.closeSession()
    }
  }

  class Factory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SenderViewModel(appContainer) as T
  }
}

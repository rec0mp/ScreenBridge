package com.rec0mp.screenbridge.ui.screens.receiver

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.PipelineActionResult
import com.rec0mp.screenbridge.core.model.TransportMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class ReceiverUiState(
  val settings: ConnectionSettings = ConnectionSettings(),
  val isFullscreen: Boolean = false,
  val isAudioMuted: Boolean = false,
  val pipelineResult: PipelineActionResult = PipelineActionResult.Idle,
)

class ReceiverViewModel(
  private val appContainer: AppContainer,
) : ViewModel() {

  private val isFullscreenFlow = MutableStateFlow(false)
  private val isAudioMutedFlow = MutableStateFlow(false)

  val uiState: StateFlow<ReceiverUiState> =
    combine(
      appContainer.settingsRepository.settings,
      isFullscreenFlow,
      isAudioMutedFlow,
      appContainer.receiverMediaPipeline.lastActionResult,
    ) { settings, isFullscreen, isAudioMuted, pipelineResult ->
      ReceiverUiState(
        settings = settings,
        isFullscreen = isFullscreen,
        isAudioMuted = isAudioMuted,
        pipelineResult = pipelineResult,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = ReceiverUiState(),
    )

  fun setTransportMode(mode: TransportMode) {
    viewModelScope.launch {
      appContainer.settingsRepository.updateTransportMode(mode)
    }
  }

  fun toggleFullscreen() {
    isFullscreenFlow.value = !isFullscreenFlow.value
  }

  fun exitFullscreen() {
    isFullscreenFlow.value = false
  }

  fun toggleAudioMute() {
    isAudioMutedFlow.value = !isAudioMutedFlow.value
  }

  fun attemptStartListening() {
    viewModelScope.launch {
      val current = uiState.value.settings
      appContainer.webRtcEngine.initializePeerConnection(current)
      appContainer.receiverMediaPipeline.prepareReceiverViewport(current.signalingPort)
    }
  }

  fun dismissPipelineNotice() {
    viewModelScope.launch {
      appContainer.receiverMediaPipeline.stop()
      appContainer.webRtcEngine.closeSession()
    }
  }

  class Factory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      ReceiverViewModel(appContainer) as T
  }
}

package com.rec0mp.screenbridge.ui.screens.receiver

import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.feature.media.capture.ScreenCaptureService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.VideoTrack

data class ReceiverUiState(
  val settings: ConnectionSettings = ConnectionSettings(),
  val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
  val streamStats: StreamStats = StreamStats(),
  val remoteVideoTrack: VideoTrack? = null,
  val remoteSenderName: String? = null,
  val isAdvertising: Boolean = false,
  val localIpv4Addresses: List<String> = emptyList(),
  val isFullscreen: Boolean = false,
  val errorMessage: String? = null,
) {
  val isReceiverRunning: Boolean
    get() =
      connectionState == ConnectionState.SEARCHING ||
        connectionState == ConnectionState.CONNECTING ||
        connectionState == ConnectionState.CONNECTED ||
        connectionState == ConnectionState.STREAMING ||
        isAdvertising
}

class ReceiverViewModel(
  private val appContainer: AppContainer,
) : ViewModel() {

  private val isFullscreenFlow = MutableStateFlow(false)
  private val localAddressesFlow =
    MutableStateFlow(appContainer.discoveryEngine.getLocalIpv4Addresses())

  val eglContext: EglBase.Context
    get() = appContainer.webRtcEngine.eglContext

  private val mediaFlow =
    combine(
      appContainer.webRtcEngine.connectionState,
      appContainer.webRtcEngine.streamStats,
      appContainer.webRtcEngine.remoteVideoTrack,
      appContainer.webRtcEngine.remotePeerName,
      appContainer.webRtcEngine.errorMessage,
    ) { connState, stats, videoTrack, senderName, error ->
      ReceiverMediaSnapshot(connState, stats, videoTrack, senderName, error)
    }

  val uiState: StateFlow<ReceiverUiState> =
    combine(
      appContainer.settingsRepository.settings,
      mediaFlow,
      appContainer.discoveryEngine.isAdvertising,
      localAddressesFlow,
      isFullscreenFlow,
    ) { settings, media, advertising, localIps, fullscreen ->
      ReceiverUiState(
        settings = settings,
        connectionState = media.connectionState,
        streamStats = media.streamStats,
        remoteVideoTrack = media.remoteVideoTrack,
        remoteSenderName = media.remoteSenderName,
        isAdvertising = advertising,
        localIpv4Addresses = localIps,
        isFullscreen = fullscreen,
        errorMessage = media.errorMessage,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue =
        ReceiverUiState(
          localIpv4Addresses = appContainer.discoveryEngine.getLocalIpv4Addresses(),
        ),
    )

  fun refreshLocalAddresses() {
    localAddressesFlow.value = appContainer.discoveryEngine.getLocalIpv4Addresses()
  }

  fun startReceiver(context: Context) {
    refreshLocalAddresses()
    // Ensure symmetrical role switch: stop any active Sender service/discovery before hosting Receiver
    ScreenCaptureService.stop(context.applicationContext)
    appContainer.discoveryEngine.stopDiscovery()
    viewModelScope.launch {
      val current = uiState.value.settings
      val result = appContainer.webRtcEngine.startReceiverServer(current)
      if (result.isSuccess) {
        appContainer.discoveryEngine.startAdvertising(
          deviceName = current.deviceName,
          port = current.signalingPort,
        )
      }
    }
  }

  fun stopReceiver() {
    appContainer.discoveryEngine.stopAdvertising()
    viewModelScope.launch {
      appContainer.webRtcEngine.stopSession()
    }
    isFullscreenFlow.value = false
  }

  fun toggleFullscreen() {
    isFullscreenFlow.value = !isFullscreenFlow.value
  }

  fun exitFullscreen() {
    isFullscreenFlow.value = false
  }

  fun dismissError() {
    appContainer.webRtcEngine.clearError()
  }

  private data class ReceiverMediaSnapshot(
    val connectionState: ConnectionState,
    val streamStats: StreamStats,
    val remoteVideoTrack: VideoTrack?,
    val remoteSenderName: String?,
    val errorMessage: String?,
  )

  class Factory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T =
      ReceiverViewModel(appContainer) as T
  }
}

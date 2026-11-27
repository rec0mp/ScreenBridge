package com.rec0mp.screenbridge.ui.screens.sender

import android.app.Activity
import android.content.Context
import android.content.Intent
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.DiscoveredPeer
import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.feature.media.capture.ScreenCaptureService
import com.rec0mp.screenbridge.feature.media.capture.SenderCapabilities
import com.rec0mp.screenbridge.feature.webrtc.SessionRole
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SenderUiState(
  val settings: ConnectionSettings = ConnectionSettings(),
  val capabilities: SenderCapabilities = SenderCapabilities(),
  val discoveryState: DiscoveryState = DiscoveryState.Idle,
  val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
  val streamStats: StreamStats = StreamStats(),
  val selectedPeer: DiscoveredPeer? = null,
  val remotePeerName: String? = null,
  val errorMessage: String? = null,
) {
  val isSharingActive: Boolean
    get() =
      connectionState == ConnectionState.CONNECTING ||
        connectionState == ConnectionState.CONNECTED ||
        connectionState == ConnectionState.STREAMING

  val isSearching: Boolean
    get() = discoveryState is DiscoveryState.Searching || discoveryState is DiscoveryState.Available
}

class SenderViewModel(
  private val appContainer: AppContainer,
) : ViewModel() {

  private val selectedPeerFlow = MutableStateFlow<DiscoveredPeer?>(null)
  private val localValidationError = MutableStateFlow<String?>(null)
  @Volatile private var pendingConsentPeer: DiscoveredPeer? = null

  private val coreFlow =
    combine(
      appContainer.settingsRepository.settings,
      appContainer.discoveryEngine.discoveryState,
      appContainer.webRtcEngine.connectionState,
      appContainer.webRtcEngine.streamStats,
      appContainer.webRtcEngine.remotePeerName,
    ) { settings, discovery, connState, stats, remoteName ->
      SenderCoreSnapshot(settings, discovery, connState, stats, remoteName)
    }

  val uiState: StateFlow<SenderUiState> =
    combine(
      coreFlow,
      selectedPeerFlow,
      appContainer.webRtcEngine.errorMessage,
      localValidationError,
    ) { core, chosenPeer, engineError, validationError ->
      val discoveredPeers =
        when (val d = core.discoveryState) {
          is DiscoveryState.Available -> d.peers
          is DiscoveryState.Searching -> d.peers
          else -> emptyList()
        }

      val resolvedPeer =
        when {
          chosenPeer != null && discoveredPeers.any { it.id == chosenPeer.id } -> chosenPeer
          chosenPeer != null && chosenPeer.id.startsWith("manual:") -> chosenPeer
          else -> discoveredPeers.firstOrNull() ?: chosenPeer
        }

      SenderUiState(
        settings = core.settings,
        capabilities = appContainer.senderMediaCoordinator.capabilities,
        discoveryState = core.discoveryState,
        connectionState = core.connectionState,
        streamStats = core.streamStats,
        selectedPeer = resolvedPeer,
        remotePeerName = core.remotePeerName,
        errorMessage = validationError ?: engineError,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = SenderUiState(capabilities = appContainer.senderMediaCoordinator.capabilities),
    )

  fun startDiscovery() {
    localValidationError.value = null
    // Symmetrical role cleanup: stop Receiver advertising/server if previously active
    appContainer.discoveryEngine.stopAdvertising()
    if (appContainer.webRtcEngine.activeRole.value == SessionRole.RECEIVER) {
      viewModelScope.launch { appContainer.webRtcEngine.stopSession() }
    }
    appContainer.discoveryEngine.startDiscovery()
    appContainer.webRtcEngine.updateDiscoverySearching(true)
  }

  fun stopDiscovery() {
    appContainer.discoveryEngine.stopDiscovery()
    appContainer.webRtcEngine.updateDiscoverySearching(false)
  }

  fun selectPeer(peer: DiscoveredPeer) {
    localValidationError.value = null
    selectedPeerFlow.value = peer
  }

  fun selectManualReceiver(ipAddress: String, portText: String) {
    val port = portText.toIntOrNull() ?: uiState.value.settings.signalingPort
    val peer = appContainer.discoveryEngine.createManualPeer(ipAddress, port)
    if (peer == null) {
      localValidationError.value = "Enter a valid local IPv4 address (e.g. 192.168.1.42)"
      return
    }
    localValidationError.value = null
    selectedPeerFlow.value = peer
  }

  fun prepareConsentAndCreateIntent(): Intent? {
    val target = uiState.value.selectedPeer
    if (target == null) {
      localValidationError.value = "Select a discovered Receiver or set a manual Receiver IP first."
      return null
    }
    pendingConsentPeer = target
    selectedPeerFlow.value = target
    return appContainer.mediaProjectionController.createScreenCaptureIntent()
  }

  fun handleConsentFailure(message: String) {
    pendingConsentPeer = null
    localValidationError.value = message
  }

  fun onMediaProjectionConsentResult(
    context: Context,
    resultCode: Int,
    data: Intent?,
  ) {
    val targetPeer = pendingConsentPeer ?: uiState.value.selectedPeer
    pendingConsentPeer = null

    if (targetPeer == null) {
      localValidationError.value = "Select a discovered Receiver or enter its Wi-Fi IP first."
      return
    }

    if (resultCode != Activity.RESULT_OK || data == null) {
      appContainer.mediaProjectionController.clear()
      localValidationError.value = "Screen capture permission was cancelled."
      return
    }

    localValidationError.value = null
    appContainer.discoveryEngine.stopAdvertising()
    appContainer.discoveryEngine.stopDiscovery()
    appContainer.mediaProjectionController.storeConsentResult(resultCode, data)
    ScreenCaptureService.start(context.applicationContext, targetPeer)
  }

  fun stopSharing(context: Context) {
    ScreenCaptureService.stop(context.applicationContext)
    viewModelScope.launch {
      appContainer.webRtcEngine.stopSession()
    }
  }

  fun dismissError() {
    localValidationError.value = null
    appContainer.webRtcEngine.clearError()
  }

  private data class SenderCoreSnapshot(
    val settings: ConnectionSettings,
    val discoveryState: DiscoveryState,
    val connectionState: ConnectionState,
    val streamStats: StreamStats,
    val remotePeerName: String?,
  )

  class Factory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = SenderViewModel(appContainer) as T
  }
}

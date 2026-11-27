package com.rec0mp.screenbridge.feature.webrtc

import android.content.Intent
import android.util.Log
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.DiscoveredPeer
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.feature.media.capture.ResolutionFallbackPolicy
import com.rec0mp.screenbridge.feature.media.capture.StreamingProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.webrtc.EglBase
import org.webrtc.IceCandidate
import org.webrtc.PeerConnection
import org.webrtc.SessionDescription
import org.webrtc.VideoTrack

enum class SessionRole {
  NONE,
  SENDER,
  RECEIVER,
}

interface WebRtcEngine {
  val architectureStatus: ModuleArchitectureStatus
  val connectionState: StateFlow<ConnectionState>
  val streamStats: StateFlow<StreamStats>
  val remoteVideoTrack: StateFlow<VideoTrack?>
  val remotePeerName: StateFlow<String?>
  val errorMessage: StateFlow<String?>
  val activeRole: StateFlow<SessionRole>
  val eglContext: EglBase.Context

  suspend fun startSenderSession(
    peer: DiscoveredPeer,
    consentData: Intent,
    settings: ConnectionSettings,
    onProjectionRevoked: () -> Unit,
  ): Result<Unit>

  suspend fun startReceiverServer(settings: ConnectionSettings): Result<Unit>

  fun updateDiscoverySearching(searching: Boolean)

  fun clearError()

  suspend fun stopSession()
}

class ScreenBridgeWebRtcEngine(
  private val peerConnectionManager: PeerConnectionManager,
  private val signalingServer: SignalingServer = SignalingServer(),
  private val signalingClient: SignalingClient = SignalingClient(),
) : WebRtcEngine {

  private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

  private val _connectionState = MutableStateFlow(ConnectionState.DISCONNECTED)
  override val connectionState: StateFlow<ConnectionState> = _connectionState.asStateFlow()

  private val _streamStats = MutableStateFlow(StreamStats())
  override val streamStats: StateFlow<StreamStats> = _streamStats.asStateFlow()

  private val _remoteVideoTrack = MutableStateFlow<VideoTrack?>(null)
  override val remoteVideoTrack: StateFlow<VideoTrack?> = _remoteVideoTrack.asStateFlow()

  private val _remotePeerName = MutableStateFlow<String?>(null)
  override val remotePeerName: StateFlow<String?> = _remotePeerName.asStateFlow()

  private val _errorMessage = MutableStateFlow<String?>(null)
  override val errorMessage: StateFlow<String?> = _errorMessage.asStateFlow()

  private val _activeRole = MutableStateFlow(SessionRole.NONE)
  override val activeRole: StateFlow<SessionRole> = _activeRole.asStateFlow()

  override val eglContext: EglBase.Context
    get() = peerConnectionManager.eglBase.eglBaseContext

  override val architectureStatus =
    ModuleArchitectureStatus(
      id = "webrtc",
      name = "WebRTC Transport Engine",
      modulePackage = "com.rec0mp.screenbridge.feature.webrtc",
      targetHardware = "PeerConnection + Hardware H.264 + Local TCP Signaling",
      phase = ImplementationPhase.IMPLEMENTED,
      details =
        "Real-time WebRTC video transport with local TCP JSON signaling (no cloud server) and adaptive 1080p/900p/720p H.264 fallback.",
    )

  private var signalingJob: Job? = null
  private var statsJob: Job? = null
  private var activeSettings: ConnectionSettings = ConnectionSettings()
  private var currentProfile: StreamingProfile? = null
  private var consecutivePoorSamples = 0
  private var consecutiveHealthySamples = 0

  override suspend fun startSenderSession(
    peer: DiscoveredPeer,
    consentData: Intent,
    settings: ConnectionSettings,
    onProjectionRevoked: () -> Unit,
  ): Result<Unit> {
    stopSessionInternal(sendDisconnect = false)
    activeSettings = settings
    _activeRole.value = SessionRole.SENDER
    _remotePeerName.value = peer.displayName
    _errorMessage.value = null
    transitionState(ConnectionEvent.StartConnecting)

    val initialProfile =
      ResolutionFallbackPolicy.initialProfile(
        preferredWidth = settings.resolutionPreset.width,
        preferredHeight = settings.resolutionPreset.height,
        preferredFps = settings.frameRatePreset.fps,
        preferredBitrateMbps = settings.maxVideoBitrateMbps,
      )
    currentProfile = initialProfile
    _streamStats.value =
      StreamStats(
        width = initialProfile.width,
        height = initialProfile.height,
        fps = initialProfile.fps,
        targetBitrateMbps = initialProfile.targetBitrateMbps,
        codec = "H.264",
        fallbackTier = initialProfile.tierIndex,
      )

    val connectResult = signalingClient.connect(peer.hostAddress, peer.port)
    if (connectResult.isFailure) {
      val msg = "Unable to reach ${peer.displayName} (${peer.hostAddress}:${peer.port})"
      Log.e(TAG, msg, connectResult.exceptionOrNull())
      failSession(msg)
      return Result.failure(connectResult.exceptionOrNull() ?: IllegalStateException(msg))
    }

    signalingJob =
      scope.launch {
        signalingClient.events.collect { event ->
          handleSenderSignalingEvent(event)
        }
      }

    return runCatching {
      peerConnectionManager.createPeerConnection(
        settings = settings,
        callbacks =
          object : PeerConnectionCallbacks {
            override fun onIceCandidateGenerated(candidate: IceCandidate) {
              scope.launch {
                signalingClient.send(
                  SignalingMessage.IceCandidate(
                    sdpMid = candidate.sdpMid,
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp,
                  ),
                )
              }
            }

            override fun onConnectionStateChanged(state: PeerConnection.PeerConnectionState) {
              handlePeerConnectionState(state, isSender = true)
            }

            override fun onRemoteVideoTrackReceived(videoTrack: VideoTrack?) = Unit
          },
      )

      peerConnectionManager.startScreenCapture(
        consentData = consentData,
        profile = initialProfile,
        onProjectionRevoked = onProjectionRevoked,
      )

      signalingClient.send(
        SignalingMessage.Hello(
          deviceName = settings.deviceName,
          role = "sender",
        ),
      )

      val offer = peerConnectionManager.createOffer(preferH264 = settings.hardwareH264Preferred)
      val sent =
        signalingClient.send(
          SignalingMessage.Offer(
            sdp = offer.description,
            senderName = settings.deviceName,
            width = initialProfile.width,
            height = initialProfile.height,
            fps = initialProfile.fps,
            targetBitrateMbps = initialProfile.targetBitrateMbps,
          ),
        )
      if (!sent) {
        throw IllegalStateException("Failed to transmit WebRTC offer to receiver")
      }
      startStatsLoop(isSender = true)
    }.onFailure { err ->
      Log.e(TAG, "Sender session startup failed", err)
      failSession(err.message ?: "Failed to start screen capture")
    }
  }

  override suspend fun startReceiverServer(settings: ConnectionSettings): Result<Unit> {
    stopSessionInternal(sendDisconnect = false)
    activeSettings = settings
    _activeRole.value = SessionRole.RECEIVER
    _remotePeerName.value = null
    _remoteVideoTrack.value = null
    _errorMessage.value = null
    transitionState(ConnectionEvent.StartSearching)

    val bindResult = signalingServer.start(settings.signalingPort)
    if (bindResult.isFailure) {
      val msg = "Failed to bind receiver signaling port ${settings.signalingPort}"
      failSession(msg)
      return Result.failure(bindResult.exceptionOrNull() ?: IllegalStateException(msg))
    }

    signalingJob =
      scope.launch {
        signalingServer.events.collect { event ->
          handleReceiverSignalingEvent(event)
        }
      }

    Log.i(TAG, "Receiver listening on port ${settings.signalingPort}")
    return Result.success(Unit)
  }

  override fun updateDiscoverySearching(searching: Boolean) {
    if (_activeRole.value != SessionRole.NONE) return
    if (searching) {
      transitionState(ConnectionEvent.StartSearching)
    } else {
      transitionState(ConnectionEvent.StopSearching)
    }
  }

  override fun clearError() {
    _errorMessage.value = null
    if (_connectionState.value == ConnectionState.ERROR) {
      _connectionState.value = ConnectionState.DISCONNECTED
    }
  }

  override suspend fun stopSession() {
    stopSessionInternal(sendDisconnect = true)
  }

  private suspend fun stopSessionInternal(sendDisconnect: Boolean) {
    statsJob?.cancel()
    statsJob = null

    if (sendDisconnect) {
      when (_activeRole.value) {
        SessionRole.SENDER -> signalingClient.send(SignalingMessage.Disconnect("Sender stopped sharing"))
        SessionRole.RECEIVER -> signalingServer.send(SignalingMessage.Disconnect("Receiver stopped"))
        SessionRole.NONE -> Unit
      }
    }

    signalingJob?.cancel()
    signalingJob = null
    signalingClient.disconnect()
    signalingServer.stop()
    peerConnectionManager.closeSessionResources()

    _remoteVideoTrack.value = null
    _remotePeerName.value = null
    _activeRole.value = SessionRole.NONE
    currentProfile = null
    consecutivePoorSamples = 0
    consecutiveHealthySamples = 0
    _streamStats.value =
      StreamStats(
        width = activeSettings.resolutionPreset.width,
        height = activeSettings.resolutionPreset.height,
        fps = activeSettings.frameRatePreset.fps,
        targetBitrateMbps = activeSettings.maxVideoBitrateMbps,
      )
    transitionState(ConnectionEvent.Disconnect)
  }

  private suspend fun handleSenderSignalingEvent(event: SignalingEvent) {
    when (event) {
      is SignalingEvent.MessageReceived -> {
        when (val msg = event.message) {
          is SignalingMessage.Hello -> {
            _remotePeerName.value = msg.deviceName
          }
          is SignalingMessage.Answer -> {
            _remotePeerName.value = msg.receiverName
            runCatching {
              peerConnectionManager.setRemoteDescription(
                SessionDescription(SessionDescription.Type.ANSWER, msg.sdp),
              )
              transitionState(ConnectionEvent.PeerConnected)
            }.onFailure { err ->
              Log.e(TAG, "Failed setting remote answer", err)
              failSession(err.message ?: "Invalid receiver answer")
            }
          }
          is SignalingMessage.IceCandidate -> {
            peerConnectionManager.addRemoteIceCandidate(
              IceCandidate(msg.sdpMid, msg.sdpMLineIndex, msg.candidate),
            )
          }
          is SignalingMessage.Disconnect -> {
            Log.i(TAG, "Receiver disconnected: ${msg.reason}")
            stopSessionInternal(sendDisconnect = false)
          }
          is SignalingMessage.Ping -> {
            signalingClient.send(SignalingMessage.Pong(msg.timestampMs))
          }
          else -> Unit
        }
      }
      is SignalingEvent.PeerDisconnected -> {
        if (_activeRole.value == SessionRole.SENDER) {
          failSession(event.reason)
        }
      }
      is SignalingEvent.Error -> failSession(event.message)
    }
  }

  private suspend fun handleReceiverSignalingEvent(event: SignalingEvent) {
    when (event) {
      is SignalingEvent.MessageReceived -> {
        when (val msg = event.message) {
          is SignalingMessage.Hello -> {
            _remotePeerName.value = msg.deviceName
            signalingServer.send(
              SignalingMessage.Hello(
                deviceName = activeSettings.deviceName,
                role = "receiver",
              ),
            )
          }
          is SignalingMessage.Offer -> {
            _remotePeerName.value = msg.senderName
            _streamStats.value =
              _streamStats.value.copy(
                width = msg.width,
                height = msg.height,
                fps = msg.fps,
                targetBitrateMbps = msg.targetBitrateMbps,
              )
            transitionState(ConnectionEvent.StartConnecting)
            prepareReceiverPeerAndAnswer(msg)
          }
          is SignalingMessage.IceCandidate -> {
            peerConnectionManager.addRemoteIceCandidate(
              IceCandidate(msg.sdpMid, msg.sdpMLineIndex, msg.candidate),
            )
          }
          is SignalingMessage.StreamMetadata -> {
            _streamStats.value =
              _streamStats.value.copy(
                width = msg.width,
                height = msg.height,
                fps = msg.fps,
                targetBitrateMbps = msg.targetBitrateMbps,
                codec = msg.codec,
                fallbackTier = msg.fallbackTier,
              )
          }
          is SignalingMessage.Disconnect -> {
            Log.i(TAG, "Sender disconnected: ${msg.reason}")
            resetReceiverForNextSender()
          }
          is SignalingMessage.Ping -> {
            signalingServer.send(SignalingMessage.Pong(msg.timestampMs))
          }
          else -> Unit
        }
      }
      is SignalingEvent.PeerDisconnected -> {
        if (_activeRole.value == SessionRole.RECEIVER) {
          resetReceiverForNextSender()
        }
      }
      is SignalingEvent.Error -> failSession(event.message)
    }
  }

  private suspend fun prepareReceiverPeerAndAnswer(offer: SignalingMessage.Offer) {
    runCatching {
      peerConnectionManager.createPeerConnection(
        settings = activeSettings,
        callbacks =
          object : PeerConnectionCallbacks {
            override fun onIceCandidateGenerated(candidate: IceCandidate) {
              scope.launch {
                signalingServer.send(
                  SignalingMessage.IceCandidate(
                    sdpMid = candidate.sdpMid,
                    sdpMLineIndex = candidate.sdpMLineIndex,
                    candidate = candidate.sdp,
                  ),
                )
              }
            }

            override fun onConnectionStateChanged(state: PeerConnection.PeerConnectionState) {
              handlePeerConnectionState(state, isSender = false)
            }

            override fun onRemoteVideoTrackReceived(videoTrack: VideoTrack?) {
              _remoteVideoTrack.value = videoTrack
              if (videoTrack != null) {
                transitionState(ConnectionEvent.StreamStarted)
              }
            }
          },
      )

      peerConnectionManager.setRemoteDescription(
        SessionDescription(SessionDescription.Type.OFFER, offer.sdp),
      )
      val answer = peerConnectionManager.createAnswer(preferH264 = activeSettings.hardwareH264Preferred)
      signalingServer.send(
        SignalingMessage.Answer(
          sdp = answer.description,
          receiverName = activeSettings.deviceName,
        ),
      )
      startStatsLoop(isSender = false)
    }.onFailure { err ->
      Log.e(TAG, "Receiver failed to handle WebRTC offer", err)
      failSession(err.message ?: "Failed to answer incoming stream")
    }
  }

  private fun resetReceiverForNextSender() {
    statsJob?.cancel()
    statsJob = null
    peerConnectionManager.closeSessionResources()
    _remoteVideoTrack.value = null
    _remotePeerName.value = null
    if (_activeRole.value == SessionRole.RECEIVER) {
      _connectionState.value = ConnectionState.SEARCHING
    }
  }

  private fun handlePeerConnectionState(
    state: PeerConnection.PeerConnectionState,
    isSender: Boolean,
  ) {
    when (state) {
      PeerConnection.PeerConnectionState.CONNECTING -> transitionState(ConnectionEvent.StartConnecting)
      PeerConnection.PeerConnectionState.CONNECTED -> {
        if (isSender) {
          transitionState(ConnectionEvent.StreamStarted)
        } else if (_remoteVideoTrack.value != null) {
          transitionState(ConnectionEvent.StreamStarted)
        } else {
          transitionState(ConnectionEvent.PeerConnected)
        }
      }
      PeerConnection.PeerConnectionState.DISCONNECTED,
      PeerConnection.PeerConnectionState.CLOSED -> {
        if (_activeRole.value == SessionRole.RECEIVER) {
          resetReceiverForNextSender()
        } else if (_activeRole.value == SessionRole.SENDER) {
          scope.launch { stopSessionInternal(sendDisconnect = false) }
        }
      }
      PeerConnection.PeerConnectionState.FAILED -> {
        failSession("WebRTC peer connection failed")
      }
      PeerConnection.PeerConnectionState.NEW -> Unit
    }
  }

  private fun startStatsLoop(isSender: Boolean) {
    statsJob?.cancel()
    statsJob =
      scope.launch {
        while (isActive) {
          delay(STATS_POLL_INTERVAL_MS)
          val profile = currentProfile
          val targetMbps = profile?.targetBitrateMbps ?: activeSettings.maxVideoBitrateMbps
          val tier = profile?.tierIndex ?: _streamStats.value.fallbackTier
          val stats = peerConnectionManager.collectStreamStats(isSender, tier, targetMbps)
          if (stats != null) {
            _streamStats.value = stats
            if (isSender && activeSettings.adaptiveFallbackEnabled && profile != null) {
              evaluateAdaptiveFallback(profile, stats)
            }
          }
        }
      }
  }

  private suspend fun evaluateAdaptiveFallback(profile: StreamingProfile, stats: StreamStats) {
    if (ResolutionFallbackPolicy.shouldStepDown(stats.packetLossPercent, stats.rttMs)) {
      consecutivePoorSamples++
      consecutiveHealthySamples = 0
      if (consecutivePoorSamples >= 2) {
        consecutivePoorSamples = 0
        val next = ResolutionFallbackPolicy.stepDown(profile)
        if (next != null && peerConnectionManager.updateCaptureProfile(next)) {
          currentProfile = next
          signalingClient.send(
            SignalingMessage.StreamMetadata(
              width = next.width,
              height = next.height,
              fps = next.fps,
              targetBitrateMbps = next.targetBitrateMbps,
              fallbackTier = next.tierIndex,
            ),
          )
        }
      }
    } else if (ResolutionFallbackPolicy.shouldStepUp(stats.packetLossPercent, stats.rttMs)) {
      consecutiveHealthySamples++
      consecutivePoorSamples = 0
      if (consecutiveHealthySamples >= 6) {
        consecutiveHealthySamples = 0
        val up =
          ResolutionFallbackPolicy.stepUp(
            current = profile,
            ceilingWidth = activeSettings.resolutionPreset.width,
            ceilingBitrateMbps = activeSettings.maxVideoBitrateMbps,
          )
        if (up != null && peerConnectionManager.updateCaptureProfile(up)) {
          currentProfile = up
          signalingClient.send(
            SignalingMessage.StreamMetadata(
              width = up.width,
              height = up.height,
              fps = up.fps,
              targetBitrateMbps = up.targetBitrateMbps,
              fallbackTier = up.tierIndex,
            ),
          )
        }
      }
    } else {
      consecutivePoorSamples = 0
      consecutiveHealthySamples = 0
    }
  }

  private fun failSession(message: String) {
    _errorMessage.value = message
    transitionState(ConnectionEvent.Fail)
    statsJob?.cancel()
    statsJob = null
    peerConnectionManager.closeSessionResources()
    signalingClient.disconnect()
    if (_activeRole.value == SessionRole.RECEIVER) {
      signalingServer.stop()
    }
    _remoteVideoTrack.value = null
    _activeRole.value = SessionRole.NONE
  }

  private fun transitionState(event: ConnectionEvent) {
    _connectionState.value = ConnectionStateMachine.transition(_connectionState.value, event)
  }

  companion object {
    private const val TAG = "ScreenBridge"
    private const val STATS_POLL_INTERVAL_MS = 1_500L
  }
}

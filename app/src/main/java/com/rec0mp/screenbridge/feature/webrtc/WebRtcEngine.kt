package com.rec0mp.screenbridge.feature.webrtc

import android.content.Intent
import android.os.Debug
import android.util.Log
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.DiscoveredPeer
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.feature.media.capture.AdaptationDecision
import com.rec0mp.screenbridge.feature.media.capture.AdaptiveQualityController
import com.rec0mp.screenbridge.feature.media.capture.H264Encoder
import com.rec0mp.screenbridge.feature.media.capture.ResolutionFallbackPolicy
import com.rec0mp.screenbridge.feature.media.capture.StreamingProfile
import kotlinx.coroutines.CoroutineExceptionHandler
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
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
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

  private val exceptionHandler: CoroutineExceptionHandler =
    CoroutineExceptionHandler { _, throwable ->
      Log.e(TAG, "Uncaught coroutine failure in WebRtcEngine [session=$currentSessionId]", throwable)
      scope.launch {
        sessionMutex.withLock {
          failSessionLocked(throwable.message ?: "Unexpected streaming error", throwable)
        }
      }
    }

  private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO + exceptionHandler)
  private val sessionMutex = Mutex()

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
      targetHardware = "PeerConnection + Hardware H.264 + Bidirectional LAN Signaling",
      phase = ImplementationPhase.IMPLEMENTED,
      details =
        "Symmetrical Sender/Receiver WebRTC transport over local TCP signaling with safe adaptive bitrate, 1080p/900p/720p H.264 fallback, and serialized cleanup.",
    )

  private var signalingJob: Job? = null
  private var statsJob: Job? = null
  private var activeSettings: ConnectionSettings = ConnectionSettings()
  private var currentProfile: StreamingProfile? = null
  private var qualityController: AdaptiveQualityController? = null
  @Volatile private var currentSessionId: String = ""
  @Volatile private var currentPcEpoch: Long = 0L
  @Volatile private var activeSignalingConnId: Long = 0L
  private var statsSampleCounter = 0

  override suspend fun startSenderSession(
    peer: DiscoveredPeer,
    consentData: Intent,
    settings: ConnectionSettings,
    onProjectionRevoked: () -> Unit,
  ): Result<Unit> =
    sessionMutex.withLock {
      stopSessionInternalLocked(sendDisconnect = false)

      val sessionId = SessionDiagnostics.newSessionId()
      currentSessionId = sessionId
      activeSettings = settings
      _activeRole.value = SessionRole.SENDER
      _remotePeerName.value = peer.displayName
      _errorMessage.value = null
      statsSampleCounter = 0
      transitionState(ConnectionEvent.StartConnecting)

      val initialProfile =
        ResolutionFallbackPolicy.initialProfile(
          preferredWidth = settings.resolutionPreset.width,
          preferredHeight = settings.resolutionPreset.height,
          preferredFps = settings.frameRatePreset.fps,
          preferredBitrateMbps = settings.maxVideoBitrateMbps,
        )
      currentProfile = initialProfile
      qualityController =
        AdaptiveQualityController(
          ceilingWidth = settings.resolutionPreset.width,
          ceilingBitrateMbps = settings.maxVideoBitrateMbps,
        )

      val initialStats =
        StreamStats(
          width = initialProfile.width,
          height = initialProfile.height,
          fps = initialProfile.fps,
          targetBitrateMbps = initialProfile.targetBitrateMbps,
          codec = "H.264",
          encoderImplementation = H264Encoder.findHardwareH264EncoderName(),
          decoderImplementation = H264Encoder.findHardwareH264DecoderName(),
          fallbackTier = initialProfile.tierIndex,
          sessionId = sessionId,
        )
      _streamStats.value = initialStats
      logDiagnostics("Sender session starting -> ${peer.hostAddress}:${peer.port}", initialStats)

      val connectResult = signalingClient.connect(peer.hostAddress, peer.port)
      if (connectResult.isFailure) {
        val err = connectResult.exceptionOrNull()
        val msg = "Unable to reach ${peer.displayName} (${peer.hostAddress}:${peer.port})"
        failSessionLocked(msg, err)
        return@withLock Result.failure(err ?: IllegalStateException(msg))
      }

      val connId = connectResult.getOrThrow()
      activeSignalingConnId = connId

      signalingJob =
        scope.launch {
          signalingClient.events.collect { event ->
            if (!SignalingEventGuard.isForActiveConnection(event, activeSignalingConnId)) {
              return@collect
            }
            handleSenderSignalingEvent(sessionId, event)
          }
        }

      return@withLock runCatching {
        val epoch =
          peerConnectionManager.createPeerConnection(
            settings = settings,
            callbacks =
              object : PeerConnectionCallbacks {
                override fun onIceCandidateGenerated(sessionEpoch: Long, candidate: IceCandidate) {
                  if (sessionEpoch != currentPcEpoch) return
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

                override fun onConnectionStateChanged(
                  sessionEpoch: Long,
                  state: PeerConnection.PeerConnectionState,
                ) {
                  if (sessionEpoch != currentPcEpoch) return
                  scope.launch {
                    handlePeerConnectionState(sessionId, sessionEpoch, state, isSender = true)
                  }
                }

                override fun onRemoteVideoTrackReceived(sessionEpoch: Long, videoTrack: VideoTrack?) =
                  Unit
              },
          )
        currentPcEpoch = epoch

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
        startStatsLoop(sessionId = sessionId, isSender = true)
      }.onFailure { err ->
        failSessionLocked(err.message ?: "Failed to start screen capture", err)
      }
    }

  override suspend fun startReceiverServer(settings: ConnectionSettings): Result<Unit> =
    sessionMutex.withLock {
      stopSessionInternalLocked(sendDisconnect = false)

      val sessionId = SessionDiagnostics.newSessionId()
      currentSessionId = sessionId
      activeSettings = settings
      _activeRole.value = SessionRole.RECEIVER
      _remotePeerName.value = null
      _remoteVideoTrack.value = null
      _errorMessage.value = null
      statsSampleCounter = 0
      transitionState(ConnectionEvent.StartSearching)

      val bindResult = signalingServer.start(settings.signalingPort)
      if (bindResult.isFailure) {
        val err = bindResult.exceptionOrNull()
        val msg = "Failed to bind receiver signaling port ${settings.signalingPort}"
        failSessionLocked(msg, err)
        return@withLock Result.failure(err ?: IllegalStateException(msg))
      }

      signalingJob =
        scope.launch {
          signalingServer.events.collect { event ->
            val currentServerConn = signalingServer.currentConnectionId
            if (currentServerConn > 0L && event.connectionId != currentServerConn) {
              return@collect
            }
            handleReceiverSignalingEvent(sessionId, event)
          }
        }

      val initialStats =
        StreamStats(
          width = settings.resolutionPreset.width,
          height = settings.resolutionPreset.height,
          fps = settings.frameRatePreset.fps,
          targetBitrateMbps = settings.maxVideoBitrateMbps,
          codec = "H.264",
          encoderImplementation = H264Encoder.findHardwareH264EncoderName(),
          decoderImplementation = H264Encoder.findHardwareH264DecoderName(),
          sessionId = sessionId,
        )
      _streamStats.value = initialStats
      logDiagnostics("Receiver listening on port ${settings.signalingPort}", initialStats)
      Result.success(Unit)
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
    sessionMutex.withLock {
      stopSessionInternalLocked(sendDisconnect = true)
    }
  }

  private suspend fun stopSessionInternalLocked(sendDisconnect: Boolean) {
    val previousRole = _activeRole.value
    val previousSession = currentSessionId

    // 1. Detach UI video sink BEFORE disposing native PeerConnection & VideoTrack
    _remoteVideoTrack.value = null
    statsJob?.cancel()
    statsJob = null
    currentPcEpoch = 0L
    activeSignalingConnId = 0L

    if (sendDisconnect) {
      when (previousRole) {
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

    _remotePeerName.value = null
    _activeRole.value = SessionRole.NONE
    currentProfile = null
    qualityController?.reset()
    qualityController = null
    currentSessionId = ""
    _streamStats.value =
      StreamStats(
        width = activeSettings.resolutionPreset.width,
        height = activeSettings.resolutionPreset.height,
        fps = activeSettings.frameRatePreset.fps,
        targetBitrateMbps = activeSettings.maxVideoBitrateMbps,
        encoderImplementation = H264Encoder.findHardwareH264EncoderName(),
        decoderImplementation = H264Encoder.findHardwareH264DecoderName(),
      )
    transitionState(ConnectionEvent.Disconnect)
    if (previousRole != SessionRole.NONE) {
      logDiagnostics("Session stopped (prevRole=$previousRole prevSession=$previousSession)", _streamStats.value)
    }
  }

  private suspend fun handleSenderSignalingEvent(sessionId: String, event: SignalingEvent) {
    sessionMutex.withLock {
      if (sessionId != currentSessionId || _activeRole.value != SessionRole.SENDER) return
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
                failSessionLocked(err.message ?: "Invalid receiver answer", err)
              }
            }
            is SignalingMessage.IceCandidate -> {
              peerConnectionManager.addRemoteIceCandidate(
                IceCandidate(msg.sdpMid, msg.sdpMLineIndex, msg.candidate),
              )
            }
            is SignalingMessage.Disconnect -> {
              Log.i(TAG, "Receiver disconnected [$sessionId]: ${msg.reason}")
              stopSessionInternalLocked(sendDisconnect = false)
            }
            is SignalingMessage.Ping -> {
              signalingClient.send(SignalingMessage.Pong(msg.timestampMs))
            }
            else -> Unit
          }
        }
        is SignalingEvent.PeerDisconnected -> {
          failSessionLocked(event.reason, null)
        }
        is SignalingEvent.Error -> failSessionLocked(event.message, null)
      }
    }
  }

  private suspend fun handleReceiverSignalingEvent(sessionId: String, event: SignalingEvent) {
    sessionMutex.withLock {
      if (sessionId != currentSessionId || _activeRole.value != SessionRole.RECEIVER) return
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
              prepareReceiverPeerAndAnswerLocked(sessionId, msg)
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
              Log.i(TAG, "Sender disconnected [$sessionId]: ${msg.reason}")
              resetReceiverForNextSenderLocked(sessionId)
            }
            is SignalingMessage.Ping -> {
              signalingServer.send(SignalingMessage.Pong(msg.timestampMs))
            }
            else -> Unit
          }
        }
        is SignalingEvent.PeerDisconnected -> {
          resetReceiverForNextSenderLocked(sessionId)
        }
        is SignalingEvent.Error -> failSessionLocked(event.message, null)
      }
    }
  }

  private suspend fun prepareReceiverPeerAndAnswerLocked(
    sessionId: String,
    offer: SignalingMessage.Offer,
  ) {
    runCatching {
      _remoteVideoTrack.value = null
      val epoch =
        peerConnectionManager.createPeerConnection(
          settings = activeSettings,
          callbacks =
            object : PeerConnectionCallbacks {
              override fun onIceCandidateGenerated(sessionEpoch: Long, candidate: IceCandidate) {
                if (sessionEpoch != currentPcEpoch) return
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

              override fun onConnectionStateChanged(
                sessionEpoch: Long,
                state: PeerConnection.PeerConnectionState,
              ) {
                if (sessionEpoch != currentPcEpoch) return
                scope.launch {
                  handlePeerConnectionState(sessionId, sessionEpoch, state, isSender = false)
                }
              }

              override fun onRemoteVideoTrackReceived(sessionEpoch: Long, videoTrack: VideoTrack?) {
                if (sessionEpoch != currentPcEpoch) return
                _remoteVideoTrack.value = videoTrack
                if (videoTrack != null) {
                  transitionState(ConnectionEvent.StreamStarted)
                }
              }
            },
        )
      currentPcEpoch = epoch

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
      startStatsLoop(sessionId = sessionId, isSender = false)
    }.onFailure { err ->
      failSessionLocked(err.message ?: "Failed to answer incoming stream", err)
    }
  }

  private suspend fun resetReceiverForNextSenderLocked(sessionId: String) {
    if (sessionId != currentSessionId || _activeRole.value != SessionRole.RECEIVER) return
    _remoteVideoTrack.value = null
    statsJob?.cancel()
    statsJob = null
    currentPcEpoch = 0L
    peerConnectionManager.closeSessionResources()
    _remotePeerName.value = null
    _connectionState.value = ConnectionState.SEARCHING
    logDiagnostics("Receiver reset and waiting for next Sender", _streamStats.value)
  }

  private suspend fun handlePeerConnectionState(
    sessionId: String,
    sessionEpoch: Long,
    state: PeerConnection.PeerConnectionState,
    isSender: Boolean,
  ) {
    sessionMutex.withLock {
      if (sessionId != currentSessionId || sessionEpoch != currentPcEpoch) return
      when (state) {
        PeerConnection.PeerConnectionState.CONNECTING -> transitionState(ConnectionEvent.StartConnecting)
        PeerConnection.PeerConnectionState.CONNECTED -> {
          if (isSender || _remoteVideoTrack.value != null) {
            transitionState(ConnectionEvent.StreamStarted)
          } else {
            transitionState(ConnectionEvent.PeerConnected)
          }
          logDiagnostics("PeerConnection CONNECTED", _streamStats.value)
        }
        PeerConnection.PeerConnectionState.DISCONNECTED,
        PeerConnection.PeerConnectionState.CLOSED -> {
          if (_activeRole.value == SessionRole.RECEIVER) {
            resetReceiverForNextSenderLocked(sessionId)
          } else if (_activeRole.value == SessionRole.SENDER) {
            stopSessionInternalLocked(sendDisconnect = false)
          }
        }
        PeerConnection.PeerConnectionState.FAILED -> {
          failSessionLocked("WebRTC peer connection failed", null)
        }
        PeerConnection.PeerConnectionState.NEW -> Unit
      }
    }
  }

  private fun startStatsLoop(sessionId: String, isSender: Boolean) {
    statsJob?.cancel()
    statsJob =
      scope.launch {
        while (isActive && sessionId == currentSessionId) {
          delay(STATS_POLL_INTERVAL_MS)
          if (sessionId != currentSessionId) break
          val profile = currentProfile
          val targetMbps = profile?.targetBitrateMbps ?: activeSettings.maxVideoBitrateMbps
          val tier = profile?.tierIndex ?: _streamStats.value.fallbackTier
          val stats = peerConnectionManager.collectStreamStats(isSender, tier, targetMbps, sessionId)
          if (stats != null && sessionId == currentSessionId) {
            _streamStats.value = stats
            statsSampleCounter++
            if (statsSampleCounter % 5 == 0) {
              logDiagnostics("Periodic telemetry", stats)
            }
            if (isSender && activeSettings.adaptiveFallbackEnabled && profile != null) {
              evaluateAdaptiveQuality(sessionId, profile, stats)
            }
          }
        }
      }
  }

  private suspend fun evaluateAdaptiveQuality(
    sessionId: String,
    profile: StreamingProfile,
    stats: StreamStats,
  ) {
    val controller = qualityController ?: return
    val decision =
      controller.evaluate(
        current = profile,
        packetLossPercent = stats.packetLossPercent,
        rttMs = stats.rttMs,
        actualFps = stats.fps,
        nowMs = System.currentTimeMillis(),
      )

    when (decision) {
      AdaptationDecision.Hold -> Unit
      is AdaptationDecision.AdjustBitrateOnly -> {
        if (sessionId == currentSessionId && peerConnectionManager.updateBitrateOnly(decision.profile)) {
          currentProfile = decision.profile
          logDiagnostics("Adaptive bitrate: ${decision.reason}", stats)
        }
      }
      is AdaptationDecision.ChangeResolution -> {
        if (sessionId == currentSessionId && peerConnectionManager.updateCaptureProfile(decision.profile)) {
          currentProfile = decision.profile
          logDiagnostics("Adaptive resolution: ${decision.reason}", stats)
          signalingClient.send(
            SignalingMessage.StreamMetadata(
              width = decision.profile.width,
              height = decision.profile.height,
              fps = decision.profile.fps,
              targetBitrateMbps = decision.profile.targetBitrateMbps,
              fallbackTier = decision.profile.tierIndex,
            ),
          )
        }
      }
    }
  }

  private suspend fun failSessionLocked(message: String, cause: Throwable?) {
    if (cause != null) {
      Log.e(TAG, "Session error [role=${_activeRole.value} session=$currentSessionId]: $message", cause)
    } else {
      Log.e(TAG, "Session error [role=${_activeRole.value} session=$currentSessionId]: $message")
    }
    logDiagnostics("Session failed", _streamStats.value, reason = message)

    _remoteVideoTrack.value = null
    statsJob?.cancel()
    statsJob = null
    currentPcEpoch = 0L
    activeSignalingConnId = 0L
    signalingJob?.cancel()
    signalingJob = null

    _errorMessage.value = message
    transitionState(ConnectionEvent.Fail)

    peerConnectionManager.closeSessionResources()
    signalingClient.disconnect()
    if (_activeRole.value == SessionRole.RECEIVER) {
      signalingServer.stop()
    }
    _activeRole.value = SessionRole.NONE
    currentProfile = null
    qualityController?.reset()
    qualityController = null
    currentSessionId = ""
  }

  private fun transitionState(event: ConnectionEvent) {
    _connectionState.value = ConnectionStateMachine.transition(_connectionState.value, event)
  }

  private fun logDiagnostics(eventLabel: String, stats: StreamStats, reason: String? = null) {
    val runtime = Runtime.getRuntime()
    val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024L * 1024L)
    val maxMb = runtime.maxMemory() / (1024L * 1024L)
    val nativeMb = Debug.getNativeHeapAllocatedSize() / (1024L * 1024L)
    val summary =
      SessionDiagnostics.formatSummary(
        role = _activeRole.value.name,
        sessionId = currentSessionId,
        state = _connectionState.value,
        stats = stats,
        heapUsedMb = usedMb,
        heapMaxMb = maxMb,
        nativeAllocatedMb = nativeMb,
        reason = reason,
      )
    Log.i(TAG, "$eventLabel | $summary")
  }

  companion object {
    private const val TAG = "ScreenBridge"
    private const val STATS_POLL_INTERVAL_MS = 2_000L
  }
}

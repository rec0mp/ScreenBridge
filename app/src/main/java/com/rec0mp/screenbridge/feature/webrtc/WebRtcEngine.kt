package com.rec0mp.screenbridge.feature.webrtc

import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.model.PipelineActionResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Pure peer-to-peer local signaling channel contract (no cloud server).
 *
 * Phase 2 will exchange SDP offers/answers and host ICE candidates directly over:
 * - Local LAN TCP/WebSocket server on ConnectionSettings.signalingPort
 * - Wi-Fi Direct Group Owner socket when TransportMode.WIFI_DIRECT is selected
 */
interface LocalSignalingChannel {
  val isListening: StateFlow<Boolean>

  suspend fun startServer(port: Int): PipelineActionResult

  suspend fun connectToPeer(hostAddress: String, port: Int): PipelineActionResult

  suspend fun close()
}

/**
 * Clearly separated WebRTC transport module.
 *
 * Designed for zero-cloud local LAN / Wi-Fi Direct operation:
 * - No STUN/TURN cloud servers required when operating on local subnet or P2P group.
 * - Hardware H.264 codec factory preference.
 * - Real-time VideoTrack + AudioTrack transmission.
 */
interface WebRtcEngine {
  val architectureStatus: ModuleArchitectureStatus
  val signalingStatus: StateFlow<PipelineActionResult>

  suspend fun initializePeerConnection(settings: ConnectionSettings): PipelineActionResult

  suspend fun closeSession()
}

class StubLocalSignalingChannel : LocalSignalingChannel {
  private val _isListening = MutableStateFlow(false)
  override val isListening: StateFlow<Boolean> = _isListening.asStateFlow()

  override suspend fun startServer(port: Int): PipelineActionResult =
    PipelineActionResult.PendingImplementation(
      moduleName = "Local P2P Signaling Socket",
      reason = "Local LAN/Wi-Fi Direct signaling socket on port $port is awaiting Phase 2.",
      nextMilestone = "Implement lightweight Ktor/ServerSocket JSON SDP & ICE exchange.",
    )

  override suspend fun connectToPeer(hostAddress: String, port: Int): PipelineActionResult =
    PipelineActionResult.PendingImplementation(
      moduleName = "Local P2P Signaling Client",
      reason = "Direct socket connection to $hostAddress:$port is awaiting Phase 2.",
      nextMilestone = "Implement TCP handshake for SDP offer/answer negotiation.",
    )

  override suspend fun close() {
    _isListening.value = false
  }
}

class StubWebRtcEngine(
  val signalingChannel: LocalSignalingChannel = StubLocalSignalingChannel(),
) : WebRtcEngine {

  private val _signalingStatus = MutableStateFlow<PipelineActionResult>(PipelineActionResult.Idle)
  override val signalingStatus: StateFlow<PipelineActionResult> = _signalingStatus.asStateFlow()

  override val architectureStatus =
    ModuleArchitectureStatus(
      id = "webrtc",
      name = "WebRTC Transport Engine",
      modulePackage = "com.rec0mp.screenbridge.feature.webrtc",
      targetHardware = "PeerConnectionFactory + Hardware H.264 + Local ICE",
      phase = ImplementationPhase.NOT_IMPLEMENTED,
      details =
        "Isolated WebRTC module interface & local signaling contracts created. Native libwebrtc dependency and PeerConnection wiring will be added in Phase 2.",
    )

  override suspend fun initializePeerConnection(settings: ConnectionSettings): PipelineActionResult {
    val result =
      PipelineActionResult.PendingImplementation(
        moduleName = "WebRTC Engine (${settings.transportMode.label})",
        reason =
          "libwebrtc PeerConnectionFactory is not linked yet. No media stream or fake connection is created.",
        nextMilestone =
          "Add WebRTC Android SDK, configure DefaultVideoEncoderFactory (H.264), and bind LocalSignalingChannel on port ${settings.signalingPort}.",
      )
    _signalingStatus.value = result
    return result
  }

  override suspend fun closeSession() {
    signalingChannel.close()
    _signalingStatus.value = PipelineActionResult.Idle
  }
}

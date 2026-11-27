package com.rec0mp.screenbridge.core.model

enum class ImplementationPhase(val badgeText: String) {
  IMPLEMENTED("Active"),
  SCAFFOLDED("Phase 3 Planned"),
  NOT_IMPLEMENTED("Not Implemented"),
}

enum class ConnectionState(val label: String) {
  DISCONNECTED("Disconnected"),
  SEARCHING("Searching"),
  CONNECTING("Connecting"),
  CONNECTED("Connected"),
  STREAMING("Streaming"),
  ERROR("Error"),
}

data class StreamStats(
  val width: Int = 1920,
  val height: Int = 1080,
  val fps: Int = 30,
  val bitrateKbps: Int = 0,
  val targetBitrateMbps: Int = 6,
  val codec: String = "H.264",
  val encoderImplementation: String = "Hardware H.264",
  val decoderImplementation: String = "Hardware H.264",
  val packetLossPercent: Double = 0.0,
  val rttMs: Long = 0L,
  val fallbackTier: Int = 0,
  val sessionId: String = "",
)

data class ModuleArchitectureStatus(
  val id: String,
  val name: String,
  val modulePackage: String,
  val targetHardware: String,
  val phase: ImplementationPhase,
  val details: String,
)

data class DiscoveredPeer(
  val id: String,
  val serviceName: String,
  val displayName: String,
  val hostAddress: String,
  val port: Int,
  val transportMode: TransportMode = TransportMode.WIFI_LAN,
)

sealed interface DiscoveryState {
  data object Idle : DiscoveryState

  data class Searching(val peers: List<DiscoveredPeer>) : DiscoveryState

  data class Available(val peers: List<DiscoveredPeer>) : DiscoveryState

  data class Error(val message: String) : DiscoveryState
}

package com.rec0mp.screenbridge.core.model

enum class ImplementationPhase(val badgeText: String) {
  IMPLEMENTED("Ready"),
  SCAFFOLDED("Scaffolded — Pending"),
  NOT_IMPLEMENTED("Not Implemented"),
}

data class ModuleArchitectureStatus(
  val id: String,
  val name: String,
  val modulePackage: String,
  val targetHardware: String,
  val phase: ImplementationPhase,
  val details: String,
)

sealed interface PipelineActionResult {
  data object Idle : PipelineActionResult

  data class PendingImplementation(
    val moduleName: String,
    val reason: String,
    val nextMilestone: String,
  ) : PipelineActionResult
}

data class DiscoveredPeer(
  val id: String,
  val name: String,
  val hostAddress: String?,
  val transportMode: TransportMode,
  val isDirectCapable: Boolean,
)

sealed interface DiscoveryState {
  data object Idle : DiscoveryState

  data class PendingEngine(val transportMode: TransportMode, val message: String) : DiscoveryState

  data class Available(val peers: List<DiscoveredPeer>) : DiscoveryState
}

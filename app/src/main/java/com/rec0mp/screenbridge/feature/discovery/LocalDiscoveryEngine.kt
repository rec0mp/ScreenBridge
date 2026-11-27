package com.rec0mp.screenbridge.feature.discovery

import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.model.TransportMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Contract for zero-cloud local device discovery.
 *
 * Phase 2 implementations will split into:
 * - NsdManager (_screenbridge._tcp) for Wi-Fi LAN discovery.
 * - WifiP2pManager for Wi-Fi Direct peer discovery & Group Owner negotiation.
 */
interface LocalDiscoveryEngine {
  val discoveryState: StateFlow<DiscoveryState>

  val architectureStatus: ModuleArchitectureStatus

  suspend fun startDiscovery(transportMode: TransportMode, discoveryPort: Int)

  suspend fun stopDiscovery()
}

class StubLocalDiscoveryEngine : LocalDiscoveryEngine {
  private val _discoveryState = MutableStateFlow<DiscoveryState>(DiscoveryState.Idle)
  override val discoveryState: StateFlow<DiscoveryState> = _discoveryState.asStateFlow()

  override val architectureStatus =
    ModuleArchitectureStatus(
      id = "discovery",
      name = "Local Device Discovery",
      modulePackage = "com.rec0mp.screenbridge.feature.discovery",
      targetHardware = "NsdManager (LAN) & WifiP2pManager (Wi-Fi Direct)",
      phase = ImplementationPhase.SCAFFOLDED,
      details =
        "Zero-cloud discovery contracts defined. Active mDNS service registration and Wi-Fi P2P group formation will be wired in Phase 2.",
    )

  override suspend fun startDiscovery(transportMode: TransportMode, discoveryPort: Int) {
    _discoveryState.value =
      DiscoveryState.PendingEngine(
        transportMode = transportMode,
        message =
          when (transportMode) {
            TransportMode.WIFI_LAN ->
              "mDNS / NsdManager listener on port $discoveryPort is not active yet. No fake peers are generated."
            TransportMode.WIFI_DIRECT ->
              "WifiP2pManager peer discovery is not active yet. Direct P2P negotiation is pending Phase 2."
          },
      )
  }

  override suspend fun stopDiscovery() {
    _discoveryState.value = DiscoveryState.Idle
  }
}

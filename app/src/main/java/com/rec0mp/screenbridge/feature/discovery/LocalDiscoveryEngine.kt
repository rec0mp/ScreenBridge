package com.rec0mp.screenbridge.feature.discovery

import com.rec0mp.screenbridge.core.model.DiscoveredPeer
import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import kotlinx.coroutines.flow.StateFlow

interface LocalDiscoveryEngine {
  val discoveryState: StateFlow<DiscoveryState>
  val isAdvertising: StateFlow<Boolean>
  val advertisedServiceName: StateFlow<String?>
  val architectureStatus: ModuleArchitectureStatus

  fun startDiscovery()

  fun stopDiscovery()

  fun startAdvertising(deviceName: String, port: Int)

  fun stopAdvertising()

  fun getLocalIpv4Addresses(): List<String>

  fun createManualPeer(ipAddress: String, port: Int, label: String? = null): DiscoveredPeer?
}

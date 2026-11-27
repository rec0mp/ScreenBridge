package com.example.core.settings

import com.example.core.model.ConnectionSettings
import com.example.core.model.FrameRatePreset
import com.example.core.model.TransportMode
import com.example.core.model.VideoResolutionPreset
import kotlinx.coroutines.flow.Flow

interface ConnectionSettingsRepository {
  val settings: Flow<ConnectionSettings>

  suspend fun updateDeviceName(name: String)

  suspend fun updateTransportMode(mode: TransportMode)

  suspend fun updatePorts(discoveryPort: Int, signalingPort: Int)

  suspend fun updateResolution(preset: VideoResolutionPreset)

  suspend fun updateFrameRate(preset: FrameRatePreset)

  suspend fun updateMaxBitrateMbps(mbps: Int)

  suspend fun updateHardwareH264Preferred(enabled: Boolean)

  suspend fun updateCaptureInternalAudio(enabled: Boolean)

  suspend fun updateAutoFullscreenInDex(enabled: Boolean)

  suspend fun updateKeepScreenAwake(enabled: Boolean)

  suspend fun resetToDefaults()
}

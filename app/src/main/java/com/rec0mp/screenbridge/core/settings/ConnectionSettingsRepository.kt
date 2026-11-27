package com.rec0mp.screenbridge.core.settings

import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.FrameRatePreset
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.core.model.VideoResolutionPreset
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

  suspend fun updateAdaptiveFallbackEnabled(enabled: Boolean)

  suspend fun updateUseStunFallback(enabled: Boolean)

  suspend fun updateCaptureInternalAudio(enabled: Boolean)

  suspend fun updateAutoFullscreenInDex(enabled: Boolean)

  suspend fun updateKeepScreenAwake(enabled: Boolean)

  suspend fun resetToDefaults()
}

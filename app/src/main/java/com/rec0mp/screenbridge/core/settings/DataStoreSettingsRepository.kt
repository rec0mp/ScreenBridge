package com.rec0mp.screenbridge.core.settings

import android.content.Context
import android.os.Build
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.FrameRatePreset
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.core.model.VideoResolutionPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.screenBridgeDataStore: DataStore<Preferences> by
  preferencesDataStore(name = "screenbridge_connection_settings")

class DataStoreSettingsRepository(private val context: Context) : ConnectionSettingsRepository {

  private object Keys {
    val DEVICE_NAME = stringPreferencesKey("device_name")
    val TRANSPORT_MODE = stringPreferencesKey("transport_mode")
    val DISCOVERY_PORT = intPreferencesKey("discovery_port")
    val SIGNALING_PORT = intPreferencesKey("signaling_port")
    val RESOLUTION_PRESET = stringPreferencesKey("resolution_preset")
    val FRAME_RATE_PRESET = stringPreferencesKey("frame_rate_preset")
    val MAX_BITRATE_MBPS = intPreferencesKey("max_bitrate_mbps")
    val HARDWARE_H264 = booleanPreferencesKey("hardware_h264")
    val ADAPTIVE_FALLBACK = booleanPreferencesKey("adaptive_fallback")
    val USE_STUN_FALLBACK = booleanPreferencesKey("use_stun_fallback")
    val CAPTURE_INTERNAL_AUDIO = booleanPreferencesKey("capture_internal_audio")
    val AUTO_FULLSCREEN_DEX = booleanPreferencesKey("auto_fullscreen_dex")
    val KEEP_SCREEN_AWAKE = booleanPreferencesKey("keep_screen_awake")
  }

  private val defaultDeviceName: String
    get() = Build.MODEL?.takeIf { it.isNotBlank() } ?: "Android Device"

  override val settings: Flow<ConnectionSettings> =
    context.screenBridgeDataStore.data.map { prefs ->
      ConnectionSettings(
        deviceName = prefs[Keys.DEVICE_NAME] ?: defaultDeviceName,
        transportMode =
          prefs[Keys.TRANSPORT_MODE]?.let { runCatching { TransportMode.valueOf(it) }.getOrNull() }
            ?: TransportMode.WIFI_LAN,
        discoveryPort = prefs[Keys.DISCOVERY_PORT] ?: 5353,
        signalingPort = prefs[Keys.SIGNALING_PORT] ?: 8899,
        resolutionPreset =
          prefs[Keys.RESOLUTION_PRESET]?.let {
            runCatching { VideoResolutionPreset.valueOf(it) }.getOrNull()
          } ?: VideoResolutionPreset.FHD_1080P,
        frameRatePreset =
          prefs[Keys.FRAME_RATE_PRESET]?.let {
            runCatching { FrameRatePreset.valueOf(it) }.getOrNull()
          } ?: FrameRatePreset.FPS_30,
        maxVideoBitrateMbps = prefs[Keys.MAX_BITRATE_MBPS] ?: 6,
        hardwareH264Preferred = prefs[Keys.HARDWARE_H264] ?: true,
        adaptiveFallbackEnabled = prefs[Keys.ADAPTIVE_FALLBACK] ?: true,
        useStunFallback = prefs[Keys.USE_STUN_FALLBACK] ?: false,
        captureInternalAudio = prefs[Keys.CAPTURE_INTERNAL_AUDIO] ?: false,
        autoFullscreenInDex = prefs[Keys.AUTO_FULLSCREEN_DEX] ?: true,
        keepScreenAwakeOnReceive = prefs[Keys.KEEP_SCREEN_AWAKE] ?: true,
      )
    }

  override suspend fun updateDeviceName(name: String) {
    val sanitized = name.trim().ifEmpty { defaultDeviceName }
    context.screenBridgeDataStore.edit { it[Keys.DEVICE_NAME] = sanitized }
  }

  override suspend fun updateTransportMode(mode: TransportMode) {
    context.screenBridgeDataStore.edit { it[Keys.TRANSPORT_MODE] = mode.name }
  }

  override suspend fun updatePorts(discoveryPort: Int, signalingPort: Int) {
    context.screenBridgeDataStore.edit {
      it[Keys.DISCOVERY_PORT] = discoveryPort.coerceIn(1024, 65535)
      it[Keys.SIGNALING_PORT] = signalingPort.coerceIn(1024, 65535)
    }
  }

  override suspend fun updateResolution(preset: VideoResolutionPreset) {
    context.screenBridgeDataStore.edit { it[Keys.RESOLUTION_PRESET] = preset.name }
  }

  override suspend fun updateFrameRate(preset: FrameRatePreset) {
    context.screenBridgeDataStore.edit { it[Keys.FRAME_RATE_PRESET] = preset.name }
  }

  override suspend fun updateMaxBitrateMbps(mbps: Int) {
    context.screenBridgeDataStore.edit { it[Keys.MAX_BITRATE_MBPS] = mbps.coerceIn(2, 25) }
  }

  override suspend fun updateHardwareH264Preferred(enabled: Boolean) {
    context.screenBridgeDataStore.edit { it[Keys.HARDWARE_H264] = enabled }
  }

  override suspend fun updateAdaptiveFallbackEnabled(enabled: Boolean) {
    context.screenBridgeDataStore.edit { it[Keys.ADAPTIVE_FALLBACK] = enabled }
  }

  override suspend fun updateUseStunFallback(enabled: Boolean) {
    context.screenBridgeDataStore.edit { it[Keys.USE_STUN_FALLBACK] = enabled }
  }

  override suspend fun updateCaptureInternalAudio(enabled: Boolean) {
    context.screenBridgeDataStore.edit { it[Keys.CAPTURE_INTERNAL_AUDIO] = enabled }
  }

  override suspend fun updateAutoFullscreenInDex(enabled: Boolean) {
    context.screenBridgeDataStore.edit { it[Keys.AUTO_FULLSCREEN_DEX] = enabled }
  }

  override suspend fun updateKeepScreenAwake(enabled: Boolean) {
    context.screenBridgeDataStore.edit { it[Keys.KEEP_SCREEN_AWAKE] = enabled }
  }

  override suspend fun resetToDefaults() {
    context.screenBridgeDataStore.edit { it.clear() }
  }
}

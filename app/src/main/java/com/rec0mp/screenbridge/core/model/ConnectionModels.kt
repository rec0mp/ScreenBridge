package com.rec0mp.screenbridge.core.model

enum class DeviceRole(val title: String, val targetDeviceHint: String) {
  SENDER(
    title = "Sender (Mirror Out)",
    targetDeviceHint = "Primary target: Samsung Galaxy S25",
  ),
  RECEIVER(
    title = "Receiver (Display)",
    targetDeviceHint = "Primary target: Samsung Galaxy S10 / DeX",
  ),
}

enum class TransportMode(val label: String, val summary: String) {
  WIFI_LAN(
    label = "Wi-Fi LAN (mDNS)",
    summary = "NSD/mDNS peer discovery & direct local WebRTC over Wi-Fi",
  ),
  WIFI_DIRECT(
    label = "Wi-Fi Direct (Phase 3)",
    summary = "Scheduled for Phase 3; Phase 2 uses Wi-Fi LAN",
  ),
}

enum class VideoResolutionPreset(
  val label: String,
  val width: Int,
  val height: Int,
) {
  HD_720P("720p (1280×720)", 1280, 720),
  HD_900P("900p (1600×900)", 1600, 900),
  FHD_1080P("1080p (1920×1080)", 1920, 1080),
}

enum class FrameRatePreset(val fps: Int, val label: String) {
  FPS_30(30, "30 FPS"),
  FPS_60(60, "60 FPS"),
}

data class ConnectionSettings(
  val deviceName: String = "Galaxy Device",
  val transportMode: TransportMode = TransportMode.WIFI_LAN,
  val discoveryPort: Int = 5353,
  val signalingPort: Int = 8899,
  val resolutionPreset: VideoResolutionPreset = VideoResolutionPreset.FHD_1080P,
  val frameRatePreset: FrameRatePreset = FrameRatePreset.FPS_30,
  val maxVideoBitrateMbps: Int = 6,
  val hardwareH264Preferred: Boolean = true,
  val adaptiveFallbackEnabled: Boolean = true,
  val useStunFallback: Boolean = false,
  val captureInternalAudio: Boolean = false,
  val autoFullscreenInDex: Boolean = true,
  val keepScreenAwakeOnReceive: Boolean = true,
)

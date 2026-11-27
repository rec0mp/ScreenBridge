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
    summary = "Peer discovery & direct local WebRTC over shared Wi-Fi subnet",
  ),
  WIFI_DIRECT(
    label = "Wi-Fi Direct (P2P)",
    summary = "Direct device-to-device group negotiation without router dependency",
  ),
}

enum class VideoResolutionPreset(
  val label: String,
  val width: Int,
  val height: Int,
) {
  HD_720P("720p (1280×720)", 1280, 720),
  FHD_1080P("1080p (1920×1080)", 1920, 1080),
  QHD_1440P("1440p (2560×1440)", 2560, 1440),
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
  val frameRatePreset: FrameRatePreset = FrameRatePreset.FPS_60,
  val maxVideoBitrateMbps: Int = 12,
  val hardwareH264Preferred: Boolean = true,
  val captureInternalAudio: Boolean = true,
  val autoFullscreenInDex: Boolean = true,
  val keepScreenAwakeOnReceive: Boolean = true,
)

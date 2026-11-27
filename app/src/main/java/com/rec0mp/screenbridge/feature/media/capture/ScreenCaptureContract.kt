package com.rec0mp.screenbridge.feature.media.capture

import android.os.Build
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus

data class SenderCapabilities(
  val androidSdk: Int = Build.VERSION.SDK_INT,
  val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
  val hasHardwareH264Encoder: Boolean = H264Encoder.hasHardwareH264Encoder(),
  val hardwareH264Description: String = H264Encoder.describeHardwareH264Support(),
  val supportsAudioPlaybackCapture: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
  val hardwareH264MimeType: String = "video/avc",
)

class SenderMediaCoordinator {
  val capabilities: SenderCapabilities by lazy { SenderCapabilities() }

  val architectureStatus: ModuleArchitectureStatus =
    ModuleArchitectureStatus(
      id = "sender_capture",
      name = "Sender Media Capture",
      modulePackage = "com.rec0mp.screenbridge.feature.media.capture",
      targetHardware = "MediaProjection + VirtualDisplay + Hardware H.264",
      phase = ImplementationPhase.IMPLEMENTED,
      details =
        "Active MediaProjection foreground service, ScreenCapturerAndroid Surface pipeline, hardware H.264 priority, and adaptive 1080p/900p/720p ladder. AudioPlaybackCapture reserved for Phase 3.",
    )
}

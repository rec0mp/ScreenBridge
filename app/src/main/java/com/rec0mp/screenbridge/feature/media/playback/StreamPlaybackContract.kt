package com.rec0mp.screenbridge.feature.media.playback

import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.feature.media.capture.H264Encoder

data class ReceiverEnvironmentInfo(
  val windowWidthDp: Int = 0,
  val windowHeightDp: Int = 0,
  val isMultiWindow: Boolean = false,
  val isDexModeLikely: Boolean = false,
  val isFullscreen: Boolean = false,
)

class ReceiverMediaCoordinator {
  val hasHardwareH264Decoder: Boolean by lazy { H264Encoder.hasHardwareH264Decoder() }

  val architectureStatus =
    ModuleArchitectureStatus(
      id = "receiver_playback",
      name = "Receiver Display & Video Decode",
      modulePackage = "com.rec0mp.screenbridge.feature.media.playback",
      targetHardware = "SurfaceViewRenderer + H.264 Hardware Decode (Samsung DeX)",
      phase = ImplementationPhase.IMPLEMENTED,
      details =
        "Live WebRTC VideoTrack rendering on SurfaceViewRenderer with aspect-fit scaling, Samsung DeX resizable windows, and immersive TV fullscreen. Audio playback reserved for Phase 3.",
    )
}

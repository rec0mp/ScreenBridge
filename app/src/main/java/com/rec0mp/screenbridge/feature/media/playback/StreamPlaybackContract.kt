package com.rec0mp.screenbridge.feature.media.playback

import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.model.PipelineActionResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class ReceiverEnvironmentInfo(
  val windowWidthDp: Int = 0,
  val windowHeightDp: Int = 0,
  val isMultiWindow: Boolean = false,
  val isDexModeLikely: Boolean = false,
  val isFullscreen: Boolean = false,
)

/**
 * Contract for Receiver-side video & audio playback pipeline
 * (Primary target: Samsung Galaxy S10 / Samsung DeX freeform & fullscreen windows).
 *
 * Phase 2 implementation responsibilities:
 * 1. Provide SurfaceView / SurfaceTextureRenderer bound to WebRTC VideoTrack.
 * 2. Hardware-accelerated H.264 decode & AudioTrack low-latency playback.
 * 3. Maintain aspect-ratio scaling across movable/resizable DeX windows.
 */
interface ReceiverMediaPipeline {
  val lastActionResult: StateFlow<PipelineActionResult>
  val architectureStatus: ModuleArchitectureStatus

  suspend fun prepareReceiverViewport(signalingPort: Int): PipelineActionResult

  suspend fun stop()
}

class StubReceiverMediaPipeline : ReceiverMediaPipeline {
  private val _lastActionResult = MutableStateFlow<PipelineActionResult>(PipelineActionResult.Idle)
  override val lastActionResult: StateFlow<PipelineActionResult> = _lastActionResult.asStateFlow()

  override val architectureStatus =
    ModuleArchitectureStatus(
      id = "receiver_playback",
      name = "Receiver Display & Audio",
      modulePackage = "com.rec0mp.screenbridge.feature.media.playback",
      targetHardware = "SurfaceView + H.264 Decoder + AudioTrack (Samsung DeX Ready)",
      phase = ImplementationPhase.SCAFFOLDED,
      details =
        "Resizable window layout, DeX configuration preservation, and immersive fullscreen controls are active. WebRTC VideoTrack/AudioTrack rendering is pending Phase 2.",
    )

  override suspend fun prepareReceiverViewport(signalingPort: Int): PipelineActionResult {
    val result =
      PipelineActionResult.PendingImplementation(
        moduleName = "Receiver Playback Pipeline (WebRTC VideoSink + AudioTrack)",
        reason =
          "Receiver listener on local port $signalingPort is not bound yet. No simulated video frames are rendered.",
        nextMilestone =
          "Attach WebRTC EglBase SurfaceViewRenderer and AudioDeviceModule output to ReceiverScreen.",
      )
    _lastActionResult.value = result
    return result
  }

  override suspend fun stop() {
    _lastActionResult.value = PipelineActionResult.Idle
  }
}

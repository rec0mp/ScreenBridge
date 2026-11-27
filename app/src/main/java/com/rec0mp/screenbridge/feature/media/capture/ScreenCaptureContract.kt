package com.rec0mp.screenbridge.feature.media.capture

import android.os.Build
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.model.PipelineActionResult
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class SenderCapabilities(
  val androidSdk: Int = Build.VERSION.SDK_INT,
  val deviceModel: String = "${Build.MANUFACTURER} ${Build.MODEL}".trim(),
  val supportsAudioPlaybackCapture: Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q,
  val hardwareH264MimeType: String = "video/avc",
)

/**
 * Contract for Sender-side capture pipeline (Primary target: Samsung Galaxy S25).
 *
 * Phase 2 implementation responsibilities:
 * 1. Obtain MediaProjection token from user consent ActivityResult.
 * 2. Bind VirtualDisplay to MediaCodec H.264 hardware encoder input Surface.
 * 3. Capture internal device audio via AudioPlaybackCaptureConfiguration (API 29+) where apps permit.
 * 4. Forward encoded H.264 NAL units & PCM/Opus audio frames into WebRtcEngine.
 */
interface SenderMediaPipeline {
  val capabilities: SenderCapabilities
  val lastActionResult: StateFlow<PipelineActionResult>
  val architectureStatus: ModuleArchitectureStatus

  suspend fun prepareAndStart(settings: ConnectionSettings): PipelineActionResult

  suspend fun stop()
}

class StubSenderMediaPipeline : SenderMediaPipeline {
  override val capabilities: SenderCapabilities = SenderCapabilities()

  private val _lastActionResult = MutableStateFlow<PipelineActionResult>(PipelineActionResult.Idle)
  override val lastActionResult: StateFlow<PipelineActionResult> = _lastActionResult.asStateFlow()

  override val architectureStatus =
    ModuleArchitectureStatus(
      id = "sender_capture",
      name = "Sender Media Capture",
      modulePackage = "com.rec0mp.screenbridge.feature.media.capture",
      targetHardware = "MediaProjection + MediaCodec (H.264) + AudioPlaybackCapture",
      phase = ImplementationPhase.SCAFFOLDED,
      details =
        "Capture contracts & ForegroundService declaration ready. VirtualDisplay, hardware H.264 encoder surface, and AudioPlaybackCapture loop are pending Phase 2.",
    )

  override suspend fun prepareAndStart(settings: ConnectionSettings): PipelineActionResult {
    val result =
      PipelineActionResult.PendingImplementation(
        moduleName = "Sender Media Pipeline (MediaProjection + H.264)",
        reason =
          "Screen capture and hardware H.264 encoding are not implemented yet. Target preset ${settings.resolutionPreset.label} @ ${settings.frameRatePreset.label} (${settings.maxVideoBitrateMbps} Mbps) is saved for Phase 2.",
        nextMilestone =
          "Wire MediaProjectionManager consent launcher -> ScreenCaptureForegroundService -> MediaCodec video/avc Surface -> WebRtcEngine.",
      )
    _lastActionResult.value = result
    return result
  }

  override suspend fun stop() {
    _lastActionResult.value = PipelineActionResult.Idle
  }
}

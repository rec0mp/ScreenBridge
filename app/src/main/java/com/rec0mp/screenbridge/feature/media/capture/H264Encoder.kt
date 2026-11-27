package com.rec0mp.screenbridge.feature.media.capture

import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaFormat
import android.os.Build
import android.util.Log
import org.webrtc.DefaultVideoDecoderFactory
import org.webrtc.DefaultVideoEncoderFactory
import org.webrtc.EglBase
import org.webrtc.VideoDecoderFactory
import org.webrtc.VideoEncoderFactory

data class StreamingProfile(
  val width: Int,
  val height: Int,
  val fps: Int,
  val targetBitrateBps: Int,
  val tierIndex: Int,
) {
  val targetBitrateMbps: Int
    get() = (targetBitrateBps / 1_000_000).coerceAtLeast(1)

  val resolutionLabel: String
    get() = "${width}×${height}"
}

/**
 * Adaptive resolution & safe bitrate ladder for ScreenBridge video streaming.
 *
 * Supported tiers:
 * - Tier 0: 1920 × 1080 @ 30 FPS (6 Mbps default)
 * - Tier 1: 1600 × 900  @ 30 FPS (4.5 Mbps)
 * - Tier 2: 1280 × 720  @ 30 FPS (3 Mbps)
 */
object ResolutionFallbackPolicy {

  val DEFAULT_LADDER: List<StreamingProfile> =
    listOf(
      StreamingProfile(width = 1920, height = 1080, fps = 30, targetBitrateBps = 6_000_000, tierIndex = 0),
      StreamingProfile(width = 1600, height = 900, fps = 30, targetBitrateBps = 4_500_000, tierIndex = 1),
      StreamingProfile(width = 1280, height = 720, fps = 30, targetBitrateBps = 3_000_000, tierIndex = 2),
    )

  const val MIN_BITRATE_BPS = 2_000_000

  fun initialProfile(
    preferredWidth: Int,
    preferredHeight: Int,
    preferredFps: Int,
    preferredBitrateMbps: Int,
  ): StreamingProfile {
    val matchingIndex =
      DEFAULT_LADDER.indexOfFirst { it.width == preferredWidth && it.height == preferredHeight }
    val index = if (matchingIndex >= 0) matchingIndex else 0
    val clampedBitrateBps = preferredBitrateMbps.coerceIn(2, 25) * 1_000_000
    val safeFps = preferredFps.coerceIn(15, 60)
    return DEFAULT_LADDER[index].copy(
      fps = safeFps,
      targetBitrateBps = clampedBitrateBps,
    )
  }

  fun stepDown(current: StreamingProfile): StreamingProfile? {
    val nextIndex = current.tierIndex + 1
    if (nextIndex >= DEFAULT_LADDER.size) return null
    val next = DEFAULT_LADDER[nextIndex]
    return next.copy(fps = minOf(current.fps, next.fps))
  }

  fun stepUp(current: StreamingProfile, ceilingWidth: Int, ceilingBitrateMbps: Int): StreamingProfile? {
    val prevIndex = current.tierIndex - 1
    if (prevIndex < 0) return null
    val candidate = DEFAULT_LADDER[prevIndex]
    if (candidate.width > ceilingWidth) return null
    val cappedBps = minOf(candidate.targetBitrateBps, ceilingBitrateMbps * 1_000_000)
    return candidate.copy(targetBitrateBps = cappedBps)
  }

  fun reduceBitrateInPlace(current: StreamingProfile): StreamingProfile? {
    val stepped = (current.targetBitrateBps * 3) / 4
    val minForTier = (DEFAULT_LADDER[current.tierIndex].targetBitrateBps / 2).coerceAtLeast(MIN_BITRATE_BPS)
    val nextBps = stepped.coerceAtLeast(minForTier)
    return if (nextBps < current.targetBitrateBps - 250_000) {
      current.copy(targetBitrateBps = nextBps)
    } else {
      null
    }
  }

  fun restoreBitrateInPlace(current: StreamingProfile, ceilingBitrateMbps: Int): StreamingProfile? {
    val tierMax = minOf(DEFAULT_LADDER[current.tierIndex].targetBitrateBps, ceilingBitrateMbps * 1_000_000)
    if (current.targetBitrateBps >= tierMax) return null
    val raised = (current.targetBitrateBps + 500_000).coerceAtMost(tierMax)
    return if (raised > current.targetBitrateBps) {
      current.copy(targetBitrateBps = raised)
    } else {
      null
    }
  }

  fun shouldStepDown(
    packetLossPercent: Double,
    rttMs: Long,
    actualFps: Int = 30,
    targetFps: Int = 30,
  ): Boolean {
    val networkCongested = packetLossPercent >= 5.0 || rttMs >= 250L
    val encoderOverloaded = actualFps in 1..((targetFps * 6) / 10)
    return networkCongested || encoderOverloaded
  }

  fun shouldStepUp(packetLossPercent: Double, rttMs: Long, actualFps: Int = 30, targetFps: Int = 30): Boolean =
    packetLossPercent < 0.5 && rttMs in 1L..70L && (actualFps == 0 || actualFps >= (targetFps * 85) / 100)
}

sealed interface AdaptationDecision {
  data object Hold : AdaptationDecision
  data class AdjustBitrateOnly(val profile: StreamingProfile, val reason: String) : AdaptationDecision
  data class ChangeResolution(val profile: StreamingProfile, val reason: String) : AdaptationDecision
}

/**
 * Hysteresis + cooldown controller that prioritizes safe bitrate adjustments over
 * disruptive VirtualDisplay/MediaCodec resolution changes.
 */
class AdaptiveQualityController(
  private val ceilingWidth: Int,
  private val ceilingBitrateMbps: Int,
  private val resolutionCooldownMs: Long = 20_000L,
) {
  private var consecutiveDegradedSamples = 0
  private var consecutiveHealthySamples = 0
  private var lastResolutionChangeMs = 0L

  fun evaluate(
    current: StreamingProfile,
    packetLossPercent: Double,
    rttMs: Long,
    actualFps: Int,
    nowMs: Long,
  ): AdaptationDecision {
    val isDegraded =
      ResolutionFallbackPolicy.shouldStepDown(
        packetLossPercent = packetLossPercent,
        rttMs = rttMs,
        actualFps = actualFps,
        targetFps = current.fps,
      )

    if (isDegraded) {
      consecutiveDegradedSamples++
      consecutiveHealthySamples = 0

      // First react safely by lowering bitrate after 2 degraded samples (~4s) without resetting VirtualDisplay
      if (consecutiveDegradedSamples == 2) {
        ResolutionFallbackPolicy.reduceBitrateInPlace(current)?.let { lowered ->
          return AdaptationDecision.AdjustBitrateOnly(
            profile = lowered,
            reason = "bitrate step-down (loss=${"%.1f".format(packetLossPercent)}%, rtt=${rttMs}ms, fps=$actualFps)",
          )
        }
      }

      // Only step down resolution after sustained congestion (4 samples ~8s) and outside cooldown
      val cooldownElapsed =
        lastResolutionChangeMs == 0L || (nowMs - lastResolutionChangeMs) >= resolutionCooldownMs
      if (consecutiveDegradedSamples >= 4 && cooldownElapsed) {
        val next = ResolutionFallbackPolicy.stepDown(current)
        if (next != null) {
          consecutiveDegradedSamples = 0
          lastResolutionChangeMs = nowMs
          return AdaptationDecision.ChangeResolution(
            profile = next,
            reason = "sustained overload (loss=${"%.1f".format(packetLossPercent)}%, rtt=${rttMs}ms, fps=$actualFps)",
          )
        }
      }
      return AdaptationDecision.Hold
    }

    val isHealthy =
      ResolutionFallbackPolicy.shouldStepUp(
        packetLossPercent = packetLossPercent,
        rttMs = rttMs,
        actualFps = actualFps,
        targetFps = current.fps,
      )

    if (isHealthy) {
      consecutiveHealthySamples++
      consecutiveDegradedSamples = 0

      // Restore bitrate gently within current resolution first
      if (consecutiveHealthySamples % 3 == 0) {
        ResolutionFallbackPolicy.restoreBitrateInPlace(current, ceilingBitrateMbps)?.let { raised ->
          return AdaptationDecision.AdjustBitrateOnly(
            profile = raised,
            reason = "healthy link bitrate recovery",
          )
        }
      }

      val cooldownElapsed =
        lastResolutionChangeMs == 0L || (nowMs - lastResolutionChangeMs) >= resolutionCooldownMs
      if (consecutiveHealthySamples >= 10 && cooldownElapsed) {
        val up = ResolutionFallbackPolicy.stepUp(current, ceilingWidth, ceilingBitrateMbps)
        if (up != null) {
          consecutiveHealthySamples = 0
          lastResolutionChangeMs = nowMs
          return AdaptationDecision.ChangeResolution(
            profile = up,
            reason = "sustained healthy link recovery",
          )
        }
      }
      return AdaptationDecision.Hold
    }

    consecutiveDegradedSamples = 0
    consecutiveHealthySamples = 0
    return AdaptationDecision.Hold
  }

  fun reset() {
    consecutiveDegradedSamples = 0
    consecutiveHealthySamples = 0
    lastResolutionChangeMs = 0L
  }
}

object H264Encoder {
  private const val TAG = "ScreenBridge"
  private const val MIME_AVC = MediaFormat.MIMETYPE_VIDEO_AVC

  fun hasHardwareH264Encoder(): Boolean = findHardwareCodec(isEncoder = true) != null

  fun hasHardwareH264Decoder(): Boolean = findHardwareCodec(isEncoder = false) != null

  fun findHardwareH264EncoderName(): String = findHardwareCodec(isEncoder = true) ?: "Software/Auto"

  fun findHardwareH264DecoderName(): String = findHardwareCodec(isEncoder = false) ?: "Software/Auto"

  fun describeHardwareH264Support(): String {
    val enc = findHardwareCodec(isEncoder = true)
    val dec = findHardwareCodec(isEncoder = false)
    return "H264 enc=${enc ?: "sw-fallback"}, dec=${dec ?: "sw-fallback"}"
  }

  fun createVideoEncoderFactory(eglContext: EglBase.Context): VideoEncoderFactory {
    Log.i(TAG, "Configuring WebRTC VideoEncoderFactory (${describeHardwareH264Support()})")
    // Constrained Baseline H.264 ensures symmetric hardware compatibility across Galaxy S10 (Exynos) and S25 (Snapdragon)
    return DefaultVideoEncoderFactory(
      eglContext,
      /* enableIntelVp8Encoder = */ false,
      /* enableH264HighProfile = */ false,
    )
  }

  fun createVideoDecoderFactory(eglContext: EglBase.Context): VideoDecoderFactory {
    Log.i(TAG, "Configuring WebRTC VideoDecoderFactory (${describeHardwareH264Support()})")
    return DefaultVideoDecoderFactory(eglContext)
  }

  /**
   * Reorders payload types in the m=video SDP line so H264 is preferred first.
   */
  fun preferH264InSdp(sdp: String): String {
    val lines = sdp.split("\r\n").toMutableList()
    val videoLineIndex = lines.indexOfFirst { it.startsWith("m=video ") }
    if (videoLineIndex < 0) return sdp

    val h264Payloads = mutableListOf<String>()
    val rtxToMain = mutableMapOf<String, String>()

    for (line in lines) {
      if (line.startsWith("a=rtpmap:") && line.contains("H264/90000", ignoreCase = true)) {
        val payload = line.substringAfter("a=rtpmap:").substringBefore(" ")
        if (payload.isNotBlank()) h264Payloads.add(payload)
      } else if (line.startsWith("a=fmtp:") && line.contains("apt=")) {
        val rtxPayload = line.substringAfter("a=fmtp:").substringBefore(" ")
        val aptPayload = line.substringAfter("apt=").substringBefore(";").trim()
        rtxToMain[rtxPayload] = aptPayload
      }
    }

    if (h264Payloads.isEmpty()) return sdp

    val preferredWithRtx = mutableListOf<String>()
    for (pt in h264Payloads) {
      preferredWithRtx.add(pt)
      rtxToMain.entries.filter { it.value == pt }.forEach { preferredWithRtx.add(it.key) }
    }

    val parts = lines[videoLineIndex].split(" ").toMutableList()
    if (parts.size <= 3) return sdp

    val header = parts.take(3)
    val payloads = parts.drop(3)
    val prioritized = preferredWithRtx.filter { it in payloads }
    val remaining = payloads.filterNot { it in prioritized }
    lines[videoLineIndex] = (header + prioritized + remaining).joinToString(" ")
    return lines.joinToString("\r\n")
  }

  private fun findHardwareCodec(isEncoder: Boolean): String? =
    runCatching {
      val list = MediaCodecList(MediaCodecList.REGULAR_CODECS)
      list.codecInfos.firstOrNull { info ->
        info.isEncoder == isEncoder &&
          info.supportedTypes.any { it.equals(MIME_AVC, ignoreCase = true) } &&
          isHardwareAcceleratedCodec(info)
      }?.name
    }.getOrNull()

  private fun isHardwareAcceleratedCodec(info: MediaCodecInfo): Boolean {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      return info.isHardwareAccelerated
    }
    val lower = info.name.lowercase()
    return !lower.startsWith("omx.google.") && !lower.startsWith("c2.android.")
  }
}

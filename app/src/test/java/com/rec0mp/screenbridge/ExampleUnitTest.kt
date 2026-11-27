package com.rec0mp.screenbridge

import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.FrameRatePreset
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.core.model.VideoResolutionPreset
import com.rec0mp.screenbridge.feature.media.capture.H264Encoder
import com.rec0mp.screenbridge.feature.media.capture.ResolutionFallbackPolicy
import com.rec0mp.screenbridge.feature.webrtc.ConnectionEvent
import com.rec0mp.screenbridge.feature.webrtc.ConnectionStateMachine
import com.rec0mp.screenbridge.feature.webrtc.SignalingCodec
import com.rec0mp.screenbridge.feature.webrtc.SignalingMessage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {

  @Test
  fun `streaming configuration defaults target 1080p 30fps 6mbps H264 with zero cloud STUN`() {
    val settings = ConnectionSettings()
    assertEquals(VideoResolutionPreset.FHD_1080P, settings.resolutionPreset)
    assertEquals(1920, settings.resolutionPreset.width)
    assertEquals(1080, settings.resolutionPreset.height)
    assertEquals(FrameRatePreset.FPS_30, settings.frameRatePreset)
    assertEquals(30, settings.frameRatePreset.fps)
    assertEquals(6, settings.maxVideoBitrateMbps)
    assertEquals(TransportMode.WIFI_LAN, settings.transportMode)
    assertTrue(settings.hardwareH264Preferred)
    assertTrue(settings.adaptiveFallbackEnabled)
    assertFalse(settings.useStunFallback)
    assertFalse(settings.captureInternalAudio)
  }

  @Test
  fun `connection state transitions follow Phase 2 streaming lifecycle`() {
    var state = ConnectionState.DISCONNECTED

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StartSearching)
    assertEquals(ConnectionState.SEARCHING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StartConnecting)
    assertEquals(ConnectionState.CONNECTING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.PeerConnected)
    assertEquals(ConnectionState.CONNECTED, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StreamStarted)
    assertEquals(ConnectionState.STREAMING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StreamStopped)
    assertEquals(ConnectionState.CONNECTED, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.Disconnect)
    assertEquals(ConnectionState.DISCONNECTED, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.Fail)
    assertEquals(ConnectionState.ERROR, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StartSearching)
    assertEquals(ConnectionState.SEARCHING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StopSearching)
    assertEquals(ConnectionState.DISCONNECTED, state)
  }

  @Test
  fun `signaling codec round-trips offer answer ice and metadata messages`() {
    val messages =
      listOf(
        SignalingMessage.Hello(deviceName = "Galaxy S25", role = "sender"),
        SignalingMessage.Offer(
          sdp = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\n",
          senderName = "Galaxy S25",
          width = 1920,
          height = 1080,
          fps = 30,
          targetBitrateMbps = 6,
        ),
        SignalingMessage.Answer(
          sdp = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\n",
          receiverName = "Galaxy S10 DeX",
        ),
        SignalingMessage.IceCandidate(
          sdpMid = "0",
          sdpMLineIndex = 0,
          candidate = "candidate:1 1 UDP 2122252543 192.168.1.20 54321 typ host",
        ),
        SignalingMessage.StreamMetadata(
          width = 1600,
          height = 900,
          fps = 30,
          targetBitrateMbps = 4,
          codec = "H.264",
          fallbackTier = 1,
        ),
        SignalingMessage.Disconnect(reason = "User stopped"),
      )

    for (msg in messages) {
      val encoded = SignalingCodec.encode(msg)
      val decoded = SignalingCodec.decode(encoded)
      assertTrue("Failed decoding $encoded", decoded.isSuccess)
      assertEquals(msg, decoded.getOrThrow())
    }

    assertTrue(SignalingCodec.decode("").isFailure)
    assertTrue(SignalingCodec.decode("{invalid json").isFailure)
  }

  @Test
  fun `resolution fallback policy steps down 1080p to 900p to 720p and respects ceiling`() {
    val start =
      ResolutionFallbackPolicy.initialProfile(
        preferredWidth = 1920,
        preferredHeight = 1080,
        preferredFps = 30,
        preferredBitrateMbps = 6,
      )
    assertEquals(1920, start.width)
    assertEquals(1080, start.height)
    assertEquals(30, start.fps)
    assertEquals(6, start.targetBitrateMbps)
    assertEquals(0, start.tierIndex)

    val tier1 = ResolutionFallbackPolicy.stepDown(start)!!
    assertEquals(1600, tier1.width)
    assertEquals(900, tier1.height)
    assertEquals(30, tier1.fps)
    assertEquals(1, tier1.tierIndex)

    val tier2 = ResolutionFallbackPolicy.stepDown(tier1)!!
    assertEquals(1280, tier2.width)
    assertEquals(720, tier2.height)
    assertEquals(30, tier2.fps)
    assertEquals(2, tier2.tierIndex)

    assertNull(ResolutionFallbackPolicy.stepDown(tier2))

    // Stepping up respects user ceiling (e.g. ceiling 1600 stops at 900p)
    val recoveredTo900 =
      ResolutionFallbackPolicy.stepUp(
        current = tier2,
        ceilingWidth = 1600,
        ceilingBitrateMbps = 6,
      )!!
    assertEquals(1600, recoveredTo900.width)
    assertNull(
      ResolutionFallbackPolicy.stepUp(
        current = recoveredTo900,
        ceilingWidth = 1600,
        ceilingBitrateMbps = 6,
      ),
    )

    assertTrue(ResolutionFallbackPolicy.shouldStepDown(packetLossPercent = 5.0, rttMs = 40))
    assertTrue(ResolutionFallbackPolicy.shouldStepDown(packetLossPercent = 0.2, rttMs = 250))
    assertTrue(ResolutionFallbackPolicy.shouldStepUp(packetLossPercent = 0.1, rttMs = 25))
  }

  @Test
  fun `preferH264InSdp prioritizes H264 and its RTX payload ahead of VP8 and VP9`() {
    val rawSdp =
      listOf(
        "v=0",
        "m=video 9 UDP/TLS/RTP/SAVPF 96 97 98 99 102 103",
        "a=rtpmap:96 VP8/90000",
        "a=rtpmap:97 rtx/90000",
        "a=fmtp:97 apt=96",
        "a=rtpmap:98 VP9/90000",
        "a=rtpmap:99 rtx/90000",
        "a=fmtp:99 apt=98",
        "a=rtpmap:102 H264/90000",
        "a=rtpmap:103 rtx/90000",
        "a=fmtp:103 apt=102",
      ).joinToString("\r\n")

    val reordered = H264Encoder.preferH264InSdp(rawSdp)
    val videoLine = reordered.split("\r\n").first { it.startsWith("m=video ") }
    assertEquals("m=video 9 UDP/TLS/RTP/SAVPF 102 103 96 97 98 99", videoLine)
  }
}

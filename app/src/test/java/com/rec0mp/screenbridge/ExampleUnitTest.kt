package com.rec0mp.screenbridge

import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.FrameRatePreset
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.core.model.VideoResolutionPreset
import com.rec0mp.screenbridge.feature.media.capture.AdaptationDecision
import com.rec0mp.screenbridge.feature.media.capture.AdaptiveQualityController
import com.rec0mp.screenbridge.feature.media.capture.H264Encoder
import com.rec0mp.screenbridge.feature.media.capture.ResolutionFallbackPolicy
import com.rec0mp.screenbridge.feature.webrtc.ConnectionEvent
import com.rec0mp.screenbridge.feature.webrtc.ConnectionStateMachine
import com.rec0mp.screenbridge.feature.webrtc.SessionDiagnostics
import com.rec0mp.screenbridge.feature.webrtc.SessionRole
import com.rec0mp.screenbridge.feature.webrtc.SignalingClient
import com.rec0mp.screenbridge.feature.webrtc.SignalingCodec
import com.rec0mp.screenbridge.feature.webrtc.SignalingEvent
import com.rec0mp.screenbridge.feature.webrtc.SignalingEventGuard
import com.rec0mp.screenbridge.feature.webrtc.SignalingMessage
import com.rec0mp.screenbridge.feature.webrtc.SignalingServer
import java.net.ServerSocket
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.filterIsInstance
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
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
  fun `connection state transitions and error recovery work symmetrically`() {
    var state = ConnectionState.DISCONNECTED

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StartSearching)
    assertEquals(ConnectionState.SEARCHING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StartConnecting)
    assertEquals(ConnectionState.CONNECTING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.PeerConnected)
    assertEquals(ConnectionState.CONNECTED, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StreamStarted)
    assertEquals(ConnectionState.STREAMING, state)

    // Failure -> Error -> Recovery back to Searching or Connecting
    state = ConnectionStateMachine.transition(state, ConnectionEvent.Fail)
    assertEquals(ConnectionState.ERROR, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StartSearching)
    assertEquals(ConnectionState.SEARCHING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.StopSearching)
    assertEquals(ConnectionState.DISCONNECTED, state)

    state = ConnectionStateMachine.transition(ConnectionState.ERROR, ConnectionEvent.StartConnecting)
    assertEquals(ConnectionState.CONNECTING, state)

    state = ConnectionStateMachine.transition(state, ConnectionEvent.Disconnect)
    assertEquals(ConnectionState.DISCONNECTED, state)
  }

  @Test
  fun `both device roles are cleanly represented and session diagnostics format all required fields`() {
    val roles = SessionRole.entries.toSet()
    assertTrue(roles.contains(SessionRole.SENDER))
    assertTrue(roles.contains(SessionRole.RECEIVER))
    assertTrue(roles.contains(SessionRole.NONE))

    val sid1 = SessionDiagnostics.newSessionId()
    val sid2 = SessionDiagnostics.newSessionId()
    assertTrue(sid1.startsWith("sb-"))
    assertNotEquals(sid1, sid2)

    val summary =
      SessionDiagnostics.formatSummary(
        role = SessionRole.SENDER.name,
        sessionId = sid1,
        state = ConnectionState.STREAMING,
        stats =
          StreamStats(
            width = 1920,
            height = 1080,
            fps = 30,
            bitrateKbps = 5800,
            encoderImplementation = "c2.exynos.h264.encoder",
            decoderImplementation = "c2.qti.avc.decoder",
          ),
        heapUsedMb = 42,
        heapMaxMb = 512,
        nativeAllocatedMb = 64,
        reason = "none",
      )

    assertTrue(summary.contains("role=SENDER"))
    assertTrue(summary.contains("session=$sid1"))
    assertTrue(summary.contains("state=STREAMING"))
    assertTrue(summary.contains("res=1920x1080"))
    assertTrue(summary.contains("fps=30"))
    assertTrue(summary.contains("bitrate=5800kbps"))
    assertTrue(summary.contains("enc=c2.exynos.h264.encoder"))
    assertTrue(summary.contains("dec=c2.qti.avc.decoder"))
    assertTrue(summary.contains("memJvm=42/512MB"))
    assertTrue(summary.contains("memNative=64MB"))
  }

  @Test
  fun `signaling codec round-trips offer answer ice and metadata messages`() {
    val messages =
      listOf(
        SignalingMessage.Hello(deviceName = "SM-G973F", role = "sender"),
        SignalingMessage.Offer(
          sdp = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\n",
          senderName = "SM-G973F",
          width = 1920,
          height = 1080,
          fps = 30,
          targetBitrateMbps = 6,
        ),
        SignalingMessage.Answer(
          sdp = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 96\r\n",
          receiverName = "Galaxy S25",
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
  fun `stale socket signaling events are ignored by SignalingEventGuard`() {
    val oldDisconnect = SignalingEvent.PeerDisconnected(connectionId = 1L, reason = "Old closed")
    val newMessage =
      SignalingEvent.MessageReceived(
        connectionId = 2L,
        message = SignalingMessage.Hello(deviceName = "Galaxy S25", role = "receiver"),
      )

    assertFalse(SignalingEventGuard.isForActiveConnection(oldDisconnect, activeConnectionId = 2L))
    assertFalse(SignalingEventGuard.isForActiveConnection(oldDisconnect, activeConnectionId = 0L))
    assertTrue(SignalingEventGuard.isForActiveConnection(newMessage, activeConnectionId = 2L))
  }

  @Test
  fun `bidirectional TCP signaling negotiation and resource cleanup work for both directions`() = runBlocking {
    val freePort = ServerSocket(0).use { it.localPort }
    val server = SignalingServer()
    val client = SignalingClient()
    val serverMessages = Channel<SignalingMessage>(Channel.UNLIMITED)
    val clientMessages = Channel<SignalingMessage>(Channel.UNLIMITED)

    val serverCollector =
      launch(start = CoroutineStart.UNDISPATCHED) {
        server.events.filterIsInstance<SignalingEvent.MessageReceived>().collect {
          serverMessages.send(it.message)
        }
      }
    val clientCollector =
      launch(start = CoroutineStart.UNDISPATCHED) {
        client.events.filterIsInstance<SignalingEvent.MessageReceived>().collect {
          clientMessages.send(it.message)
        }
      }

    try {
      // Direction 1: S25 (Sender) -> S10 (Receiver)
      assertTrue(server.start(freePort).isSuccess)
      assertTrue(server.isListening.value)

      val conn1 = client.connect("127.0.0.1", freePort).getOrThrow()
      assertTrue(conn1 > 0L)
      assertTrue(client.isConnected.value)

      val offer1 =
        SignalingMessage.Offer(
          sdp = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 102\r\n",
          senderName = "Galaxy S25",
          width = 1920,
          height = 1080,
          fps = 30,
          targetBitrateMbps = 6,
        )
      assertTrue(client.send(offer1))
      val receivedOffer1 = withTimeout(5_000L) { serverMessages.receive() }
      assertEquals(offer1, receivedOffer1)

      val answer1 = SignalingMessage.Answer(sdp = "v=0\r\nanswer1\r\n", receiverName = "Galaxy S10")
      assertTrue(server.send(answer1))
      val receivedAnswer1 = withTimeout(5_000L) { clientMessages.receive() }
      assertEquals(answer1, receivedAnswer1)

      // Clean disconnect & role reversal cleanup
      client.disconnect()
      assertFalse(client.isConnected.value)
      server.stop()
      assertFalse(server.isListening.value)

      // Direction 2: S10 (Sender) -> S25 (Receiver) on same port after cleanup
      assertTrue(server.start(freePort).isSuccess)
      val conn2 = client.connect("127.0.0.1", freePort).getOrThrow()
      assertTrue(conn2 > conn1)

      val offer2 =
        SignalingMessage.Offer(
          sdp = "v=0\r\nm=video 9 UDP/TLS/RTP/SAVPF 102\r\n",
          senderName = "SM-G973F",
          width = 1920,
          height = 1080,
          fps = 30,
          targetBitrateMbps = 6,
        )
      assertTrue(client.send(offer2))
      val receivedOffer2 = withTimeout(5_000L) { serverMessages.receive() }
      assertEquals(offer2, receivedOffer2)

      val answer2 = SignalingMessage.Answer(sdp = "v=0\r\nanswer2\r\n", receiverName = "Galaxy S25")
      assertTrue(server.send(answer2))
      val receivedAnswer2 = withTimeout(5_000L) { clientMessages.receive() }
      assertEquals(answer2, receivedAnswer2)
    } finally {
      serverCollector.cancel()
      clientCollector.cancel()
      serverMessages.close()
      clientMessages.close()
      client.disconnect()
      server.stop()
      assertFalse(client.isConnected.value)
      assertFalse(server.isListening.value)
    }
  }

  @Test
  fun `adaptive quality controller reduces bitrate before changing resolution and enforces cooldown`() {
    var profile =
      ResolutionFallbackPolicy.initialProfile(
        preferredWidth = 1920,
        preferredHeight = 1080,
        preferredFps = 30,
        preferredBitrateMbps = 6,
      )
    val controller =
      AdaptiveQualityController(
        ceilingWidth = 1920,
        ceilingBitrateMbps = 6,
        resolutionCooldownMs = 20_000L,
      )

    // Sample 1: hold (avoids knee-jerk changes on brief Wi-Fi jitter)
    val d1 = controller.evaluate(profile, packetLossPercent = 6.0, rttMs = 40, actualFps = 30, nowMs = 1_000L)
    assertTrue(d1 is AdaptationDecision.Hold)

    // Sample 2: safe bitrate step-down without changing 1920x1080 resolution
    val d2 = controller.evaluate(profile, packetLossPercent = 6.0, rttMs = 40, actualFps = 30, nowMs = 3_000L)
    assertTrue(d2 is AdaptationDecision.AdjustBitrateOnly)
    profile = (d2 as AdaptationDecision.AdjustBitrateOnly).profile
    assertEquals(1920, profile.width)
    assertTrue(profile.targetBitrateBps < 6_000_000)

    // Sample 3: hold before resolution drop
    val d3 = controller.evaluate(profile, packetLossPercent = 6.0, rttMs = 40, actualFps = 15, nowMs = 5_000L)
    assertTrue(d3 is AdaptationDecision.Hold)

    // Sample 4: sustained congestion/FPS drop -> step down resolution 1080p -> 900p
    val d4 = controller.evaluate(profile, packetLossPercent = 6.0, rttMs = 40, actualFps = 15, nowMs = 7_000L)
    assertTrue(d4 is AdaptationDecision.ChangeResolution)
    profile = (d4 as AdaptationDecision.ChangeResolution).profile
    assertEquals(1600, profile.width)
    assertEquals(900, profile.height)

    // Immediate further overload within 20s cooldown must NOT thrash resolution again
    repeat(4) { idx ->
      val duringCooldown =
        controller.evaluate(
          profile,
          packetLossPercent = 7.0,
          rttMs = 300L,
          actualFps = 14,
          nowMs = 9_000L + idx * 2_000L,
        )
      assertFalse(duringCooldown is AdaptationDecision.ChangeResolution)
    }

    // After cooldown expires (nowMs = 30_000L), sustained degradation steps 900p -> 720p
    val afterCooldown =
      controller.evaluate(profile, packetLossPercent = 7.0, rttMs = 300L, actualFps = 14, nowMs = 30_000L)
    assertTrue(afterCooldown is AdaptationDecision.ChangeResolution)
    profile = (afterCooldown as AdaptationDecision.ChangeResolution).profile
    assertEquals(1280, profile.width)
    assertEquals(720, profile.height)
    assertNull(ResolutionFallbackPolicy.stepDown(profile))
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

  @Test
  fun `applicationId and incremented version metadata remain consistent`() {
    assertEquals("com.rec0mp.screenbridge", BuildConfig.APPLICATION_ID)
    assertTrue(BuildConfig.VERSION_CODE >= 2)
    assertEquals("1.1", BuildConfig.VERSION_NAME)
  }
}

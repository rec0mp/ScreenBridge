package com.rec0mp.screenbridge

import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.PipelineActionResult
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.feature.discovery.StubLocalDiscoveryEngine
import com.rec0mp.screenbridge.feature.media.capture.StubSenderMediaPipeline
import com.rec0mp.screenbridge.feature.media.playback.StubReceiverMediaPipeline
import com.rec0mp.screenbridge.feature.webrtc.StubWebRtcEngine
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
  @Test
  fun `discovery stub honestly reports pending engine without fake peers`() = runTest {
    val engine = StubLocalDiscoveryEngine()
    engine.startDiscovery(TransportMode.WIFI_DIRECT, 5353)
    val state = engine.discoveryState.value
    assertTrue(state is DiscoveryState.PendingEngine)
    assertEquals(TransportMode.WIFI_DIRECT, (state as DiscoveryState.PendingEngine).transportMode)
  }

  @Test
  fun `webrtc and media stubs honestly report pending implementation`() = runTest {
    val settings = ConnectionSettings()
    val webRtc = StubWebRtcEngine()
    val sender = StubSenderMediaPipeline()
    val receiver = StubReceiverMediaPipeline()

    assertEquals(ImplementationPhase.NOT_IMPLEMENTED, webRtc.architectureStatus.phase)
    assertTrue(webRtc.initializePeerConnection(settings) is PipelineActionResult.PendingImplementation)
    assertTrue(sender.prepareAndStart(settings) is PipelineActionResult.PendingImplementation)
    assertTrue(receiver.prepareReceiverViewport(settings.signalingPort) is PipelineActionResult.PendingImplementation)
  }
}

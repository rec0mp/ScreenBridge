package com.rec0mp.screenbridge.core.di

import android.content.Context
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.settings.ConnectionSettingsRepository
import com.rec0mp.screenbridge.core.settings.DataStoreSettingsRepository
import com.rec0mp.screenbridge.feature.discovery.LocalDiscoveryEngine
import com.rec0mp.screenbridge.feature.discovery.StubLocalDiscoveryEngine
import com.rec0mp.screenbridge.feature.media.capture.SenderMediaPipeline
import com.rec0mp.screenbridge.feature.media.capture.StubSenderMediaPipeline
import com.rec0mp.screenbridge.feature.media.playback.ReceiverMediaPipeline
import com.rec0mp.screenbridge.feature.media.playback.StubReceiverMediaPipeline
import com.rec0mp.screenbridge.feature.webrtc.StubLocalSignalingChannel
import com.rec0mp.screenbridge.feature.webrtc.StubWebRtcEngine
import com.rec0mp.screenbridge.feature.webrtc.WebRtcEngine

/**
 * Lightweight dependency container using constructor injection.
 * Keeps UI and ViewModels cleanly decoupled from concrete Phase 2 WebRTC/Media implementations.
 */
class AppContainer(context: Context) {
  val settingsRepository: ConnectionSettingsRepository =
    DataStoreSettingsRepository(context.applicationContext)

  val discoveryEngine: LocalDiscoveryEngine = StubLocalDiscoveryEngine()

  val senderMediaPipeline: SenderMediaPipeline = StubSenderMediaPipeline()

  val receiverMediaPipeline: ReceiverMediaPipeline = StubReceiverMediaPipeline()

  val webRtcEngine: WebRtcEngine = StubWebRtcEngine(StubLocalSignalingChannel())

  val moduleStatuses: List<ModuleArchitectureStatus>
    get() =
      listOf(
        discoveryEngine.architectureStatus,
        senderMediaPipeline.architectureStatus,
        receiverMediaPipeline.architectureStatus,
        webRtcEngine.architectureStatus,
      )
}

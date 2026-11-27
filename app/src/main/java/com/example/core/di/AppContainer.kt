package com.example.core.di

import android.content.Context
import com.example.core.model.ModuleArchitectureStatus
import com.example.core.settings.ConnectionSettingsRepository
import com.example.core.settings.DataStoreSettingsRepository
import com.example.feature.discovery.LocalDiscoveryEngine
import com.example.feature.discovery.StubLocalDiscoveryEngine
import com.example.feature.media.capture.SenderMediaPipeline
import com.example.feature.media.capture.StubSenderMediaPipeline
import com.example.feature.media.playback.ReceiverMediaPipeline
import com.example.feature.media.playback.StubReceiverMediaPipeline
import com.example.feature.webrtc.StubLocalSignalingChannel
import com.example.feature.webrtc.StubWebRtcEngine
import com.example.feature.webrtc.WebRtcEngine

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

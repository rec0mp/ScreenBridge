package com.rec0mp.screenbridge.core.di

import android.content.Context
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.core.settings.ConnectionSettingsRepository
import com.rec0mp.screenbridge.core.settings.DataStoreSettingsRepository
import com.rec0mp.screenbridge.feature.discovery.LocalDiscoveryEngine
import com.rec0mp.screenbridge.feature.discovery.NsdLocalDiscoveryEngine
import com.rec0mp.screenbridge.feature.media.capture.MediaProjectionController
import com.rec0mp.screenbridge.feature.media.capture.SenderMediaCoordinator
import com.rec0mp.screenbridge.feature.media.playback.ReceiverMediaCoordinator
import com.rec0mp.screenbridge.feature.webrtc.PeerConnectionManager
import com.rec0mp.screenbridge.feature.webrtc.ScreenBridgeWebRtcEngine
import com.rec0mp.screenbridge.feature.webrtc.WebRtcEngine

/**
 * Application-scoped dependency container shared by MainActivity and ScreenCaptureService.
 */
class AppContainer(context: Context) {
  private val appContext = context.applicationContext

  val settingsRepository: ConnectionSettingsRepository = DataStoreSettingsRepository(appContext)

  val discoveryEngine: LocalDiscoveryEngine = NsdLocalDiscoveryEngine(appContext)

  val mediaProjectionController: MediaProjectionController = MediaProjectionController(appContext)

  val senderMediaCoordinator: SenderMediaCoordinator = SenderMediaCoordinator()

  val receiverMediaCoordinator: ReceiverMediaCoordinator = ReceiverMediaCoordinator()

  val peerConnectionManager: PeerConnectionManager = PeerConnectionManager(appContext)

  val webRtcEngine: WebRtcEngine = ScreenBridgeWebRtcEngine(peerConnectionManager)

  val moduleStatuses: List<ModuleArchitectureStatus>
    get() =
      listOf(
        discoveryEngine.architectureStatus,
        senderMediaCoordinator.architectureStatus,
        receiverMediaCoordinator.architectureStatus,
        webRtcEngine.architectureStatus,
      )
}

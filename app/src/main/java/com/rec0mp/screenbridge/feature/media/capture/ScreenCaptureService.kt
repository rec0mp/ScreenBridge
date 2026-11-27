package com.rec0mp.screenbridge.feature.media.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.rec0mp.screenbridge.MainActivity
import com.rec0mp.screenbridge.R
import com.rec0mp.screenbridge.ScreenBridgeApplication
import com.rec0mp.screenbridge.core.model.DiscoveredPeer
import com.rec0mp.screenbridge.core.model.TransportMode
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Foreground service with foregroundServiceType="mediaProjection".
 * Runs session work on Dispatchers.IO and enters foreground BEFORE acquiring MediaProjection.
 */
class ScreenCaptureService : Service() {

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val isStopping = AtomicBoolean(false)
  private var sessionJob: Job? = null

  private val appContainer by lazy {
    (application as ScreenBridgeApplication).appContainer
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP_PROJECTION) {
      Log.i(TAG, "ScreenCaptureService received ACTION_STOP_PROJECTION")
      stopProjectionAndSelf()
      return START_NOT_STICKY
    }

    isStopping.set(false)
    ensureNotificationChannel()
    val peerName = intent?.getStringExtra(EXTRA_PEER_NAME)
    val notification = buildNotification(peerName)

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }

    val host = intent?.getStringExtra(EXTRA_PEER_HOST)
    val port = intent?.getIntExtra(EXTRA_PEER_PORT, -1) ?: -1
    if (host.isNullOrBlank() || port <= 0) {
      Log.w(TAG, "ScreenCaptureService started without valid receiver host/port")
      stopProjectionAndSelf()
      return START_NOT_STICKY
    }

    val peer =
      DiscoveredPeer(
        id = intent.getStringExtra(EXTRA_PEER_ID) ?: "$host:$port",
        serviceName = peerName ?: host,
        displayName = peerName ?: host,
        hostAddress = host,
        port = port,
        transportMode = TransportMode.WIFI_LAN,
      )

    val consentIntent = appContainer.mediaProjectionController.consumeConsentIntent()
    if (consentIntent == null) {
      Log.w(TAG, "ScreenCaptureService missing MediaProjection consent token")
      stopProjectionAndSelf()
      return START_NOT_STICKY
    }

    isServiceRunning.set(true)
    sessionJob?.cancel()
    sessionJob =
      serviceScope.launch {
        appContainer.discoveryEngine.stopAdvertising()
        appContainer.discoveryEngine.stopDiscovery()
        val settings = appContainer.settingsRepository.settings.first()
        val result =
          appContainer.webRtcEngine.startSenderSession(
            peer = peer,
            consentData = consentIntent,
            settings = settings,
            onProjectionRevoked = {
              Log.w(TAG, "MediaProjection revoked by system; shutting down ScreenCaptureService")
              stopProjectionAndSelf()
            },
          )
        if (result.isFailure) {
          Log.e(TAG, "Sender WebRTC session failed to start", result.exceptionOrNull())
          stopProjectionAndSelf()
        }
      }

    return START_NOT_STICKY
  }

  override fun onTaskRemoved(rootIntent: Intent?) {
    stopProjectionAndSelf()
    super.onTaskRemoved(rootIntent)
  }

  override fun onDestroy() {
    isServiceRunning.set(false)
    if (isStopping.compareAndSet(false, true)) {
      sessionJob?.cancel()
      appContainer.mediaProjectionController.clear()
      CoroutineScope(Dispatchers.IO).launch {
        appContainer.webRtcEngine.stopSession()
      }
    }
    serviceScope.cancel()
    super.onDestroy()
  }

  private fun stopProjectionAndSelf() {
    if (!isStopping.compareAndSet(false, true)) return
    isServiceRunning.set(false)
    appContainer.mediaProjectionController.clear()
    sessionJob?.cancel()
    sessionJob = null

    CoroutineScope(Dispatchers.IO).launch {
      withTimeoutOrNull(3_000L) {
        appContainer.webRtcEngine.stopSession()
      }
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
    }
  }

  private fun ensureNotificationChannel() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
      val manager = getSystemService(NotificationManager::class.java)
      val channel =
        NotificationChannel(
          CHANNEL_ID,
          getString(R.string.service_notification_channel_name),
          NotificationManager.IMPORTANCE_LOW,
        )
      manager.createNotificationChannel(channel)
    }
  }

  private fun buildNotification(peerName: String?): Notification {
    val openIntent =
      PendingIntent.getActivity(
        this,
        0,
        Intent(this, MainActivity::class.java).apply {
          flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val stopIntent =
      PendingIntent.getService(
        this,
        1,
        Intent(this, ScreenCaptureService::class.java).apply { action = ACTION_STOP_PROJECTION },
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )

    val bodyText =
      if (!peerName.isNullOrBlank()) {
        "Mirroring screen to $peerName over local Wi-Fi."
      } else {
        getString(R.string.service_notification_text)
      }

    return NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_upload)
      .setContentTitle(getString(R.string.service_notification_title))
      .setContentText(bodyText)
      .setContentIntent(openIntent)
      .addAction(
        android.R.drawable.ic_menu_close_clear_cancel,
        getString(R.string.service_notification_stop),
        stopIntent,
      )
      .setOngoing(true)
      .build()
  }

  companion object {
    private const val TAG = "ScreenBridge"
    const val CHANNEL_ID = "screenbridge_projection_channel"
    const val NOTIFICATION_ID = 4101
    const val ACTION_START_PROJECTION = "com.rec0mp.screenbridge.action.START_PROJECTION"
    const val ACTION_STOP_PROJECTION = "com.rec0mp.screenbridge.action.STOP_PROJECTION"
    private const val EXTRA_PEER_ID = "extra_peer_id"
    private const val EXTRA_PEER_NAME = "extra_peer_name"
    private const val EXTRA_PEER_HOST = "extra_peer_host"
    private const val EXTRA_PEER_PORT = "extra_peer_port"

    private val isServiceRunning = AtomicBoolean(false)

    fun start(context: Context, peer: DiscoveredPeer) {
      val intent =
        Intent(context, ScreenCaptureService::class.java).apply {
          action = ACTION_START_PROJECTION
          putExtra(EXTRA_PEER_ID, peer.id)
          putExtra(EXTRA_PEER_NAME, peer.displayName)
          putExtra(EXTRA_PEER_HOST, peer.hostAddress)
          putExtra(EXTRA_PEER_PORT, peer.port)
        }
      ContextCompat.startForegroundService(context, intent)
    }

    fun stop(context: Context) {
      if (isServiceRunning.get()) {
        runCatching {
          context.stopService(Intent(context, ScreenCaptureService::class.java))
        }.onFailure { err ->
          Log.w(TAG, "ScreenCaptureService.stopService warning: ${err.message}")
        }
      }
    }
  }
}

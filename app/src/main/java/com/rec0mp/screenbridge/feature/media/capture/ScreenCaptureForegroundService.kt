package com.rec0mp.screenbridge.feature.media.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.rec0mp.screenbridge.R

/**
 * Foreground service skeleton declared with foregroundServiceType="mediaProjection"
 * as required by Android 14+ (and Samsung Galaxy S25) before acquiring MediaProjection.
 *
 * Phase 2 will attach the active MediaProjection callback, VirtualDisplay,
 * MediaCodec H.264 encoder, and AudioPlaybackCapture AudioRecord here.
 */
class ScreenCaptureForegroundService : Service() {

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    if (intent?.action == ACTION_STOP_PROJECTION) {
      stopForeground(STOP_FOREGROUND_REMOVE)
      stopSelf()
      return START_NOT_STICKY
    }

    ensureNotificationChannel()
    val notification = buildNotification()

    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
      startForeground(
        NOTIFICATION_ID,
        notification,
        ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION,
      )
    } else {
      startForeground(NOTIFICATION_ID, notification)
    }

    // No active capture pipeline in Phase 1; remain cleanly controllable.
    return START_NOT_STICKY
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

  private fun buildNotification(): Notification =
    NotificationCompat.Builder(this, CHANNEL_ID)
      .setSmallIcon(android.R.drawable.stat_sys_upload)
      .setContentTitle(getString(R.string.service_notification_title))
      .setContentText(getString(R.string.service_notification_text))
      .setOngoing(true)
      .build()

  companion object {
    const val CHANNEL_ID = "screenbridge_projection_channel"
    const val NOTIFICATION_ID = 4101
    const val ACTION_STOP_PROJECTION = "com.rec0mp.screenbridge.action.STOP_PROJECTION"
  }
}

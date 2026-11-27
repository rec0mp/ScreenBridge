package com.rec0mp.screenbridge.feature.media.capture

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager

/**
 * Coordinates Android's official MediaProjection consent flow and holds the
 * single-use projection result token until ScreenCaptureService consumes it.
 */
class MediaProjectionController(context: Context) {
  private val systemManager: MediaProjectionManager by lazy {
    context.applicationContext.getSystemService(Context.MEDIA_PROJECTION_SERVICE)
      as MediaProjectionManager
  }

  @Volatile private var pendingResultCode: Int = Activity.RESULT_CANCELED
  @Volatile private var pendingResultData: Intent? = null

  fun createScreenCaptureIntent(): Intent = systemManager.createScreenCaptureIntent()

  fun storeConsentResult(resultCode: Int, data: Intent?) {
    if (resultCode == Activity.RESULT_OK && data != null) {
      pendingResultCode = resultCode
      pendingResultData = Intent(data)
    } else {
      clear()
    }
  }

  /**
   * Returns and clears the stored MediaProjection consent Intent so single-use tokens
   * on Android 14+ are never reused across sessions.
   */
  fun consumeConsentIntent(): Intent? {
    val data = pendingResultData
    val isOk = pendingResultCode == Activity.RESULT_OK
    clear()
    return if (isOk && data != null) Intent(data) else null
  }

  fun hasValidConsent(): Boolean =
    pendingResultCode == Activity.RESULT_OK && pendingResultData != null

  fun clear() {
    pendingResultCode = Activity.RESULT_CANCELED
    pendingResultData = null
  }
}

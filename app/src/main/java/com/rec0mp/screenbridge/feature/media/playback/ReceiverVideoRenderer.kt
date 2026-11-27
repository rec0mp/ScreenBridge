package com.rec0mp.screenbridge.feature.media.playback

import android.util.Log
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private const val TAG = "ScreenBridge"

/**
 * Wraps WebRTC SurfaceViewRenderer inside Compose AndroidView with hardware scaling
 * and aspect-ratio preservation for Samsung DeX resizable windows and fullscreen TV output.
 */
@Composable
fun ReceiverVideoRenderer(
  videoTrack: VideoTrack?,
  eglContext: EglBase.Context,
  modifier: Modifier = Modifier,
  onFirstFrameRendered: () -> Unit = {},
) {
  var rendererRef by remember { mutableStateOf<SurfaceViewRenderer?>(null) }
  var attachedTrack by remember { mutableStateOf<VideoTrack?>(null) }

  DisposableEffect(videoTrack, rendererRef) {
    val renderer = rendererRef
    if (renderer != null && videoTrack != null) {
      if (attachedTrack !== videoTrack) {
        attachedTrack?.let { prev -> runCatching { prev.removeSink(renderer) } }
        runCatching {
          videoTrack.addSink(renderer)
          attachedTrack = videoTrack
          Log.i(TAG, "Attached remote VideoTrack to SurfaceViewRenderer")
        }.onFailure { err ->
          Log.w(TAG, "Unable to attach VideoTrack sink: ${err.message}")
        }
      }
    }
    onDispose {
      val currentRenderer = rendererRef
      val currentTrack = attachedTrack
      if (currentRenderer != null && currentTrack != null) {
        runCatching { currentTrack.removeSink(currentRenderer) }
      }
      attachedTrack = null
    }
  }

  AndroidView(
    modifier = modifier,
    factory = { context ->
      SurfaceViewRenderer(context).apply {
        layoutParams =
          ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT,
          )
        init(
          eglContext,
          object : RendererCommon.RendererEvents {
            override fun onFirstFrameRendered() {
              Log.i(TAG, "Receiver SurfaceViewRenderer rendered first video frame")
              onFirstFrameRendered()
            }

            override fun onFrameResolutionChanged(
              videoWidth: Int,
              videoHeight: Int,
              rotation: Int,
            ) {
              Log.d(
                TAG,
                "Receiver frame resolution changed: ${videoWidth}x$videoHeight rot=$rotation",
              )
            }
          },
        )
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        setEnableHardwareScaler(true)
        setMirror(false)
        rendererRef = this
      }
    },
    update = { renderer ->
      renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
    },
    onRelease = { renderer ->
      attachedTrack?.let { track -> runCatching { track.removeSink(renderer) } }
      attachedTrack = null
      rendererRef = null
      runCatching { renderer.release() }
      Log.d(TAG, "Released Receiver SurfaceViewRenderer")
    },
  )
}

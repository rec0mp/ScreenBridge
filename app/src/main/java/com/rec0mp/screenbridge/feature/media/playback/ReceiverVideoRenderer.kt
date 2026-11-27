package com.rec0mp.screenbridge.feature.media.playback

import android.util.Log
import android.view.ViewGroup
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import org.webrtc.VideoTrack

private const val TAG = "ScreenBridge"

private class RendererHolder {
  var renderer: SurfaceViewRenderer? = null
  var attachedTrack: VideoTrack? = null
  var isInitialized: Boolean = false
}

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
  val holder = remember { RendererHolder() }

  fun detachCurrentTrack(renderer: SurfaceViewRenderer) {
    val previous = holder.attachedTrack
    holder.attachedTrack = null
    if (previous != null) {
      runCatching { previous.removeSink(renderer) }
        .onFailure { err ->
          Log.d(TAG, "Skipped removeSink on closed VideoTrack: ${err.message}")
        }
    }
  }

  DisposableEffect(videoTrack) {
    val renderer = holder.renderer
    if (renderer != null && holder.isInitialized) {
      if (videoTrack != null && holder.attachedTrack !== videoTrack) {
        detachCurrentTrack(renderer)
        runCatching {
          videoTrack.addSink(renderer)
          holder.attachedTrack = videoTrack
          Log.i(TAG, "Attached remote VideoTrack to SurfaceViewRenderer")
        }.onFailure { err ->
          Log.w(TAG, "Unable to attach VideoTrack sink: ${err.message}")
        }
      } else if (videoTrack == null) {
        detachCurrentTrack(renderer)
      }
    }
    onDispose {
      holder.renderer?.let { currentRenderer ->
        detachCurrentTrack(currentRenderer)
      }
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
        runCatching {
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
          holder.isInitialized = true
        }.onFailure { err ->
          Log.e(TAG, "SurfaceViewRenderer init failed", err)
        }
        setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        setEnableHardwareScaler(true)
        setMirror(false)
        holder.renderer = this
        if (videoTrack != null && holder.isInitialized) {
          runCatching {
            videoTrack.addSink(this)
            holder.attachedTrack = videoTrack
            Log.i(TAG, "Attached initial VideoTrack in SurfaceViewRenderer factory")
          }.onFailure { err ->
            Log.w(TAG, "Initial addSink failed: ${err.message}")
          }
        }
      }
    },
    update = { renderer ->
      renderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
      if (holder.isInitialized && videoTrack != null && holder.attachedTrack !== videoTrack) {
        detachCurrentTrack(renderer)
        runCatching {
          videoTrack.addSink(renderer)
          holder.attachedTrack = videoTrack
          Log.i(TAG, "Attached updated VideoTrack to SurfaceViewRenderer")
        }.onFailure { err ->
          Log.w(TAG, "Updated addSink failed: ${err.message}")
        }
      } else if (videoTrack == null && holder.attachedTrack != null) {
        detachCurrentTrack(renderer)
      }
    },
    onRelease = { renderer ->
      detachCurrentTrack(renderer)
      holder.renderer = null
      if (holder.isInitialized) {
        holder.isInitialized = false
        runCatching { renderer.release() }
          .onFailure { err -> Log.w(TAG, "SurfaceViewRenderer release warning: ${err.message}") }
      }
      Log.d(TAG, "Released Receiver SurfaceViewRenderer")
    },
  )
}

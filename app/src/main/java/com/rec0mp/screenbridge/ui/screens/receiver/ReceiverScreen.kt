package com.rec0mp.screenbridge.ui.screens.receiver

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import android.os.OutcomeReceiver
import android.util.Log
import android.view.View
import android.view.ViewTreeObserver
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.FullscreenExit
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.PlayCircleOutline
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.movableContentOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.StreamStats
import com.rec0mp.screenbridge.feature.media.playback.ReceiverEnvironmentInfo
import com.rec0mp.screenbridge.feature.media.playback.ReceiverVideoRenderer
import com.rec0mp.screenbridge.ui.components.ConnectionStateBadge
import com.rec0mp.screenbridge.ui.components.SessionErrorBanner
import com.rec0mp.screenbridge.ui.components.SpecMetricTile
import com.rec0mp.screenbridge.ui.theme.BridgeIndigo
import com.rec0mp.screenbridge.ui.theme.ElectricCyan
import com.rec0mp.screenbridge.ui.theme.ObsidianBg
import com.rec0mp.screenbridge.ui.theme.SignalCoral
import org.webrtc.EglBase
import org.webrtc.VideoTrack

@Composable
fun ReceiverScreen(
  viewModel: ReceiverViewModel,
  onFullscreenChanged: (Boolean) -> Unit,
  onNavigateToSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val view = LocalView.current
  val context = LocalContext.current
  val activity = context.findActivity()

  LaunchedEffect(Unit) {
    viewModel.refreshLocalAddresses()
  }

  LaunchedEffect(uiState.remoteVideoTrack, uiState.settings.autoFullscreenInDex, activity) {
    val isMultiWindow = activity?.isInMultiWindowMode == true
    if (uiState.remoteVideoTrack != null && uiState.settings.autoFullscreenInDex && isMultiWindow) {
      if (!uiState.isFullscreen) {
        viewModel.toggleFullscreen()
      }
    }
  }

  BackHandler(enabled = uiState.isFullscreen) {
    viewModel.exitFullscreen()
  }

  val lifecycleOwner = LocalLifecycleOwner.current

  DisposableEffect(uiState.isFullscreen, view, activity, lifecycleOwner) {
    onFullscreenChanged(uiState.isFullscreen)
    applyReceiverFullscreenSystemUi(activity = activity, view = view, isFullscreen = uiState.isFullscreen)

    val focusListener =
      ViewTreeObserver.OnWindowFocusChangeListener { hasFocus ->
        if (hasFocus && uiState.isFullscreen) {
          applyReceiverFullscreenSystemUi(activity = activity, view = view, isFullscreen = true)
        }
      }
    val lifecycleObserver =
      LifecycleEventObserver { _, event ->
        if (event == Lifecycle.Event.ON_RESUME && uiState.isFullscreen) {
          applyReceiverFullscreenSystemUi(activity = activity, view = view, isFullscreen = true)
        }
      }

    val observerTree = view.viewTreeObserver
    if (observerTree.isAlive) {
      observerTree.addOnWindowFocusChangeListener(focusListener)
    }
    lifecycleOwner.lifecycle.addObserver(lifecycleObserver)

    onDispose {
      if (observerTree.isAlive) {
        observerTree.removeOnWindowFocusChangeListener(focusListener)
      }
      lifecycleOwner.lifecycle.removeObserver(lifecycleObserver)
      onFullscreenChanged(false)
      applyReceiverFullscreenSystemUi(activity = activity, view = view, isFullscreen = false)
    }
  }

  DisposableEffect(uiState.settings.keepScreenAwakeOnReceive, uiState.isReceiverRunning, activity) {
    val window = activity?.window
    if (window != null && uiState.settings.keepScreenAwakeOnReceive && uiState.isReceiverRunning) {
      window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
    onDispose {
      window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }
  }

  BoxWithConstraints(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    val widthDp = maxWidth.value.toInt()
    val heightDp = maxHeight.value.toInt()
    val isMultiWindow = activity?.isInMultiWindowMode == true
    val envInfo =
      ReceiverEnvironmentInfo(
        windowWidthDp = widthDp,
        windowHeightDp = heightDp,
        isMultiWindow = isMultiWindow,
        isDexModeLikely = isMultiWindow || widthDp >= 840,
        isFullscreen = uiState.isFullscreen,
      )

    // Keep SurfaceViewRenderer alive across inline <-> fullscreen transitions
    val movableViewport =
      remember {
        movableContentOf<ViewportRenderParams> { params ->
          StreamViewportSurface(
            envInfo = params.envInfo,
            connectionState = params.connectionState,
            signalingPort = params.signalingPort,
            remoteVideoTrack = params.remoteVideoTrack,
            remoteSenderName = params.remoteSenderName,
            eglContext = params.eglContext,
            onToggleFullscreen = params.onToggleFullscreen,
            modifier = params.modifier,
          )
        }
      }

    if (uiState.isFullscreen) {
      Box(
        modifier = Modifier.fillMaxSize().background(ObsidianBg).testTag("receiver_fullscreen_box"),
      ) {
        movableViewport(
          ViewportRenderParams(
            envInfo = envInfo,
            connectionState = uiState.connectionState,
            signalingPort = uiState.settings.signalingPort,
            remoteVideoTrack = uiState.remoteVideoTrack,
            remoteSenderName = uiState.remoteSenderName,
            eglContext = viewModel.eglContext,
            onToggleFullscreen = viewModel::toggleFullscreen,
            modifier = Modifier.fillMaxSize(),
          ),
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.fillMaxSize().widthIn(max = 960.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        item {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Receiver Viewport",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onBackground,
              )
              Text(
                text = "Samsung DeX & Resizable TV Window • Works on S10 or S25",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            ConnectionStateBadge(state = uiState.connectionState)
          }
        }

        item {
          SessionErrorBanner(
            errorMessage = uiState.errorMessage,
            onDismiss = viewModel::dismissError,
          )
        }

        item {
          movableViewport(
            ViewportRenderParams(
              envInfo = envInfo,
              connectionState = uiState.connectionState,
              signalingPort = uiState.settings.signalingPort,
              remoteVideoTrack = uiState.remoteVideoTrack,
              remoteSenderName = uiState.remoteSenderName,
              eglContext = viewModel.eglContext,
              onToggleFullscreen = viewModel::toggleFullscreen,
              modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f),
            ),
          )
        }

        item {
          val stats: StreamStats = uiState.streamStats
          val bitrateLabel =
            if (stats.bitrateKbps > 0) String.format("%.1f Mbps", stats.bitrateKbps / 1000.0) else "—"
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            SpecMetricTile(
              icon = Icons.Outlined.Videocam,
              label = "Stream",
              value =
                if (uiState.remoteVideoTrack != null) "${stats.width}×${stats.height}" else "Waiting",
              modifier = Modifier.weight(1f),
            )
            SpecMetricTile(
              icon = Icons.Outlined.Speed,
              label = "FPS / Rate",
              value = if (uiState.remoteVideoTrack != null) "${stats.fps} • $bitrateLabel" else "—",
              modifier = Modifier.weight(1f),
            )
            SpecMetricTile(
              icon = Icons.Outlined.DesktopWindows,
              label = "Window",
              value =
                if (envInfo.isDexModeLikely) {
                  "DeX ${envInfo.windowWidthDp}×${envInfo.windowHeightDp}"
                } else {
                  "${envInfo.windowWidthDp}×${envInfo.windowHeightDp} dp"
                },
              modifier = Modifier.weight(1f),
            )
          }
        }

        item {
          Card(
            colors =
              CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            shape = MaterialTheme.shapes.large,
          ) {
            Column(
              modifier = Modifier.padding(18.dp),
              verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
              Text(
                text = "Receiver Controls & Local Address",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )

              val addressesText =
                if (uiState.localIpv4Addresses.isEmpty()) {
                  "No Wi-Fi IPv4 detected • Connect to Wi-Fi LAN"
                } else {
                  uiState.localIpv4Addresses.joinToString(", ") {
                    "$it:${uiState.settings.signalingPort}"
                  }
                }

              Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                shape = MaterialTheme.shapes.small,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Wifi,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text =
                        if (uiState.remoteSenderName != null) {
                          "Connected Sender: ${uiState.remoteSenderName}"
                        } else if (uiState.isAdvertising) {
                          "Advertising via mDNS (${uiState.settings.deviceName})"
                        } else {
                          "Local Wi-Fi Endpoint"
                        },
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = addressesText,
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.primary,
                    )
                  }
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                OutlinedButton(
                  onClick = onNavigateToSettings,
                  enabled = !uiState.isReceiverRunning,
                  modifier =
                    Modifier.weight(1f).height(48.dp).testTag("receiver_settings_button"),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Tune,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(modifier = Modifier.width(8.dp))
                  Text("Port & DeX")
                }

                if (uiState.isReceiverRunning) {
                  Button(
                    onClick = viewModel::stopReceiver,
                    colors =
                      ButtonDefaults.buttonColors(
                        containerColor = SignalCoral,
                        contentColor = MaterialTheme.colorScheme.onError,
                      ),
                    modifier =
                      Modifier.weight(1f).height(48.dp).testTag("receiver_stop_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.StopCircle,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Stop Receiver")
                  }
                } else {
                  Button(
                    onClick = { viewModel.startReceiver(context) },
                    modifier =
                      Modifier.weight(1f).height(48.dp).testTag("receiver_listen_button"),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.PlayCircleOutline,
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Start Receiver")
                  }
                }
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Memory,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(15.dp),
                )
                Text(
                  text =
                    "Video Only • Decoder: ${uiState.streamStats.decoderImplementation}" +
                      if (uiState.streamStats.sessionId.isNotEmpty()) {
                        " • ${uiState.streamStats.sessionId}"
                      } else {
                        ""
                      },
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun StreamViewportSurface(
  envInfo: ReceiverEnvironmentInfo,
  connectionState: ConnectionState,
  signalingPort: Int,
  remoteVideoTrack: VideoTrack?,
  remoteSenderName: String?,
  eglContext: EglBase.Context,
  onToggleFullscreen: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val cornerColor = ElectricCyan.copy(alpha = 0.55f)
  val gridColor = BridgeIndigo.copy(alpha = 0.14f)

  Surface(
    modifier = modifier.testTag("receiver_viewport_surface"),
    shape = if (envInfo.isFullscreen) RectangleShape else MaterialTheme.shapes.large,
    color = ObsidianBg,
    border = if (envInfo.isFullscreen) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      if (remoteVideoTrack != null) {
        ReceiverVideoRenderer(
          videoTrack = remoteVideoTrack,
          eglContext = eglContext,
          modifier = Modifier.fillMaxSize().testTag("receiver_video_surface_view"),
        )
      } else {
        Box(
          modifier =
            Modifier.fillMaxSize().drawBehind {
              val step = 48.dp.toPx()
              var x = step
              while (x < size.width) {
                drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1f)
                x += step
              }
              var y = step
              while (y < size.height) {
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
                y += step
              }
              val bracket = 20.dp.toPx()
              val inset = 14.dp.toPx()
              drawLine(cornerColor, Offset(inset, inset), Offset(inset + bracket, inset), 3f)
              drawLine(cornerColor, Offset(inset, inset), Offset(inset, inset + bracket), 3f)
              drawLine(
                cornerColor,
                Offset(size.width - inset, size.height - inset),
                Offset(size.width - inset - bracket, size.height - inset),
                3f,
              )
              drawLine(
                cornerColor,
                Offset(size.width - inset, size.height - inset),
                Offset(size.width - inset, size.height - inset - bracket),
                3f,
              )
            },
        ) {
          Column(
            modifier = Modifier.align(Alignment.Center).padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Icon(
              imageVector = Icons.Outlined.DesktopWindows,
              contentDescription = "Receiver standby display",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(36.dp),
            )
            Text(
              text =
                when (connectionState) {
                  ConnectionState.SEARCHING -> "Listening for Sender..."
                  ConnectionState.CONNECTING -> "Negotiating WebRTC Stream..."
                  ConnectionState.CONNECTED -> "Connected • Starting Video..."
                  ConnectionState.STREAMING -> "Receiving Video..."
                  ConnectionState.ERROR -> "Receiver Stopped"
                  ConnectionState.DISCONNECTED -> "Receiver Standby"
                },
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
              textAlign = TextAlign.Center,
            )
            Text(
              text =
                remoteSenderName?.let { "Sender: $it • Port :$signalingPort" }
                  ?: "Local Signaling Port :$signalingPort • Tap Start Receiver below",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
          }
        }
      }

      FilledTonalIconButton(
        onClick = onToggleFullscreen,
        modifier =
          Modifier.align(Alignment.TopEnd)
            .then(
              if (envInfo.isFullscreen) Modifier.windowInsetsPadding(WindowInsets.displayCutout)
              else Modifier,
            )
            .padding(12.dp)
            .size(48.dp)
            .testTag("receiver_fullscreen_button"),
      ) {
        Icon(
          imageVector =
            if (envInfo.isFullscreen) {
              Icons.Outlined.FullscreenExit
            } else {
              Icons.Outlined.Fullscreen
            },
          contentDescription =
            if (envInfo.isFullscreen) "Exit fullscreen" else "Enter fullscreen",
        )
      }
    }
  }
}

private data class ViewportRenderParams(
  val envInfo: ReceiverEnvironmentInfo,
  val connectionState: ConnectionState,
  val signalingPort: Int,
  val remoteVideoTrack: VideoTrack?,
  val remoteSenderName: String?,
  val eglContext: EglBase.Context,
  val onToggleFullscreen: () -> Unit,
  val modifier: Modifier,
)

private fun applyReceiverFullscreenSystemUi(
  activity: Activity?,
  view: View,
  isFullscreen: Boolean,
) {
  val window = activity?.window ?: return
  val controller = WindowCompat.getInsetsController(window, view)
  controller.systemBarsBehavior =
    WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE

  val immersiveTypes =
    WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.captionBar()
  if (isFullscreen) {
    controller.hide(immersiveTypes)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      val modeRequest =
        object : OutcomeReceiver<Void, Throwable> {
          override fun onResult(result: Void?) = Unit

          override fun onError(error: Throwable) {
            Log.d("ScreenBridge", "Desktop fullscreen request ignored: ${error.message}")
          }
        }
      runCatching {
        activity.requestFullscreenMode(Activity.FULLSCREEN_MODE_REQUEST_ENTER, modeRequest)
      }
    }
  } else {
    controller.show(immersiveTypes)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
      val exitRequest =
        object : OutcomeReceiver<Void, Throwable> {
          override fun onResult(result: Void?) = Unit

          override fun onError(error: Throwable) {
            Log.d("ScreenBridge", "Desktop fullscreen exit ignored: ${error.message}")
          }
        }
      runCatching {
        activity.requestFullscreenMode(Activity.FULLSCREEN_MODE_REQUEST_EXIT, exitRequest)
      }
    }
  }
}

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }

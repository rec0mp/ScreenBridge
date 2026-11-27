package com.rec0mp.screenbridge.ui.screens.sender

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rec0mp.screenbridge.core.model.DiscoveredPeer
import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.ui.components.ConnectionStateBadge
import com.rec0mp.screenbridge.ui.components.SessionErrorBanner
import com.rec0mp.screenbridge.ui.components.SpecMetricTile
import com.rec0mp.screenbridge.ui.theme.SignalCoral
import com.rec0mp.screenbridge.ui.theme.SignalEmerald

@Composable
fun SenderScreen(
  viewModel: SenderViewModel,
  onNavigateToSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  var manualIp by rememberSaveable { mutableStateOf("") }
  var manualPort by rememberSaveable(uiState.settings.signalingPort) {
    mutableStateOf(uiState.settings.signalingPort.toString())
  }

  val projectionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
      viewModel.onMediaProjectionConsentResult(
        context = context,
        resultCode = result.resultCode,
        data = result.data,
      )
    }

  val notificationPermissionLauncher =
    rememberLauncherForActivityResult(
      contract = ActivityResultContracts.RequestPermission(),
    ) {
      val consentIntent = viewModel.prepareConsentAndCreateIntent() ?: return@rememberLauncherForActivityResult
      runCatching {
        projectionLauncher.launch(consentIntent)
      }.onFailure { err ->
        viewModel.handleConsentFailure(err.message ?: "Unable to launch screen capture consent")
      }
    }

  fun launchShareFlow() {
    if (uiState.selectedPeer == null) {
      viewModel.handleConsentFailure("Select a discovered Receiver or set a manual Receiver IP first.")
      return
    }
    if (
      Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
          PackageManager.PERMISSION_GRANTED
    ) {
      notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
    } else {
      val consentIntent = viewModel.prepareConsentAndCreateIntent() ?: return
      runCatching {
        projectionLauncher.launch(consentIntent)
      }.onFailure { err ->
        viewModel.handleConsentFailure(err.message ?: "Unable to launch screen capture consent")
      }
    }
  }

  BoxWithConstraints(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 900.dp),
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
              text = "Sender Console",
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.onBackground,
            )
            Text(
              text = "MediaProjection + HW H.264 • Works on Galaxy S25 or S10",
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
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Discover Receiver (Wi-Fi LAN)",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              OutlinedButton(
                onClick = {
                  if (uiState.isSearching) viewModel.stopDiscovery() else viewModel.startDiscovery()
                },
                enabled = !uiState.isSharingActive,
                modifier = Modifier.height(48.dp).testTag("sender_scan_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Radar,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(if (uiState.isSearching) "Stop Scan" else "Scan LAN")
              }
            }

            when (val discovery = uiState.discoveryState) {
              DiscoveryState.Idle -> {
                Text(
                  text =
                    "Tap Scan LAN to discover nearby ScreenBridge Receivers via mDNS, or enter the Receiver's Wi-Fi IP below.",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              is DiscoveryState.Searching -> {
                Text(
                  text = "Scanning local Wi-Fi subnet for _screenbridge._tcp. receivers...",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              is DiscoveryState.Available -> {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                  discovery.peers.forEach { peer ->
                    PeerSelectionRow(
                      peer = peer,
                      selected = uiState.selectedPeer?.id == peer.id,
                      enabled = !uiState.isSharingActive,
                      onSelect = { viewModel.selectPeer(peer) },
                    )
                  }
                }
              }
              is DiscoveryState.Error -> {
                Text(
                  text = discovery.message,
                  style = MaterialTheme.typography.bodySmall,
                  color = SignalCoral,
                )
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              OutlinedTextField(
                value = manualIp,
                onValueChange = { manualIp = it },
                label = { Text("Receiver Wi-Fi IP") },
                placeholder = { Text("192.168.1.42") },
                singleLine = true,
                enabled = !uiState.isSharingActive,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                modifier = Modifier.weight(1.4f).testTag("sender_manual_ip_input"),
              )
              OutlinedTextField(
                value = manualPort,
                onValueChange = { manualPort = it.filter(Char::isDigit).take(5) },
                label = { Text("Port") },
                singleLine = true,
                enabled = !uiState.isSharingActive,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.weight(0.7f).testTag("sender_manual_port_input"),
              )
              OutlinedButton(
                onClick = { viewModel.selectManualReceiver(manualIp, manualPort) },
                enabled = !uiState.isSharingActive && manualIp.isNotBlank(),
                modifier = Modifier.height(56.dp).testTag("sender_use_ip_button"),
              ) {
                Text("Use IP")
              }
            }

            uiState.selectedPeer?.let { target ->
              Surface(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
                shape = MaterialTheme.shapes.small,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  modifier = Modifier.padding(12.dp),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.DesktopWindows,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = "Target: ${target.displayName}",
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text = "${target.hostAddress}:${target.port}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.primary,
                    )
                  }
                }
              }
            }

            if (uiState.isSharingActive) {
              Button(
                onClick = { viewModel.stopSharing(context) },
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = SignalCoral,
                    contentColor = MaterialTheme.colorScheme.onError,
                  ),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("sender_stop_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.StopCircle,
                  contentDescription = null,
                  modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Stop Sharing")
              }
            } else {
              Button(
                onClick = ::launchShareFlow,
                enabled = uiState.selectedPeer != null,
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                modifier = Modifier.fillMaxWidth().height(52.dp).testTag("sender_start_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Cast,
                  contentDescription = null,
                  modifier = Modifier.size(20.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Start Sharing Screen")
              }
            }
          }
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = if (uiState.isSharingActive) "Live Stream Telemetry" else "Encoder Profile",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              OutlinedButton(
                onClick = onNavigateToSettings,
                enabled = !uiState.isSharingActive,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("sender_edit_profile_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Tune,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Settings", style = MaterialTheme.typography.labelLarge)
              }
            }

            val stats = uiState.streamStats
            val displayedResolution =
              if (uiState.isSharingActive) {
                "${stats.width}×${stats.height}"
              } else {
                uiState.settings.resolutionPreset.label.substringBefore(" ")
              }
            val displayedFps =
              if (uiState.isSharingActive) "${stats.fps} FPS" else uiState.settings.frameRatePreset.label
            val displayedBitrate =
              if (uiState.isSharingActive && stats.bitrateKbps > 0) {
                String.format("%.1f Mbps", stats.bitrateKbps / 1000.0)
              } else {
                "${uiState.settings.maxVideoBitrateMbps} Mbps cap"
              }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              SpecMetricTile(
                icon = Icons.Outlined.Videocam,
                label = "Resolution",
                value = displayedResolution,
                modifier = Modifier.weight(1f),
              )
              SpecMetricTile(
                icon = Icons.Outlined.Speed,
                label = "FPS / Bitrate",
                value = "$displayedFps • $displayedBitrate",
                modifier = Modifier.weight(1f),
              )
              SpecMetricTile(
                icon = Icons.Outlined.Memory,
                label = "Codec",
                value = if (uiState.capabilities.hasHardwareH264Encoder) "HW H.264" else "H.264",
                modifier = Modifier.weight(1f),
              )
            }

            Text(
              text =
                "Video Only • Enc: ${stats.encoderImplementation} • Adaptive: ${if (uiState.settings.adaptiveFallbackEnabled) "On" else "Off"} • RTT ${stats.rttMs} ms" +
                  if (stats.sessionId.isNotEmpty()) " • ${stats.sessionId}" else "",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun PeerSelectionRow(
  peer: DiscoveredPeer,
  selected: Boolean,
  enabled: Boolean,
  onSelect: () -> Unit,
) {
  Surface(
    modifier =
      Modifier.fillMaxWidth()
        .testTag("discovered_peer_${peer.hostAddress}")
        .clickable(enabled = enabled, onClick = onSelect),
    shape = MaterialTheme.shapes.small,
    color =
      if (selected) {
        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
      } else {
        MaterialTheme.colorScheme.surfaceContainerHigh
      },
    border =
      BorderStroke(
        width = 1.dp,
        color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
      ),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        imageVector = Icons.Outlined.DesktopWindows,
        contentDescription = null,
        tint = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = peer.displayName,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "${peer.hostAddress}:${peer.port}",
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (selected) {
        Icon(
          imageVector = Icons.Outlined.CheckCircle,
          contentDescription = "Selected receiver",
          tint = SignalEmerald,
        )
      }
    }
  }
}

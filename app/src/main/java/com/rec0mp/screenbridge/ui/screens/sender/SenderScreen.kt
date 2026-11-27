package com.rec0mp.screenbridge.ui.screens.sender

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Audiotrack
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Radar
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Videocam
import androidx.compose.material.icons.outlined.Wifi
import androidx.compose.material.icons.outlined.WifiTethering
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rec0mp.screenbridge.core.model.DiscoveryState
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.ui.components.PhaseStatusBadge
import com.rec0mp.screenbridge.ui.components.PipelineNoticeBanner
import com.rec0mp.screenbridge.ui.components.SpecMetricTile

@Composable
fun SenderScreen(
  viewModel: SenderViewModel,
  onNavigateToSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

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
              text = "Target: Samsung Galaxy S25 • MediaProjection + H.264",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          PhaseStatusBadge(phase = ImplementationPhase.SCAFFOLDED)
        }
      }

      item {
        PipelineNoticeBanner(
          result = uiState.pipelineResult,
          onDismiss = viewModel::dismissPipelineNotice,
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
            verticalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Encoder & Capture Profile",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              OutlinedButton(
                onClick = onNavigateToSettings,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                modifier = Modifier.testTag("sender_edit_profile_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Tune,
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Edit", style = MaterialTheme.typography.labelLarge)
              }
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              SpecMetricTile(
                icon = Icons.Outlined.Videocam,
                label = "Resolution",
                value = uiState.settings.resolutionPreset.label.substringBefore(" "),
                modifier = Modifier.weight(1f),
              )
              SpecMetricTile(
                icon = Icons.Outlined.Speed,
                label = "Frame Rate",
                value = uiState.settings.frameRatePreset.label,
                modifier = Modifier.weight(1f),
              )
              SpecMetricTile(
                icon = Icons.Outlined.Memory,
                label = "Codec",
                value =
                  if (uiState.settings.hardwareH264Preferred) "HW H.264" else "Adaptive",
                modifier = Modifier.weight(1f),
              )
            }

            Surface(
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              shape = MaterialTheme.shapes.small,
            ) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(10.dp),
                  modifier = Modifier.weight(1f),
                ) {
                  Icon(
                    imageVector = Icons.Outlined.Audiotrack,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                  )
                  Column {
                    Text(
                      text = "AudioPlaybackCapture",
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                    Text(
                      text =
                        if (uiState.capabilities.supportsAudioPlaybackCapture) {
                          "API ${uiState.capabilities.androidSdk} supports internal audio where permitted"
                        } else {
                          "Requires Android 10 (API 29+); video-only fallback"
                        },
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
                Switch(
                  checked = uiState.settings.captureInternalAudio,
                  onCheckedChange = viewModel::toggleCaptureInternalAudio,
                  enabled = uiState.capabilities.supportsAudioPlaybackCapture,
                  modifier = Modifier.testTag("sender_audio_capture_switch"),
                )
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
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text(
              text = "Local Transport & Discovery",
              style = MaterialTheme.typography.titleMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              TransportMode.entries.forEach { mode ->
                val selected = uiState.settings.transportMode == mode
                FilterChip(
                  selected = selected,
                  onClick = { viewModel.setTransportMode(mode) },
                  label = {
                    Text(
                      text = mode.label,
                      style = MaterialTheme.typography.labelLarge,
                    )
                  },
                  leadingIcon = {
                    Icon(
                      imageVector =
                        if (mode == TransportMode.WIFI_LAN) {
                          Icons.Outlined.Wifi
                        } else {
                          Icons.Outlined.WifiTethering
                        },
                      contentDescription = null,
                      modifier = Modifier.size(18.dp),
                    )
                  },
                  colors =
                    FilterChipDefaults.filterChipColors(
                      selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                      selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                      selectedLeadingIconColor = MaterialTheme.colorScheme.primary,
                    ),
                  modifier = Modifier.testTag("sender_transport_${mode.name}"),
                )
              }
            }

            Text(
              text = uiState.settings.transportMode.summary,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (val discovery = uiState.discoveryState) {
              DiscoveryState.Idle -> {
                Surface(
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  shape = MaterialTheme.shapes.small,
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                  ) {
                    Icon(
                      imageVector = Icons.Outlined.Radar,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                      text =
                        "No active peer scan. Local discovery engine (${uiState.settings.transportMode.label}) is ready for Phase 2 binding.",
                      style = MaterialTheme.typography.bodyMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }

              is DiscoveryState.PendingEngine -> {
                Surface(
                  color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                  shape = MaterialTheme.shapes.small,
                  border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary.copy(alpha = 0.5f)),
                  modifier = Modifier.fillMaxWidth().testTag("sender_discovery_pending_box"),
                ) {
                  Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                  ) {
                    Text(
                      text = "Discovery Engine Pending (${discovery.transportMode.label})",
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.secondary,
                    )
                    Text(
                      text = discovery.message,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurface,
                    )
                  }
                }
              }

              is DiscoveryState.Available -> Unit
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              OutlinedButton(
                onClick = viewModel::scanForReceivers,
                modifier = Modifier.weight(1f).height(48.dp).testTag("sender_scan_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Radar,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Check Discovery")
              }

              Button(
                onClick = viewModel::attemptStartMirroring,
                colors =
                  ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                  ),
                modifier = Modifier.weight(1f).height(48.dp).testTag("sender_start_button"),
              ) {
                Icon(
                  imageVector = Icons.Outlined.Cast,
                  contentDescription = null,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Start Mirroring")
              }
            }
          }
        }
      }
    }
  }
}

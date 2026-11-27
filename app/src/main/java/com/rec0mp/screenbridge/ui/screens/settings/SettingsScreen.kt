package com.rec0mp.screenbridge.ui.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rec0mp.screenbridge.core.model.FrameRatePreset
import com.rec0mp.screenbridge.core.model.TransportMode
import com.rec0mp.screenbridge.core.model.VideoResolutionPreset
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
  viewModel: SettingsViewModel,
  modifier: Modifier = Modifier,
) {
  val settings by viewModel.settings.collectAsStateWithLifecycle()

  var deviceNameDraft by remember { mutableStateOf(settings.deviceName) }
  var discoveryPortDraft by remember { mutableStateOf(settings.discoveryPort.toString()) }
  var signalingPortDraft by remember { mutableStateOf(settings.signalingPort.toString()) }

  LaunchedEffect(settings.deviceName, settings.discoveryPort, settings.signalingPort) {
    deviceNameDraft = settings.deviceName
    discoveryPortDraft = settings.discoveryPort.toString()
    signalingPortDraft = settings.signalingPort.toString()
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
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
          Text(
            text = "Connection Settings",
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = "Persisted locally via DataStore • Zero cloud signaling",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      item {
        SettingsSectionCard(title = "Device & Local Network") {
          OutlinedTextField(
            value = deviceNameDraft,
            onValueChange = { deviceNameDraft = it },
            label = { Text("Device Display Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("settings_device_name_input"),
          )

          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            OutlinedTextField(
              value = discoveryPortDraft,
              onValueChange = { discoveryPortDraft = it.filter(Char::isDigit).take(5) },
              label = { Text("mDNS Port") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.weight(1f).testTag("settings_discovery_port_input"),
            )
            OutlinedTextField(
              value = signalingPortDraft,
              onValueChange = { signalingPortDraft = it.filter(Char::isDigit).take(5) },
              label = { Text("WebRTC Signaling Port") },
              singleLine = true,
              keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
              modifier = Modifier.weight(1f).testTag("settings_signaling_port_input"),
            )
          }

          Button(
            onClick = {
              viewModel.updateDeviceName(deviceNameDraft)
              val dPort = discoveryPortDraft.toIntOrNull() ?: settings.discoveryPort
              val sPort = signalingPortDraft.toIntOrNull() ?: settings.signalingPort
              viewModel.updatePorts(dPort, sPort)
            },
            modifier =
              Modifier.align(Alignment.End).height(48.dp).testTag("settings_save_network_button"),
          ) {
            Text("Save Identity & Ports")
          }

          Text(
            text = "Transport",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            TransportMode.entries.forEach { mode ->
              FilterChip(
                selected = settings.transportMode == mode,
                enabled = mode == TransportMode.WIFI_LAN,
                onClick = { viewModel.updateTransportMode(mode) },
                label = { Text(mode.label) },
                modifier = Modifier.testTag("settings_transport_${mode.name}"),
              )
            }
          }

          SettingsSwitchRow(
            title = "Optional STUN ICE Fallback",
            subtitle = "Disabled by default for pure offline Wi-Fi LAN; enable only if needed across subnets",
            checked = settings.useStunFallback,
            onCheckedChange = viewModel::updateUseStunFallback,
            testTag = "settings_stun_fallback_switch",
          )
        }
      }

      item {
        SettingsSectionCard(title = "Sender Video Encoding (H.264 • Video Only)") {
          Text(
            text = "Initial Stream Resolution",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            VideoResolutionPreset.entries.forEach { preset ->
              FilterChip(
                selected = settings.resolutionPreset == preset,
                onClick = { viewModel.updateResolution(preset) },
                label = { Text(preset.label) },
                modifier = Modifier.testTag("settings_resolution_${preset.name}"),
              )
            }
          }

          Text(
            text = "Target Frame Rate",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            FrameRatePreset.entries.forEach { fps ->
              FilterChip(
                selected = settings.frameRatePreset == fps,
                onClick = { viewModel.updateFrameRate(fps) },
                label = { Text(fps.label) },
                modifier = Modifier.testTag("settings_fps_${fps.name}"),
              )
            }
          }

          Column {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "Max Video Bitrate",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = "${settings.maxVideoBitrateMbps} Mbps",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
            }
            Slider(
              value = settings.maxVideoBitrateMbps.toFloat(),
              onValueChange = { viewModel.updateMaxBitrateMbps(it.roundToInt()) },
              valueRange = 2f..25f,
              modifier = Modifier.testTag("settings_bitrate_slider"),
            )
          }

          SettingsSwitchRow(
            title = "Prefer Hardware H.264 Encoder",
            subtitle = "Prioritize MediaCodec video/avc hardware surface on Galaxy S25",
            checked = settings.hardwareH264Preferred,
            onCheckedChange = viewModel::updateHardwareH264,
            testTag = "settings_hw_h264_switch",
          )

          SettingsSwitchRow(
            title = "Adaptive Resolution Fallback",
            subtitle = "Step down 1080p→900p→720p @ 30 FPS automatically under Wi-Fi congestion",
            checked = settings.adaptiveFallbackEnabled,
            onCheckedChange = viewModel::updateAdaptiveFallback,
            testTag = "settings_adaptive_fallback_switch",
          )
        }
      }

      item {
        SettingsSectionCard(title = "Receiver & Samsung DeX Behavior") {
          SettingsSwitchRow(
            title = "Auto-Fullscreen in Samsung DeX",
            subtitle = "Expand stream viewport automatically when video begins in DeX window",
            checked = settings.autoFullscreenInDex,
            onCheckedChange = viewModel::updateAutoFullscreenInDex,
            testTag = "settings_dex_fullscreen_switch",
          )
          SettingsSwitchRow(
            title = "Keep Screen Awake While Receiving",
            subtitle = "Prevent Galaxy S10 / TV display sleep during active receiver sessions",
            checked = settings.keepScreenAwakeOnReceive,
            onCheckedChange = viewModel::updateKeepScreenAwake,
            testTag = "settings_keep_awake_switch",
          )

          Spacer(modifier = Modifier.height(4.dp))
          OutlinedButton(
            onClick = viewModel::resetDefaults,
            modifier = Modifier.fillMaxWidth().height(48.dp).testTag("settings_reset_button"),
          ) {
            Text("Reset Settings to Defaults")
          }
        }
      }
    }
  }
}

@Composable
private fun SettingsSectionCard(
  title: String,
  content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
  Card(
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    shape = MaterialTheme.shapes.large,
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.primary,
      )
      content()
    }
  }
}

@Composable
private fun SettingsSwitchRow(
  title: String,
  subtitle: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  testTag: String,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Column(
      modifier = Modifier.weight(1f).padding(end = 12.dp),
      verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      onCheckedChange = onCheckedChange,
      modifier = Modifier.testTag(testTag),
    )
  }
}

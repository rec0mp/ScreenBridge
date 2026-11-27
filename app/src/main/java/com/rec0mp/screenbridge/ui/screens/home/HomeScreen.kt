package com.rec0mp.screenbridge.ui.screens.home

import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Hub
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.ui.components.ConnectionStateBadge
import com.rec0mp.screenbridge.ui.components.ModuleReadinessCard
import com.rec0mp.screenbridge.ui.theme.BridgeIndigo
import com.rec0mp.screenbridge.ui.theme.ElectricCyan
import com.rec0mp.screenbridge.ui.theme.SignalEmerald
import com.rec0mp.screenbridge.ui.theme.SignalEmeraldContainer

@Composable
fun HomeScreen(
  viewModel: HomeViewModel,
  onNavigateToSender: () -> Unit,
  onNavigateToReceiver: () -> Unit,
  onNavigateToSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()

  BoxWithConstraints(
    modifier = modifier.fillMaxSize(),
    contentAlignment = Alignment.TopCenter,
  ) {
    val isWide = maxWidth >= 680.dp

    LazyColumn(
      modifier = Modifier.fillMaxSize().widthIn(max = 960.dp),
      contentPadding = PaddingValues(horizontal = 20.dp, vertical = 20.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      item {
        HeroBridgeHeader(
          deviceName = uiState.settings.deviceName,
          transportLabel = uiState.settings.transportMode.label,
          connectionState = uiState.connectionState,
          onOpenSettings = onNavigateToSettings,
        )
      }

      item {
        Text(
          text = "Select Device Role",
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onBackground,
        )
      }

      item {
        if (isWide) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
          ) {
            RoleActionCard(
              title = "Sender Mode",
              subtitle = "Share this screen wirelessly",
              targetDevice = "Galaxy S25 • MediaProjection + HW H.264 (1080p@30)",
              accentColor = ElectricCyan,
              icon = Icons.Outlined.Cast,
              testTag = "home_sender_card",
              onClick = onNavigateToSender,
              modifier = Modifier.weight(1f),
            )
            RoleActionCard(
              title = "Receiver Mode",
              subtitle = "Display live WebRTC video stream",
              targetDevice = "Galaxy S10 • Resizable DeX Window & Fullscreen TV",
              accentColor = BridgeIndigo,
              icon = Icons.Outlined.DesktopWindows,
              testTag = "home_receiver_card",
              onClick = onNavigateToReceiver,
              modifier = Modifier.weight(1f),
            )
          }
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            RoleActionCard(
              title = "Sender Mode",
              subtitle = "Share this screen wirelessly",
              targetDevice = "Galaxy S25 • MediaProjection + HW H.264 (1080p@30)",
              accentColor = ElectricCyan,
              icon = Icons.Outlined.Cast,
              testTag = "home_sender_card",
              onClick = onNavigateToSender,
            )
            RoleActionCard(
              title = "Receiver Mode",
              subtitle = "Display live WebRTC video stream",
              targetDevice = "Galaxy S10 • Resizable DeX Window & Fullscreen TV",
              accentColor = BridgeIndigo,
              icon = Icons.Outlined.DesktopWindows,
              testTag = "home_receiver_card",
              onClick = onNavigateToReceiver,
            )
          }
        }
      }

      item {
        Spacer(modifier = Modifier.height(4.dp))
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(
            text = "Streaming Pipeline Modules",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onBackground,
          )
          Text(
            text = "Zero Cloud • LAN",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.tertiary,
          )
        }
      }

      items(uiState.modules, key = { it.id }) { module ->
        ModuleReadinessCard(module = module)
      }
    }
  }
}

@Composable
private fun HeroBridgeHeader(
  deviceName: String,
  transportLabel: String,
  connectionState: ConnectionState,
  onOpenSettings: () -> Unit,
) {
  val cyanGlow = ElectricCyan.copy(alpha = 0.16f)
  val indigoGlow = BridgeIndigo.copy(alpha = 0.14f)

  Surface(
    modifier =
      Modifier.fillMaxWidth()
        .drawBehind {
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(cyanGlow, Color.Transparent),
                center = Offset(size.width * 0.15f, size.height * 0.2f),
                radius = size.maxDimension * 0.65f,
              ),
          )
          drawCircle(
            brush =
              Brush.radialGradient(
                colors = listOf(indigoGlow, Color.Transparent),
                center = Offset(size.width * 0.9f, size.height * 0.85f),
                radius = size.maxDimension * 0.55f,
              ),
          )
        },
    shape = MaterialTheme.shapes.large,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(20.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Surface(
            shape = RoundedCornerShape(999.dp),
            color = SignalEmeraldContainer,
          ) {
            Text(
              text = "PHASE 2 • LIVE VIDEO",
              style = MaterialTheme.typography.labelSmall,
              color = SignalEmerald,
              modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            )
          }
          ConnectionStateBadge(state = connectionState)
        }

        OutlinedButton(
          onClick = onOpenSettings,
          contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
          colors =
            ButtonDefaults.outlinedButtonColors(
              contentColor = MaterialTheme.colorScheme.onSurface,
            ),
          modifier = Modifier.testTag("home_settings_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Tune,
            contentDescription = null,
            modifier = Modifier.size(16.dp),
          )
          Spacer(modifier = Modifier.size(6.dp))
          Text("Settings", style = MaterialTheme.typography.labelLarge)
        }
      }

      Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
          text = "ScreenBridge",
          style = MaterialTheme.typography.displaySmall,
          color = MaterialTheme.colorScheme.onBackground,
        )
        Text(
          text =
            "Real-time peer-to-peer H.264 screen mirroring over local Wi-Fi LAN using MediaProjection, WebRTC, and mDNS discovery — zero cloud servers.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Icon(
          imageVector = Icons.Outlined.Hub,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = "$deviceName • SDK ${Build.VERSION.SDK_INT} • $transportLabel",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}

@Composable
private fun RoleActionCard(
  title: String,
  subtitle: String,
  targetDevice: String,
  accentColor: Color,
  icon: ImageVector,
  testTag: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier =
      modifier
        .fillMaxWidth()
        .testTag(testTag)
        .clickable(onClick = onClick),
    shape = MaterialTheme.shapes.large,
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.38f)),
  ) {
    Row(
      modifier = Modifier.padding(18.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      Surface(
        shape = MaterialTheme.shapes.medium,
        color = accentColor.copy(alpha = 0.14f),
        modifier = Modifier.size(52.dp),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = icon,
            contentDescription = title,
            tint = accentColor,
            modifier = Modifier.size(26.dp),
          )
        }
      }

      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(4.dp),
      ) {
        Text(
          text = title,
          style = MaterialTheme.typography.titleLarge,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
          text = targetDevice,
          style = MaterialTheme.typography.labelSmall,
          color = accentColor,
        )
      }

      Icon(
        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
        contentDescription = "Open $title",
        tint = accentColor,
      )
    }
  }
}

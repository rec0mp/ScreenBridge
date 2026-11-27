package com.rec0mp.screenbridge.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.rounded.CastConnected
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Radar
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import com.rec0mp.screenbridge.ui.theme.BridgeIndigo
import com.rec0mp.screenbridge.ui.theme.BridgeIndigoContainer
import com.rec0mp.screenbridge.ui.theme.ElectricCyan
import com.rec0mp.screenbridge.ui.theme.ElectricCyanContainer
import com.rec0mp.screenbridge.ui.theme.SignalAmber
import com.rec0mp.screenbridge.ui.theme.SignalAmberContainer
import com.rec0mp.screenbridge.ui.theme.SignalCoral
import com.rec0mp.screenbridge.ui.theme.SignalCoralContainer
import com.rec0mp.screenbridge.ui.theme.SignalEmerald
import com.rec0mp.screenbridge.ui.theme.SignalEmeraldContainer

@Composable
fun PhaseStatusBadge(
  phase: ImplementationPhase,
  modifier: Modifier = Modifier,
) {
  val (containerColor, contentColor, icon) =
    when (phase) {
      ImplementationPhase.IMPLEMENTED ->
        Triple(SignalEmeraldContainer, SignalEmerald, Icons.Rounded.CheckCircle)
      ImplementationPhase.SCAFFOLDED ->
        Triple(SignalAmberContainer, SignalAmber, Icons.Rounded.HourglassTop)
      ImplementationPhase.NOT_IMPLEMENTED ->
        Triple(
          MaterialTheme.colorScheme.secondaryContainer,
          MaterialTheme.colorScheme.onSecondaryContainer,
          Icons.Rounded.Schedule,
        )
    }

  Surface(
    modifier = modifier,
    shape = RoundedCornerShape(999.dp),
    color = containerColor,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = phase.badgeText,
        tint = contentColor,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = phase.badgeText,
        style = MaterialTheme.typography.labelSmall,
        color = contentColor,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun ConnectionStateBadge(
  state: ConnectionState,
  modifier: Modifier = Modifier,
) {
  val (containerColor, contentColor, icon) =
    when (state) {
      ConnectionState.DISCONNECTED ->
        Triple(
          MaterialTheme.colorScheme.surfaceContainerHigh,
          MaterialTheme.colorScheme.onSurfaceVariant,
          Icons.Rounded.LinkOff,
        )
      ConnectionState.SEARCHING ->
        Triple(BridgeIndigoContainer, BridgeIndigo, Icons.Rounded.Radar)
      ConnectionState.CONNECTING ->
        Triple(SignalAmberContainer, SignalAmber, Icons.Rounded.Sync)
      ConnectionState.CONNECTED ->
        Triple(ElectricCyanContainer, ElectricCyan, Icons.Rounded.CheckCircle)
      ConnectionState.STREAMING ->
        Triple(SignalEmeraldContainer, SignalEmerald, Icons.Rounded.CastConnected)
      ConnectionState.ERROR ->
        Triple(SignalCoralContainer, SignalCoral, Icons.Rounded.ErrorOutline)
    }

  Surface(
    modifier = modifier.testTag("connection_state_badge"),
    shape = RoundedCornerShape(999.dp),
    color = containerColor,
  ) {
    Row(
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(5.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = state.label,
        tint = contentColor,
        modifier = Modifier.size(14.dp),
      )
      Text(
        text = state.label,
        style = MaterialTheme.typography.labelSmall,
        color = contentColor,
        maxLines = 1,
      )
    }
  }
}

@Composable
fun SessionErrorBanner(
  errorMessage: String?,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  if (!errorMessage.isNullOrBlank()) {
    Surface(
      modifier = modifier.fillMaxWidth().testTag("session_error_banner"),
      color = SignalCoralContainer,
      shape = MaterialTheme.shapes.medium,
      border = BorderStroke(1.dp, SignalCoral.copy(alpha = 0.55f)),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        Icon(
          imageVector = Icons.Outlined.ErrorOutline,
          contentDescription = "Session error",
          tint = SignalCoral,
          modifier = Modifier.size(20.dp),
        )
        Text(
          text = errorMessage,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.size(48.dp).testTag("dismiss_error_button"),
        ) {
          Icon(
            imageVector = Icons.Outlined.Close,
            contentDescription = "Dismiss error",
            tint = SignalCoral,
          )
        }
      }
    }
  }
}

@Composable
fun ModuleReadinessCard(
  module: ModuleArchitectureStatus,
  modifier: Modifier = Modifier,
) {
  Card(
    modifier = modifier.fillMaxWidth().testTag("module_card_${module.id}"),
    colors =
      CardDefaults.cardColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
      ),
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    shape = MaterialTheme.shapes.medium,
  ) {
    Column(
      modifier = Modifier.padding(16.dp),
      verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = module.name,
          style = MaterialTheme.typography.titleMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Spacer(modifier = Modifier.width(8.dp))
        PhaseStatusBadge(phase = module.phase)
      }

      Text(
        text = module.modulePackage,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
      )

      Text(
        text = "Target: ${module.targetHardware}",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      Text(
        text = module.details,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun SpecMetricTile(
  icon: ImageVector,
  label: String,
  value: String,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shape = MaterialTheme.shapes.small,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Column(
      modifier = Modifier.padding(12.dp),
      verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
      ) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(16.dp),
        )
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
      Spacer(modifier = Modifier.height(2.dp))
      Text(
        text = value,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

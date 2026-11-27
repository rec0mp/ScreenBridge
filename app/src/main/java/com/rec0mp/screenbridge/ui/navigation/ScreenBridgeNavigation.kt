package com.rec0mp.screenbridge.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.DesktopWindows
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.DesktopWindows
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.ui.graphics.vector.ImageVector
import kotlinx.serialization.Serializable

@Serializable data object HomeRoute

@Serializable data object SenderRoute

@Serializable data object ReceiverRoute

@Serializable data object SettingsRoute

enum class TopLevelDestination(
  val route: Any,
  val label: String,
  val testTag: String,
  val selectedIcon: ImageVector,
  val unselectedIcon: ImageVector,
) {
  HOME(
    route = HomeRoute,
    label = "Bridge",
    testTag = "nav_home",
    selectedIcon = Icons.Filled.Home,
    unselectedIcon = Icons.Outlined.Home,
  ),
  SENDER(
    route = SenderRoute,
    label = "Sender",
    testTag = "nav_sender",
    selectedIcon = Icons.Filled.Cast,
    unselectedIcon = Icons.Outlined.Cast,
  ),
  RECEIVER(
    route = ReceiverRoute,
    label = "Receiver",
    testTag = "nav_receiver",
    selectedIcon = Icons.Filled.DesktopWindows,
    unselectedIcon = Icons.Outlined.DesktopWindows,
  ),
  SETTINGS(
    route = SettingsRoute,
    label = "Settings",
    testTag = "nav_settings",
    selectedIcon = Icons.Filled.Tune,
    unselectedIcon = Icons.Outlined.Tune,
  ),
}

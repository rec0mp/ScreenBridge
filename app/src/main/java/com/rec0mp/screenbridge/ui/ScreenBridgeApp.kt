package com.rec0mp.screenbridge.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.ui.navigation.HomeRoute
import com.rec0mp.screenbridge.ui.navigation.ReceiverRoute
import com.rec0mp.screenbridge.ui.navigation.SenderRoute
import com.rec0mp.screenbridge.ui.navigation.SettingsRoute
import com.rec0mp.screenbridge.ui.navigation.TopLevelDestination
import com.rec0mp.screenbridge.ui.screens.home.HomeScreen
import com.rec0mp.screenbridge.ui.screens.home.HomeViewModel
import com.rec0mp.screenbridge.ui.screens.receiver.ReceiverScreen
import com.rec0mp.screenbridge.ui.screens.receiver.ReceiverViewModel
import com.rec0mp.screenbridge.ui.screens.sender.SenderScreen
import com.rec0mp.screenbridge.ui.screens.sender.SenderViewModel
import com.rec0mp.screenbridge.ui.screens.settings.SettingsScreen
import com.rec0mp.screenbridge.ui.screens.settings.SettingsViewModel

@Composable
fun ScreenBridgeApp(
  appContainer: AppContainer,
  modifier: Modifier = Modifier,
) {
  val navController = rememberNavController()
  val navBackStackEntry by navController.currentBackStackEntryAsState()
  val currentDestination = navBackStackEntry?.destination
  var isReceiverFullscreen by rememberSaveable { mutableStateOf(false) }

  fun navigateTopLevel(route: Any) {
    navController.navigate(route) {
      popUpTo(navController.graph.findStartDestination().id) {
        saveState = true
      }
      launchSingleTop = true
      restoreState = true
    }
  }

  BoxWithConstraints(modifier = modifier.fillMaxSize()) {
    val useNavigationRail = maxWidth >= 720.dp

    Scaffold(
      modifier = Modifier.fillMaxSize(),
      containerColor = MaterialTheme.colorScheme.background,
      contentWindowInsets =
        if (isReceiverFullscreen) WindowInsets(0, 0, 0, 0) else WindowInsets.safeDrawing,
      bottomBar = {
        if (!useNavigationRail && !isReceiverFullscreen) {
          NavigationBar(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            tonalElevation = 0.dp,
          ) {
            TopLevelDestination.entries.forEach { destination ->
              val selected = currentDestination?.hasRoute(destination.route::class) == true
              NavigationBarItem(
                selected = selected,
                onClick = { navigateTopLevel(destination.route) },
                icon = {
                  Icon(
                    imageVector =
                      if (selected) destination.selectedIcon else destination.unselectedIcon,
                    contentDescription = destination.label,
                  )
                },
                label = {
                  Text(
                    text = destination.label,
                    style = MaterialTheme.typography.labelSmall,
                  )
                },
                colors =
                  NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                  ),
                modifier = Modifier.testTag(destination.testTag),
              )
            }
          }
        }
      },
    ) { innerPadding ->
      Row(
        modifier = Modifier.fillMaxSize().padding(innerPadding),
      ) {
        if (useNavigationRail && !isReceiverFullscreen) {
          NavigationRail(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            TopLevelDestination.entries.forEach { destination ->
              val selected = currentDestination?.hasRoute(destination.route::class) == true
              NavigationRailItem(
                selected = selected,
                onClick = { navigateTopLevel(destination.route) },
                icon = {
                  Icon(
                    imageVector =
                      if (selected) destination.selectedIcon else destination.unselectedIcon,
                    contentDescription = destination.label,
                  )
                },
                label = {
                  Text(
                    text = destination.label,
                    style = MaterialTheme.typography.labelSmall,
                  )
                },
                colors =
                  NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.primary,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant,
                  ),
                modifier = Modifier.testTag(destination.testTag),
              )
            }
          }
        }

        NavHost(
          navController = navController,
          startDestination = HomeRoute,
          modifier = Modifier.weight(1f).fillMaxSize(),
        ) {
          composable<HomeRoute> {
            val vm: HomeViewModel = viewModel(factory = HomeViewModel.Factory(appContainer))
            HomeScreen(
              viewModel = vm,
              onNavigateToSender = { navigateTopLevel(SenderRoute) },
              onNavigateToReceiver = { navigateTopLevel(ReceiverRoute) },
              onNavigateToSettings = { navigateTopLevel(SettingsRoute) },
            )
          }
          composable<SenderRoute> {
            val vm: SenderViewModel = viewModel(factory = SenderViewModel.Factory(appContainer))
            SenderScreen(
              viewModel = vm,
              onNavigateToSettings = { navigateTopLevel(SettingsRoute) },
            )
          }
          composable<ReceiverRoute> {
            val vm: ReceiverViewModel = viewModel(factory = ReceiverViewModel.Factory(appContainer))
            ReceiverScreen(
              viewModel = vm,
              onFullscreenChanged = { fullscreen -> isReceiverFullscreen = fullscreen },
              onNavigateToSettings = { navigateTopLevel(SettingsRoute) },
            )
          }
          composable<SettingsRoute> {
            val vm: SettingsViewModel = viewModel(factory = SettingsViewModel.Factory(appContainer))
            SettingsScreen(viewModel = vm)
          }
        }
      }
    }
  }
}

package com.rec0mp.screenbridge.ui.screens.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.core.model.ConnectionSettings
import com.rec0mp.screenbridge.core.model.ConnectionState
import com.rec0mp.screenbridge.core.model.ModuleArchitectureStatus
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

data class HomeUiState(
  val settings: ConnectionSettings = ConnectionSettings(),
  val connectionState: ConnectionState = ConnectionState.DISCONNECTED,
  val modules: List<ModuleArchitectureStatus> = emptyList(),
)

class HomeViewModel(
  appContainer: AppContainer,
) : ViewModel() {

  val uiState: StateFlow<HomeUiState> =
    combine(
      appContainer.settingsRepository.settings,
      appContainer.webRtcEngine.connectionState,
    ) { settings, connectionState ->
      HomeUiState(
        settings = settings,
        connectionState = connectionState,
        modules = appContainer.moduleStatuses,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = HomeUiState(modules = appContainer.moduleStatuses),
    )

  class Factory(private val appContainer: AppContainer) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = HomeViewModel(appContainer) as T
  }
}

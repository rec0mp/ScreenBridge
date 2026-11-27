package com.rec0mp.screenbridge

import android.app.Application
import com.rec0mp.screenbridge.core.di.AppContainer

class ScreenBridgeApplication : Application() {
  val appContainer: AppContainer by lazy { AppContainer(this) }
}

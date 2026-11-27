package com.rec0mp.screenbridge

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.rec0mp.screenbridge.core.di.AppContainer
import com.rec0mp.screenbridge.core.model.ImplementationPhase
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `app name matches ScreenBridge`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("ScreenBridge", appName)
  }

  @Test
  fun `all Phase 2 pipeline modules report active implementation status`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val container = AppContainer(context)
    assertEquals(4, container.moduleStatuses.size)
    assertTrue(
      container.moduleStatuses.all { it.phase == ImplementationPhase.IMPLEMENTED },
    )
  }
}

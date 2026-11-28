package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("RCHub Studio", appName)
  }

  @Test
  fun `web count clamps between 1 and 5`() {
    assertEquals(1, com.example.ui.state.MainUiState(webCountText = "0").parsedWebCount)
    assertEquals(3, com.example.ui.state.MainUiState(webCountText = "3").parsedWebCount)
    assertEquals(5, com.example.ui.state.MainUiState(webCountText = "9").parsedWebCount)
    assertEquals(1, com.example.ui.state.MainUiState(webCountText = "").parsedWebCount)
  }
}

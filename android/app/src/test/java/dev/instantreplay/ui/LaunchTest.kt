package dev.instantreplay.ui

import android.Manifest
import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import dev.instantreplay.probe.ProbeActivity
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [31])
class LaunchTest {
    @get:Rule val screen = createEmptyComposeRule()

    @Test fun `first launch asks for the camera`() {
        ActivityScenario.launch(MainActivity::class.java).use {
            screen.onNodeWithText("Allow").assertIsDisplayed()
        }
    }

    @Test fun `launch and close with permission does not crash or hang`() {
        shadowOf(ApplicationProvider.getApplicationContext<Application>()).grantPermissions(Manifest.permission.CAMERA)
        ActivityScenario.launch(MainActivity::class.java).use {
            screen.waitForIdle()
        }
    }

    @Test fun `diagnostics screen opens`() {
        Robolectric.buildActivity(ProbeActivity::class.java).setup().pause().stop().destroy()
    }
}

package ru.urbelyx.staff.demo

import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Screenshots of the offline demo (synthetic data only). Record with
 * `./gradlew :feature:demo:recordRoborazziDebug`, compare with `verifyRoborazziDebug`.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class DemoScreensTest {
    @get:Rule val compose = createComposeRule()

    @Test fun demoHome() {
        compose.setContent { PrototypeApp(onExit = {}) }
        compose.waitForIdle()
        compose.onRoot().captureRoboImage("src/test/screenshots/demo_home.png", roborazziOptions = screenshotOptions)
    }
}

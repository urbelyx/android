package ru.urbelyx.staff.work

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.network.MessengerChannel

/** Вход через мессенджер на экране входа: кнопки только для включённых на сервере мессенджеров и ожидание с числом. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class LoginMessengerScreenTest {
    @get:Rule val compose = createComposeRule()
    private val channels = listOf(MessengerChannel("max", "MAX"), MessengerChannel("telegram", "Telegram"))

    private fun open(channels: List<MessengerChannel>, wait: MessengerWait? = null, onLogin: (String) -> Unit = {}, onCancel: () -> Unit = {}) = compose.setContent {
        MaterialTheme {
            LoginScreen(loading = false, error = null, totpRequired = false, prototypeEnabled = false, onOpenPrototype = {}, onLogin = { _, _, _ -> },
                qrScanner = null, messengerChannels = channels, messengerWait = wait, onMessengerLogin = onLogin, onCancelMessenger = onCancel)
        }
    }

    @Test fun buttonsOnlyForEnabledMessengers() {
        val started = mutableListOf<String>()
        open(channels, onLogin = { started += it })
        compose.onNodeWithTag("login_via_telegram").performClick()
        compose.onNodeWithTag("login_via_max").performClick()
        assertEquals(listOf("telegram", "max"), started)
        compose.onRoot().captureRoboImage("src/test/screenshots/login_messengers.png", roborazziOptions = screenshotOptions)
    }

    @Test fun threeConnectedMessengersStackVertically() {
        open(listOf(MessengerChannel("max", "MAX"), MessengerChannel("vk", "VK"), MessengerChannel("telegram", "Telegram")))
        compose.onNodeWithTag("login_via_vk").performClick()
        compose.onRoot().captureRoboImage("src/test/screenshots/login_messengers_three.png", roborazziOptions = screenshotOptions)
    }

    @Test fun noMessengerButtonsWhenSwitchedOff() {
        open(emptyList())
        assertEquals(0, compose.onAllNodes(hasTestTag("login_via_telegram")).fetchSemanticsNodes().size)
    }

    @Test fun waitingShowsTheNumberAndCanBeCancelled() {
        var cancelled = 0
        open(channels, MessengerWait(47, "Telegram"), onCancel = { cancelled++ })
        compose.onNodeWithTag("login_messenger_code").assertTextEquals("47")
        assertEquals(0, compose.onAllNodes(hasTestTag("worker_login")).fetchSemanticsNodes().size)
        compose.onRoot().captureRoboImage("src/test/screenshots/login_messenger_wait.png", roborazziOptions = screenshotOptions)
        compose.onNodeWithTag("login_messenger_cancel").performClick()
        assertEquals(1, cancelled)
    }
}

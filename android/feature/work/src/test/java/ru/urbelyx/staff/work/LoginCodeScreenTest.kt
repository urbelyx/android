package ru.urbelyx.staff.work

import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Вход исполнителя по коду от мастера: поле из 8 цифр и QR. Сканер подменён, сеть не нужна. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
class LoginCodeScreenTest {
    @get:Rule val compose = createComposeRule()

    private fun open(scanned: String? = null, onCode: (String) -> Unit = {}) {
        compose.setContent {
            MaterialTheme {
                LoginScreen(loading = false, error = null, totpRequired = false, prototypeEnabled = false, onOpenPrototype = {},
                    onLogin = { _, _, _ -> error("password login must not run") }, onCodeLogin = onCode,
                    qrScanner = { _, onResult, _ -> onResult(scanned) })
            }
        }
        compose.onNodeWithTag("login_by_code").performClick()
    }

    @Test fun theEighthDigitSendsTheCodeOnce() {
        val sent = mutableListOf<String>()
        open { sent += it }
        compose.onNodeWithTag("login_code_field").performTextInput("1234 567")
        assertEquals(emptyList<String>(), sent)
        compose.onNodeWithTag("login_code_field").performTextInput("8")
        assertEquals(listOf("12345678"), sent)
        compose.onNodeWithTag("login_code_field").performTextInput("9")
        assertEquals("extra digits are ignored and do not resend", listOf("12345678"), sent)
    }

    @Test fun ourQrSignsInAtOnce() {
        val sent = mutableListOf<String>()
        open(scanned = "URBELYX-STAFF-LOGIN:87654321") { sent += it }
        compose.onNodeWithTag("login_code_scan").performClick()
        assertEquals(listOf("87654321"), sent)
    }

    @Test fun aForeignQrIsExplainedAndNotSent() {
        val sent = mutableListOf<String>()
        open(scanned = "https://example.test/12345678") { sent += it }
        compose.onNodeWithTag("login_code_scan").performClick()
        compose.onNodeWithText("Это не QR-код входа в ${ru.urbelyx.staff.brand.Brand.IN_TEXT}.", substring = true).assertExists()
        assertEquals(emptyList<String>(), sent)
    }

    @Test fun backToPasswordShowsTheLoginForm() {
        open()
        compose.onNodeWithTag("login_by_password").performClick()
        compose.onNodeWithTag("worker_login").assertExists()
    }

    @Test fun codeModeScreenshot() {
        open()
        compose.onRoot().captureRoboImage("src/test/screenshots/login_code.png", roborazziOptions = screenshotOptions)
    }
}

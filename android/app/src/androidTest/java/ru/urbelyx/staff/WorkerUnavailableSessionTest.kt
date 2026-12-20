package ru.urbelyx.staff

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.network.SessionVault

@RunWith(AndroidJUnit4::class)
class WorkerUnavailableSessionTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun networkFailureDoesNotEraseSavedWorkerSession() {
        val vault = SessionVault(compose.activity)
        vault.clear()
        val token = "synthetic-session-token-kept-during-network-failure"
        vault.write(token)
        // The server address is built into the app; on a plain emulator nothing listens there, so the request fails.
        vault.writeBaseUrl(BuildConfig.STAFF_SERVER_URL)
        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) {
            compose.onAllNodesWithText("Не удалось загрузить данные. Проверьте подключение и повторите попытку.")
                .fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Не удалось загрузить данные. Проверьте подключение и повторите попытку.").assertIsDisplayed()
        assertEquals(token, vault.read())
        vault.clear()
    }
}

package ru.urbelyx.staff

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class StaffLoginRoleRoutingTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun loginDoesNotAskTheEmployeeToChooseAWorkRole() {
        compose.waitUntil(20_000) {
            compose.onAllNodesWithTag("worker_login").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue(compose.onAllNodesWithTag("worker_server_url").fetchSemanticsNodes().isEmpty())
        compose.onNodeWithTag("worker_login").assertIsDisplayed()
        compose.onNodeWithTag("worker_password").assertIsDisplayed()
        compose.onNodeWithText("Нужный раздел откроется сам — выбирать роль не нужно.").assertIsDisplayed()
        assertTrue(compose.onAllNodesWithText("Исполнитель", substring = false).fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithText("Сотрудник", substring = false).fetchSemanticsNodes().isEmpty())
    }
}

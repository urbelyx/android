package ru.urbelyx.staff

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.StaffMobileApi
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Подсказка ИИ-инженера «Да / Нет» против настоящего Core (docs/ai-suggestions.md): мастер видит подсказку в очереди,
 * открывает заявку и отвечает «Сменить тему» — Core меняет тему и закрывает подсказку. QA-фикстура создаёт подсказку
 * как после разбора ИИ (scripts/run-android-staff-e2e.sh ai).
 */
@RunWith(AndroidJUnit4::class)
class AiSuggestionEndToEndTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun masterAcceptsTheTopicSuggestionAndCoreChangesTheTopic() {
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("QA backend not configured", false); "" }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control secret not configured", false); "" }
        val login = args.getString("foremanLogin") ?: run { assumeTrue("QA master not configured", false); "" }
        val password = args.getString("foremanPassword") ?: run { assumeTrue("QA master password not configured", false); "" }
        val suggestionId = args.getString("aiSuggestionId")?.toLongOrNull() ?: run { assumeTrue("QA AI suggestion not configured", false); 0L }
        val applicationId = args.getString("aiApplicationId")?.toLongOrNull() ?: run { assumeTrue("QA AI application not configured", false); 0L }
        val toTopic = args.getString("aiToTopicName") ?: run { assumeTrue("QA AI topic not configured", false); "" }

        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_login").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_login").performTextInput(login)
        compose.onNodeWithTag("worker_password").performTextInput(password)
        compose.onNodeWithTag("worker_login_submit").performClick()
        compose.waitUntil(30_000) { SessionVault(compose.activity).read() != null }
        val token = SessionVault(compose.activity).read() ?: error("Staff mobile token missing")
        assertTrue("Core lists the ai module for a master with application.update", StaffMobileApi(baseUrl).me(token).hasModule("ai"))

        // В очереди — раздел подсказок с этой подсказкой и переходом в заявку.
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("foreman_queue").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(30_000) {
            runCatching { compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("ai_suggestion_$suggestionId")) }.isSuccess
        }
        compose.onNodeWithTag("ai_open_$suggestionId").performClick()

        // В карточке — та же подсказка; «Сменить тему».
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("ai_accept_$suggestionId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("ai_suggestion_$suggestionId").assertIsDisplayed()
        compose.waitUntil(20_000) {
            runCatching { !compose.onNodeWithTag("ai_accept_$suggestionId").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled) }.getOrDefault(false)
        }
        compose.onNodeWithTag("ai_accept_$suggestionId").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Готово: изменение внесено в заявку.").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("ai_suggestion_$suggestionId").fetchSemanticsNodes().isEmpty() }

        val ai = snapshot(baseUrl, controlSecret)
        assertEquals("accepted", ai.getString("suggestion_status"))
        assertEquals("mobile", ai.getString("decided_via"))
        assertEquals(toTopic, ai.getString("topic"))
        assertTrue(applicationId > 0)
    }

    private fun snapshot(baseUrl: String, controlSecret: String): JSONObject {
        val connection = URL(baseUrl.replace(":3443", ":3444") + "/ai-snapshot").openConnection() as HttpsURLConnection
        return try {
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            assertEquals(200, connection.responseCode)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getJSONObject("ai")
        } finally { connection.disconnect() }
    }
}

package ru.urbelyx.staff

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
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
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * Задачи электромонтёру (Core docs/debts/power-jobs.md) против настоящего Core: задачи выданы по синтетической выгрузке
 * СТЭК и назначены QA-исполнителю. Монтёр видит, что сделать, без результата отчёт не отправить, результат с показаниями
 * и пломбой доходит до Core. Запускается только с QA-фикстурой (scripts/run-android-staff-e2e.sh power).
 */
@RunWith(AndroidJUnit4::class)
class PowerJobEndToEndTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun electricianSeesTheJobAndReportsMeterAndSealToCore() {
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("QA backend not configured", false); "" }
        val login = args.getString("workerLogin") ?: run { assumeTrue("QA worker not configured", false); "" }
        val password = args.getString("workerPassword") ?: run { assumeTrue("QA password not configured", false); "" }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control secret not configured", false); "" }
        val cutoffId = args.getString("powerCutoffApplicationId")?.toLongOrNull() ?: run { assumeTrue("QA power job not configured", false); 0L }
        val restoreId = args.getString("powerRestoreApplicationId")?.toLongOrNull() ?: run { assumeTrue("QA power job not configured", false); 0L }

        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("worker_login_submit").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_login").performTextInput(login)
        compose.onNodeWithTag("worker_password").performTextInput(password)
        compose.onNodeWithTag("worker_login_submit").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }

        // Подключение видно в списке; отключение открываем и отрабатываем.
        compose.onNodeWithTag("worker_task_list").performScrollToNode(hasTestTag("task_$restoreId"))
        compose.onNodeWithTag("worker_task_list").performScrollToNode(hasTestTag("task_$cutoffId"))
        compose.onNodeWithTag("task_$cutoffId").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("field_work_info").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Отключить электроэнергию").assertIsDisplayed()
        compose.onNodeWithText("Синтетический И.И.").assertIsDisplayed()
        compose.onNodeWithText("Отключать можно с").assertIsDisplayed()

        enabledWait("worker_start")
        compose.onNodeWithTag("worker_start").performClick()
        compose.waitUntil(30_000) { snapshot(baseUrl, controlSecret, cutoffId).getString("status") == "in_progress" }

        // Без результата и без пломбы отправить нельзя: кнопка неактивна, подсказка говорит, чего не хватает.
        reveal(hasTestTag("field_outcome_done")); compose.onNodeWithTag("field_outcome_done").performClick()
        reveal(hasTestTag("field_meter")); compose.onNodeWithTag("field_meter").performTextInput("12345,6")
        reveal(hasTestTag("field_hint")); compose.onNodeWithText("Укажите номер пломбы").assertIsDisplayed()
        assertTrue("report must stay disabled without the seal",
            compose.onNodeWithTag("worker_submit_report").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled))
        reveal(hasTestTag("field_seal")); compose.onNodeWithTag("field_seal").performTextInput("П-0042")
        enabledWait("worker_submit_report")
        reveal(hasTestTag("field_hint")); compose.onNodeWithText("Можно отправлять: отчёт проверит начальник участка или его заместитель.").assertIsDisplayed()
        compose.onNodeWithTag("worker_submit_report").performClick()

        compose.waitUntil(30_000) { snapshot(baseUrl, controlSecret, cutoffId).optString("outcome") == "done" }
        val job = snapshot(baseUrl, controlSecret, cutoffId)
        assertEquals("cutoff", job.getString("kind"))
        assertEquals("12345.6", job.getString("meter_reading"))
        assertEquals("П-0042", job.getString("seal_number"))
        assertEquals("awaiting_review", job.getString("status"))
    }

    // The card is a lazy list: scroll the list itself to the item (performScrollTo cannot reach an item not yet composed).
    private fun reveal(matcher: androidx.compose.ui.test.SemanticsMatcher) {
        compose.onNodeWithTag("application_detail_list").performScrollToNode(matcher)
    }

    private fun enabledWait(tag: String) = compose.waitUntil(20_000) {
        runCatching { !compose.onNodeWithTag(tag).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled) }.getOrDefault(false)
    }

    private fun snapshot(baseUrl: String, controlSecret: String, applicationId: Long): JSONObject {
        val connection = URL(baseUrl.replace(":3443", ":3444") + "/power-snapshot?applicationId=$applicationId").openConnection() as HttpsURLConnection
        return try {
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            assertEquals(200, connection.responseCode)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() }).getJSONObject("job")
        } finally { connection.disconnect() }
    }
}

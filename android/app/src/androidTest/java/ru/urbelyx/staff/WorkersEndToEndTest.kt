package ru.urbelyx.staff

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextClearance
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
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import javax.net.ssl.HttpsURLConnection

/**
 * Раздел «Исполнители» против настоящего Core (docs/staff-mobile-workers.md): мастер видит исполнителя в отпуске,
 * передаёт заявку второму исполнителю и записывает больничный. Итог проверяется по данным сервера.
 * QA-фикстура: scripts/run-android-staff-e2e.sh workers.
 */
@RunWith(AndroidJUnit4::class)
class WorkersEndToEndTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun masterSeesLeaveTransfersAnApplicationAndRecordsSickLeave() {
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("QA backend not configured", false); "" }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control secret not configured", false); "" }
        val login = args.getString("foremanLogin") ?: run { assumeTrue("QA master not configured", false); "" }
        val password = args.getString("foremanPassword") ?: run { assumeTrue("QA master password not configured", false); "" }
        val workerId = args.getString("workerId")?.toLongOrNull() ?: run { assumeTrue("QA worker not configured", false); 0L }
        val peerId = args.getString("workersPeerId")?.toLongOrNull() ?: run { assumeTrue("QA workers fixture not configured", false); 0L }
        val onLeaveId = args.getString("workersOnLeaveId")?.toLongOrNull() ?: run { assumeTrue("QA workers fixture not configured", false); 0L }
        val transferApplicationId = args.getString("workersTransferApplicationId")?.toLongOrNull() ?: run { assumeTrue("QA workers fixture not configured", false); 0L }

        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_login").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_login").performTextInput(login)
        compose.onNodeWithTag("worker_password").performTextInput(password)
        compose.onNodeWithTag("worker_login_submit").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("nav_menu").fetchSemanticsNodes().isNotEmpty() }
        compose.openNav("nav_workers")

        // Отпускник виден с причиной: назначать его нельзя.
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_row_$onLeaveId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("workers_list").performScrollToNode(hasTestTag("worker_row_$onLeaveId"))
        compose.onNodeWithTag("worker_state_$onLeaveId", useUnmergedTree = true).assertTextContains("В отпуске", substring = true)

        // Передать заявку исполнителя второму исполнителю.
        compose.onNodeWithTag("workers_list").performScrollToNode(hasTestTag("worker_row_$workerId"))
        compose.onNodeWithTag("worker_row_$workerId").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("worker_card").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_card").performScrollToNode(hasTestTag("worker_transfer"))
        enabledWait("worker_transfer")
        compose.onNodeWithTag("worker_transfer").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("transfer_target_$peerId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("transfer_target_$peerId").performClick()
        compose.onNodeWithTag("transfer_confirm").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Передано заявок:", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(peerId.toString(), snapshot(baseUrl, controlSecret).getJSONObject("application").getString("assignee_user_id"))

        // Больничный на три дня с сегодняшнего.
        compose.onNodeWithTag("worker_card").performScrollToNode(hasTestTag("worker_absence"))
        enabledWait("worker_absence")
        compose.onNodeWithTag("worker_absence").performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithTag("absence_kind_sick").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("absence_kind_sick").performClick()
        val format = DateTimeFormatter.ofPattern("dd.MM.yyyy")
        compose.onNodeWithTag("absence_to").performTextClearance()
        compose.onNodeWithTag("absence_to").performTextInput(LocalDate.now().plusDays(2).format(format))
        compose.onNodeWithTag("absence_save").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Отсутствие записано в календарь.").fetchSemanticsNodes().isNotEmpty() }
        val absences = snapshot(baseUrl, controlSecret).getJSONArray("absences")
        val kinds = (0 until absences.length()).map { absences.getJSONObject(it) }.filter { it.getString("worker_id") == workerId.toString() }.map { it.getString("entry_type") }
        assertTrue("Core recorded the sick leave: $kinds", "sick" in kinds)
        compose.waitUntil(20_000) { runCatching { compose.onNodeWithTag("worker_card_state").assertTextContains("Больничный", substring = true) }.isSuccess }
        assertTrue(transferApplicationId > 0)
    }

    private fun enabledWait(tag: String) = compose.waitUntil(20_000) {
        runCatching { !compose.onNodeWithTag(tag).fetchSemanticsNode().config.contains(SemanticsProperties.Disabled) }.getOrDefault(false)
    }

    private fun snapshot(baseUrl: String, controlSecret: String): JSONObject {
        val connection = URL(baseUrl.replace(":3443", ":3444") + "/workers-snapshot").openConnection() as HttpsURLConnection
        return try {
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            assertEquals(200, connection.responseCode)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }
}

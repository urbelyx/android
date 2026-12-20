package ru.urbelyx.staff

import android.graphics.Bitmap
import android.content.ContentValues
import android.view.inputmethod.InputMethodManager
import android.os.SystemClock
import android.provider.MediaStore
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.AndroidComposeTestRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.printToLog
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.rules.ActivityScenarioRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.StaffMobileApi
import java.io.File
import android.content.ComponentName
import android.content.Intent
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.json.JSONObject

@RunWith(AndroidJUnit4::class)
class ForemanAssignmentEndToEndTest {
    @get:Rule val compose = AndroidComposeTestRule(
        ActivityScenarioRule<MainActivity>(Intent().setComponent(ComponentName("ru.urbelyx.staff", MainActivity::class.java.name))),
    ) { rule -> rule.scenario.currentActivity() }

    @Test
    fun masterReadsDepartmentQueueAndAssignsWorkerThroughCore() {
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("Disposable QA API not configured", false); "" }
        val login = args.getString("foremanLogin") ?: run { assumeTrue("QA foreman not configured", false); "" }
        val password = args.getString("foremanPassword") ?: run { assumeTrue("QA password not configured", false); "" }
        val applicationId = args.getString("foremanApplicationId")?.toLongOrNull() ?: run { assumeTrue("QA application not configured", false); 0L }
        val workerName = args.getString("foremanWorkerName") ?: "QA Android Исполнитель"
        val workerId = args.getString("foremanWorkerId")?.toLongOrNull() ?: run { assumeTrue("QA worker not configured", false); 0L }
        val departmentId = args.getString("foremanDepartmentId")?.toLongOrNull() ?: run { assumeTrue("QA department not configured", false); 0L }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control token not configured", false); "" }

        SessionVault(compose.activity).clear()
        compose.activityRule.scenario.recreate()
        compose.waitUntil(30_000) {
            compose.onAllNodesWithTag("worker_login").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithTag("worker_login").performTextInput(login)
        compose.onNodeWithTag("worker_password").performTextInput(password)
        compose.onNodeWithTag("worker_login_submit").performClick()
        compose.waitUntil(30_000) { SessionVault(compose.activity).read() != null }
        val token = SessionVault(compose.activity).read() ?: error("Staff mobile token missing")
        val staffApi = StaffMobileApi(baseUrl)
        val foreman = staffApi.me(token)
        assertTrue("The QA master needs the server-granted application.update capability", foreman.capabilities.contains("application.update"))
        assertTrue("The QA master must be scoped to the fixture JEU", foreman.departmentIds.contains(departmentId))
        val expectedLandingTag = if (foreman.capabilities.contains("application.completion_review")) "foreman_queue" else "foreman_summary"
        val dashboardLoaded = runCatching {
            compose.waitUntil(30_000) { compose.onAllNodesWithTag(expectedLandingTag).fetchSemanticsNodes().isNotEmpty() }
        }.isSuccess
        if (!dashboardLoaded) compose.onRoot().printToLog("FOREMAN_LOGIN_FAILURE")
        assertTrue("The expected screen for the QA master's current capabilities did not load", dashboardLoaded)
        val apiAssignees = staffApi.assignees(token, departmentId)
        assertTrue("Core assignees endpoint should return the eligible QA worker; response=$apiAssignees", apiAssignees.any { it.id == workerId && it.name == workerName })
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Загружаем актуальную очередь…").fetchSemanticsNodes().isEmpty() }
        // The former dashboard is the summary on top of the queue (new look); the queue tab is nav_work.
        compose.openNav("nav_work")
        compose.activityRule.scenario.onActivity { activity ->
            activity.currentFocus?.clearFocus()
            (activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager)
                .hideSoftInputFromWindow(activity.window.decorView.windowToken, 0)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("foreman_summary").assertIsDisplayed()
        screenshot("01-master-dashboard")

        compose.openNav("nav_work")
        val applicationLoaded = runCatching {
            compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("foreman_application_$applicationId"))
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("foreman_application_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        }.isSuccess
        if (!applicationLoaded) compose.onRoot().printToLog("FOREMAN_QUEUE_MISSING")
        assertTrue("The allowed department queue should contain the QA application", applicationLoaded)
        compose.onNodeWithTag("foreman_application_$applicationId").performClick()
        compose.waitUntil(20_000) {
            runCatching {
                !compose.onNodeWithTag("foreman_assign").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)
            }.getOrDefault(false)
        }
        compose.onNodeWithTag("foreman_assign").assertIsDisplayed().performClick()
        val pickerOpened = runCatching {
            compose.waitUntil(15_000) { compose.onAllNodesWithTag("foreman_assignee_dialog_title").fetchSemanticsNodes().isNotEmpty() }
        }.isSuccess
        if (!pickerOpened) {
            compose.onRoot().printToLog("FOREMAN_PICKER_DIALOG_MISSING")
            screenshot("01-assignee-picker-missing")
        }
        assertTrue("The assignee picker should open after the assignment action", pickerOpened)
        val workerLoaded = runCatching {
            compose.waitUntil(15_000) {
                compose.onAllNodesWithText(workerName, substring = true).fetchSemanticsNodes().isNotEmpty()
                    || compose.onAllNodesWithText("Нет доступных работников в этом подразделении.").fetchSemanticsNodes().isNotEmpty()
            }
        }.isSuccess && compose.onAllNodesWithText(workerName, substring = true).fetchSemanticsNodes().isNotEmpty()
        if (!workerLoaded) compose.onRoot().printToLog("FOREMAN_ASSIGNEE_MISSING")
        assertTrue("The permitted department worker should be available for assignment", workerLoaded)
        armLostAssignmentResponse(baseUrl, controlSecret)
        compose.onNodeWithTag("foreman_assignee_option_$workerId").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Не удалось подтвердить результат. Обновите заявку перед повторной отправкой.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Не удалось подтвердить результат. Обновите заявку перед повторной отправкой.").assertIsDisplayed()
        val committedWithoutResponse = readStaffSnapshot(baseUrl, controlSecret).getJSONObject("application")
        assertEquals(workerId, committedWithoutResponse.getLong("assignee_user_id"))
        assertEquals(1, committedWithoutResponse.getInt("assignment_history_count"))
        assertEquals(1, committedWithoutResponse.getInt("operation_count"))

        // Simulate Activity destruction after Core committed but before its response reached the app.
        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag(expectedLandingTag).fetchSemanticsNodes().isNotEmpty() }
        // The former dashboard is the summary on top of the queue (new look); the queue tab is nav_work.
        compose.openNav("nav_work")
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("foreman_summary").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Загружаем актуальную очередь…").fetchSemanticsNodes().isEmpty() }
        compose.openNav("nav_work")
        // Re-fetch after process UI state is rebuilt, since the successful commit
        // can remove the row from the prior queue snapshot while its reply was lost.
        compose.onNodeWithTag("refresh_work").performClick()
        compose.onNodeWithTag("ads_filter_active").performClick()
        // Загрузка теперь идёт под полоской, экран не перекрыт: ждём, пока обновление закончится, прежде чем искать заявку.
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("loading_bar").fetchSemanticsNodes().isEmpty() }
        val restoredApplicationLoaded = runCatching {
            compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("foreman_application_$applicationId"))
            compose.waitUntil(20_000) { compose.onAllNodesWithTag("foreman_application_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        }.isSuccess
        if (!restoredApplicationLoaded) compose.onRoot().printToLog("FOREMAN_RESTORED_QUEUE_MISSING")
        assertTrue("The assigned application should remain visible after recreation", restoredApplicationLoaded)
        compose.onNodeWithTag("foreman_application_$applicationId").performClick()
        // The button stays disabled while the card reloads after recreation; a click before that is ignored.
        compose.waitUntil(20_000) {
            runCatching {
                !compose.onNodeWithTag("foreman_assign").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled)
            }.getOrDefault(false)
        }
        compose.onNodeWithTag("foreman_assign").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Выберите работника").fetchSemanticsNodes().isNotEmpty() }
        val retryAssigneeLoaded = runCatching { compose.waitUntil(15_000) { compose.onAllNodesWithText(workerName, substring = true).fetchSemanticsNodes().isNotEmpty() } }.isSuccess
        if (!retryAssigneeLoaded) compose.onRoot().printToLog("FOREMAN_RETRY_ASSIGNEE_MISSING")
        assertTrue("The same eligible worker should remain selectable when retrying the stored operation", retryAssigneeLoaded)
        // By now the background sync may already have delivered the stored operation with its original key. Either way,
        // choosing the same worker again must not record a second assignment (checked by the counters below).
        compose.onNodeWithTag("foreman_assignee_option_$workerId").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithText("Исполнитель назначен.").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Исполнитель назначен.").assertIsDisplayed()
        compose.waitUntil(15_000) { compose.onAllNodesWithText("Исполнитель · $workerName").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Исполнитель · $workerName").assertIsDisplayed()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Выберите исполнителя").fetchSemanticsNodes().isEmpty() }
        compose.waitForIdle()

        val snapshot = readStaffSnapshot(baseUrl, controlSecret)
        val application = snapshot.getJSONObject("application")
        assertEquals(workerId, application.getLong("assignee_user_id"))
        assertEquals("in_progress", application.getString("status"))
        assertEquals(1, application.getInt("assignment_history_count"))
        assertEquals(1, application.getInt("operation_count"))
        screenshot("02-assignment-confirmed")

        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag(expectedLandingTag).fetchSemanticsNodes().isNotEmpty() }
        // The former dashboard is the summary on top of the queue (new look); the queue tab is nav_work.
        compose.openNav("nav_work")
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("foreman_summary").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Загружаем актуальную очередь…").fetchSemanticsNodes().isEmpty() }
        compose.openNav("nav_work")
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("foreman_queue_loading").fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("foreman_application_$applicationId"))
        val queueAssignee = compose.onNodeWithTag("foreman_assignee_$applicationId", useUnmergedTree = true).fetchSemanticsNode()
        assertTrue("The refreshed queue should show the Core-confirmed assignee: ${queueAssignee.config}", queueAssignee.config.toString().contains(workerName))
        val afterRestart = readStaffSnapshot(baseUrl, controlSecret).getJSONObject("application")
        assertTrue(afterRestart.getLong("assignee_user_id") == workerId && afterRestart.getString("status") == "in_progress")
    }

    private fun readStaffSnapshot(baseUrl: String, controlSecret: String): JSONObject {
        val connection = URL("${baseUrl.substringBefore(":3443")}:3444/staff-snapshot").openConnection() as HttpsURLConnection
        try {
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            assertEquals(200, connection.responseCode)
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    private fun armLostAssignmentResponse(baseUrl: String, controlSecret: String) {
        val connection = URL("${baseUrl.substringBefore(":3443")}:3444/staff-drop-next-assignment-response").openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            assertEquals(200, connection.responseCode)
        } finally { connection.disconnect() }
    }

    private fun screenshot(name: String) {
        compose.waitForIdle()
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        SystemClock.sleep(750)
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        val directory = File(compose.activity.externalCacheDir, "foreman-e2e").apply { mkdirs() }
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.png")
            put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
            put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/UrbelyxStaffE2E/foreman")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = compose.activity.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            ?: error("Could not create a Foreman E2E screenshot in emulator Downloads")
        compose.activity.contentResolver.openOutputStream(uri)?.use { output ->
            File(directory, "$name.png").inputStream().use { it.copyTo(output) }
        } ?: error("Could not save the Foreman E2E screenshot")
        compose.activity.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        SystemClock.sleep(150)
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        // Keep bitmap lifecycle independent from the copy above.
        bitmap.recycle()
    }
}

private fun ActivityScenario<MainActivity>.currentActivity(): MainActivity {
    var current: MainActivity? = null
    onActivity { current = it }
    return requireNotNull(current)
}

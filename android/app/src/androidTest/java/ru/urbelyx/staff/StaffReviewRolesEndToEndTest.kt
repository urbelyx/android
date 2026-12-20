package ru.urbelyx.staff

import android.graphics.Bitmap
import android.view.inputmethod.InputMethodManager
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.SemanticsNodeInteraction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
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
import ru.urbelyx.staff.network.WorkerApiException
import ru.urbelyx.staff.offline.WorkerOfflineRepository
import java.io.File
import java.net.URL
import java.util.UUID
import javax.net.ssl.HttpsURLConnection

/** Runs only against the isolated, loopback PostgreSQL QA fixture. */
@RunWith(AndroidJUnit4::class)
class StaffReviewRolesEndToEndTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun operatorReadsLeaderReviewsAndDirectorRemainsReadOnly() {
        stage("test-start")
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("Disposable QA API not configured", false); "" }
        val workerLogin = args.getString("workerLogin") ?: run { assumeTrue("QA worker not configured", false); "" }
        val workerPassword = args.getString("workerPassword") ?: run { assumeTrue("QA password not configured", false); "" }
        val operatorLogin = args.getString("operatorLogin") ?: run { assumeTrue("QA operator not configured", false); "" }
        val operatorPassword = args.getString("operatorPassword") ?: run { assumeTrue("QA operator password not configured", false); "" }
        val leaderLogin = args.getString("leaderLogin") ?: run { assumeTrue("QA JEU leader not configured", false); "" }
        val leaderPassword = args.getString("leaderPassword") ?: run { assumeTrue("QA JEU leader password not configured", false); "" }
        val directorLogin = args.getString("directorLogin") ?: run { assumeTrue("QA director not configured", false); "" }
        val directorPassword = args.getString("directorPassword") ?: run { assumeTrue("QA director password not configured", false); "" }
        val noProfileLogin = args.getString("noProfileLogin") ?: run { assumeTrue("QA no-profile account not configured", false); "" }
        val noProfilePassword = args.getString("noProfilePassword") ?: run { assumeTrue("QA no-profile password not configured", false); "" }
        val revokedLogin = args.getString("revokedOperatorLogin") ?: run { assumeTrue("QA revoked account not configured", false); "" }
        val revokedPassword = args.getString("revokedOperatorPassword") ?: run { assumeTrue("QA revoked password not configured", false); "" }
        val applicationId = (args.getString("adsApplicationId") ?: args.getString("workerApplicationId"))?.toLongOrNull()
            ?: run { assumeTrue("QA application not configured", false); 0L }
        val foreignApplicationId = args.getString("foreignApplicationId")?.toLongOrNull() ?: run { assumeTrue("QA foreign application not configured", false); 0L }
        val foreignReportId = args.getString("foreignReportId")?.toLongOrNull() ?: run { assumeTrue("QA foreign report not configured", false); 0L }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control secret not configured", false); "" }
        val screenshots = File(compose.activity.externalCacheDir, "staff-review-roles-e2e").apply { mkdirs() }

        resetToLogin()
        stage("no-profile-login-denied")
        compose.onNodeWithTag("worker_login").performTextInput(noProfileLogin)
        compose.onNodeWithTag("worker_password").performTextInput(noProfilePassword)
        compose.onNodeWithTag("worker_login_submit").performClick()
        await("mobile login without a profile is denied", 20_000) {
            compose.onAllNodesWithText("Не удалось войти. Проверьте логин и пароль. Если они верные, попросите мастера открыть вам доступ к приложению.").fetchSemanticsNodes().isNotEmpty()
        }
        assertTrue("A rejected account must not leave a session", SessionVault(compose.activity).read() == null)

        stage("worker-login")
        resetToLogin()
        compose.onNodeWithTag("worker_login").performTextInput(workerLogin)
        compose.onNodeWithTag("worker_password").performTextInput(workerPassword)
        compose.onNodeWithTag("worker_login_submit").assertIsEnabled().performClick()
        await("worker dashboard after login", 30_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }
        stage("worker-dashboard-ready")
        compose.openNav("nav_work")
        compose.onNodeWithTag("worker_task_list").performScrollToNode(hasTestTag("task_$applicationId"))
        await("assigned worker application", 20_000) { compose.onAllNodesWithTag("task_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        stage("worker-application-ready")
        compose.onNodeWithTag("task_$applicationId").performClick()
        // The start button is pinned at the bottom of the card; wait until the card has settled and it is enabled.
        await("worker start button enabled", 20_000) {
            runCatching { !compose.onNodeWithTag("worker_start").fetchSemanticsNode().config.contains(SemanticsProperties.Disabled) }.getOrDefault(false)
        }
        compose.waitForIdle()
        compose.onNodeWithTag("worker_start").assertIsDisplayed().performClick()
        await("Core application status after work starts", 30_000) { readAdsSnapshot(baseUrl, controlSecret).getJSONObject("application").getString("status") == "in_progress" }
        val profileKey = SessionVault(compose.activity).readProfileKey() ?: error("Worker offline profile missing")
        val image = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888)
        val jpeg = java.io.ByteArrayOutputStream().use { out -> image.compress(Bitmap.CompressFormat.JPEG, 90, out); out.toByteArray() }
        image.recycle()
        val offline = WorkerOfflineRepository(compose.activity)
        kotlinx.coroutines.runBlocking { offline.addDraftAttachment(profileKey, applicationId, "image/jpeg", jpeg) }
        compose.onNodeWithTag("worker_result_field").performScrollTo().performTextInput("Проверили и устранили неисправность. Фото приложено.")
        compose.onNodeWithTag("worker_submit_report").performClick()
        await("Core report status and uploaded photo", 30_000) {
            val result = readAdsSnapshot(baseUrl, controlSecret).getJSONObject("application")
            result.getString("status") == "awaiting_review" && result.getInt("report_count") == 1 && result.getInt("report_attachment_count") == 1
        }
        stage("worker-report-confirmed")
        screenshot("01-worker-report-submitted", screenshots)

        stage("operator-read-only-login")
        resetToLogin()
        compose.onNodeWithTag("worker_login").performTextInput(operatorLogin)
        compose.onNodeWithTag("worker_password").performTextInput(operatorPassword)
        compose.onNodeWithTag("worker_login_submit").performClick()
        await("operator home after login", 30_000) { compose.onAllNodesWithTag("foreman_summary").fetchSemanticsNodes().isNotEmpty() }
        stage("operator-read-only-home-ready")
        val operatorToken = SessionVault(compose.activity).read() ?: error("Staff mobile token missing")
        val staffApi = StaffMobileApi(baseUrl)
        val operatorProfile = staffApi.me(operatorToken)
        assertTrue("The operator profile must include read access", operatorProfile.capabilities.contains("application.history.read"))
        assertTrue("The operator must not receive assignment or report decision rights",
            !operatorProfile.capabilities.contains("application.update") && !operatorProfile.capabilities.contains("application.completion_review"))
        compose.openNav("nav_work")
        compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("ads_filter_awaiting_review"))
        compose.onNodeWithTag("ads_filter_awaiting_review").performClick()
        await("operator queue contains submitted application", 20_000) { compose.onAllNodesWithTag("foreman_application_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        stage("operator-read-only-queue-ready")

        stage("operator-opening-read-only-report")
        compose.onNodeWithTag("foreman_application_$applicationId").performClick()
        val beforeReview = readAdsSnapshot(baseUrl, controlSecret).getJSONObject("application")
        val reportId = beforeReview.getLong("report_id")
        await("operator can read completion report", 20_000) { compose.onAllNodesWithTag("ads_report_$reportId").fetchSemanticsNodes().isNotEmpty() }
        val reportResult = compose.onNodeWithText("Проверили и устранили неисправность. Фото приложено.").performScrollTo()
        assertDisplayed(reportResult, "Operator cannot read the worker report")
        val reviewStatus = compose.onNodeWithText("Ожидает проверки").performScrollTo()
        assertDisplayed(reviewStatus, "The operator should see the report status")
        val attachmentId = beforeReview.getLong("attachment_id")
        compose.onNodeWithTag("ads_photo_$attachmentId").performClick()
        await("operator can open report photo", 20_000) { compose.onAllNodesWithTag("ads_photo_$attachmentId").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("Operator must not see report decision actions", compose.onAllNodesWithTag("ads_accept_$reportId").fetchSemanticsNodes().isEmpty()
            && compose.onAllNodesWithTag("ads_return_$reportId").fetchSemanticsNodes().isEmpty())
        assertTrue("Operator must not see assignment controls", compose.onAllNodesWithTag("foreman_assign").fetchSemanticsNodes().isEmpty())
        assertTrue("The screen should explain that the leader reviews this report", compose.onAllNodesWithText("Отчёт передан руководителю ЖЭУ на проверку.").fetchSemanticsNodes().isNotEmpty())
        val operatorDecision = runCatching { staffApi.reviewCompletion(operatorToken, applicationId, reportId, "accept", "", UUID.randomUUID().toString()) }.exceptionOrNull()
        assertTrue("Core must reject an operator decision", operatorDecision is WorkerApiException && operatorDecision.status == 403)
        screenshot("02-operator-read-only-report", screenshots)

        stage("leader-login")
        resetToLogin()
        compose.onNodeWithTag("worker_login").performTextInput(leaderLogin)
        compose.onNodeWithTag("worker_password").performTextInput(leaderPassword)
        compose.onNodeWithTag("worker_login_submit").performClick()
        await("leader work queue after login", 30_000) { compose.onAllNodesWithTag("foreman_queue").fetchSemanticsNodes().isNotEmpty() }
        val leaderToken = SessionVault(compose.activity).read() ?: error("Leader mobile token missing")
        val leaderProfile = staffApi.me(leaderToken)
        assertTrue("Core must grant report review to the JEU leader", leaderProfile.capabilities.contains("application.completion_review"))
        assertTrue("The leader must not receive assignment rights", !leaderProfile.capabilities.contains("application.update"))
        compose.openNav("nav_work")
        compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("ads_filter_awaiting_review"))
        compose.onNodeWithTag("ads_filter_awaiting_review").performClick()
        await("leader review queue contains submitted application", 20_000) { compose.onAllNodesWithTag("foreman_application_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        val foreignRead = runCatching { staffApi.application(leaderToken, foreignApplicationId) }.exceptionOrNull()
        assertTrue("A leader from another JEU must not read the foreign application", foreignRead is WorkerApiException && foreignRead.status == 404)
        val foreignReview = runCatching { staffApi.reviewCompletion(leaderToken, foreignApplicationId, foreignReportId, "accept", "", UUID.randomUUID().toString()) }.exceptionOrNull()
        assertTrue("A leader from another JEU must not review the foreign report", foreignReview is WorkerApiException && foreignReview.status == 404)

        stage("leader-opening-review")
        compose.onNodeWithTag("foreman_application_$applicationId").performClick()
        await("leader can open report review", 20_000) { compose.onAllNodesWithTag("ads_report_$reportId").fetchSemanticsNodes().isNotEmpty() }
        val acceptButton = compose.onNodeWithTag("ads_accept_$reportId").performScrollTo()
        assertDisplayed(acceptButton, "JEU leader must be able to accept a report in their department")
        assertTrue("JEU leader must not see assignment controls", compose.onAllNodesWithTag("foreman_assign").fetchSemanticsNodes().isEmpty())
        screenshot("03-leader-report-and-photo", screenshots)

        stage("accepting-report")
        armLostReviewResponse(baseUrl, controlSecret)
        compose.onNodeWithTag("ads_accept_$reportId").performScrollTo().performClick()
        await("unknown result notice after Core committed review", 30_000) { compose.onAllNodesWithText("Не удалось подтвердить результат. Обновите заявку перед повторной отправкой.").fetchSemanticsNodes().isNotEmpty() }
        stage("decision-result-unknown")
        val committed = readAdsSnapshot(baseUrl, controlSecret).getJSONObject("application")
        assertEquals("closed", committed.getString("status"))
        assertEquals("accepted", committed.getString("completion_report_state"))
        assertEquals(1, committed.getInt("accepted_history_count"))
        assertEquals(1, committed.getInt("closure_count"))
        assertEquals(1, committed.getInt("report_count"))
        assertEquals(1, committed.getInt("report_attachment_count"))
        assertEquals(1, committed.getInt("review_receipt_count"))
        screenshot("04-leader-decision-outcome-unknown", screenshots)

        stage("activity-recreate")
        compose.activityRule.scenario.recreate()
        await("leader work queue after Activity recreation", 20_000) { compose.onAllNodesWithTag("foreman_queue").fetchSemanticsNodes().isNotEmpty() }
        stage("leader-queue-restored")
        compose.openNav("nav_work")
        await("pending review opens from queue after recreation", 15_000) { compose.onAllNodesWithTag("ads_pending_review_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("ads_pending_review_$applicationId").performClick()
        await("review reconciliation action after reopening", 15_000) { compose.onAllNodesWithTag("ads_review_retry").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("ads_review_retry").performClick()
        await("confirmed review result after retry", 20_000) { compose.onAllNodesWithText("Отчёт принят. Заявка закрыта.").fetchSemanticsNodes().isNotEmpty() }
        stage("review-reconciled")
        assertTrue("Confirmed review must clear the reconciliation action", compose.onAllNodesWithTag("ads_review_retry").fetchSemanticsNodes().isEmpty())
        assertTrue("Confirmed review must no longer be presented as unresolved", compose.onAllNodesWithText("Проверяем результат").fetchSemanticsNodes().isEmpty())
        screenshot("05-leader-decision-replayed", screenshots)
        val confirmed = readAdsSnapshot(baseUrl, controlSecret).getJSONObject("application")
        assertEquals(1, confirmed.getInt("accepted_history_count"))
        assertEquals(1, confirmed.getInt("closure_count"))
        assertEquals(1, confirmed.getInt("report_count"))
        assertEquals(1, confirmed.getInt("report_attachment_count"))
        assertEquals(1, confirmed.getInt("review_receipt_count"))

        stage("director-read-only-login")
        resetToLogin()
        compose.onNodeWithTag("worker_login").performTextInput(directorLogin)
        compose.onNodeWithTag("worker_password").performTextInput(directorPassword)
        compose.onNodeWithTag("worker_login_submit").performClick()
        await("director home after login", 30_000) { compose.onAllNodesWithTag("foreman_summary").fetchSemanticsNodes().isNotEmpty() }
        val directorToken = SessionVault(compose.activity).read() ?: error("Director mobile token missing")
        val directorProfile = staffApi.me(directorToken)
        assertTrue("Director must not receive assignment or review capabilities",
            !directorProfile.capabilities.contains("application.update") && !directorProfile.capabilities.contains("application.completion_review"))
        val directorDepartments = staffApi.departments(directorToken)
        val foreignDepartment = directorDepartments.firstOrNull { it.id == staffApi.application(directorToken, foreignApplicationId).departmentId }
            ?: error("Global director scope did not include the foreign department")
        assertTrue("Director must be able to read all JEU departments", directorDepartments.size >= 2)
        val directorAssign = runCatching { staffApi.assign(directorToken, foreignApplicationId, args.getString("foremanWorkerId")!!.toLong(), UUID.randomUUID().toString()) }.exceptionOrNull()
        assertTrue("Core must deny director assignment", directorAssign is WorkerApiException && directorAssign.status == 403)
        val directorReview = runCatching { staffApi.reviewCompletion(directorToken, foreignApplicationId, foreignReportId, "accept", "", UUID.randomUUID().toString()) }.exceptionOrNull()
        assertTrue("Core must deny director report decisions", directorReview is WorkerApiException && directorReview.status == 403)
        compose.openNav("nav_work")
        // New look: departments are chips above the queue (foreman_department_<id>), not a drop-down menu.
        compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("foreman_department_${foreignDepartment.id}"))
        compose.onNodeWithTag("foreman_department_${foreignDepartment.id}").performScrollTo().performClick()
        compose.onNodeWithTag("foreman_queue").performScrollToNode(hasTestTag("ads_filter_awaiting_review"))
        compose.onNodeWithTag("ads_filter_awaiting_review").performClick()
        await("director can see the foreign JEU queue", 20_000) { compose.onAllNodesWithTag("foreman_application_$foreignApplicationId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("foreman_application_$foreignApplicationId").performClick()
        await("director can read the foreign report", 20_000) { compose.onAllNodesWithTag("ads_report_$foreignReportId").fetchSemanticsNodes().isNotEmpty() }
        assertTrue("Director must not see assignment or review actions",
            compose.onAllNodesWithTag("foreman_assign").fetchSemanticsNodes().isEmpty()
                && compose.onAllNodesWithTag("ads_accept_$foreignReportId").fetchSemanticsNodes().isEmpty()
                && compose.onAllNodesWithTag("ads_return_$foreignReportId").fetchSemanticsNodes().isEmpty())
        screenshot("06-director-read-only", screenshots)

        // Revoking the separate QA account invalidates its already-issued session.
        val revokedSession = staffApi.login(revokedLogin, revokedPassword, "")
        revokeOperator(baseUrl, controlSecret)
        val revoked = runCatching { staffApi.me(revokedSession.token) }.exceptionOrNull()
        assertTrue("A deactivated panel account must lose its mobile session", revoked is WorkerApiException && revoked.status == 401)
    }

    private fun await(description: String, timeoutMillis: Long, condition: () -> Boolean) {
        try {
            compose.waitUntil(timeoutMillis) { condition() }
        } catch (failure: Exception) {
            throw AssertionError("Timed out waiting for $description", failure)
        }
    }

    private fun stage(value: String) {
        android.util.Log.i("ADS_E2E_STAGE", value)
    }

    private fun assertDisplayed(node: SemanticsNodeInteraction, failureMessage: String) {
        try {
            node.assertIsDisplayed()
        } catch (failure: AssertionError) {
            throw AssertionError("$failureMessage: ${failure.message}")
        }
    }

    private fun readAdsSnapshot(baseUrl: String, controlSecret: String): JSONObject {
        val connection = URL("${baseUrl.substringBefore(":3443")}:3444/ads-snapshot").openConnection() as HttpsURLConnection
        try {
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            assertEquals(200, connection.responseCode)
            return JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    private fun resetToLogin() {
        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        await("login screen after session reset", 20_000) { compose.onAllNodesWithTag("worker_login_submit").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun armLostReviewResponse(baseUrl: String, controlSecret: String) = controlPost(baseUrl, controlSecret, "/staff-drop-next-review-response")
    private fun revokeOperator(baseUrl: String, controlSecret: String) = controlPost(baseUrl, controlSecret, "/revoke-operator")
    private fun controlPost(baseUrl: String, controlSecret: String, path: String) {
        val connection = URL("${baseUrl.substringBefore(":3443")}:3444$path").openConnection() as HttpsURLConnection
        try { connection.requestMethod = "POST"; connection.setRequestProperty("x-qa-control-token", controlSecret); assertEquals(200, connection.responseCode) }
        finally { connection.disconnect() }
    }

    private fun screenshot(name: String, directory: File) {
        compose.waitForIdle()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        File(directory, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
    }
}

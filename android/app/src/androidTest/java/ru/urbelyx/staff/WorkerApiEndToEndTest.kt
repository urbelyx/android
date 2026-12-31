package ru.urbelyx.staff

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.content.ContentValues
import android.view.inputmethod.InputMethodManager
import android.provider.MediaStore
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.After
import java.io.File
import java.net.URL
import javax.net.ssl.HttpsURLConnection
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import ru.urbelyx.staff.network.SessionVault
import ru.urbelyx.staff.network.WorkerApi
import ru.urbelyx.staff.offline.WorkerOfflineRepository
import ru.urbelyx.staff.offline.WorkerOutboxSyncWorker
import androidx.work.WorkManager

/** Runs only when a disposable Urbelyx QA backend is provided by the instrumentation arguments. */
@RunWith(AndroidJUnit4::class)
class WorkerApiEndToEndTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @After
    fun restoreQaNetwork() {
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: return
        val controlSecret = args.getString("workerControlSecret") ?: return
        setApiOffline(baseUrl, controlSecret, false)
    }

    @Test
    fun authenticatesStartsUploadsProgressAndSubmitsAgainstCore() {
        resetToLogin()
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("QA backend not configured", false); "" }
        val login = args.getString("workerLogin") ?: run { assumeTrue("QA worker not configured", false); "" }
        val password = args.getString("workerPassword") ?: run { assumeTrue("QA password not configured", false); "" }
        val applicationId = args.getString("workerApplicationId")?.toLongOrNull() ?: run { assumeTrue("QA application not configured", false); 0L }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control secret not configured", false); "" }
        val screenshotsDir = File(compose.activity.externalCacheDir, "worker-e2e")
            .apply { mkdirs() }

        compose.onNodeWithTag("worker_login").performTextInput(login)
        compose.onNodeWithTag("worker_password").performTextInput(password)
        compose.onNodeWithTag("worker_login_submit").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_task_list").assertIsDisplayed() // new look: the task list is the worker home
        assertTrue(compose.onAllNodesWithTag("nav_objects").fetchSemanticsNodes().isEmpty())
        assertTrue(compose.onAllNodesWithTag("nav_messages").fetchSemanticsNodes().isEmpty())
        screenshot(screenshotsDir, "01-home")

        compose.openNav("nav_more")
        compose.onNodeWithText("О приложении").assertIsDisplayed()
        compose.onNodeWithText("Версия").assertIsDisplayed()
        compose.onNodeWithText(BuildConfig.VERSION_NAME).assertIsDisplayed()

        compose.openNav("nav_work")
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("task_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("task_$applicationId").assertIsDisplayed().performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("worker_take_photo").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_take_photo").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("worker_add_photos").performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("worker_start").assertIsDisplayed()
        screenshot(screenshotsDir, "02-assigned-work")

        compose.onNodeWithTag("worker_start").performClick()
        compose.waitUntil(30_000) { readSnapshot(baseUrl, controlSecret).getJSONObject("application").getString("status") == "in_progress" }
        // The status pill is in the first item of the card list; the photo buttons above scrolled it out of composition.
        compose.onNodeWithTag("application_detail_list").performScrollToIndex(0)
        compose.waitUntil(15_000) { compose.onAllNodesWithText("В работе").fetchSemanticsNodes().isNotEmpty() }
        screenshot(screenshotsDir, "03-work-started")

        val progressText = "Нужен доступ в подвал для завершения проверки."
        compose.onNodeWithTag("worker_progress_field").performScrollTo().performTextInput(progressText)
        compose.onNodeWithText("Отправить запись").performScrollTo().performClick()
        compose.waitUntil(30_000) { readSnapshot(baseUrl, controlSecret).getJSONObject("application").getInt("progress_history_count") == 1 }
        // Assert the specific progress receipt rather than a cumulative counter,
        // which can include previously acknowledged operations for this profile.
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText("Сообщение · Отправлено", substring = true).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Сообщение · Отправлено", substring = true).performScrollTo().assertIsDisplayed()
        assertTrue(readSnapshot(baseUrl, controlSecret).getJSONObject("application").getInt("progress_history_count") == 1)
        screenshot(screenshotsDir, "04-progress-sent")

        val token = SessionVault(compose.activity).read()
        assertNotNull(token)
        val jpeg = syntheticJpeg()
        val profileKey = SessionVault(compose.activity).readProfileKey() ?: error("Offline profile fence missing")
        val offlineRepository = WorkerOfflineRepository(compose.activity)
        kotlinx.coroutines.runBlocking { offlineRepository.addDraftAttachment(profileKey, applicationId, "image/jpeg", jpeg) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Фото в заявке: 1").fetchSemanticsNodes().isNotEmpty() }

        val report = "Светильник заменён, освещение восстановлено. Фото приложено."
        compose.onNodeWithTag("worker_result_field").performScrollTo().performTextInput(report)
        compose.onNodeWithTag("worker_submit_report").performClick()
        compose.waitUntil(30_000) {
            val row = readSnapshot(baseUrl, controlSecret).getJSONObject("application")
            row.getString("status") == "awaiting_review" && row.getInt("photo_count") == 1 && row.getInt("report_count") == 1
        }
        compose.waitUntil(15_000) {
            compose.onAllNodesWithText("Без подтверждения: 0 · отправлено: 4").fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("Без подтверждения: 0 · отправлено: 4").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("На проверке").performScrollTo().assertIsDisplayed()
        listOf("Начало работ · Отправлено", "Сообщение · Отправлено", "Фото · Отправлено", "Отчёт · Отправлено").forEach { label ->
            compose.onNodeWithText(label, substring = true).performScrollTo() // new look prefixes the state mark (✓).assertIsDisplayed()
        }
        compose.onNodeWithText("Сохранено на телефоне. Отправим, когда появится связь.").assertDoesNotExist()
        val submitted = readSnapshot(baseUrl, controlSecret).getJSONObject("application")
        assertTrue(submitted.getString("status") == "awaiting_review")
        assertTrue(submitted.getInt("photo_count") == 1)
        assertTrue(submitted.getInt("report_count") == 1)
        screenshot(screenshotsDir, "05-report-submitted")

        compose.activityRule.scenario.recreate()
        // После пересоздания экрана открытая заявка открывается снова (#63); «Назад» возвращает к списку.
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("detail_back").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("detail_back").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_task_list").assertIsDisplayed() // new look: the task list is the worker home
        val restored = readSnapshot(baseUrl, controlSecret).getJSONObject("application")
        assertTrue(restored.getString("status") == "awaiting_review")
        assertTrue(restored.getInt("photo_count") == 1 && restored.getInt("report_count") == 1)
        screenshot(screenshotsDir, "06-restored-after-restart")

        val revocation = URL("https://localhost:3444/revoke-sessions").openConnection() as HttpsURLConnection
        try {
            revocation.requestMethod = "POST"
            revocation.setRequestProperty("x-qa-control-token", controlSecret)
            assertTrue(revocation.responseCode == 200)
        } finally { revocation.disconnect() }
        compose.openNav("nav_work")
        compose.onNodeWithTag("refresh_work").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("worker_login_submit").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Доступ завершён. Войдите снова.").performScrollTo().assertIsDisplayed()
        assertTrue(SessionVault(compose.activity).read() == null)
        screenshot(screenshotsDir, "07-revoked-session")
        val savedScreenshots = screenshotsDir.listFiles()?.map(File::getName).orEmpty()
        assertTrue(savedScreenshots.containsAll(listOf("01-home.png", "02-assigned-work.png", "03-work-started.png", "04-progress-sent.png", "05-report-submitted.png", "06-restored-after-restart.png")))
    }

    @Test
    fun offlineDraftPhotoAndOutboxSurviveActivityRestartThenSyncToCore() {
        resetToLogin()
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("QA backend not configured", false); "" }
        val login = args.getString("workerLogin") ?: run { assumeTrue("QA worker not configured", false); "" }
        val password = args.getString("workerPassword") ?: run { assumeTrue("QA password not configured", false); "" }
        val applicationId = args.getString("workerOfflineApplicationId")?.toLongOrNull() ?: run { assumeTrue("Offline QA application not configured", false); 0L }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control secret not configured", false); "" }
        val screenshotsDir = File(compose.activity.externalCacheDir, "worker-offline-e2e").apply { mkdirs() }

        compose.onNodeWithTag("worker_login").performTextInput(login)
        compose.onNodeWithTag("worker_password").performTextInput(password)
        compose.onNodeWithTag("worker_login_submit").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }
        compose.openNav("nav_work")
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("task_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("task_$applicationId").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("worker_result_field").fetchSemanticsNodes().isNotEmpty() }

        val progress = "Отключено питание на этаже, согласовано безопасное отключение."
        val report = "Заменён автомат защиты, подача питания восстановлена."
        val profileKey = SessionVault(compose.activity).readProfileKey() ?: error("Offline profile fence missing")
        setApiOffline(baseUrl, controlSecret, true)
        val repository = WorkerOfflineRepository(compose.activity)
        kotlinx.coroutines.runBlocking { repository.addDraftAttachment(profileKey, applicationId, "image/jpeg", syntheticJpeg()) }
        compose.onNodeWithTag("worker_progress_field").performScrollTo().performTextInput(progress)
        compose.onNodeWithTag("worker_result_field").performScrollTo().performTextInput(report)
        compose.waitUntil(10_000) {
            kotlinx.coroutines.runBlocking { repository.draft(profileKey, applicationId)?.completionText == report }
        }
        compose.onNodeWithText("Отправить запись").performScrollTo().performClick()
        compose.waitUntil(10_000) { kotlinx.coroutines.runBlocking { repository.pendingCount(profileKey) == 2 } }
        compose.onNodeWithTag("worker_submit_report").performClick()
        compose.waitUntil(15_000) {
            kotlinx.coroutines.runBlocking { repository.pendingCount(profileKey) == 4 && repository.draft(profileKey, applicationId)?.completionText == report }
        }
        compose.onNodeWithText("Без подтверждения: 4 · отправлено: 0").performScrollTo()
        screenshot(screenshotsDir, "01-offline-queued")

        compose.activityRule.scenario.recreate()
        // Открытая заявка открывается снова (#63); выходим в список и открываем её оттуда, как раньше.
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("detail_back").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("detail_back").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }
        compose.openNav("nav_work")
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("task_$applicationId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("task_$applicationId").performClick()
        compose.waitUntil(15_000) { compose.onAllNodesWithTag("worker_result_field").fetchSemanticsNodes().isNotEmpty() }
        compose.waitUntil(15_000) {
            try {
                // Запись уже в очереди: в поле её нет, второй раз случайно не отправить.
                compose.onAllNodes(androidx.compose.ui.test.hasTestTag("worker_progress_field") and androidx.compose.ui.test.hasText(progress)).assertCountEquals(0)
                compose.onNodeWithTag("worker_result_field").assertTextContains(report)
                true
            } catch (_: AssertionError) { false }
        }
        compose.onNodeWithText("Нет связи. Показаны сохранённые данные; новые действия сохраняются на телефоне.", substring = true).assertIsDisplayed()
        screenshot(screenshotsDir, "02-offline-restored")

        setApiOffline(baseUrl, controlSecret, false)
        kotlinx.coroutines.runBlocking {
            WorkManager.getInstance(compose.activity).cancelUniqueWork("worker-outbox-$profileKey").result.get()
        }
        WorkerOutboxSyncWorker.enqueue(compose.activity, profileKey, login)
        compose.waitUntil(40_000) {
            val application = readSnapshot(baseUrl, controlSecret).getJSONObject("offlineApplication")
            application.getString("status") == "awaiting_review"
                && application.getInt("photo_count") == 1
                && application.getInt("report_count") == 1
                && application.getInt("progress_history_count") == 1
                && kotlinx.coroutines.runBlocking { repository.pendingCount(profileKey) == 0 }
        }
        val server = readSnapshot(baseUrl, controlSecret).getJSONObject("offlineApplication")
        assertTrue(server.getString("status") == "awaiting_review")
        assertTrue(server.getInt("photo_count") == 1 && server.getInt("report_count") == 1)
        assertTrue(server.getInt("progress_history_count") == 1)
        compose.waitUntil(10_000) {
            compose.onAllNodesWithText("Без подтверждения: 0 · отправлено: 4").fetchSemanticsNodes().isNotEmpty()
                && compose.onAllNodesWithText("На проверке").fetchSemanticsNodes().isNotEmpty()
        }
        screenshot(screenshotsDir, "03-offline-synced")
    }

    private fun screenshot(directory: File, name: String) {
        compose.activity.runOnUiThread {
            val input = compose.activity.getSystemService(android.content.Context.INPUT_METHOD_SERVICE) as InputMethodManager
            input.hideSoftInputFromWindow(compose.activity.window.decorView.windowToken, 0)
            compose.activity.currentFocus?.clearFocus()
        }
        InstrumentationRegistry.getInstrumentation().waitForIdleSync()
        val bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
        try {
            val bytes = java.io.ByteArrayOutputStream().use { output ->
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)
                output.toByteArray()
            }
            File(directory, "$name.png").writeBytes(bytes)
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val values = ContentValues().apply {
                put(MediaStore.MediaColumns.DISPLAY_NAME, "$name.png")
                put(MediaStore.MediaColumns.MIME_TYPE, "image/png")
                put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/UrbelyxStaffE2E")
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            }
            val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create screenshot in emulator Downloads")
            context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) }
                ?: error("Could not write screenshot in emulator Downloads")
            context.contentResolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        } finally { bitmap.recycle() }
    }

    private fun resetToLogin() {
        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("worker_login_submit").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun readSnapshot(baseUrl: String, controlSecret: String): org.json.JSONObject {
        val connection = URL(baseUrl.replace(":3443", ":3444") + "/snapshot").openConnection() as HttpsURLConnection
        return try {
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            assertTrue(connection.responseCode == 200)
            org.json.JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }

    private fun setApiOffline(baseUrl: String, controlSecret: String, offline: Boolean) {
        val connection = URL(baseUrl.replace(":3443", ":3444") + "/network").openConnection() as HttpsURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.setRequestProperty("content-type", "application/json")
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            connection.outputStream.use { it.write("{\"offline\":$offline}".toByteArray()) }
            assertTrue(connection.responseCode == 200)
        } finally { connection.disconnect() }
    }

    private fun syntheticJpeg(): ByteArray {
        val bitmap = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(Color.rgb(232, 239, 242))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = Color.rgb(24, 105, 113) }
        canvas.drawRect(RectF(20f, 18f, 108f, 78f), paint)
        return java.io.ByteArrayOutputStream().use { output ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, 88, output)
            bitmap.recycle()
            output.toByteArray()
        }
    }
}

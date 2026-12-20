package ru.urbelyx.staff

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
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
import javax.net.ssl.HttpsURLConnection

/**
 * Вход исполнителя без логина и пароля (Core docs/worker-login-code.md) против настоящего Core: мастер выдаёт код,
 * исполнитель вводит 8 цифр и попадает в свои заявки. Неверный код объясняется и не пускает.
 * Запускается только с QA-фикстурой (scripts/run-android-staff-e2e.sh code).
 */
@RunWith(AndroidJUnit4::class)
class WorkerCodeLoginEndToEndTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test
    fun workerWithoutPasswordSignsInWithTheCodeFromTheMaster() {
        val args = InstrumentationRegistry.getArguments()
        val baseUrl = args.getString("workerApiBaseUrl") ?: run { assumeTrue("QA backend not configured", false); "" }
        val controlSecret = args.getString("workerControlSecret") ?: run { assumeTrue("QA control secret not configured", false); "" }

        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("login_by_code").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("login_by_code").performClick()

        // Чужие цифры: восьмая цифра отправляет код, сервер отказывает, приложение говорит, что делать.
        compose.onNodeWithTag("login_code_field").performTextInput("00000000")
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Попросите мастера выдать новый", substring = true).fetchSemanticsNodes().isNotEmpty() }
        assertTrue(compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isEmpty())

        // Мастер нажал «Выдать код входа» в карточке исполнителя.
        val issued = issueCode(baseUrl, controlSecret)
        val code = issued.getString("code")
        assertEquals(8, code.length)
        compose.onNodeWithTag("login_code_field").performTextClearance()
        compose.onNodeWithTag("login_code_field").performTextInput("${code.take(4)} ${code.drop(4)}")
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }
    }

    /** Весь путь с телефона мастера: «Исполнители» → карточка → «Показать код входа»; исполнитель вводит показанные цифры. */
    @Test
    fun masterShowsTheCodeInTheAppAndTheWorkerSignsInWithIt() {
        val args = InstrumentationRegistry.getArguments()
        assumeTrue("QA backend not configured", args.getString("workerApiBaseUrl") != null)
        val foremanLogin = args.getString("foremanLogin") ?: run { assumeTrue("QA foreman not configured", false); "" }
        val foremanPassword = args.getString("foremanPassword") ?: run { assumeTrue("QA foreman not configured", false); "" }
        val workerId = args.getString("codeWorkerId")?.toLongOrNull() ?: run { assumeTrue("QA code worker not configured", false); 0L }

        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("worker_login_submit").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_login").performTextInput(foremanLogin)
        compose.onNodeWithTag("worker_password").performTextInput(foremanPassword)
        compose.onNodeWithTag("worker_login_submit").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("nav_menu").fetchSemanticsNodes().isNotEmpty() }
        compose.openNav("nav_workers")
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_row_$workerId").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("workers_list").performScrollToNode(hasTestTag("worker_row_$workerId"))
        compose.onNodeWithTag("worker_row_$workerId").performClick()
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_card").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("worker_card").performScrollToNode(hasTestTag("worker_login_code"))
        compose.onNodeWithTag("worker_login_code").performClick()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("worker_login_code_digits").fetchSemanticsNodes().isNotEmpty() }
        val shown = compose.onNodeWithTag("worker_login_code_digits").fetchSemanticsNode().config[SemanticsProperties.Text].joinToString(" ") { it.text }
        assertTrue("8 digits shown: $shown", Regex("^\\d{4} \\d{4}$").matches(shown))
        compose.onNodeWithTag("worker_login_code_done").performClick()

        // Телефон исполнителя: тот же экран входа, «Войти по коду», цифры с экрана мастера.
        compose.activity.runOnUiThread { SessionVault(compose.activity).clear() }
        compose.activityRule.scenario.recreate()
        compose.waitUntil(20_000) { compose.onAllNodesWithTag("login_by_code").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("login_by_code").performClick()
        compose.onNodeWithTag("login_code_field").performTextInput(shown)
        compose.waitUntil(30_000) { compose.onAllNodesWithTag("worker_home").fetchSemanticsNodes().isNotEmpty() }
    }

    private fun issueCode(baseUrl: String, controlSecret: String): JSONObject {
        val connection = URL(baseUrl.replace(":3443", ":3444") + "/worker-login-code").openConnection() as HttpsURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.setRequestProperty("x-qa-control-token", controlSecret)
            connection.doOutput = true
            connection.outputStream.use { it.write(ByteArray(0)) }
            assertEquals(200, connection.responseCode)
            JSONObject(connection.inputStream.bufferedReader().use { it.readText() })
        } finally { connection.disconnect() }
    }
}

package ru.urbelyx.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Живая проверка входа на тестовом сервере: вход, смена временного пароля, ПИН, главный экран, карточка задачи.
 * Только чтение задач. Учётка приходит параметрами запуска (`-e login … -e password … -e newPassword … -e pin …`),
 * в репозитории и в журнале её нет. Без параметров тест пропускается.
 */
class LiveSignInTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    private val args = InstrumentationRegistry.getArguments()
    private fun arg(name: String): String? = args.getString(name)?.takeIf { it.isNotEmpty() }

    private fun has(tag: String) = rule.onAllNodesWithTag(tag).fetchSemanticsNodes().isNotEmpty()
    private fun hasText(text: String) = rule.onAllNodesWithText(text, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun waitFor(what: String, timeout: Long = 30_000, ok: () -> Boolean) =
        runCatching { rule.waitUntil(timeout, ok) }.getOrElse { throw AssertionError("Не дождались: $what") }

    private fun typePin(pin: String) = pin.forEach { rule.onNodeWithTag("pin_key_$it").performClick(); rule.waitForIdle() }

    /** Задача в списке: тег task_<id>, кроме служебных task_list и task_search. */
    private val taskRow = SemanticsMatcher("строка задачи") { node ->
        val tag = node.config.getOrNull(SemanticsProperties.TestTag) ?: return@SemanticsMatcher false
        tag.startsWith("task_") && tag != "task_list" && tag != "task_search"
    }

    @Test fun signInAndReadTasks() {
        val login = arg("login"); val password = arg("password"); val pin = arg("pin") ?: "1357"
        assumeTrue("Нет параметров живой проверки", login != null && password != null)

        waitFor("экран входа или ПИН") { has("login_field") || has("pin_key_1") }
        if (has("login_field")) {
            rule.onNodeWithTag("login_field").performTextInput(login!!)
            rule.onNodeWithTag("password_field").performTextInput(password!!)
            rule.onNodeWithTag("login_submit").performClick()
            waitFor("ответ на вход") { has("password_current") || has("pin_key_1") || has("error_text") }
            check(!has("error_text") || has("password_current")) { "Вход отклонён ядром" }
        }
        if (has("password_current")) {
            val next = requireNotNull(arg("newPassword")) { "Ядро просит сменить временный пароль — нужен параметр newPassword" }
            rule.onNodeWithTag("password_current").performTextInput(password!!)
            rule.onNodeWithTag("password_new").performTextInput(next)
            rule.onNodeWithTag("password_repeat").performTextInput(next)
            rule.onNodeWithTag("password_submit").performClick()
            waitFor("ПИН после смены пароля") { has("pin_key_1") || has("error_text") }
            check(has("pin_key_1")) { "Смена пароля отклонена ядром" }
        }
        // Задать ПИН — дважды; открыть заблокированное — один раз.
        if (hasText("Придумайте ПИН")) { typePin(pin); typePin(pin) } else if (has("pin_key_1")) typePin(pin)
        waitFor("главный экран") { !has("pin_key_1") && !has("login_field") && has("refresh") }

        waitFor("список задач", 60_000) { has("task_list") || hasText("задач нет") || hasText("Ничего не найдено") || hasText("Не удалось") }
        check(!hasText("Не удалось")) { "Список не загрузился" }
        if (rule.onAllNodes(taskRow).fetchSemanticsNodes().isNotEmpty()) {
            rule.onAllNodes(taskRow).onFirst().performClick()
            waitFor("карточка задачи") { hasText("Задача №") }
            waitFor("история задачи") { hasText("История") }
        }
    }
}

package ru.urbelyx.app

import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.test.core.app.ActivityScenario
import ru.urbelyx.app.network.PinLock
import ru.urbelyx.app.network.PreferencesPinStore
import ru.urbelyx.app.network.SessionVault
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onLast
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test

/**
 * Живая проверка входа на тестовом сервере: вход, смена временного пароля, ПИН, главный экран, карточка задачи.
 * Только чтение задач. Учётка приходит параметрами запуска: либо `login`, `password`, `newPassword`, `pin`,
 * либо готовый ключ сессии `token` (его выдаёт ядро серверной командой для проверочных учёток) — тогда пароль не нужен.
 * В репозитории и в журнале их нет. Без параметров тест пропускается.
 */
class LiveSignInTest {
    @get:Rule val rule = createEmptyComposeRule()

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

    /** Вход готовым ключом сессии: кладём его в хранилище приложения и задаём ПИН — приложение откроется на ПИН. */
    @Test fun openWithTokenAndReadTasks() {
        val token = arg("token"); val pin = arg("pin") ?: "1357"
        assumeTrue("Нет ключа живой проверки", token != null)
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        SessionVault(context).write(token!!)
        PinLock(PreferencesPinStore(context)).set(pin)
        ActivityScenario.launch(MainActivity::class.java).use {
            waitFor("ПИН") { has("pin_key_1") }
            typePin(pin)
            readTasks()
        }
    }

    @Test fun signInAndReadTasks() {
        val login = arg("login"); val password = arg("password"); val pin = arg("pin") ?: "1357"
        assumeTrue("Нет параметров живой проверки", login != null && password != null)
        ActivityScenario.launch(MainActivity::class.java).use { signIn(login!!, password!!, pin) }
    }

    private fun signIn(login: String, password: String, pin: String) {

        waitFor("экран входа или ПИН") { has("login_field") || has("pin_key_1") }
        if (has("login_field")) {
            rule.onNodeWithTag("login_field").performTextInput(login)
            rule.onNodeWithTag("password_field").performTextInput(password)
            rule.onNodeWithTag("login_submit").performClick()
            waitFor("ответ на вход") { has("password_current") || has("pin_key_1") || has("error_text") }
            check(!has("error_text") || has("password_current")) { "Вход отклонён ядром" }
        }
        if (has("password_current")) {
            val next = requireNotNull(arg("newPassword")) { "Ядро просит сменить временный пароль — нужен параметр newPassword" }
            rule.onNodeWithTag("password_current").performTextInput(password)
            rule.onNodeWithTag("password_new").performTextInput(next)
            rule.onNodeWithTag("password_repeat").performTextInput(next)
            rule.onNodeWithTag("password_submit").performClick()
            waitFor("ПИН после смены пароля") { has("pin_key_1") || has("error_text") }
            check(has("pin_key_1")) { "Смена пароля отклонена ядром" }
        }
        // Задать ПИН — дважды; открыть заблокированное — один раз.
        if (hasText("Придумайте ПИН")) { typePin(pin); typePin(pin) } else if (has("pin_key_1")) typePin(pin)
        readTasks()
    }

    private fun readTasks() {
        waitFor("главный экран") { !has("pin_key_1") && !has("login_field") && has("refresh") }

        waitFor("список задач", 60_000) { has("task_list") || hasText("заявок нет") || hasText("Ничего не найдено") || hasText("Не удалось") }
        check(!hasText("Не удалось")) { "Список не загрузился" }
        if (rule.onAllNodes(taskRow).fetchSemanticsNodes().isNotEmpty()) {
            rule.onAllNodes(taskRow).onFirst().performClick()
            waitFor("карточка задачи") { hasText("Заявка №") }
            waitFor("история задачи") { hasText("История") }
            // Лист действия должен быть виден, а не только создан. Открываем и закрываем: в задаче ничего не меняется.
            listOf("action_assign" to "Кому назначить", "action_complete" to "Что сделано").firstOrNull { has(it.first) }?.let { (button, title) ->
                rule.onNodeWithTag(button).performClick()
                waitFor("лист «$title»") { hasText(title) }
                rule.onAllNodesWithText(title).onLast().assertIsDisplayed()
                rule.onNodeWithText("Закрыть").performClick()
            }
        }
    }
}

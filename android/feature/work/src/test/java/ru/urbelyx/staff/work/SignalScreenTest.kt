package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.hasParent
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.SignalAction
import ru.urbelyx.staff.network.SignalDanger
import ru.urbelyx.staff.network.SignalRecipient
import ru.urbelyx.staff.network.StaffSignal

/** Сигнал в приложении: кнопки только по отметкам ядра, «ушло на телефон» не выдаётся за «принял». Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class SignalScreenTest {
    @get:Rule val compose = createComposeRule()
    private val pressed = mutableListOf<SignalAction>()
    private val ended = mutableListOf<String>()
    private val basis = mutableListOf<String>()
    private val opened = mutableListOf<String>()

    private val gas = StaffSignal(
        id = "g", kind = "emergency", subjectId = "t1", taskId = "t1", taskNumber = 412, title = "Запах газа", address = "ул. Учебная, 1", serviceName = "ЖЭУ-1", state = "open",
        openedAt = "2026-12-23T05:00:00Z", nextAt = "2026-12-23T05:05:00Z", acceptedByName = "", acceptedAt = "", endedAt = "", confirmed = false, reports = 2, noDuty = true, unreached = false,
        handover = false, canAccept = true, canRelease = false, canConfirm = true,
        recipients = listOf(SignalRecipient("p", "Тестов Т. Т.", "chief", "2026-12-23T05:00:00Z", "2026-12-23T05:00:01Z")),
    )

    /** Вопрос рядом с карточкой, без окна: с полем ввода окно под Robolectric не успокаивается. Само окно живьём не проверено. */
    @Composable private fun Inline(content: @Composable () -> Unit) = StaffUiTheme {
        CompositionLocalProvider(LocalQuestionWindow provides { q -> Column { q.title(); q.text(); q.confirm(); q.dismiss() } }) { Column { content() } }
    }

    private fun show(signal: StaffSignal) = compose.setContent {
        Inline { SignalCard(signal, busy = false, actions = SignalActions({ _, action, verdict -> pressed += action; ended += verdict.dangers; basis += verdict.basis }, { opened += it.id })) }
    }

    @Test fun acceptIsOnePress() {
        show(gas)
        compose.onNodeWithText("Возможная авария").assertIsDisplayed()
        compose.onNodeWithText("Никто не принял").assertExists()
        compose.onNodeWithText("Дежурного диспетчера не было").assertExists()
        compose.onNodeWithTag("signal_release_g").assertDoesNotExist()
        compose.onNodeWithTag("signal_accept_g").performClick()
        assertEquals(listOf(SignalAction.ACCEPT), pressed)
    }

    @Test fun unreadResidentMessageSaysWhereToReadIt() {
        show(gas.copy(kind = "unparsed", taskId = "", taskNumber = null, title = "Сообщение жителя не разобрано", address = "", canConfirm = false))
        compose.onNodeWithText("Прочитайте сообщение").assertIsDisplayed()
        compose.onNodeWithText("Сообщение жителя не разобрано").assertIsDisplayed()
        compose.onNodeWithText("Само сообщение — в панели, раздел «Заявки», вверху списка.").assertIsDisplayed()
        compose.onNodeWithTag("signal_accept_g").assertExists()
    }

    @Test fun removingTheEmergencyMarkAsksFirst() {
        show(gas)
        compose.onNodeWithTag("signal_dismiss_g").performClick()
        assertEquals(emptyList<SignalAction>(), pressed)
        compose.onNodeWithTag("signal_dismiss_sure").assertIsNotEnabled()
        compose.onNodeWithTag("signal_basis").performTextInput("Проверил мастер")
        compose.onNodeWithTag("signal_dismiss_sure").performClick()
        assertEquals(listOf("Проверил мастер"), basis)
        assertEquals(listOf(SignalAction.DISMISS), pressed)
    }

    @Test fun endingTheEmergencyAsksFirst() {
        show(gas)
        compose.onNodeWithTag("signal_resolve_g").performClick()
        assertEquals(emptyList<SignalAction>(), pressed)
        compose.onNodeWithTag("signal_resolve_sure").assertIsNotEnabled()
        compose.onNodeWithTag("signal_basis").performTextInput("Проверил мастер")
        compose.onNodeWithTag("signal_resolve_sure").performClick()
        assertEquals(listOf("Проверил мастер"), basis)
        assertEquals(listOf(SignalAction.RESOLVE), pressed)
    }

    @Test fun severalDangersEndOneByOne() {
        show(gas.copy(dangers = listOf(SignalDanger("d1", "газ", listOf("подъезд 2")), SignalDanger("d2", "газ", listOf("подъезд 3")))))
        compose.onNodeWithText("Опасности: газ (подъезд 2), газ (подъезд 3)").assertExists()
        compose.onNodeWithTag("signal_resolve_g").performClick()
        compose.onNodeWithTag("signal_resolve_sure").assertIsNotEnabled()
        compose.onNodeWithTag("signal_danger_d1").performClick()
        compose.onNodeWithTag("signal_basis").performTextInput("Перекрыли кран")
        compose.onNodeWithTag("signal_resolve_sure").performClick()
        assertEquals(listOf(SignalAction.RESOLVE), pressed)
        assertEquals(listOf("d1"), ended)
    }

    /** Аварий две, карточки меняются местами: о какой вопрос, должно быть видно в самом вопросе. */
    @Test fun questionNamesTheEmergency() {
        show(gas)
        // Без окна вопрос стоит внутри карточки, а она сливает свои тексты: смотрим дерево до слияния.
        compose.onNodeWithTag("signal_question_about", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithTag("signal_resolve_g").performClick()
        compose.onNode(hasText("ул. Учебная, 1") and hasParent(hasTestTag("signal_question_about")), useUnmergedTree = true).assertExists()
        compose.onNode(hasText("№412", substring = true) and hasParent(hasTestTag("signal_question_about")), useUnmergedTree = true).assertExists()
    }

    @Test fun questionStaysWhenTheNeighbourEnds() {
        val water = gas.copy(id = "w", taskNumber = 413, title = "Потоп", address = "ул. Учебная, 2")
        val shown = mutableStateOf(listOf(gas, water))
        compose.setContent { Inline { SignalBlock("Сигналы", shown.value, SignalsState(null), SignalActions({ s, _, verdict -> ended += s.id; basis += verdict.basis }, {})) } }
        compose.onNodeWithTag("signal_resolve_w").performClick()
        compose.onNodeWithTag("signal_basis").performTextInput("Перекрыли стояк")
        shown.value = listOf(water)
        compose.waitForIdle()
        compose.onNodeWithTag("signal_resolve_sure").performClick()
        assertEquals(listOf("w"), ended)
        assertEquals(listOf("Перекрыли стояк"), basis)
    }

    /** Отчёты и просрочки не прячут идущую аварию под «Ещё сигналов»; аварий больше трёх — видны все. */
    @Test fun goingEmergenciesAreAlwaysShown() {
        val taken = (1..4).map { gas.copy(id = "e$it", state = "accepted") }
        val other = (1..3).map { gas.copy(id = "o$it", kind = "overdue", canConfirm = false) }
        compose.setContent { Inline { Column(Modifier.verticalScroll(rememberScrollState())) { SignalBlock("Сигналы", SignalTexts.sorted(other + taken), SignalsState(null), SignalActions({ _, _, _ -> }, {}), onAll = {}) } } }
        taken.forEach { compose.onNodeWithTag("signal_${it.id}").assertExists() }
        compose.onNodeWithTag("signal_o1").assertDoesNotExist()
        compose.onNodeWithText("Ещё сигналов: 3").assertExists()
    }

    @Test fun changedDangersTakeTheQuestionAway() {
        val shown = mutableStateOf(gas.copy(dangersVersion = "v1"))
        compose.setContent { Inline { SignalCard(shown.value, busy = false, actions = SignalActions({ _, action, verdict -> pressed += action; ended += verdict.dangers; basis += verdict.basis }, {})) } }
        compose.onNodeWithTag("signal_resolve_g").performClick()
        compose.onNodeWithTag("signal_resolve_sure").assertExists()
        shown.value = gas.copy(dangersVersion = "v2")
        compose.waitForIdle()
        compose.onNodeWithTag("signal_resolve_sure").assertDoesNotExist()
        assertEquals(emptyList<SignalAction>(), pressed)
    }

    @Test fun deliveryIsNotAcceptance() {
        show(gas.copy(canAccept = false, canConfirm = false))
        compose.onNodeWithTag("signal_accept_g").assertDoesNotExist()
        compose.onNodeWithTag("signal_who_g").performClick()
        compose.onNodeWithText("Тестов Т. Т., начальник службы").assertExists()
        compose.onNodeWithText("ушло на телефон", substring = true).assertExists()
        compose.onNodeWithText("Никто не принял").assertExists()
    }

    @Test fun signalWithoutAddressDoesNotOpenTheApplication() {
        show(gas.copy(address = ""))
        compose.onNodeWithText("Запах газа").performClick()
        assertEquals(emptyList<String>(), opened)
    }

    /** Кнопку сигнала нельзя спутать с приёмкой работы: у «Принять отчёт» и у сигнала разные слова. */
    @Test fun signalButtonIsNotTakenForAcceptingTheWork() {
        assertEquals(listOf("Принять сигнал", "Вижу, проверю", "Вижу, проверю", "Взять на разбор"),
            listOf("emergency", "review", "report_review", "unclassified").map { SignalTexts.accept(gas.copy(kind = it)) })
    }

    @Test fun notAcceptedEmergenciesComeFirst() {
        val old = gas.copy(id = "old", kind = "overdue", openedAt = "2026-12-22T05:00:00Z")
        val taken = gas.copy(id = "taken", state = "accepted", openedAt = "2026-12-21T05:00:00Z")
        assertEquals("принятая авария выше непринятой просрочки", listOf("g", "taken", "old"), SignalTexts.sorted(listOf(taken, old, gas)).map { it.id })
        assertEquals("№412 · Запах газа · ЖЭУ-1 · обращений: 2", SignalTexts.meta(gas))
        assertEquals(listOf("59 мин.", "47 ч", "3 дн."), listOf(59L, 47 * 60L, 72 * 60L).map(SignalTexts::waiting))
    }
}

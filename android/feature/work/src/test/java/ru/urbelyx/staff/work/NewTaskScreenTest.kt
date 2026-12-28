package ru.urbelyx.staff.work

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ApplicationHandover
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.WorkTypeChoice
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException

/** «Новая заявка», «Отменить заявку» и передача диспетчером: что видно и что уходит. Правила проверяет ядро. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1200dp-xxhdpi")
class NewTaskScreenTest {
    @get:Rule val compose = createComposeRule()

    private val types = (1..10).map { WorkTypeChoice("w$it", if (it == 10) "Засор канализации" else "Работа $it") }
    private val options = NewTaskOptions(types, listOf(HandoverService("s1", "ЖЭУ-1")), everywhere = true)
    private val state by lazy { NewTaskState().apply { openFor("1") } }

    @Test fun formIsFilledFromTheDirectoryAndSent() {
        var sent = 0
        compose.setContent { StaffUiTheme { NewTaskScreen(state, { options }, { q -> if (q.startsWith("Уч")) listOf(HouseChoice("h1", "ул. Учебная, 1", "s1")) else emptyList() }) { sent++ } } }
        compose.onNodeWithTag("new_task_send").assertIsNotEnabled()
        compose.onNodeWithTag("new_task_address").performTextInput("Уч 1")
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("new_task_house_h1").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("new_task_house_h1").assertHeightIsAtLeast(48.dp).performClick()
        assertEquals("h1", state.draft.house?.id)
        compose.onNodeWithTag("new_task_text").performScrollTo().performTextInput("Вода стоит в раковине")
        compose.onAllNodesWithTag("new_task_type_w10").assertCountEquals(0)
        compose.onNodeWithTag("new_task_type_search").performScrollTo().performTextInput("засор")
        compose.onNodeWithTag("new_task_type_w10").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("new_task_send").assertIsEnabled().performClick()
        assertEquals(1, sent)
    }

    @Test fun unknownAddressAndFailedDirectoryAreExplained() {
        var broken = false
        compose.setContent { StaffUiTheme { NewTaskScreen(state, { throw IOException() }, { if (broken) throw IOException() else emptyList() }) {} } }
        // Справочник отвечает из другого потока: покоя экрана для этого мало, ждём сам ответ.
        compose.waitUntil(5_000) { compose.onAllNodesWithTag("new_task_types_retry").fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("new_task_types_retry").performScrollTo()
        compose.onNodeWithTag("new_task_address").performTextInput("Неизвестная")
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("В справочнике не нашли", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        broken = true
        compose.onNodeWithTag("new_task_address").performTextInput("1")
        compose.waitUntil(5_000) { compose.onAllNodes(androidx.compose.ui.test.hasText("Справочник домов не ответил", substring = true)).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithTag("new_task_send").assertIsNotEnabled()
    }

    @Test fun draftIsClearedOnlyAfterConfirmation() {
        state.edit { copy(text = "Капает") }
        compose.setContent { StaffUiTheme { NewTaskScreen(state, { options }, { emptyList() }) {} } }
        compose.onNodeWithTag("new_task_clear").performScrollTo().performClick()
        assertEquals("Капает", state.draft.text)
        compose.onNodeWithTag("new_task_clear_yes").performClick()
        assertTrue(state.draft.isBlank)
        assertFalse(state.open)
    }

    @Test fun workTypesAreFoundByWords() {
        assertEquals(8 to 2, findWorkTypes(types, "").let { (shown, more) -> shown.size to more })
        assertEquals(listOf("w10") to 0, findWorkTypes(types, " ЗАСОР ").let { (shown, more) -> shown.map { it.id } to more })
    }

    private fun application(status: String = "new", handover: ApplicationHandover? = null) = ForemanApplication(41, "№41", status, "normal", "Течь", "ул. Учебная, 1", "", "", "", "",
        1, "ЖЭУ-1", null, "", "", handover = handover)

    @Test fun cancelAsksForTheReason() {
        var reason = ""
        compose.setContent { StaffUiTheme { ApplicationExtraActions(application(), setOf(CANCEL_CAPABILITY), busy = false, onWithoutVisit = { _, _ -> }, onResidentReply = {}) { reason = it } } }
        compose.onNodeWithTag("card_cancel").performClick()
        // Причина не выбрана заранее, и без неё не отменить.
        compose.onNodeWithTag("cancel_confirm").assertIsNotEnabled()
        assertEquals("", reason)
        compose.onNodeWithTag("cancel_reason_2").performClick()
        compose.onNodeWithTag("cancel_confirm").performClick()
        assertEquals("Житель отказался", reason)
    }

    @Test fun refusalDoesNotAskToRefreshWhatIsAlreadyFresh() {
        val stale = WorkerApiException(409, "Обновите карточку и повторите", "stale_version")
        assertTrue(cardRefusal(stale, reread = true)!!.contains("на экране свежая"))
        assertEquals(stale.message, cardRefusal(stale, reread = false))
        assertTrue(cardRefusal(WorkerApiException(409, "Устарело", "stale_version", dangerHeard = true), reread = true)!!.endsWith(WorkerApiException.HEARD))
        // Повтор разобранных слов: никого не позвали, и совет написать ещё раз теряться не должен.
        val before = cardRefusal(WorkerApiException(409, "Устарело. ${WorkerApiException.HEARD_BEFORE}", "stale_version"), reread = true)!!
        assertTrue(before.endsWith("напишите о ней ещё раз.") && WorkerApiException.HEARD !in before)
        assertEquals("Опасность не снята", cardRefusal(WorkerApiException(409, "Опасность не снята", "emergency_active"), reread = true))
    }

    @Test fun cancelAndTransferDependOnRightsAndState() {
        val all = setOf(CANCEL_CAPABILITY, TRANSFER_CAPABILITY)
        listOf("new", "needs_clarification", "in_progress").forEach { assertTrue(it, canCancel(application(it), all) && canTransfer(application(it), all)) }
        listOf("awaiting_review", "closed", "cancelled").forEach { assertFalse(it, canCancel(application(it), all) || canTransfer(application(it), all)) }
        assertFalse(canCancel(application(), setOf(HANDOVER_CAPABILITY)) || canTransfer(application(), setOf(HANDOVER_CAPABILITY)))
        // Идёт просьба: диспетчер решает её, а не передаёт в обход.
        assertFalse(canTransfer(application(handover = ApplicationHandover("h", false, "Аварийная", "")), all))
    }

    // Само окно выбора службы в тесте не открываем: пока службы грузятся, в нём крутится бесконечная анимация, и тест не дождётся покоя.
    @Test fun transferButtonIsShownByRight() {
        var rights by mutableStateOf(setOf(TRANSFER_CAPABILITY))
        val actions = HandoverActions({}, { _, _ -> }, {}, { _, _, _ -> }, { emptyList() })
        compose.setContent { StaffUiTheme { ApplicationHandoverBlock(application(), null, rights, true, actions, onRequest = { _, _ -> }, onTransfer = { _, _ -> }) } }
        compose.onAllNodesWithTag("card_handover").assertCountEquals(1)
        rights = emptySet()
        compose.onAllNodesWithTag("card_handover").assertCountEquals(0)
    }
}

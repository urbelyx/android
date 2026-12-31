package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.TaskWait
import ru.urbelyx.staff.network.WaitReason

/** «Отложить», «Изменить день», «Продолжить»: кому видно и что уходит. Правила проверяет ядро. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h1600dp-xxhdpi")
class WaitActionsTest {
    @get:Rule val compose = createComposeRule()

    private val sent = mutableListOf<Triple<WaitReason, String, String>>()
    private var wait by mutableStateOf<TaskWait?>(null)
    private var resumed = 0
    private fun show() = compose.setContent { StaffUiTheme { Column(Modifier.verticalScroll(rememberScrollState())) {
        WaitActions(1, wait, enabled = true, onWait = { reason, until, note -> sent += Triple(reason, until, note) }, onResume = { resumed++ })
    } } }

    private fun session(vararg can: String) = StaffMobileSession("t", 7, "m", "Мастер", can.toSet(), listOf(3))
    private fun app(status: String, assignee: Long? = 8, priority: String = StaffPriority.NORMAL) =
        ForemanApplication(1, "№1", status, priority, "Т", "А", "", "", "", "", 3, "ЖЭУ", assignee, "", "")

    @Test fun whoAndWhenCanPostpone() {
        val chief = session(WAIT_CAPABILITY)
        listOf("new", "needs_clarification", "in_progress").forEach { assertTrue(it, canWait(app(it), chief)) }
        listOf("awaiting_review", "closed", "cancelled").forEach { assertFalse(it, canWait(app(it), chief)) }
        assertFalse("ни на кого не назначена", canWait(app("new", assignee = null), chief))
        assertFalse("авария", canWait(app("in_progress", priority = StaffPriority.EMERGENCY), chief))
        assertFalse("диспетчер", canWait(app("new"), session("application.update")))
        assertTrue("свою", canWait(app("new", assignee = 7), session(OWN_WORK_CAPABILITY)))
        assertFalse("чужую", canWait(app("new", assignee = 8), session(OWN_WORK_CAPABILITY)))
        // Мастер другой службы, в этой (3) он работник: только свою.
        val helper = session(WAIT_CAPABILITY, OWN_WORK_CAPABILITY).copy(departmentIds = listOf(3, 4), serviceRights = mapOf(WAIT_CAPABILITY to setOf(4L)))
        assertFalse("чужую у соседей", canWait(app("new", assignee = 8), helper))
        assertTrue("свою у соседей", canWait(app("new", assignee = 7), helper))
    }

    @Test fun nothingIsChosenForThePerson() {
        show()
        compose.onNodeWithTag("wait_resume").assertDoesNotExist()
        compose.onNodeWithTag("wait_open").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("wait_send").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("wait_hint").assertTextContains("Выберите, чего ждём.")
        compose.onNodeWithTag("wait_reason_material").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("wait_hint").assertTextContains("Выберите, когда вернуться.")
        compose.onNodeWithTag("wait_send").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("wait_day").performScrollTo().assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithTag("wait_day_done").assertIsNotEnabled()
        assertEquals(0, sent.size)
    }

    @Test fun changedDayGoesWithReasonAndFormStaysUntilSaved() {
        val until = LocalDate.now().plusDays(3).toString()
        wait = TaskWait("material", until, "насос", "Пётр")
        show()
        compose.onNodeWithTag("wait_open").performClick()
        // Ничего не изменили — сохранять нечего.
        compose.onNodeWithTag("wait_send").performScrollTo().assertIsNotEnabled()
        compose.onNodeWithTag("wait_reason_contractor").performScrollTo().performClick()
        compose.onNodeWithTag("wait_note").performScrollTo().performTextInput("Лифт: ")
        compose.onNodeWithTag("wait_send").performScrollTo().assertIsEnabled().performClick()
        assertEquals(WaitReason.CONTRACTOR to until, sent.single().let { it.first to it.second })
        assertTrue("набранное осталось", sent.single().third.contains("Лифт"))
        compose.onNodeWithTag("wait_send").assertExists()
        wait = TaskWait("contractor", until, sent.single().third, "Пётр")
        compose.waitForIdle()
        compose.onNodeWithTag("wait_send").assertDoesNotExist()
        compose.onNodeWithTag("wait_resume").performClick()
        assertEquals(1, resumed)
    }

    @Test fun pastDayIsNotSent() {
        wait = TaskWait("resident", LocalDate.now().toString())
        show()
        compose.onNodeWithTag("wait_open").performClick()
        compose.onNodeWithTag("wait_reason_material").performScrollTo().performClick()
        compose.onNodeWithTag("wait_hint").assertTextContains("Вернуться можно не раньше завтрашнего дня.")
        compose.onNodeWithTag("wait_send").performScrollTo().assertIsNotEnabled()
    }

    @Test fun longerThanMonthOnlyForChiefOfThisService() {
        val chief = session(WAIT_CAPABILITY, "application.handover")
        assertEquals(WAIT_DAYS_CHIEF, waitDays(app("new"), chief))
        assertEquals(WAIT_DAYS, waitDays(app("new"), session(WAIT_CAPABILITY)))
        assertEquals("начальник другой службы", WAIT_DAYS, waitDays(app("new"), chief.copy(departmentIds = listOf(3, 4), serviceRights = mapOf("application.handover" to setOf(4L)))))
        wait = TaskWait("material", LocalDate.now().plusDays(31).toString())
        show()
        compose.onNodeWithTag("wait_open").performClick()
        compose.onNodeWithTag("wait_reason_resident").performScrollTo().performClick()
        compose.onNodeWithTag("wait_hint").assertTextContains("Дольше 30 дней откладывает только начальник службы.")
        compose.onNodeWithTag("wait_send").performScrollTo().assertIsNotEnabled()
    }

    @Test fun hintPromisesSilenceOnlyForTwoReminders() {
        wait = TaskWait("material", LocalDate.now().plusDays(30).toString())
        show()
        compose.onNodeWithTag("wait_open").performClick()
        compose.onNodeWithTag("wait_hint").assertTextContains(WAIT_HINT)
        assertTrue(WAIT_HINT.contains("Об опасности позовём сразу"))
    }

    @Test fun markSaysWhatAndUntilWhen() {
        compose.setContent { StaffUiTheme { WaitMark(TaskWait("material", "2030-12-30", "насос", "Пётр")) } }
        listOf("Ждёт материал до 30.12.2030", "насос", "Пётр").forEach { compose.onNodeWithText(it).assertExists() }
        assertEquals("Ждёт материал до 30.12.2030. Заявка отложена.", waitNotice(TaskWait("material", "2030-12-30")))
        assertTrue(waitNotice(null).startsWith("Не отложено"))
    }

    @Test fun yearIsSaidOnlyWhenItIsNotThisOne() {
        val today = LocalDate.of(2026, 12, 31)
        assertEquals("31 декабря, четверг", waitDayText(today, today))
        assertEquals("3 декабря 2027, пятница", waitDayText(LocalDate.of(2027, 12, 3), today))
    }
}

package ru.urbelyx.staff.work

import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsFocused
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.WorkerApplication

/** Новая авария заметна, что бы ни было открыто: у работника в чужой карточке, у начальника над передачами. Данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class NewAlarmTest {
    @get:Rule val compose = createComposeRule()

    private fun task(id: Long, priority: String = StaffPriority.NORMAL, status: String = "new") =
        WorkerApplication(id, "№$id", "Течь", priority, status, "ул. Учебная, $id", "", "", "", "", "", "", "", "")

    @Test fun onlyNewAlarmsOfOtherTasks() {
        val known = listOf(task(1), task(2, StaffPriority.EMERGENCY), task(3))
        val fresh = listOf(task(1, StaffPriority.EMERGENCY), task(2, StaffPriority.EMERGENCY_CONFIRMED), task(3, StaffPriority.EMERGENCY), task(4, StaffPriority.EMERGENCY),
            task(5), task(6, StaffPriority.EMERGENCY, "awaiting_review"))
        assertEquals("открытая, известная, обычная и сданная не в счёт", listOf(3L, 4L), alarmsSince(known, fresh, opened = 1).map { it.id })
    }

    /** Опасность назвали по заявке, которая открыта: карточку перечитываем. */
    @Test fun alarmOfTheOpenTask() {
        val seen = listOf(StaffPriority.NORMAL to StaffPriority.EMERGENCY, StaffPriority.EMERGENCY to StaffPriority.EMERGENCY_CONFIRMED, StaffPriority.EMERGENCY to StaffPriority.NORMAL,
            StaffPriority.NORMAL to StaffPriority.NORMAL).map { (before, now) -> alarmChanged(task(1, before), listOf(task(1, now), task(2, StaffPriority.EMERGENCY))) }
        assertEquals(listOf(true, true, true, false), seen)
        assertEquals("заявку забрали или карточка закрыта", listOf(false, false), listOf(alarmChanged(task(1), emptyList()), alarmChanged(null, listOf(task(1, StaffPriority.EMERGENCY)))))
    }

    @Test fun noteNamesTheAlarm() {
        compose.setContent { StaffUiTheme { NewAlarmNote(listOf(task(7), task(8))) } }
        compose.onNodeWithText("Вам назначена авария №7: ул. Учебная, 7. И ещё: 1. Вернитесь в список, набранный текст сохранится.").assertExists()
    }

    @Test fun noteAboutTheOpenTaskNamesTheDanger() {
        compose.setContent { StaffUiTheme { AlarmHereNote(listOf("газ (подвал)")) } }
        compose.onNodeWithText("По этой заявке авария. Опасность: газ (подвал). Подробности вверху заявки, набранный текст на месте.").assertExists()
    }

    /** Авария встаёт над отчётом, который печатают: клавиатура остаётся, следующие буквы попадают в него же. */
    @Test fun alarmDoesNotInterruptTyping() {
        val opened = task(9, status = "in_progress")
        var details by mutableStateOf(ApplicationDetails(opened, emptyList()))
        var alarm by mutableStateOf(false)
        compose.setContent { StaffUiTheme {
            DetailScreen(details, busy = false, error = null, notice = null, onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _ -> }, draft = null, queued = emptyList(),
                attachmentCount = 0, offline = false, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {}, alarmHere = alarm)
        } }
        val field = compose.onNodeWithTag("worker_result_field")
        field.performScrollTo().performClick(); field.performTextInput("Перекрыл")
        field.assertIsFocused()
        compose.runOnIdle { details = ApplicationDetails(opened.copy(priority = StaffPriority.EMERGENCY), emptyList(), listOf("газ")); alarm = true }
        compose.onNodeWithTag("task_dangers", useUnmergedTree = true).assertExists()
        field.assertIsFocused()
        field.performTextInput(" стояк")
        field.assertTextContains("Перекрыл стояк")
    }

    private fun queue(alarmOpen: Boolean) = compose.setContent { StaffUiTheme {
        ForemanQueueScreen(applications = emptyList(), departments = emptyList(), selectedDepartmentId = null, loading = false, error = null, onDepartmentSelected = {}, onRefresh = {}, onSelect = {},
            handovers = { Text("Передачи") }, reports = { Text("Сигналы") }, alarmOpen = alarmOpen)
    } }
    private fun top(text: String) = compose.onNodeWithText(text).getUnclippedBoundsInRoot().top

    @Test fun openAlarmStandsAboveHandovers() { queue(alarmOpen = true); assertTrue(top("Сигналы") < top("Передачи")) }
    @Test fun withoutAlarmTheOrderIsTheSame() { queue(alarmOpen = false); assertTrue(top("Сигналы") > top("Передачи")) }
}

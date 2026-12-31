package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertHeightIsAtLeast
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.WorkerApplication

/** Мелкие ошибки экранов, найденные 28.12: ответ на нажатие был ниже экрана, снятая заявка звалась «не сверенной», в списках не было сути. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi")
class ListsAndMessagesTest {
    @get:Rule val compose = createComposeRule()
    private var error by mutableStateOf<String?>(null)
    private var notice by mutableStateOf<String?>(null)
    private val long = (1..60).joinToString("\n") { "Строка описания $it" }

    private fun worker(id: Long, topic: String, description: String) = WorkerApplication(id, "№$id", topic, "normal", "new", "ул. Учебная, 1", description, "", "", "", "", "", "", "")
    private fun staff(status: String, description: String = long) = ForemanApplication(7, "№7", status, "normal", "Течь", "ул. Учебная, 1", description, "", "", "", 1, "ЖЭУ-1", null, "", "")

    private fun answerIsSeen(button: String?) {
        val before = button?.let { compose.onNodeWithTag(it).fetchSemanticsNode().positionInRoot }
        error = "Ядро отказало"
        compose.onNodeWithText("Ядро отказало").assertIsDisplayed()
        button?.let { assertEquals("кнопка не сдвинулась", before, compose.onNodeWithTag(it).fetchSemanticsNode().positionInRoot) }
        compose.onNodeWithTag("pinned_message_close").assertHeightIsAtLeast(48.dp).performClick()
        compose.onNodeWithText("Ядро отказало").assertDoesNotExist()
        error = null; notice = "Сохранено на телефоне"
        compose.onNodeWithText("Сохранено на телефоне").assertIsDisplayed()
    }

    @Test fun workerSeesTheAnswerInALongCard() {
        compose.setContent { StaffUiTheme {
            DetailScreen(details = ApplicationDetails(worker(1, "Течь", long), emptyList()), busy = false, error = error, notice = notice,
                onBack = {}, onStart = {}, onProgress = { _, _ -> }, onComplete = { _, _, _, _, _ -> }, draft = null, queued = emptyList(), attachmentCount = 0,
                offline = false, onDraftChanged = { _, _ -> }, onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
        } }
        answerIsSeen("worker_start")
    }

    @Test fun masterSeesTheAnswerInALongCard() {
        compose.setContent { StaffUiTheme {
            ForemanApplicationScreen(staff("new"), canAssign = true, loading = false, error = error, notice = notice, onAssigneePickerOpen = {}, onLoadAssignees = {}, onBack = {})
        } }
        answerIsSeen("foreman_assign")
    }

    @Test fun chiefSeesTheAnswerInALongCard() {
        compose.setContent { StaffUiTheme {
            AdsReviewScreen(staff("in_progress"), emptyList(), emptyList(), emptyMap(), null, canReview = true, loading = false, error = error, notice = notice,
                onOpenPhoto = {}, onAccept = {}, onReturn = { _, _ -> }, onRetry = {}, onBack = {})
        } }
        answerIsSeen(null)
    }

    @Test fun closedWithoutVisitShowsWhatWasAnswered() {
        compose.setContent { StaffUiTheme {
            ForemanApplicationScreen(staff("closed", "").copy(residentAnswer = "Перекройте кран"), canAssign = false, loading = false, error = null, notice = null,
                onAssigneePickerOpen = {}, onLoadAssignees = {}, onBack = {})
        } }
        compose.onNodeWithText("Что ответили жителю").assertExists()
        compose.onNodeWithText("Перекройте кран").assertExists()
    }

    @Test fun listsSayWhatHappenedNotOnlyTheKindOfWork() {
        compose.setContent { StaffUiTheme { Column {
            Column(Modifier.fillMaxWidth().height(300.dp)) {
                WorkerTasksScreen(tasks = listOf(worker(1, "Течь", "Течь: стояк\nКапает с потолка")), staleTasks = emptyList(), unsentApplicationIds = emptySet(), busy = false, error = null, onSelect = {})
            }
            ForemanQueueScreen(applications = listOf(staff("new", "Течь\nМокрая стена")), departments = emptyList(), selectedDepartmentId = null, loading = false, error = null,
                onDepartmentSelected = {}, onRefresh = {}, onSelect = {})
        } } }
        compose.onNodeWithText("Течь: стояк").assertExists()
        compose.onNodeWithText("Течь: Мокрая стена").assertExists()
    }

    @Test fun requestThatWasTakenAwayIsNotCalledUnverified() {
        compose.setContent { StaffUiTheme {
            WorkerTasksScreen(tasks = emptyList(), staleTasks = emptyList(), unsentApplicationIds = setOf(5), busy = false, error = null, onSelect = {}, goneTasks = listOf(worker(5, "Течь", "")))
        } }
        compose.onNodeWithText(GONE_TITLE).assertExists()
        compose.onNodeWithTag("task_5").assertExists()
        compose.onNodeWithText("Сохранены на телефоне, ещё не сверены с сервером").assertDoesNotExist()
        compose.onNodeWithText("ул. Учебная, 1 · не сверено").assertDoesNotExist()
        compose.onNodeWithText("Назначенных заявок нет").assertDoesNotExist()
    }
}

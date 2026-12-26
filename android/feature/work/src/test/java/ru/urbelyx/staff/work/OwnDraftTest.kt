package ru.urbelyx.staff.work

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.offline.WorkerDraftEntity

/** Найдено на контрольной сборке 26.12: текст отчёта по одной заявке стоял в другой, новая авария вставала выше экрана. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OwnDraftTest {
    @get:Rule val compose = createComposeRule()

    private fun task(id: Long, priority: String = "normal") = WorkerApplication(id = id, publicNumber = "№$id", topic = "Течь $id", priority = priority, status = "in_progress",
        address = "ул. Учебная, $id", description = "", dueAt = "2030-01-01T10:00:00Z", departmentName = "ЖЭУ-1", departmentPhone = "", completionReportState = "",
        completionResult = "", createdAt = "", updatedAt = "")

    @Test fun draftOfAnotherTaskIsNotShown() {
        var opened by mutableStateOf(task(1))
        val draft = WorkerDraftEntity("p", 1, "", "Заменил кран", 1, 0)
        compose.setContent { StaffUiTheme {
            ApplicationDetailScreen(details = ApplicationDetails(opened, emptyList()), busy = false, error = null, notice = null, onBack = {}, onStart = {}, onProgress = { _, _ -> },
                onComplete = { _, _, _, _, _ -> }, draft = draft, queued = emptyList(), attachmentCount = 0, offline = false, onDraftChanged = { _, _ -> },
                onPhotosSelected = { _, _ -> }, createCameraCaptureUri = { null }, cleanupCameraCapture = {})
        } }
        compose.onNodeWithTag("application_detail_list").performScrollToNode(hasTestTag("worker_result_field"))
        compose.onNodeWithTag("worker_result_field").assertTextContains("Заменил кран")
        opened = task(3)
        compose.waitForIdle()
        compose.onNodeWithTag("application_detail_list").performScrollToNode(hasTestTag("worker_result_field"))
        compose.onNodeWithText("Заменил кран").assertDoesNotExist()
    }

    @Test fun newEmergencyAppearsInSight() {
        var tasks by mutableStateOf((1L..20L).map { task(it) })
        compose.setContent { StaffUiTheme {
            WorkerTasksScreen(tasks = tasks, staleTasks = emptyList(), unsentApplicationIds = emptySet(), busy = false, error = null, onSelect = {})
        } }
        compose.onNodeWithTag("task_1").assertIsDisplayed()
        tasks = tasks + task(99, priority = "emergency")
        compose.waitForIdle()
        compose.onNodeWithTag("task_99").assertIsDisplayed()
    }
}

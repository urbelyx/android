package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.getUnclippedBoundsInRoot
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToIndex
import androidx.compose.ui.unit.Density
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.NetworkChip
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.design.ui.SyncSheet
import ru.urbelyx.staff.network.ALL_SERVICES
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffWorker
import ru.urbelyx.staff.network.StaffWorkerLoad
import ru.urbelyx.staff.network.WorkerApiException

/** Найдено на эмуляторе 26.12: после обрыва, во время которого экран не трогали, список не обновлялся сам. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FreshAfterOutageTest {
    @get:Rule val compose = createComposeRule()

    @Test fun missedOutageIsRememberedUntilTheListLoads() {
        val updates = MissedUpdates()
        assertFalse(updates.pending)
        updates.missed()
        updates.missed("Не удалось связаться")
        assertTrue(updates.pending)
        updates.loaded()
        assertFalse(updates.pending)
        assertNull("сбой прошёл", updates.messageAfterLoading("Не удалось связаться", wasOffline = false))
        assertEquals("другое сообщение не прочитано", "Заявку уже изменили", updates.messageAfterLoading("Заявку уже изменили", wasOffline = false))
    }

    /** Найдено на контрольной сборке 26.12: ядро отвечало 503, а экран работника выглядел свежим. */
    @Test fun silentCoreIsShownAsOldData() {
        var stale by mutableStateOf(false)
        var offline by mutableStateOf(false)
        val updates = MissedUpdates { stale = it }
        compose.setContent { StaffUiTheme { Column {
            NetworkChip(offline = offline, pending = 0, stale = stale)
            SyncSheet(offline = offline, rows = emptyList(), stale = stale, onDismiss = {}, onSend = {})
        } } }
        compose.onNodeWithText("данные старые").assertDoesNotExist()
        compose.runOnIdle { updates.missed() }
        compose.onNodeWithText("данные старые").assertIsDisplayed()
        compose.onNodeWithText("Данные старые").assertIsDisplayed()
        compose.onNodeWithText("Всё отправлено").assertDoesNotExist()
        compose.runOnIdle { offline = true }
        compose.onNodeWithText("нет сети").assertIsDisplayed()
        compose.runOnIdle { offline = false; updates.loaded() }
        compose.onNodeWithText("данные старые").assertDoesNotExist()
        compose.onNodeWithText("Всё отправлено").assertIsDisplayed()
    }

    /** Найдено на эмуляторе 28.12: при крупном шрифте кнопки уходили за край, а отклонённую запись нельзя было прочитать и убрать. */
    // NATIVE: упрощённая графика не считает скруглённый верх шторки, и нажатия внутри неё до кнопок не доходят.
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi") fun refusedNoteIsReadableAndButtonsStayInSight() {
        val item = ru.urbelyx.staff.offline.PendingItem("op", 38, ru.urbelyx.staff.offline.PendingItem.Kind.WORKER_PROGRESS, 1, "Заявка передана другому", "Жду прокладку", removable = true)
        var removed = 0
        val row = syncRow(item, "№38") { removed++ }
        val rest = List(12) { syncRow(item.copy(operationId = "w$it", problem = null, text = "", removable = false), "№${it + 40}") }
        assertNull(rest.first().onRemove)
        compose.setContent {
            CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.3f)) {
                StaffUiTheme { SyncSheet(offline = false, rows = listOf(row) + rest, onDismiss = {}, onSend = {}) }
            }
        }
        compose.onNodeWithTag("sync_close").assertIsDisplayed()
        compose.onNodeWithTag("sync_send").assertIsDisplayed()
        compose.onNodeWithText("«Жду прокладку»").assertIsDisplayed()
        compose.onNodeWithTag("sync_remove_0").performScrollTo().performClick()
        compose.runOnIdle { assertEquals("одно касание слов не стирает", 0, removed) }
        compose.onNodeWithText("Точно убрать?").assertIsDisplayed()
        compose.onNodeWithTag("sync_remove_0").performScrollTo().performClick()
        compose.runOnIdle { assertEquals(1, removed) }
        compose.onNodeWithText("Сообщение по №51", useUnmergedTree = true).performScrollTo().assertIsDisplayed()
        compose.onNodeWithTag("sync_send").assertIsDisplayed()
    }

    /** Найдено на эмуляторе 28.12: вторая такая же запись вставала на место убранной и сразу спрашивала «Точно убрать?». */
    @Test @GraphicsMode(GraphicsMode.Mode.NATIVE) @Config(sdk = [34], qualifiers = "w360dp-h640dp-xxhdpi") fun sameNoteBelowIsNotRemovedByTheSameTaps() {
        var items by mutableStateOf(listOf("a", "b").map { ru.urbelyx.staff.offline.PendingItem(it, 44, ru.urbelyx.staff.offline.PendingItem.Kind.WORKER_PROGRESS, 1, "Заявка передана", "Жду прокладку", removable = true) })
        compose.setContent { StaffUiTheme {
            SyncSheet(offline = false, rows = items.map { item -> syncRow(item, "№44") { items = items - item } }, onDismiss = {}, onSend = {})
        } }
        repeat(2) { compose.onNodeWithTag("sync_remove_0").performClick(); compose.waitForIdle() }
        assertEquals(listOf("b"), items.map { it.operationId })
        compose.onNodeWithText("Точно убрать?").assertDoesNotExist()
        compose.onNodeWithTag("sync_remove_0").performClick()
        compose.runOnIdle { assertEquals("третье касание только спрашивает", 1, items.size) }
    }

    @Test fun refusalIsNotAnOutage() {
        assertTrue(coreUnavailable(java.io.IOException("нет сети")))
        assertTrue(coreUnavailable(WorkerApiException(503, "сбой")))
        assertFalse(coreUnavailable(WorkerApiException(409, "уже изменили")))
        assertEquals("без ответа действие ждёт в очереди, отказ в неё не кладём", listOf(true, true, true, true, false, false),
            listOf(503, 408, 426, 429, 403, 409).map { answerUnknown(WorkerApiException(it, "")) })
    }

    @Test fun numbersStayInSightWhenWorkersArrive() {
        var workers by mutableStateOf<List<StaffWorker>>(emptyList())
        compose.setContent { StaffUiTheme {
            WorkersListScreen(workers = workers, departments = listOf(StaffDepartment(1, "ЖЭУ-1"), StaffDepartment(2, "ЖЭУ-2")), selectedDepartmentId = null, loading = false, error = null,
                pending = emptyList(), onDepartmentSelected = {}, onSelect = {}, onDropPending = {}, onlySection = true)
        } }
        compose.onNodeWithText("Всего").assertIsDisplayed()
        compose.onNodeWithText("0").assertDoesNotExist()
        workers = (1L..30L).map(::person)
        compose.waitForIdle()
        compose.onNodeWithText("Всего").assertIsDisplayed()
    }

    @Test fun serviceRowStaysUnderTheFinger() {
        var items by mutableStateOf((1L..40L).map(::application))
        var loading by mutableStateOf(false)
        compose.setContent { StaffUiTheme {
            ForemanQueueScreen(applications = items, departments = listOf(StaffDepartment(1, "ЖЭУ-1"), StaffDepartment(2, "ЖЭУ-2")), selectedDepartmentId = ALL_SERVICES,
                loading = loading, error = null, onDepartmentSelected = {}, onRefresh = {}, onSelect = {}, showDispatchFilters = true, allServices = true)
        } }
        compose.onNodeWithTag("foreman_queue").performScrollToIndex(1)
        val before = compose.onNodeWithTag("foreman_department_2").getUnclippedBoundsInRoot().top
        fun assertInPlace(what: String) {
            compose.waitForIdle()
            assertEquals(what, before.value, compose.onNodeWithTag("foreman_department_2").getUnclippedBoundsInRoot().top.value, 1f)
        }
        compose.onNodeWithTag("foreman_department_2").performClick()
        loading = true; items = emptyList(); assertInPlace("грузится")
        loading = false; assertInPlace("заявок нет")
        items = listOf(application(1)); assertInPlace("одна заявка")
    }

    private fun person(id: Long) = StaffWorker(id = id, name = "Работник $id", phone = null, departments = listOf(StaffDepartment(1, "ЖЭУ-1")), state = "available", statusLabel = "На связи",
        statusUntil = null, assignable = true, notAssignableReason = null, manualAvailability = null, load = StaffWorkerLoad(0, 0, 0, 0), specialties = emptyList(), channels = emptyList(), tasksHidden = true)

    private fun application(id: Long) = ForemanApplication(id = id, publicNumber = "№$id", status = "new", priority = "normal", topic = "Течь", address = "ул. Учебная, $id",
        description = "", createdAt = "", updatedAt = "", dueAt = "2030-01-01T10:00:00Z", departmentId = 1, departmentName = "ЖЭУ-1",
        assigneeUserId = null, assigneeName = "", completionReportState = "")
}

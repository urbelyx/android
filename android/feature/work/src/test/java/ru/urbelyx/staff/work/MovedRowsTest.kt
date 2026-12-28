package ru.urbelyx.staff.work

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.click
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performTouchInput
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.WorkerApplication

/** Заявка стала аварийной и ушла вверх списка: нажатие по прежнему месту не открывает соседнюю. Найдено на эмуляторе 28.12, данные выдуманные. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h1600dp-xxhdpi")
class MovedRowsTest {
    @get:Rule val compose = createComposeRule()
    private var now = 10_000L
    private val opened = mutableListOf<Long>()
    private val alarm = mutableStateOf(false)
    private fun priority(id: Long) = if (id == 3L && alarm.value) StaffPriority.EMERGENCY else "normal"
    private fun due(id: Long) = "209$id-01-01T10:00:00Z"

    private fun worker(id: Long) = WorkerApplication(id = id, publicNumber = "№$id", topic = "Тема $id", priority = priority(id), status = "new", address = "ул. Учебная, $id", description = "",
        dueAt = due(id), departmentName = "", departmentPhone = "", completionReportState = "", completionResult = "", createdAt = "2026-12-25T08:00:00Z", updatedAt = "")
    private fun staff(id: Long) = ForemanApplication(id, "№$id", "new", priority(id), "Тема $id", "ул. Учебная, $id", "", "2026-12-25T08:00:00Z", "", due(id), 3, "ЖЭУ-1", null, "", "")

    private fun placeOf(id: Long): Offset = compose.onNode(hasText("Тема $id", substring = true), useUnmergedTree = true).fetchSemanticsNode().boundsInRoot.center
    private fun tap(at: Offset) { compose.onRoot().performTouchInput { click(at) }; compose.waitForIdle() }

    private fun check(screen: @Composable () -> Unit) {
        compose.setContent { CompositionLocalProvider(LocalUptime provides { now }) { StaffUiTheme { screen() } } }
        val second = placeOf(2)
        tap(second)
        assertEquals("до сдвига строка открывается", listOf(2L), opened)
        opened.clear(); now += 5_000
        alarm.value = true; compose.waitForIdle()
        assertTrue("авария ушла вверх", placeOf(3).y < placeOf(1).y)
        now += 300; tap(second)
        assertTrue("нажатие метило в прежнюю строку", opened.isEmpty())
        now += SETTLE_MS; tap(placeOf(2))
        assertEquals(listOf(2L), opened)
    }

    @Test fun workerList() = check {
        WorkerTasksScreen(tasks = (1L..3L).map(::worker), staleTasks = emptyList(), unsentApplicationIds = emptySet(), busy = false, error = null, onSelect = { opened += it.id })
    }

    @Test fun departmentQueue() = check {
        ForemanQueueScreen((1L..3L).map(::staff), emptyList(), null, loading = false, error = null, onDepartmentSelected = {}, onRefresh = {}, onSelect = { opened += it.id })
    }

    @Test fun leaderHome() = check {
        ForemanDashboard((1L..3L).map(::staff), "ЖЭУ-1", loading = false, error = null, onOpenQueue = {}, onSelect = { opened += it.id })
    }
}

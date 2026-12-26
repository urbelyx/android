package ru.urbelyx.staff.work

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToIndex
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import ru.urbelyx.staff.design.ui.StaffUiTheme
import ru.urbelyx.staff.network.ALL_SERVICES
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffMobileSession

/** Диспетчер после входа видел «Заявок в очереди нет»: открывалась первая служба по алфавиту. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AllServicesQueueTest {
    @get:Rule val compose = createComposeRule()

    private val services = listOf(StaffDepartment(1, "Диспетчерская"), StaffDepartment(2, "ЖЭУ-1"))
    private fun session(vararg rights: String) = StaffMobileSession("t", 1, "login", "Имя", setOf("queue.read", *rights), emptyList())
    private val dispatcher = session("queue.all_services")

    @Test fun dispatcherStartsWithAllServicesAndKeepsHisChoice() {
        assertEquals(ALL_SERVICES, queueDepartment(null, dispatcher, services))
        assertEquals(2L, queueDepartment(2, dispatcher, services))
        assertEquals("выбранной службы больше нет", ALL_SERVICES, queueDepartment(9, dispatcher, services))
        assertEquals("служба одна", 1L, queueDepartment(null, dispatcher, services.take(1)))
        assertNull(queueDepartment(null, dispatcher, emptyList()))
    }

    @Test fun chiefStaysInHisService() {
        val chief = session()
        assertEquals(1L, queueDepartment(null, chief, services))
        assertEquals("чужой выбор от прежнего входа", 1L, queueDepartment(ALL_SERVICES, chief, services))
        assertFalse(seesAllServices(chief, services))
    }

    @Test fun masterStartsWhereHeIsMasterNotWhereHeHelps() {
        val master = session().copy(serviceRights = mapOf("queue.read" to setOf(2L)))
        assertEquals(2L, queueDepartment(null, master, services))
        assertEquals("сам открыл соседнюю службу", 1L, queueDepartment(1, master, services))
    }

    @Test fun assigneesNeverComeForAllServices() {
        assertNull(assigneesDepartment(application(null), ALL_SERVICES))
        assertEquals(2L, assigneesDepartment(application(2), ALL_SERVICES))
    }

    @Test fun queueShowsWhoseApplicationItIs() {
        var chosen: Long? = null
        compose.setContent {
            StaffUiTheme {
                ForemanQueueScreen(applications = listOf(application(2)), departments = services, selectedDepartmentId = ALL_SERVICES, loading = false, error = null,
                    onDepartmentSelected = { chosen = it }, onRefresh = {}, onSelect = {}, showDispatchFilters = true, allServices = true, cutFrom = 1500)
            }
        }
        compose.onNodeWithText("Все службы").assertIsDisplayed()
        compose.onNodeWithText("Служба заявки").assertIsDisplayed()
        compose.onNodeWithTag("queue_cut").assertExists()
        compose.onNodeWithTag("foreman_department_2").performClick()
        assertEquals(2L, chosen)
    }

    /** Без связи открыли вкладку, которой на телефоне ещё нет. */
    @Test fun unknownListIsNotCalledEmpty() {
        compose.setContent {
            StaffUiTheme {
                ForemanQueueScreen(applications = emptyList(), departments = services, selectedDepartmentId = ALL_SERVICES, loading = false, error = null,
                    onDepartmentSelected = {}, onRefresh = {}, onSelect = {}, showDispatchFilters = true, allServices = true, listKnown = false,
                    filter = "awaiting_review", filterCounts = mapOf("awaiting_review" to 37))
            }
        }
        compose.onNodeWithTag("queue_unknown").assertIsDisplayed()
        compose.onNodeWithText("37", substring = true).assertExists()
    }

    /** Карточка закрывает список; после «Назад» он на том же месте. */
    @Test fun listKeepsItsPlaceAfterTheCard() {
        var card by mutableStateOf(false)
        lateinit var state: LazyListState
        compose.setContent {
            StaffUiTheme {
                state = rememberLazyListState()
                if (card) Text("карточка") else ForemanQueueScreen(applications = (1L..60L).map { application(2).copy(id = it) }, departments = services,
                    selectedDepartmentId = ALL_SERVICES, loading = false, error = null, onDepartmentSelected = {}, onRefresh = {}, onSelect = {}, listState = state)
            }
        }
        compose.onNodeWithTag("foreman_queue").performScrollToIndex(40)
        val place = compose.runOnIdle { state.firstVisibleItemIndex }
        assertTrue(place > 20)
        card = true; compose.waitForIdle(); card = false; compose.waitForIdle()
        assertEquals(place, compose.runOnIdle { state.firstVisibleItemIndex })
    }

    private fun application(service: Long?) = ForemanApplication(id = 7, publicNumber = "№7", status = "new", priority = "normal", topic = "Течь", address = "ул. Учебная, 1",
        description = "", createdAt = "", updatedAt = "", dueAt = "2030-01-01T10:00:00Z", departmentId = service, departmentName = "Служба заявки",
        assigneeUserId = null, assigneeName = "", completionReportState = "")
}

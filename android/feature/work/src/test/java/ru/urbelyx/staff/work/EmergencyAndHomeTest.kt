package ru.urbelyx.staff.work

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import ru.urbelyx.staff.design.StaffArea
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.WorkerApplication
import java.time.Instant

/** Порядок списков с авариями, служба для выбора исполнителя и главный экран администратора. */
class EmergencyAndHomeTest {
    @Before fun fixTime() { StaffLanguage.clock = { Instant.parse("2026-12-25T10:00:00Z") } }
    @After fun restoreTime() { StaffLanguage.clock = { Instant.now() } }

    private fun staff(id: Long, due: String, priority: String = "normal", status: String = "new", received: String = "2026-12-25T08:00:00Z", doneAt: String = "") =
        ForemanApplication(id, "№$id", status, priority, "Течь", "ул. Учебная, 1", "", received, "", due, 3, "ЖЭУ-1", null, "", "", doneAt = doneAt)

    /** Общая проверка порядка: панель ставит аварии первыми, между ними новые выше (`sortTasks` в web). */
    @Test fun emergenciesGoFirstLikeInThePanel() {
        val list = listOf(
            staff(1, "2026-12-24T10:00:00Z"),
            staff(2, "2026-12-30T10:00:00Z", StaffPriority.EMERGENCY, received = "2026-12-25T07:00:00Z"),
            staff(3, "2026-12-25T18:00:00Z", StaffPriority.URGENT),
            staff(4, "", StaffPriority.EMERGENCY_CONFIRMED, received = "2026-12-25T09:00:00Z"),
            staff(5, "2026-12-24T09:00:00Z", StaffPriority.EMERGENCY, status = "awaiting_review", received = "2026-12-24T07:00:00Z"),
            staff(6, "2026-12-28T10:00:00Z"),
            staff(7, "2026-12-24T09:00:00Z", status = "awaiting_review"),
        )
        assertEquals(listOf(4L, 2L, 5L, 1L, 3L, 6L, 7L), list.sortedWith(foremanUrgencyOrder).map { it.id })
    }

    @Test fun workerListFollowsTheSameOrder() {
        fun task(id: Long, due: String, priority: String = "normal", received: String = "2026-12-25T08:00:00Z", status: String = "new") = WorkerApplication(
            id = id, publicNumber = "№$id", topic = "Течь", priority = priority, status = status, address = "", description = "", dueAt = due, departmentName = "", departmentPhone = "",
            completionReportState = "", completionResult = "", createdAt = received, updatedAt = "")
        val list = listOf(task(1, "2026-12-24T10:00:00Z"), task(2, "2026-12-30T10:00:00Z", StaffPriority.EMERGENCY, "2026-12-25T07:00:00Z"),
            task(3, "2026-12-30T10:00:00Z", StaffPriority.EMERGENCY, "2026-12-25T09:00:00Z"), task(4, "", status = "awaiting_review"), task(5, "2026-12-26T10:00:00Z"))
        assertEquals(listOf(3L, 2L, 1L, 5L, 4L), list.sortedWith(workerUrgencyOrder).map { it.id })
    }

    /** Приёмка: аварии первыми, из них — кто дольше ждёт (`acceptOrder` в web). */
    @Test fun reviewStartsWithTheEmergencyWaitingLongest() {
        val list = listOf(
            staff(1, "2026-12-24T09:00:00Z", status = "awaiting_review", doneAt = "2026-12-24T01:00:00Z"),
            staff(2, "2026-12-30T09:00:00Z", StaffPriority.EMERGENCY, "awaiting_review", doneAt = "2026-12-25T09:00:00Z"),
            staff(3, "2026-12-30T09:00:00Z", StaffPriority.EMERGENCY, "awaiting_review", doneAt = "2026-12-25T06:00:00Z"),
        )
        assertEquals(listOf(3L, 2L, 1L), list.sortedWith(reviewOrder).map { it.id })
    }

    @Test fun wordsAreThoseOfThePanel() {
        assertEquals(listOf("Возможная авария", "Авария", "Срочно", "Срочно", null),
            listOf(StaffPriority.EMERGENCY, StaffPriority.EMERGENCY_CONFIRMED, StaffPriority.URGENT, "high", "normal").map(::urgencyWord))
    }

    @Test fun assigneesComeFromTheServiceOfTheApplication() {
        assertEquals(3L, assigneesDepartment(staff(1, ""), selected = 8))
        assertEquals(8L, assigneesDepartment(staff(1, "").copy(departmentId = null), selected = 8))
        assertNull(assigneesDepartment(staff(1, "").copy(departmentId = null), selected = null))
    }

    private fun session(capabilities: Set<String>, vararg modules: String) = StaffMobileSession(token = "t", id = 1, login = "u", displayName = "Анна",
        capabilities = capabilities, departmentIds = listOf(1), modules = modules.map { StaffModule(it, 1, emptySet()) })

    @Test fun adminStartsWithWorkersAndOthersWithTheQueue() {
        val admin = session(setOf("workers.manage"), "workers")
        assertTrue(workersAreHome(admin))
        assertTrue(workersShown(admin, opened = false, area = StaffArea.HOME))
        assertFalse("открыт «Профиль»", workersShown(admin, opened = false, area = StaffArea.MORE))
        val chief = session(setOf("queue.read", "application.read", "workers.manage"), "workers")
        assertFalse(workersAreHome(chief))
        assertFalse(workersShown(chief, opened = false, area = StaffArea.HOME))
        assertTrue(workersShown(chief, opened = true, area = StaffArea.WORK))
        assertFalse(workersAreHome(session(emptySet())))
        assertFalse(workersAreHome(null))
    }
}

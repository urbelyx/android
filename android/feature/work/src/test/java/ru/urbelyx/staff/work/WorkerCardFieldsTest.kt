package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Test
import ru.urbelyx.staff.network.WorkerApplication

/** Сохранённая копия обновляет открытую карточку и не должна стирать то, чего в ней не хранится. */
class WorkerCardFieldsTest {
    private fun task(id: Long = 41, status: String = "assigned") = WorkerApplication(
        id = id, publicNumber = "№$id", topic = "Течь", priority = "normal", status = status, address = "ул. Примерная, 1", description = "Капает",
        dueAt = "", departmentName = "ЖЭУ", departmentPhone = "", completionReportState = "none", completionResult = "", createdAt = "", updatedAt = "",
    )
    private val shown = task().copy(residentReachable = true, partner = "УК «Пример»", transferReason = "Нужна замена трубы", residentPhone = "+70000000001")

    @Test fun savedCopyKeepsWhatItDoesNotStore() {
        val card = withShown(task(status = "in_progress"), shown, active = true)
        assertEquals(task(status = "in_progress").copy(residentReachable = true, partner = "УК «Пример»", transferReason = "Нужна замена трубы"), card)
    }

    @Test fun takenAwayTaskKeepsNothing() = assertEquals(task(), withShown(task(), shown, active = false))

    @Test fun anotherTaskGetsNothing() = assertEquals(task(id = 42), withShown(task(id = 42), shown, active = true))
}

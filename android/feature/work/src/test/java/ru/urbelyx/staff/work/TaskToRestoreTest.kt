package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.urbelyx.staff.network.WorkerApplication

/** После поворота, смены темы или выгрузки приложения снова открывается та же заявка — если она ещё в списке. */
class TaskToRestoreTest {
    private fun app(id: Long) = WorkerApplication(id, "QA-$id", "Заявка", "normal", "in_progress", "Дом 1", "", "", "ЖЭУ", "", "", "", "", "")

    @Test fun reopensSavedTask() = assertEquals(7L, taskToRestore(7L, listOf(app(3), app(7)))?.id)
    @Test fun nothingSavedOpensList() = assertNull(taskToRestore(null, listOf(app(3))))
    @Test fun taskGoneFromListOpensList() = assertNull(taskToRestore(9L, listOf(app(3), app(7))))
}

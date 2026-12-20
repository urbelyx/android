package ru.urbelyx.app.tasks

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.app.model.Grant
import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.Scope
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskAddress
import ru.urbelyx.app.model.TaskStatus
import java.time.Instant

/** Кнопки и разделы по правам ролей из договора (api/rights/roles.yaml). Данные выдуманные. */
class TaskActionsTest {
    private fun me(vararg grants: Pair<String, Scope>) = Me("u-1", "o-1", "Тест", emptyList(), grants.map { Grant(it.first, it.second) })

    private val worker = me("tasks.view" to Scope.OWN, "tasks.complete" to Scope.OWN, "services.view" to Scope.SERVICE)
    private val dispatcher = me("tasks.view" to Scope.ORG, "tasks.create" to Scope.ORG, "tasks.assign" to Scope.ORG, "tasks.cancel" to Scope.ORG, "people.view" to Scope.ORG)
    private val director = me("tasks.view" to Scope.ORG, "tasks.confirm" to Scope.ORG, "tasks.cancel" to Scope.ORG, "people.view" to Scope.ORG)

    private fun task(status: TaskStatus, assignee: String? = "u-1", workType: String? = "w-1", due: String = "2026-12-20T10:00:00Z") = Task(
        "t-1", workType, "Течь", null, TaskAddress(null, "ул. Учебная, 1", null, null), null, "s-1", status, "call", assignee,
        false, null, 0, null, due, due, null, null, null, due, null,
    )

    @Test fun workerStartsAndCompletesOnlyOwn() {
        assertEquals(listOf(TaskAction.START, TaskAction.COMPLETE), TaskActions.of(worker, task(TaskStatus.ASSIGNED)))
        assertEquals(listOf(TaskAction.COMPLETE), TaskActions.of(worker, task(TaskStatus.IN_PROGRESS)))
        assertTrue(TaskActions.of(worker, task(TaskStatus.ASSIGNED, assignee = "u-2")).isEmpty())
        assertTrue(TaskActions.of(worker, task(TaskStatus.DONE)).isEmpty())
    }

    @Test fun dispatcherAssignsClassifiesCancels() {
        assertEquals(listOf(TaskAction.ASSIGN, TaskAction.CLASSIFY, TaskAction.CANCEL), TaskActions.of(dispatcher, task(TaskStatus.NEW, null, null)))
        assertTrue(TaskActions.of(dispatcher, task(TaskStatus.CLOSED)).isEmpty())
    }

    @Test fun directorConfirmsDoneButDoesNotCreateOrAssign() {
        assertEquals(listOf(TaskAction.CONFIRM), TaskActions.of(director, task(TaskStatus.DONE)))
        assertEquals(listOf(TaskAction.CANCEL), TaskActions.of(director, task(TaskStatus.NEW, null)))
    }

    @Test fun sectionsFollowRights() {
        assertEquals(listOf(Section.MY_TASKS, Section.DUTY), Sections.of(worker))
        assertEquals(listOf(Section.TASKS, Section.NOTICES, Section.PEOPLE), Sections.of(dispatcher))
    }

    @Test fun overdueOnlyWhileOpen() {
        val now = Instant.parse("2026-12-20T12:00:00Z")
        assertTrue(Format.overdue(task(TaskStatus.ASSIGNED), now))
        assertEquals(false, Format.overdue(task(TaskStatus.CLOSED), now))
        assertTrue(Format.dueSoon(task(TaskStatus.NEW, due = "2026-12-20T13:00:00Z"), now))
    }
}

class TaskFormTest {
    @Test fun needsWorkTypeTitleAndAddress() {
        assertEquals(false, TaskForm(null, "Течь", "ул. Учебная, 1").ready)
        assertEquals(false, TaskForm("w-1", " ", "ул. Учебная, 1").ready)
        assertEquals(false, TaskForm("w-1", "Течь", "  ").ready)
        assertEquals(true, TaskForm("w-1", "Течь", "ул. Учебная, 1").ready)
    }
}

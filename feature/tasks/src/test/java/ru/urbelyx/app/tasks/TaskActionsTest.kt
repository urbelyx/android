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
    private val dispatcher = me("tasks.view" to Scope.ORG, "tasks.create" to Scope.ORG, "tasks.assign" to Scope.ORG, "tasks.resolve" to Scope.ORG,
        "tasks.cancel" to Scope.ORG, "people.view" to Scope.ORG)
    private val director = me("tasks.view" to Scope.ORG, "tasks.confirm" to Scope.ORG, "tasks.cancel" to Scope.ORG, "people.view" to Scope.ORG)

    private fun task(status: TaskStatus, assignee: String? = "u-1", workType: String? = "w-1", due: String = "2026-12-20T10:00:00Z") = Task(
        id = "t-1", number = 1, version = 3, workTypeTitle = null, serviceName = null, assigneeName = null, workTypeId = workType,
        title = "Течь", description = null, address = TaskAddress(null, "ул. Учебная, 1", null, null), applicantPhone = null,
        serviceId = "s-1", status = status, sourceKind = "call", assigneeId = assignee, needsAttention = false, attentionReason = null,
        escalationLevel = 0, startedAt = null, dueAt = due, receivedAt = due, emergencyGroup = null, externalState = null,
        resultNote = null, resolution = null, cancelReason = null, returnReason = null, transferReason = null, createdAt = due, closedAt = null,
    )

    internal fun sample() = task(TaskStatus.NEW)

    @Test fun workerStartsAndCompletesOnlyOwn() {
        assertEquals(listOf(TaskAction.START, TaskAction.COMPLETE), TaskActions.of(worker, task(TaskStatus.ASSIGNED)))
        assertEquals(listOf(TaskAction.COMPLETE), TaskActions.of(worker, task(TaskStatus.IN_PROGRESS)))
        assertTrue(TaskActions.of(worker, task(TaskStatus.ASSIGNED, assignee = "u-2")).isEmpty())
        assertTrue(TaskActions.of(worker, task(TaskStatus.DONE)).isEmpty())
    }

    @Test fun workerTakesFreeTaskOnly() {
        assertEquals(listOf(TaskAction.TAKE), TaskActions.of(worker, task(TaskStatus.NEW, assignee = null)))
        assertTrue(TaskActions.of(worker, task(TaskStatus.NEW, assignee = "u-2")).isEmpty())
    }

    @Test fun dispatcherAssignsClassifiesCancels() {
        assertEquals(listOf(TaskAction.ASSIGN, TaskAction.CLASSIFY, TaskAction.RESOLVE, TaskAction.TRANSFER, TaskAction.CANCEL),
            TaskActions.of(dispatcher, task(TaskStatus.NEW, null, null)))
        // В работе закрыть без выезда уже нельзя — так в ядре.
        assertEquals(listOf(TaskAction.ASSIGN, TaskAction.TRANSFER, TaskAction.CANCEL), TaskActions.of(dispatcher, task(TaskStatus.IN_PROGRESS, "u-2")))
        assertTrue(TaskActions.of(dispatcher, task(TaskStatus.CLOSED)).isEmpty())
    }

    @Test fun photosOnlyWhileAssignedOrInWork() {
        assertTrue(TaskActions.canEditPhotos(worker, task(TaskStatus.IN_PROGRESS)))
        assertEquals(false, TaskActions.canEditPhotos(worker, task(TaskStatus.DONE)))
        assertEquals(false, TaskActions.canEditPhotos(worker, task(TaskStatus.ASSIGNED, assignee = "u-2")))
        assertEquals(1, PhotoPrep.sampleSize(3000, 2000))
        assertEquals(2, PhotoPrep.sampleSize(4000, 2000))
        assertEquals(4, PhotoPrep.sampleSize(4032, 1000))
    }

    @Test fun chiefCannotTransferToOtherService() {
        val chief = me("tasks.view" to Scope.SERVICE, "tasks.assign" to Scope.SERVICE, "tasks.resolve" to Scope.SERVICE, "tasks.cancel" to Scope.SERVICE)
        assertEquals(listOf(TaskAction.ASSIGN, TaskAction.RESOLVE, TaskAction.CANCEL), TaskActions.of(chief, task(TaskStatus.NEW, null)))
    }

    @Test fun directorConfirmsDoneButDoesNotCreateOrAssign() {
        assertEquals(listOf(TaskAction.CONFIRM, TaskAction.RETURN), TaskActions.of(director, task(TaskStatus.DONE)))
        assertEquals(listOf(TaskAction.CANCEL), TaskActions.of(director, task(TaskStatus.NEW, null)))
    }

    @Test fun longButtonLabelsGetTheirOwnRow() {
        val rows = ru.urbelyx.app.tasks.ui.secondaryRows(listOf(TaskAction.ASSIGN, TaskAction.RESOLVE, TaskAction.TRANSFER, TaskAction.CANCEL))
        assertEquals(listOf(listOf(TaskAction.RESOLVE), listOf(TaskAction.TRANSFER), listOf(TaskAction.ASSIGN, TaskAction.CANCEL)), rows)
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

class FormatTest {
    private fun event(action: String, level: Int? = null, service: String? = null) =
        ru.urbelyx.app.model.TaskEvent("2026-12-20T07:00:00Z", action, null, null, null, service, level)

    @Test fun historyInWords() {
        assertEquals("Поднята к начальнику участка", Format.event(event("escalate", level = 2)))
        assertEquals("Передана в службу Аварийная", Format.event(event("transfer", service = "Аварийная")))
        assertEquals("Возвращена на доработку", Format.event(event("return")))
        assertEquals("Решено по телефону", Format.resolution("solved_by_phone"))
    }

    @Test fun listShowsWhatAWorkerNeeds() {
        val base = TaskActionsTest().sample().copy(serviceName = "ЖЭУ-1")
        val unknown = base.copy(workTypeTitle = null, title = "прочее-77", description = "Просят перезвонить")
        assertEquals("Просят перезвонить", Format.topic(unknown))
        assertEquals("Нужно уточнить: вид работ не указан", Format.needsClarifying(unknown))
        val manual = base.copy(workTypeTitle = "Отопление", title = "Капает с потолка в подъезде")
        assertEquals("ЖЭУ-1 · Отопление", Format.serviceLine(manual))
        assertEquals(null, Format.needsClarifying(manual))
        assertEquals("ЖЭУ-1", Format.serviceLine(base.copy(workTypeTitle = "Отопление", title = "Отопление: течь")))
    }

    @Test fun photoEventsReadAsText() {
        fun ev(action: String) = ru.urbelyx.app.model.TaskEvent("2026-12-20T07:00:00Z", action, null, null, null, null, null)
        assertEquals("Добавлено фото", Format.event(ev("photo_added")))
        assertEquals("Убрано фото", Format.event(ev("tasks.photo_removed")))
        assertEquals("Изменена", Format.event(ev("something_new")))
    }

    @Test fun hintIsTitleAfterWorkType() {
        val base = TaskActionsTest().sample()
        assertEquals("течь трубы", Format.hint(base.copy(workTypeTitle = "Отопление", title = "Отопление: течь трубы")))
        assertEquals(null, Format.hint(base.copy(workTypeTitle = "Отопление", title = "Отопление")))
        assertEquals(null, Format.hint(base.copy(workTypeTitle = null, title = "Течь")))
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

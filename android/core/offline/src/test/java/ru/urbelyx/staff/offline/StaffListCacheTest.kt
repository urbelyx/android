package ru.urbelyx.staff.offline

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffDebtMark
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.StaffQueue
import ru.urbelyx.staff.offline.StaffListCache.Companion.parseQueue
import ru.urbelyx.staff.offline.StaffListCache.Companion.queueScope
import ru.urbelyx.staff.offline.StaffListCache.Companion.toJson

class StaffListCacheTest {
    private fun app(id: Long, assignee: Long?) = ForemanApplication(
        id = id, publicNumber = "A-$id", status = "new", priority = "high", topic = "Течь «в подвале»", address = "Ленина 12, кв. 41",
        description = "Синтетика", createdAt = "2026-11-19T09:00:00+05:00", updatedAt = "2026-11-19T10:00:00+05:00", dueAt = "",
        departmentId = if (id % 2 == 0L) 3 else null, departmentName = "ЖЭУ №1", assigneeUserId = assignee, assigneeName = assignee?.let { "Иванов И." }.orEmpty(),
        completionReportState = "",
    )

    @Test fun queueSurvivesRoundTripIncludingNulls() {
        val items = listOf(app(1, null), app(2, 7))
        val json = org.json.JSONArray(items.map { it.toJson() }).toString()
        assertEquals(items, parseQueue(json))
    }

    @Test fun waitingIsSeenWithoutConnection() {
        val items = listOf(app(3, 7).copy(wait = ru.urbelyx.staff.network.TaskWait("material", "2030-12-30", "насос", "Пётр")))
        assertEquals(items, parseQueue(org.json.JSONArray(items.map { it.toJson() }).toString()))
    }

    /** Список с телефона показывают и до ответа ядра: «Назначить» вместо «Указать вид работ» отдало бы неразобранную заявку. */
    @Test fun unrecognizedTaskStaysUnrecognized() {
        val items = listOf(app(5, 7).copy(needsWorkType = true), app(6, 7))
        assertEquals(items, parseQueue(org.json.JSONArray(items.map { it.toJson() }).toString()))
    }

    @Test fun stekMarkIsNotStoredInTheListCache() {
        val withMark = app(4, 7).copy(debtMark = StaffDebtMark(debtor = true, powerOff = false, text = "должник"))
        val restored = parseQueue(org.json.JSONArray(listOf(withMark.toJson())).toString()).single()
        assertNull(restored.debtMark)
    }

    @Test fun signedInPersonOpensOfflineOnlyWithTheSameSignIn() {
        val session = StaffMobileSession("secret-token", 7, "login", "Диспетчер", setOf("queue.read", "queue.all_services"), listOf(1, 2),
            listOf(StaffModule("workers", 1, setOf("workers.read")), StaffModule("archive", 1, emptySet(), title = "Архив", icon = "archive", order = 60, screen = "view")),
            serviceRights = mapOf("application.update" to setOf(1L), "application.handover" to emptySet()))
        val json = StaffListCache.sessionJson(session)
        assertEquals(session, StaffListCache.parseSession(json, "secret-token"))
        assertNull("другой вход", StaffListCache.parseSession(json, "other"))
        assertEquals("ключ входа не хранится", false, "secret-token" in json)
    }

    @Test fun hugeQueueIsStoredFromTheStartWithEmergencies() {
        val stored = StaffListCache.toStore((1L..500L).map { app(it, null) } + app(501, null).copy(priority = "emergency"))
        assertEquals(200, stored.size)
        assertEquals(501L, stored.first().id)
    }

    @Test fun savedQueueRemembersHowManyThereWere() {
        val saved = StaffListCache.parseSaved(StaffListCache.queueJson(StaffQueue((1L..258L).map { app(it, null) })))
        assertEquals(200, saved.items.size)
        assertEquals(258, saved.cutFrom)
        val small = StaffQueue(listOf(app(1, null)))
        assertEquals(small, StaffListCache.parseSaved(StaffListCache.queueJson(small)))
        val old = org.json.JSONArray(small.items.map { it.toJson() }).toString()
        assertEquals("сохранено прежней версией", small, StaffListCache.parseSaved(old))
    }

    @Test fun eachDepartmentAndFilterHasItsOwnScope() {
        assertNotEquals(queueScope(1, "active"), queueScope(1, "awaiting_review"))
        assertNotEquals(queueScope(1, "active"), queueScope(2, "active"))
    }
}

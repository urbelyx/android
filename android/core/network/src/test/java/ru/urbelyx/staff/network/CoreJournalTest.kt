package ru.urbelyx.staff.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.json.JSONObject
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT

class CoreJournalTest {
    @Test fun recordKeepsOnlySafeDetails() {
        val stub = CoreStub(mapOf("GET /journal" to (200 to """{"items":[{"id":"a","at":"2030-01-01T00:00:00Z","actorId":null,"actorName":null,"action":"tasks.escalated","objectType":"task","objectId":"t","taskNumber":41,
            "details":{"level":2,"until":"2030-01-05","phone":"+7 999 000-00-00","reason":{"x":1}}}],"nextCursor":null}""")))
        val page = StaffMobileApi(ROOT) { stub.open(it) }.journal("t", JournalFilter(section = "tasks", taskNumber = 41))
        assertEquals(JournalDetails(level = 2, until = "2030-01-05"), page.items.single().details)
        assertNull(page.items.single().actorName); assertNull(page.nextCursor)
        assertEquals(listOf("GET /journal?action=tasks&taskNumber=41&limit=50"), stub.paths())
    }

    @Test fun onlyWithTheRight() {
        fun has(right: String) = CoreSessions.modules(JSONObject(CoreStub.me(right to "org"))).any { it.id == "journal" }
        assertEquals(listOf(true, false), listOf(has("journal.view"), has("tasks.view")))
    }
}

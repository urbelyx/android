package ru.urbelyx.staff.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Переписка с жителем (договор 0.32.0) на поддельном ядре. */
class CoreResidentTalkTest {
    private val base = "/tasks/$TASK/resident-messages"

    private fun core(vararg extra: Pair<String, Pair<Int, String>>) = CoreStub(mapOf(
        "GET /tasks" to (200 to """{"items":[${CoreStub.task("in_progress", ""","source":{"kind":"messenger","externalId":null}""")}]}"""),
        "GET /tasks/$TASK" to (200 to CoreStub.task("in_progress", ""","source":{"kind":"messenger","externalId":null}""")),
    ) + extra)

    @Test
    fun messagesPhotosAndRating() {
        val core = core(
            "GET $base" to (200 to """{"number":7,"waiting":true,"items":[
                {"id":"m1","from":"staff","kind":"message","text":"Когда вы дома?","authorName":"Анна","photos":[],"createdAt":"2030-01-01T01:00:00Z"},
                {"id":"m2","from":"resident","kind":"call_request","text":null,"authorName":null,"photos":[{"id":"p1","sizeBytes":5,"width":1,"height":1}],"createdAt":"2030-01-01T02:00:00Z"}],
                "rating":{"score":2,"comment":null,"createdAt":"2030-01-01T03:00:00Z"}}"""),
            "GET $base/photos/p1?size=small" to (200 to "small"), "POST $base/read" to (204 to ""),
        )
        val api = StaffMobileApi(ROOT) { core.open(it) }
        assertTrue(api.application("c-r", 41).residentReachable)
        val talk = api.residentTalk("c-r", 41)!!
        assertTrue(talk.waiting)
        assertEquals(listOf("Анна" to false, "" to true), talk.messages.map { it.authorName to it.fromResident })
        assertTrue(talk.messages[1].callRequest)
        assertEquals("", talk.messages[1].text)
        assertEquals(listOf("p1"), talk.messages[1].photoIds)
        assertEquals(2 to "", talk.score to talk.scoreComment)
        assertEquals("small", String(api.residentPhoto("c-r", 41, "p1", small = true)))
        api.markResidentRead("c-r", 41)
        assertTrue(core.paths().contains("POST $base/read"))
    }

    @Test
    fun emptyTalkAndOlderCoreShowNothing() {
        val empty = core("GET $base" to (200 to """{"number":null,"waiting":false,"items":[],"rating":null}"""))
        assertNull(WorkerApi(ROOT, openConnection = { empty.open(it) }).residentTalk("c-r2", 41))
        val old = core()
        assertNull(WorkerApi(ROOT, openConnection = { old.open(it) }).residentTalk("c-r3", 41))
    }
}

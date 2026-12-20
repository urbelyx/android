package ru.urbelyx.app.push

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushMessageTest {
    private val core = mapOf(
        "type" to "assigned", "channel" to "assigned", "screen" to "task",
        "title" to "Новая заявка №577", "body" to "Отопление", "lockText" to "Новая заявка",
        "taskId" to "0b7c1c5e-8f3a-4f61-9a2e-2d0f3c8e9a11", "number" to "577", "sentAt" to "2026-12-20T10:00:00.000Z",
    )

    @Test fun readsWhatCoreSends() {
        val m = PushMessage.parse(core)!!
        assertEquals(PushChannel.ASSIGNED, m.channel)
        assertEquals("Новая заявка №577", m.title)
        assertEquals("Отопление", m.body)
        assertEquals("Новая заявка", m.lockText)
        assertEquals("0b7c1c5e-8f3a-4f61-9a2e-2d0f3c8e9a11", m.taskId)
        assertEquals("577", m.number)
    }

    @Test fun everyCoreKindHasItsChannel() {
        listOf("assigned", "unassigned", "returned", "review", "escalated", "emergency").forEach { kind ->
            assertEquals(kind, PushMessage.parse(core + mapOf("type" to kind, "channel" to kind))!!.channel.id)
        }
    }

    @Test fun unknownKindGoesToOther() {
        assertEquals(PushChannel.OTHER, PushMessage.parse(core + mapOf("type" to "something_new", "channel" to "x"))!!.channel)
    }

    @Test fun rejectsForeignOrBrokenMessages() {
        assertNull(PushMessage.parse(emptyMap()))
        assertNull(PushMessage.parse(core + ("type" to "Bad Type!")))
    }

    @Test fun badTaskIdIsDroppedAndTitleFallsBack() {
        val m = PushMessage.parse(core + mapOf("taskId" to "../../etc", "title" to "  "))!!
        assertNull(m.taskId)
        assertEquals("Заявка №577", m.title)
    }

    @Test fun controlCharactersAndLengthAreCleaned() {
        val m = PushMessage.parse(core + ("body" to "Отоп\nление" + "x".repeat(500)))!!
        assertEquals(200, m.body.length)
        assertEquals("Отоп ление", m.body.take(10))
    }

    @Test fun sameTaskAndKindReplaceEachOther() {
        assertEquals(PushMessage.parse(core)!!.notificationKey, PushMessage.parse(core + ("title" to "Другое"))!!.notificationKey)
    }
}

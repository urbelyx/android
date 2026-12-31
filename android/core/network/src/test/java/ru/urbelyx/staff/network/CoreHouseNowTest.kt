package ru.urbelyx.staff.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT

/** «По этому адресу» (договор house-now.yaml) и «Кто делает» (signal-works.yaml) на поддельном ядре. */
class CoreHouseNowTest {
    private val house = "77777777-7777-4777-8777-777777777777"

    @Test fun strangersTaskHasNoPersonalDetails() {
        val stub = CoreStub(mapOf("GET /houses/$house/now" to (200 to """{"complete":true,"owner":{"kind":"foreign","partnerTitle":"УК «Пример»"},
            "outages":[{"id":"o","resource":"gas","kind":"emergency","state":"active","startsAt":null,"endsAt":null,"overdue":false,"places":["подъезд 2"]}],
            "tasks":[{"id":"a","number":7,"visible":false,"title":"Течь","premise":null,"entrance":null,"serviceId":"s","serviceName":"ЖЭУ-2","status":"in_progress","assigned":true,"assigneeName":null,"away":true,"startedAt":null,"receivedAt":"2030-01-02T08:00:00Z","emergency":true,"emergencyConfirmed":false}],
            "total":3,"today":{"requests":4,"premises":2}}""")))
        val now = StaffMobileApi(ROOT) { stub.open(it) }.houseNow("t", house)
        assertEquals("УК «Пример»", now.partnerTitle); assertEquals(listOf("подъезд 2"), now.outages!!.single().places); assertEquals(3, now.total); assertEquals(HouseToday(4, 2), now.today)
        now.tasks.single().let { assertFalse(it.visible); assertNull(it.premise); assertNull(it.assigneeName); assertTrue(it.assigned && it.away && it.emergency) }
    }

    @Test fun hiddenOutagesAreNotNoOutages() {
        val stub = CoreStub(mapOf("GET /houses/$house/now" to (200 to """{"complete":false,"owner":{"kind":"own","partnerTitle":null},"outages":null,"tasks":[],"total":0,"today":null}""")))
        val now = StaffMobileApi(ROOT) { stub.open(it) }.houseNow("t", house)
        assertNull(now.outages); assertNull(now.today); assertFalse(now.complete)
    }

    @Test fun signalSaysWhoWorks() {
        val stub = CoreStub(mapOf("GET /signals?scope=mine" to (200 to """{"items":[{"id":"s","kind":"emergency","state":"open","dangers":[{"id":"d","title":"газ","places":[],"reports":[{"taskId":"a"},{"taskId":"b"}]}],
            "works":[{"taskId":"a","taskNumber":7,"serviceId":"s","serviceName":"ЖЭУ-1","status":"in_progress","assigned":true,"assignee":{"id":"p","name":"Пётр"},"away":false,"startedAt":"2030-01-02T08:00:00Z","lastActionAt":null},
            {"taskId":"b","taskNumber":8,"serviceId":"s","serviceName":"ЖЭУ-1","status":"assigned","assigned":true,"assignee":null,"away":false,"startedAt":null,"lastActionAt":null}]}]}""")))
        val signal = SignalsApi(ROOT) { stub.open(it) }.mine("t").single()
        assertEquals(listOf("a", "b"), signal.dangers.single().taskIds); assertEquals(listOf("Пётр", null), signal.works.map { it.assigneeName }); assertEquals("2030-01-02T08:00:00Z", signal.works[0].startedAt)
    }
}

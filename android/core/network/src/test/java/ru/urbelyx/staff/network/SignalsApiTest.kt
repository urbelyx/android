package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ME
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

class SignalsApiTest {
    private val id = "88888888-8888-4888-8888-888888888888"
    private val signal = """{"id":"$id","kind":"emergency","subjectId":"$TASK","taskId":"$TASK","taskNumber":41,"title":"Запах газа","addressText":null,
        "serviceId":"${CoreStub.SERVICE}","serviceName":"ЖЭУ-1","state":"open","step":0,"openedAt":"2026-12-23T05:00:00Z","nextAt":"2026-12-23T05:05:00Z","acceptedBy":null,
        "acceptedAt":null,"endedAt":null,"confirmed":false,"reports":2,"noDuty":true,"unreached":false,"handover":false,"mine":true,"canAccept":true,"canRelease":false,"canConfirm":true,
        "recipients":[{"personId":"$ME","name":"Иван","reason":"chief","step":0,"notifiedAt":"2026-12-23T05:00:00+00:00","sentAt":null}]}"""

    @Test
    fun readsSignalAndHidesUnknownAddress() {
        val stub = CoreStub(mapOf("GET /signals?scope=mine" to (200 to """{"items":[$signal]}""")))
        val read = SignalsApi(ROOT) { stub.open(it) }.mine("s-1").single()
        assertEquals(41L, read.taskNumber)
        assertEquals("", read.address)
        assertEquals("", read.acceptedByName)
        assertTrue(read.canAccept && read.canConfirm && read.noDuty)
        assertFalse(read.canRelease)
        assertEquals("signal:$id:1798002000000", read.alertKey(ME))
        assertNull(read.alertKey("someone"))
    }

    @Test
    fun acceptGoesWithTheKeyOfThePress() {
        val stub = CoreStub(mapOf("POST /signals/$id/accept" to (200 to signal.replace("\"state\":\"open\"", "\"state\":\"accepted\"").replace("\"acceptedBy\":null", "\"acceptedBy\":{\"id\":\"$ME\",\"name\":\"Иван\"}"))))
        val accepted = SignalsApi(ROOT) { stub.open(it) }.act("s-2", id, SignalAction.ACCEPT, "press-1")
        assertEquals("Иван", accepted.acceptedByName)
        assertNull(accepted.alertKey(ME))
        assertEquals("press-1", stub.calls.single().getRequestProperty("Idempotency-Key"))
    }

    @Test
    fun emergencyEndsWithTheDangerThePersonSaw() {
        val seen = signal.replace("\"reports\":2", "\"reports\":2,\"dangerAt\":\"2026-12-23T05:00:00Z\",\"dangers\":[{\"id\":\"d1\",\"kind\":\"gas\",\"title\":\"газ\",\"places\":[\"подъезд 2\"]},{\"id\":\"d2\",\"kind\":\"new_kind\",\"title\":\"новый вид\",\"places\":[]}]")
        val stub = CoreStub(mapOf("GET /signals?scope=mine" to (200 to """{"items":[$seen]}"""), "POST /signals/$id/resolve" to (200 to seen), "POST /signals/$id/dismiss" to (200 to signal)))
        val api = SignalsApi(ROOT) { stub.open(it) }
        val read = api.mine("s-5").single()
        assertEquals(listOf("газ (подъезд 2)", "новый вид"), read.dangers.map { it.text })
        api.act("s-5", id, SignalAction.RESOLVE, "press-2", read.dangerAt, SignalVerdict(listOf("d1"), "Перекрыли кран"))
        assertEquals("2026-12-23T05:00:00Z", JSONObject(stub.calls.last().text()).getString("dangerAt"))
        assertEquals("""["d1"]""", JSONObject(stub.calls.last().text()).getJSONArray("dangers").toString())
        assertEquals("Перекрыли кран", JSONObject(stub.calls.last().text()).getString("basis"))
        api.act("s-5", id, SignalAction.DISMISS, "press-3", "")
        assertTrue(JSONObject(stub.calls.last().text()).isNull("dangerAt") && JSONObject(stub.calls.last().text()).has("dangerAt"))
        assertFalse(JSONObject(stub.calls.last().text()).has("dangers"))
    }

    @Test
    fun olderCoreHasNoSignalsButOtherFailuresAreNotHidden() {
        assertTrue(SignalsApi(ROOT) { CoreStub(emptyMap()).open(it) }.mine("s-3").isEmpty())
        val broken = CoreStub(mapOf("GET /signals" to (500 to "{}")))
        assertThrows(WorkerApiException::class.java) { SignalsApi(ROOT) { broken.open(it) }.mine("s-4") }
    }

    @Test
    fun digestIsReadAndOfferedOnlyToThoseWhoSeeTheWholeOrganisation() {
        val row = """{"taskId":"$TASK","number":41,"title":"Течь","serviceName":"ЖЭУ-1","since":"2026-12-20T05:00:00Z","waitingMinutes":4320,"responsible":[{"id":"$ME","name":"Иван"}]}"""
        val stub = CoreStub(mapOf("GET /signals/digest" to (200 to """{"at":"2026-12-23T05:00:00Z","overdueTotal":0,"overdue":[],"reviewsTotal":120,"reviews":[$row],"unansweredTotal":0,"unanswered":[]}""")))
        val digest = SignalsApi(ROOT) { stub.open(it) }.digest("s-5")
        assertEquals(120, digest.reviews.total)
        assertEquals(listOf("Иван"), digest.reviews.items.single().responsible)
        assertTrue("signals.digest" in CoreSessions.capabilities(JSONObject(CoreStub.me("tasks.view" to "org"))))
        assertFalse("signals.digest" in CoreSessions.capabilities(JSONObject(CoreStub.me("tasks.view" to "service"))))
    }
}

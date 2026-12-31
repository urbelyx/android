package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.SERVICE
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Передача между службами (договор 0.41.0) на поддельном ядре. */
class CoreHandoversTest {
    private val other = "55555555-5555-4555-8555-555555555555"

    private fun handover(id: String, state: String = "waiting", cause: String = "null", extra: String = "") = """{"id":"$id","state":"$state","cause":$cause,
        "fromServiceId":"$SERVICE","fromServiceName":"ЖЭУ-1","toServiceId":"$other","toServiceName":"Аварийная","reason":"Стояк в подвале",
        "requestedBy":"p","requestedByName":"Анна","requestedAt":"2030-01-01T01:00:00Z","respondBy":"2030-01-01T01:30:00Z","answerReason":null,
        "canAnswer":true,"canWithdraw":false,"canSettle":false$extra,
        "task":{"id":"$TASK","number":41,"version":3,"title":"Течь: стояк","description":null,"address":{"text":"ул. Учебная, 1","premise":"5"},"status":"new","dueAt":"2030-01-02T01:00:00Z","emergency":true}}"""

    private fun core(vararg extra: Pair<String, Pair<Int, String>>) = CoreStub(mapOf(
        "GET /tasks" to (200 to """{"items":[${CoreStub.task("new")}]}"""),
        "GET /tasks/$TASK" to (200 to CoreStub.task("new", ""","handover":{"id":"h1","state":"dispute","toServiceId":"$other","toServiceName":"Аварийная","respondBy":null}""")),
    ) + extra)

    @Test
    fun listIsReadToTheEnd() {
        val core = core(
            "GET /handovers?open=true&limit=200" to (200 to """{"items":[${handover("h1")}],"nextCursor":"n","counts":{}}"""),
            "GET /handovers?open=true&limit=200&cursor=n" to (200 to """{"items":[${handover("h2", "dispute", "\"declined\"")}],"nextCursor":null,"counts":{}}"""),
        )
        val list = StaffMobileApi(ROOT) { core.open(it) }.openHandovers("h-l")
        assertEquals(listOf("h1", "h2"), list.map { it.id })
        val first = list.first()
        assertEquals("ул. Учебная, 1, кв. 5", first.address)
        assertEquals(listOf("ЖЭУ-1", "Аварийная", "Стояк в подвале", "Анна"), listOf(first.fromServiceName, first.toServiceName, first.reason, first.requestedByName))
        assertTrue(first.emergency && first.forMe && !first.dispute)
        assertEquals("" to "", first.description to first.answerReason)
        assertTrue(list[1].dispute)
        assertEquals("declined", list[1].cause)
    }

    /** Из очереди телефона уходит версия, которую человек видел, а не нынешняя: чужое изменение молча не перезаписать. */
    @Test
    fun queuedTaskCommandsCarryTheSeenVersion() {
        val core = core("POST /tasks/$TASK/handovers" to (201 to handover("h1")), "POST /tasks/$TASK/wait" to (200 to CoreStub.task("new")),
            "DELETE /tasks/$TASK/wait?expectedVersion=2" to (200 to CoreStub.task("new")), "POST /tasks" to (201 to CoreStub.task("new")))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        api.command("h-q", "POST", "/tasks/41/handovers", JSONObject("""{"serviceId":"$other","reason":"Стояк в подвале","expectedVersion":2}"""), "k1")
        assertEquals(2, JSONObject(core.calls.last().text()).getInt("expectedVersion"))
        api.command("h-q", "POST", "/tasks/41/wait", JSONObject("""{"reason":"material","until":"2030-01-05","expectedVersion":2}"""), "k2")
        assertEquals(listOf("material", 2), JSONObject(core.calls.last().text()).let { listOf(it.getString("reason"), it.getInt("expectedVersion")) })
        api.command("h-q", "DELETE", "/tasks/41/wait", JSONObject("""{"expectedVersion":2}"""), "k3")
        assertEquals("k3", core.calls.last().getRequestProperty("Idempotency-Key"))
        val request = """{"title":"Течь","description":"Капает"}"""
        api.command("h-q", "POST", NEW_TASK_PATH, JSONObject(SavedNewTask(request, "{}", sent = true).encode()), "k4")
        assertEquals("черновик ядру не уходит", request, core.calls.last().text())
    }

    @Test
    fun oldCoreHasNoHandovers() {
        val api = StaffMobileApi(ROOT) { core().open(it) }
        assertEquals(emptyList<StaffHandover>(), api.openHandovers("h-o"))
        assertNull(api.handoverOf("h-o", 41))
    }

    @Test
    fun actionsCarryReasonVersionAndKey() {
        val core = core(
            "POST /tasks/$TASK/handovers" to (201 to handover("h1")),
            "POST /handovers/h1/accept" to (200 to handover("h1", "accepted")),
            "POST /handovers/h1/withdraw" to (200 to handover("h1", "withdrawn")),
            "POST /handovers/h1/decline" to (200 to handover("h1", "dispute", "\"declined\"")),
            "POST /handovers/h1/settle" to (200 to handover("h1", "settled", "\"declined\"")),
            "GET /handovers/services" to (200 to """{"items":[{"id":"$other","title":"Аварийная"}]}"""),
        )
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val opened = api.application("h-a", 41).handover!!
        assertTrue(opened.dispute)
        assertEquals("", opened.respondBy)
        assertEquals(listOf(HandoverService(other, "Аварийная")), api.handoverServices("h-a"))
        api.requestHandover("h-a", 41, other, "Стояк в подвале", "key-1")
        val asked = core.calls.last()
        val body = JSONObject(asked.text())
        assertEquals(listOf(other, "Стояк в подвале", 3), listOf(body.getString("serviceId"), body.getString("reason"), body.getInt("expectedVersion")))
        assertEquals("key-1", asked.getRequestProperty("Idempotency-Key"))
        assertEquals("accepted", api.acceptHandover("h-a", "h1", "k").state)
        assertEquals("withdrawn", api.withdrawHandover("h-a", "h1", "k").state)
        assertTrue(api.declineHandover("h-a", "h1", "Не наш дом", "k").dispute)
        assertEquals("Не наш дом", JSONObject(core.calls.last().text()).getString("reason"))
        api.settleHandover("h-a", "h1", other, "Так решено", "k")
        assertEquals(other, JSONObject(core.calls.last().text()).getString("serviceId"))
    }

    @Test
    fun onlyChiefAsksDispatcherSettles() {
        fun can(scope: String) = CoreSessions.capabilities(JSONObject(CoreStub.me("tasks.view" to scope, "tasks.handover" to scope)))
        assertTrue("application.handover" in can("service"))
        assertFalse("application.handover" in can("org"))
    }

    /** Карточку открыли до обрыва связи: просьба уходит с версией, которую человек видел, а не с последней известной. */
    @Test
    fun requestCarriesTheVersionThePersonSaw() {
        val core = core("POST /tasks/$TASK/handovers" to (201 to handover("h1")))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val opened = api.application("h-v", 41)
        api.requestHandover("h-v", opened.id, other, "Стояк в подвале", "key-v", seenVersion = 2)
        assertEquals(2, JSONObject(core.calls.last { it.requestMethod == "POST" }.text()).getInt("expectedVersion"))
    }

    @Test
    fun ownWorkKeepsWhatTheReportNeeds() {
        val opened = StaffMobileApi(ROOT) { core().open(it) }.application("h-w", 41)
        val own = opened.toOwnWork()
        assertEquals(opened.seenContent, own.seenContent)
        assertTrue(own.seenContent.contains(TASK))
        assertEquals(opened.status to opened.address, own.status to own.address)
    }

    @Test
    fun onlySignInRefusalsKeepTheQueue() {
        listOf("password_change_required", "device_approval_required", "second_factor_required").forEach { assertTrue(it, WorkerApiException(403, "", code = it).signInClosed) }
        assertFalse(WorkerApiException(403, "", code = "forbidden").signInClosed)
        assertFalse(WorkerApiException(409, "", code = "second_factor_required").signInClosed)
    }
}

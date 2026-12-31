package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.PERSON
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.SERVICE
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Срок отсутствия (`PATCH /absences`) и вид работ нераспознанной заявки (`/classify`) на поддельном ядре. */
class CoreScheduleTest {
    private val absence = "88888888-8888-4888-8888-888888888888"
    private val type = "66666666-6666-4666-8666-666666666666"
    private val other = "55555555-5555-4555-8555-555555555555"
    private val id = CoreIds.number(PERSON)

    private fun api(core: CoreStub) = StaffMobileApi(ROOT) { core.open(it) }
    private fun card(grants: List<Pair<String, String>>, vararg routes: Pair<String, Pair<Int, String>>) = CoreStub(mapOf(
        "GET /me" to (200 to CoreStub.me(*grants.toTypedArray())),
        "GET /people/$PERSON" to (200 to """{"id":"$PERSON","name":"Пётр","memberships":[{"serviceId":"$SERVICE"}],"active":true,"hasLogin":true}"""),
        *routes,
    ))

    /** Мастер ведёт график, хотя сотрудниками не управляет. */
    @Test
    fun masterLeadsTheScheduleOfHisService() {
        val me = JSONObject(CoreStub.me("duty.manage" to "service"))
        assertTrue("workers.schedule" in CoreSessions.capabilities(me))
        assertFalse("workers.manage" in CoreSessions.capabilities(me))
        assertEquals(setOf(CoreIds.number(SERVICE)), CoreSessions.serviceRights(me)["workers.schedule"])
    }

    @Test
    fun cardShowsAbsencesInOrderAndKeepsTheEndAsIs() {
        val core = card(listOf("duty.manage" to "service"), "GET /absences" to (200 to """{"items":[
            {"id":"b","personId":"$PERSON","personName":"Пётр","kind":"vacation","startsAt":"2030-02-01T00:00:00+05:00","endsAt":"2030-02-10T00:00:00+05:00"},
            {"id":"$absence","personId":"$PERSON","personName":"Пётр","kind":"sick","note":"По звонку","startsAt":"2030-01-01T19:00:00Z","endsAt":"2030-01-04T19:00:00.000Z"}]}"""))
        assertEquals(listOf(WorkerAbsence(absence, "sick", "2030-01-01T19:00:00Z", "2030-01-04T19:00:00.000Z", "По звонку"),
            WorkerAbsence("b", "vacation", "2030-02-01T00:00:00+05:00", "2030-02-10T00:00:00+05:00")), api(core).worker("s-1", id).absences)
        assertTrue(core.paths().first { it.startsWith("GET /absences") }.contains("personId=$PERSON"))
    }

    /** Не ответило — «неизвестно», а не «отсутствий нет»; без права вести график не спрашиваем. */
    @Test
    fun unknownIsNotEmpty() {
        assertNull(api(card(listOf("duty.manage" to "service"), "GET /absences" to (503 to "{}"))).worker("s-2", id).absences)
        val viewer = card(listOf("people.view" to "service"))
        assertEquals(emptyList<WorkerAbsence>(), api(viewer).worker("s-3", id).absences)
        assertTrue(viewer.paths().none { it.startsWith("GET /absences") })
    }

    private val move get() = JSONObject().put("absenceId", absence).put("expectedEndsAt", "2030-01-04T19:00:00.000Z").put("to", "2030-01-08")

    @Test
    fun newEndIsTheNextDayAndTheSeenEndIsSent() {
        val core = card(emptyList(), "PATCH /absences/$absence" to (200 to "{}"), "DELETE /absences/$absence" to (204 to ""))
        api(core).command("s-4", "POST", "/workers/$id/absenceend", move, "k1")
        val body = JSONObject(core.calls.last().text())
        assertTrue(body.getString("endsAt").startsWith("2030-01-09T00:00:00"))
        assertEquals("2030-01-04T19:00:00.000Z", body.getString("expectedEndsAt"))
        api(core).command("s-4", "POST", "/workers/$id/absenceremove", JSONObject().put("absenceId", absence), "k2")
        assertEquals("DELETE /absences/$absence", core.paths().last())
    }

    /** Очередь без связи назвала бы 409 изменением заявки: отказ о сроке приходит своим кодом. Убранную отметку убирать не ошибка. */
    @Test
    fun refusalsSpeakAboutTheAbsence() {
        val stale = card(emptyList(), "PATCH /absences/$absence" to (409 to """{"code":"stale_version","message":"Обновите календарь"}"""))
        try { api(stale).command("s-5", "POST", "/workers/$id/absenceend", move, "k"); fail() }
        catch (refusal: WorkerApiException) { assertEquals(422, refusal.status); assertTrue(refusal.message.startsWith("Срок уже изменили")) }
        val gone = card(emptyList())
        try { api(gone).command("s-6", "POST", "/workers/$id/absenceend", move, "k"); fail() }
        catch (refusal: WorkerApiException) { assertEquals("Эту отметку уже убрали.", refusal.message) }
        api(gone).command("s-6", "POST", "/workers/$id/absenceremove", JSONObject().put("absenceId", absence), "k")
    }

    @Test
    fun onlyTaskInTheQueueWithoutWorkTypeNeedsOne() {
        fun needs(status: String, extra: String = "") = CoreTasks.toForeman(JSONObject(CoreStub.task(status, extra))).needsWorkType
        assertTrue(needs("new", ""","workTypeId":null"""))
        assertFalse(needs("new", ""","workTypeId":"$type""""))
        assertFalse(needs("assigned", ""","workTypeId":null"""))
        assertFalse(needs("new", ""","workTypeId":null,"outage":{"id":"o","link":"check"}"""))
    }

    @Test
    fun dispatcherChoosesAnyServiceAndOthersKeepTheirs() {
        val types = "GET /work-types" to (200 to """{"items":[{"id":"$type","title":"Свет","serviceId":"$other","notification":false,"overHouse":true},{"id":"n","title":"Плановое","notification":true}]}""")
        val services = "GET /services" to (200 to """{"items":[{"id":"$SERVICE","title":"ЖЭУ-1","isDefault":false},{"id":"$other","title":"Общая","isDefault":true}]}""")
        val dispatcher = api(CoreStub(mapOf("GET /me" to (200 to CoreStub.me("tasks.assign" to "org")), types, services))).classifyOptions("s-7")
        assertTrue(dispatcher.everywhere)
        assertEquals(listOf(HandoverService(SERVICE, "ЖЭУ-1")), dispatcher.own)
        assertEquals(listOf(WorkTypeChoice(type, "Свет", other, overHouse = true)), dispatcher.workTypes)
        val master = CoreStub(mapOf("GET /me" to (200 to CoreStub.me("tasks.assign" to "service")), types, services))
        assertEquals(NewTaskOptions(dispatcher.workTypes, listOf(HandoverService(SERVICE, "ЖЭУ-1")), everywhere = false), api(master).classifyOptions("s-8"))
        assertTrue(master.paths().none { it == "GET /services" })
    }

    @Test
    fun classifyCarriesSeenVersionAndKey() {
        val core = CoreStub(mapOf("GET /tasks" to (200 to """{"items":[${CoreStub.task("new")}]}"""), "GET /tasks/$TASK" to (200 to CoreStub.task("new")),
            "POST /tasks/$TASK/classify" to (200 to CoreStub.task("new", ""","workTypeId":"$type""""))))
        assertFalse(api(core).classifyTask("s-9", 41, type, null, "key-1", 7).needsWorkType)
        val sent = core.calls.last()
        assertEquals("key-1", sent.getRequestProperty("Idempotency-Key"))
        JSONObject(sent.text()).let { assertEquals(7, it.getInt("expectedVersion")); assertEquals(type, it.getString("workTypeId")); assertFalse(it.has("serviceId")) }
        api(core).classifyTask("s-9", 41, type, SERVICE, "key-2", 7)
        assertEquals(SERVICE, JSONObject(core.calls.last().text()).getString("serviceId"))
    }
}

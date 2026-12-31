package ru.urbelyx.staff.network

import java.time.Instant
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ME
import ru.urbelyx.staff.network.CoreStub.Companion.PERSON
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.SERVICE

class CoreAwayTest {
    private val other = "55555555-5555-4555-8555-555555555555"
    private val now = Instant.parse("2030-01-02T07:00:00Z")
    // Свои номера: приложение помнит, какой номер у какой заявки, и общий с другими проверками 41 сбил бы их.
    private fun task(number: Int, service: String = SERVICE, extra: String = "") =
        """{"id":"11111111-1111-4111-8111-${number.toString().padStart(12, '0')}","number":$number,"version":3,"title":"Течь","serviceId":"$service","assigneeId":"$PERSON","status":"assigned","dueAt":"2030-01-01T10:00:00Z"$extra}"""

    private fun stub(token: String, scope: String = "service", available: String = "offline", workload: Pair<Int, String>? = null) = CoreStub(mapOf(
        "GET /me" to (200 to CoreStub.me("tasks.assign" to scope, "tasks.view" to "org")),
        "GET /people" to (200 to """{"items":[{"id":"$PERSON","name":"Пётр","active":true,"availability":"$available","specialties":["plumber"]},{"id":"$ME","name":"Иван","active":true,"availability":"available","specialties":["plumber","x"]}]}"""),
        "GET /absences" to (200 to """{"items":[]}"""),
        "GET /tasks" to (200 to """{"items":[${task(9141)},${task(9142, other)},${task(9143, extra = ""","quiet":true""")}],"total":3,"nextCursor":null}"""),
        "GET /people/specialties" to (200 to """{"items":[{"code":"plumber","title":"Сантехник"}]}"""),
        "GET /tasks/workload" to (workload ?: (200 to """{"items":[{"personId":"$ME","name":"Иван","onDuty":true,"open":2,"waiting":1,"absent":false},{"personId":"$PERSON","name":"Пётр","open":3,"absent":false},{"personId":"$other","name":"Анна","open":0,"absent":true}]}""")),
    )).also { CoreSessions.forget(token) }

    @Test fun onlyTasksThePersonMayGive() {
        val stub = stub("a1")
        val held = StaffMobileApi(ROOT) { stub.open(it) }.awayHeld("a1").single()
        // Чужая служба и «тихая» заявка из прошлого не показаны.
        assertEquals(listOf(9141L), held.tasks.map { it.id }); assertEquals("offline", held.person.reason); assertNull(held.person.until)
        val org = stub("a2", scope = "org")
        assertEquals(listOf(9141L, 9142L), StaffMobileApi(ROOT) { org.open(it) }.awayHeld("a2").single().tasks.map { it.id })
    }

    @Test fun nobodyIsAwaySoTasksAreNotAsked() {
        val stub = stub("a3", available = "available")
        assertTrue(StaffMobileApi(ROOT) { stub.open(it) }.awayHeld("a3").isEmpty())
        assertFalse(stub.paths().any { it.startsWith("GET /tasks") })
    }

    @Test fun reasonFollowsTheCoreRule() {
        fun person(id: String, active: Boolean, availability: String = "available") = JSONObject().put("id", id).put("name", id).put("active", active).put("availability", availability)
        fun absence(id: String, kind: String, from: String, to: String) = JSONObject().put("personId", id).put("personName", id).put("kind", kind).put("startsAt", from).put("endsAt", to)
        val away = CoreAway.away(
            listOf(person("off", false), person("sick", true, "offline"), person("later", true), person("over", true), person("here", true)),
            listOf(absence("off", "vacation", "2030-01-01T00:00:00Z", "2030-01-20T00:00:00Z"), absence("sick", "sick", "2030-01-01T00:00:00Z", "2030-01-20T00:00:00+05:00"),
                absence("sick", "day_off", "2030-01-02T00:00:00Z", "2030-01-03T00:00:00Z"), absence("later", "vacation", "2030-01-03T00:00:00Z", "2030-01-20T00:00:00Z"),
                absence("over", "vacation", "2030-01-01T00:00:00Z", "2030-01-02T07:00:00Z")), now)
        assertEquals(mapOf("off" to "disabled", "sick" to "sick"), away.mapValues { it.value.reason })
        assertEquals("2030-01-20T00:00:00+05:00", away.getValue("sick").until)
    }

    @Test fun takersAreThoseWhoCanWork() {
        val stub = stub("a4")
        val handout = StaffMobileApi(ROOT) { stub.open(it) }.handout("a4", PERSON)
        assertEquals("Пётр", handout.personName); assertEquals(listOf(9141L), handout.tasks.map { it.id })
        val taker = handout.takers.values.single()!!.single()
        assertEquals("Иван", taker.name); assertEquals(listOf("Сантехник"), taker.skills); assertEquals(2 to 1, taker.open to taker.waiting); assertTrue(taker.onDuty)
        assertTrue(stub.paths().any { "assigneeId=$PERSON" in it && "status=in_progress" in it })
    }

    @Test fun silentServiceDoesNotHideTheTasks() {
        val stub = stub("a5", scope = "org", workload = 403 to """{"code":"forbidden","message":"Нет права"}""")
        val handout = StaffMobileApi(ROOT) { stub.open(it) }.handout("a5", PERSON)
        assertEquals(2, handout.tasks.size); assertTrue(handout.takers.size == 2 && handout.takers.values.all { it == null })
    }

    @Test fun sectionNeedsAllThreeRights() {
        fun has(vararg rights: String) = CoreSessions.modules(JSONObject(CoreStub.me(*rights.map { it to "service" }.toTypedArray()))).any { it.id == "away" && it.isPanel }
        assertTrue(has("tasks.assign", "people.view", "services.view"))
        assertFalse(has("people.view", "services.view")); assertFalse(has("tasks.assign", "services.view"))
    }
}

package ru.urbelyx.staff.network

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

class CoreStandInsTest {
    private val other = "55555555-5555-4555-8555-555555555555"
    private val row = """{"id":"r","serviceId":"$SERVICE","personId":"$PERSON","personName":"Пётр","kind":"deputy","toDeputy":false,"state":"active","startsAt":"2030-01-01T00:00:00Z","endsAt":null,"reason":"Приказ","createdAt":"2030-01-01T00:00:00Z","endedAt":null}"""

    private fun stub(token: String, vararg grants: Pair<String, String>) = CoreStub(mapOf(
        "GET /me" to (200 to CoreStub.me(*grants)),
        "GET /services" to (200 to """{"items":[{"id":"$SERVICE","title":"ЖЭУ-1"},{"id":"$other","title":"ЖЭУ-2"}]}"""),
        "GET /services/$SERVICE/responsible" to (200 to """{"chiefs":[{"personId":"$ME","personName":"Иван","available":false,"reason":"sick"}],"deputies":[{"personId":"$PERSON","personName":"Пётр","available":true,"reason":null,"automatic":true}],"acceptors":[]}"""),
        "GET /services/$SERVICE/stand-ins" to (200 to """{"items":[$row]}"""),
        "GET /services/$SERVICE/deputy-order" to (200 to """{"items":[{"personId":"$PERSON","personName":"Пётр"}]}"""),
        "GET /people" to (200 to """{"items":[{"id":"$ME","name":"Иван","active":true,"memberships":[{"serviceId":"$SERVICE","position":"chief"}]},{"id":"$PERSON","name":"Пётр","active":true,"memberships":[{"serviceId":"$SERVICE","position":"master"}]}]}"""),
        "POST /services/$SERVICE/stand-ins" to (201 to row),
        "PUT /services/$SERVICE/deputy-order" to (200 to """{"items":[]}"""),
        "GET /delegations" to (200 to """{"items":[$row,${row.replace("deputy\",\"to", "outage_confirm\",\"to").replace("\"serviceId\":\"$SERVICE\"", "\"serviceId\":null")}]}"""),
        "POST /delegations" to (201 to row),
    )).also { CoreSessions.forget(token) }

    @Test fun oneSilentServiceDoesNotHideTheOthers() {
        val stub = stub("s1", "services.view" to "org", "standins.manage" to "org")
        val list = StaffMobileApi(ROOT) { stub.open(it) }.serviceDuties("s1")
        assertEquals(listOf("ЖЭУ-1", "ЖЭУ-2"), list.map { it.title })
        assertEquals("sick", list[0].now!!.chiefs.single().reason); assertTrue(list[0].now!!.deputies.single().automatic)
        assertNull(list[1].now)
        assertTrue(list.all { it.power == StandInPower.FULL })
    }

    @Test fun chiefManagesOnlyTheServiceTheCoreNamed() {
        val me = JSONObject(CoreStub.me("services.view" to "service", "standins.manage" to "service"))
        assertEquals(StandInPower.TEMPORARY, CoreStandIns.power(me, SERVICE)); assertEquals(StandInPower.LOOK, CoreStandIns.power(me, other))
    }

    @Test fun peopleAreAskedOnlyToChoose() {
        val looking = stub("s2", "services.view" to "service")
        assertTrue(StaffMobileApi(ROOT) { looking.open(it) }.serviceStandIns("s2", SERVICE).people.isEmpty())
        assertFalse(looking.paths().any { it.startsWith("GET /people") })
        val stub = stub("s3", "standins.manage" to "org")
        val card = StaffMobileApi(ROOT) { stub.open(it) }.serviceStandIns("s3", SERVICE)
        assertEquals(listOf(true, false), card.people.map { it.me }); assertEquals("master", card.people[1].positions[SERVICE])
        assertNull(card.rows.single().endsAt)
    }

    @Test fun bodiesFollowTheContract() {
        val stub = stub("s4", "standins.manage" to "org")
        val api = StaffMobileApi(ROOT) { stub.open(it) }
        api.createStandIn("s4", SERVICE, StandInFields(PERSON, "deputy", null, "2030-01-10T19:00:00Z", " Приказ "))
        JSONObject(stub.calls.last().text()).let { assertEquals(setOf("personId", "kind", "reason", "endsAt"), it.keys().asSequence().toSet()); assertEquals("Приказ", it.getString("reason")) }
        api.setDeputyOrder("s4", SERVICE, listOf(PERSON), "Приказ")
        assertEquals(PERSON, JSONObject(stub.calls.last().text()).getJSONArray("personIds").getString(0))
        api.giveOutagePower("s4", StandInFields(PERSON, "outage_confirm", null, null, "Приказ"), null, toDeputy = true)
        // На всю организацию заместителю не передаётся: ядро ответило бы отказом.
        JSONObject(stub.calls.last().text()).let { assertTrue(it.isNull("serviceId") && it.has("serviceId")); assertFalse(it.getBoolean("toDeputy")) }
    }

    @Test fun powersAreOnlyAboutOutages() {
        val stub = stub("s5", "standins.manage" to "org")
        assertEquals(listOf("outage_confirm"), StaffMobileApi(ROOT) { stub.open(it) }.outagePowers("s5").map { it.kind })
    }

    @Test fun sectionIsForThoseWhoSeeServicesButNotForWorkers() {
        fun section(vararg grants: Pair<String, String>) = CoreSessions.modules(JSONObject(CoreStub.me(*grants))).firstOrNull { it.id == "standins" }?.capabilities
        assertNull(section("services.view" to "service", "tasks.view" to "own"))
        assertEquals(setOf("standins.read"), section("services.view" to "service", "tasks.view" to "service", "standins.manage" to "service"))
        assertEquals(setOf("standins.read", "standins.all"), section("services.view" to "org", "standins.manage" to "org"))
    }
}

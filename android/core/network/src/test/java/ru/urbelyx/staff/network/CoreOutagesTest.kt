package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assert.assertThrows
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.SERVICE
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Реестр отключений (договор outages.yaml) на поддельном ядре. */
class CoreOutagesTest {
    private val id = "77777777-7777-4777-8777-777777777777"
    private val house = "88888888-8888-4888-8888-888888888888"
    private fun row(version: Int = 3) = """{"id":"$id","version":$version,"resource":"cold_water","kind":"emergency","state":"confirmed","reason":"Порыв","source":{"kind":"dispatcher","note":null},
        "serviceId":"$SERVICE","serviceName":"ЖЭУ-1","plannedStartAt":null,"actualStartAt":"2030-01-02T05:00:00Z","plannedEndAt":null,"actualEndAt":null,"active":true,"overdue":false,
        "places":[{"id":"p","houseId":"$house","addressText":"ул. Учебная, 15","part":"entrance","name":"2","confirmed":true,"restoredAt":null}],
        "reports":{"check":2,"linked":1},"cancelReason":null,"can":{"edit":false,"supplement":true,"confirm":false,"terms":true,"restore":true,"cancel":false}}"""

    private fun api(route: String, body: String, status: Int = 200): Pair<StaffMobileApi, CoreStub> {
        val stub = CoreStub(mapOf(route to (status to body)))
        return StaffMobileApi(ROOT) { stub.open(it) } to stub
    }
    private fun CoreStub.sent() = JSONObject(calls.single().text())
    private val seen = CoreOutages.outage(JSONObject(row()))

    @Test fun sectionFollowsTheRights() {
        fun rights(vararg grants: Pair<String, String>) = CoreSessions.modules(JSONObject(CoreStub.me(*grants))).firstOrNull { it.id == "outages" }?.capabilities
        assertEquals(setOf("outages.read"), rights("outages.view" to "org"))
        assertEquals(setOf("outages.read", "outages.register", "outages.notices", "outages.link", "outages.repair"),
            rights("outages.view" to "org", "outages.register" to "org", "tasks.view" to "org", "tasks.resolve" to "org", "tasks.assign" to "org"))
        assertEquals(null, rights("tasks.view" to "org"))
    }

    @Test fun pageIsRead() {
        val (api, stub) = api("GET /outages", """{"items":[${row()}],"nextCursor":"далее","counts":{"active":4,"pending":1,"planned":0,"overdue":0}}""")
        val page = api.outages("t", OutageView.ACTIVE)
        val o = page.items.single()
        assertEquals(listOf(4, 1, 0), listOf(page.active, page.pending, page.planned)); assertEquals("далее", page.nextCursor)
        assertEquals(null, o.plannedEndAt); assertEquals("2", o.places.single().name)
        assertTrue(o.can.restore); assertFalse(o.can.confirm)
        assertEquals(listOf("GET /outages?view=active&limit=50"), stub.paths())
    }

    @Test fun kindDecidesWhichStartIsSent() {
        val fields = OutageFields("gas", "planned", " Ремонт ", "supplier", " ", null, "2030-01-02T05:00:00Z", null, listOf(PlaceInput(house), PlaceInput(house, listOf("1"), emptyList())), "n1")
        val (api, stub) = api("POST /outages", row(1), 201)
        api.createOutage("t", fields)
        val sent = stub.sent()
        assertEquals("2030-01-02T05:00:00Z", sent.getString("plannedStartAt"))
        assertTrue(sent.isNull("actualStartAt") && sent.isNull("plannedEndAt") && sent.getJSONObject("source").isNull("note"))
        assertEquals("Ремонт", sent.getString("reason")); assertEquals("n1", sent.getString("noticeId")); assertFalse(sent.has("serviceId"))
        assertEquals(setOf("houseId"), sent.getJSONArray("places").getJSONObject(0).keys().asSequence().toSet())
        assertEquals("""["1"]""", sent.getJSONArray("places").getJSONObject(1).getJSONArray("entrances").toString())
    }

    @Test fun termsSendOnlyWhatWasChanged() {
        val (api, stub) = api("POST /outages/$id/terms", row(4))
        assertEquals(4, api.changeOutageTerms("t", seen, null, null, "", "").version)
        assertEquals(setOf("plannedEndAt", "expectedVersion"), stub.sent().keys().asSequence().toSet())
        assertTrue(stub.sent().isNull("plannedEndAt")); assertEquals(3, stub.sent().getInt("expectedVersion"))
    }

    @Test fun restoreEverywhereNamesNoPlaces() {
        val (api, stub) = api("POST /outages/$id/restore", row(4))
        api.restoreOutage("t", seen, null, null, "")
        assertEquals(setOf("expectedVersion"), stub.sent().keys().asSequence().toSet())
    }

    @Test fun existingRecordComesWithTheRefusal() {
        val (api, _) = api("POST /outages", """{"code":"outage_exists","message":"Уже есть","existing":[${row()}]}""", 409)
        val failure = assertThrows(OutageExistsException::class.java) { api.createOutage("t", OutageFields("gas", "emergency", "x", "dispatcher", "", null, "2030-01-02T05:00:00Z", null, listOf(PlaceInput(house)))) }
        assertEquals(id, failure.existing.single().id)
        val (other, _) = api("POST /outages/$id/confirm", """{"code":"stale_version","message":"Изменили"}""", 409)
        assertEquals("stale_version", assertThrows(WorkerApiException::class.java) { other.confirmOutage("t", seen) }.code)
    }

    @Test fun reportsAreReadAndLinked() {
        val (api, stub) = api("GET /tasks", """{"items":[${CoreStub.task("new", ""","residentWaiting":true""")}],"nextCursor":null}""")
        val report = api.outageReports("t", id).single()
        assertEquals("ул. Учебная, 1, кв. 5", report.place); assertEquals(3, report.version); assertTrue(report.residentWaiting)
        assertEquals(listOf("GET /tasks?outageId=$id&outageLink=check&limit=200"), stub.paths())

        val (linking, sent) = api("POST /outages/$id/tasks", """{"items":[{"taskId":"$TASK","linked":false,"code":"reason_needed","message":"Неясно"}]}""")
        assertEquals(listOf(LinkRefusal(TASK, "reason_needed", "Неясно")), linking.linkOutageReports("t", id, listOf(report)))
        assertFalse(sent.sent().has("expectedVersion"))
        val (again, noted) = api("POST /outages/$id/tasks", """{"items":[{"taskId":"$TASK","linked":true}]}""")
        assertTrue(again.linkOutageReports("t", id, listOf(report), " стояк ").isEmpty())
        assertEquals("стояк", noted.sent().getString("note")); assertEquals(3, noted.sent().getInt("expectedVersion"))
    }

    @Test fun repairCarriesTheKey() {
        val (api, stub) = api("POST /tasks/$TASK/outage-repair", CoreStub.task("new"))
        api.repairOutageReport("t", OutageReport(TASK, 41, 3, "", "", "", false), "key-1")
        assertEquals("key-1", stub.calls.single().getRequestProperty("Idempotency-Key"))
    }

    @Test fun noticeWithAnOutageIsAlreadyHandled() {
        val (api, _) = api("GET /notices", """{"items":[{"id":"a","houseId":null,"addressText":"Учебная 15","title":"Работы","text":null,"receivedAt":"2030-01-01T00:00:00Z","outageId":null},
            {"id":"b","houseId":null,"addressText":"Учебная 17","title":"Работы","text":null,"receivedAt":"2030-01-01T00:00:00Z","outageId":"$id"}]}""")
        assertEquals(listOf("a"), api.outageNotices("t").map { it.id })
    }
}

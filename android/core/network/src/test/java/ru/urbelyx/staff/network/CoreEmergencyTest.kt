package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.PERSON
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.SERVICE
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Мелочи экранов перед внутренним тестом: признак аварии, «Без выезда», вход администратора. */
class CoreEmergencyTest {
    private fun priority(status: String, extra: String) = CoreTasks.priority(JSONObject(CoreStub.task(status, extra)))

    /** Тот же признак, что `isEmergency` в панели. */
    @Test fun emergencyIsTheSameAsInThePanel() {
        assertEquals("одиночная опасность", StaffPriority.EMERGENCY, priority("new", ""","hazard":"gas","emergency":true"""))
        assertEquals("обращения по одному дому", StaffPriority.EMERGENCY, priority("assigned", ""","emergencyGroup":"$TASK","emergency":true"""))
        assertEquals("сдана, но не принята", StaffPriority.EMERGENCY, priority("done", ""","hazard":"gas","emergency":true"""))
        assertEquals("подтвердил человек", StaffPriority.EMERGENCY_CONFIRMED, priority("in_progress", ""","hazard":"gas","emergency":true,"emergencyConfirmed":true"""))
        assertEquals("устранена, ремонт идёт дальше", StaffPriority.NORMAL,
            priority("in_progress", ""","hazard":"gas","emergencyGroup":"$TASK","emergency":false"""))
        assertEquals("закрыта", StaffPriority.NORMAL, priority("closed", ""","hazard":"gas","emergency":true"""))
        assertEquals("из прошлого", StaffPriority.NORMAL, priority("new", ""","hazard":"gas","emergency":true,"quiet":true"""))
        assertEquals("опасности нет", StaffPriority.NORMAL, priority("new", ""","hazard":null,"emergencyGroup":null,"emergencyConfirmed":false"""))
        assertEquals(StaffPriority.URGENT, CoreTasks.priority(JSONObject(CoreStub.task("new")).put("escalationLevel", 1)))
    }

    private fun details(dangers: Pair<Int, String>, extra: String, token: String): Pair<ApplicationDetails, CoreStub> {
        val stub = CoreStub(mapOf(
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned", extra)}]}"""),
            "GET /tasks/$TASK" to (200 to CoreStub.task("assigned", extra)),
            "GET /tasks/$TASK/photos" to (200 to """{"items":[]}"""),
            "GET /tasks/$TASK/dangers" to dangers,
        ))
        return WorkerApi(ROOT) { stub.open(it) }.application(token, 41) to stub
    }

    @Test fun workerSeesWhichDangerIsStillThere() {
        val hazard = ""","hazard":"gas","emergency":true"""
        val list = """{"items":[{"id":"d1","kind":"gas","title":"Запах газа","state":"active","places":["подъезд 2"]},
            {"id":"d2","kind":"fire","title":"Дым","state":"dismissed","places":[]}]}"""
        assertEquals(listOf("Запах газа (подъезд 2)"), details(200 to list, hazard, "e-1").first.dangers)
        // Подробности не пришли — заявка открывается и остаётся аварией.
        val (opened, _) = details(500 to """{"code":"internal","message":"сбой"}""", hazard, "e-2")
        assertTrue(opened.dangers.isEmpty())
        assertTrue(StaffPriority.isEmergency(opened.application.priority))
        // У обычной заявки лишнего запроса нет.
        assertFalse(details(200 to list, "", "e-3").second.paths().any { it.endsWith("/dangers") })
    }

    private val ended = """{"items":[
        {"id":"d1","title":"газ","state":"resolved","places":[],"endedAt":"2026-12-26T10:00:01.100Z","endedBy":{"id":"c1","name":"Сафин Р. Р."}},
        {"id":"d2","title":"прорыв горячей воды","state":"resolved","places":[],"endedAt":"2026-12-26T10:00:01.200Z","endedBy":{"id":"c1","name":"Сафин Р. Р."}},
        {"id":"d3","title":"газ","state":"dismissed","places":[],"endedAt":"2026-12-26T08:00:00.000Z","endedBy":{"id":"u1","name":"Иванова Елена"}},
        {"id":"d4","title":"дым","state":"closed","places":[],"endedAt":"2026-12-26T11:00:00.000Z","endedBy":null}]}"""

    /** «Пахнет газом» в описании остаётся: и работник, и начальник видят, что опасность сняли, кто и когда. */
    @Test fun resolvedEmergencySaysWhoEndedIt() {
        val over = ""","hazard":"gas","emergency":false"""
        val expected = listOf(DangerEnd(true, listOf("прорыв горячей воды", "газ"), "Сафин Р. Р.", "2026-12-26T10:00:01.200Z"))
        val worker = details(200 to ended, over, "e-5").first
        assertEquals(expected, worker.dangerEnds)
        assertTrue(worker.dangers.isEmpty() && !StaffPriority.isEmergency(worker.application.priority))
        val core = CoreStub(mapOf("GET /tasks" to (200 to """{"items":[${CoreStub.task("new", over)}]}"""),
            "GET /tasks/$TASK" to (200 to CoreStub.task("new", over)), "GET /tasks/$TASK/dangers" to (200 to ended)))
        assertEquals(expected, StaffMobileApi(ROOT) { core.open(it) }.application("e-6", 41).dangerEnds)
        // Подробности не пришли — заявка всё равно открывается.
        assertTrue(details(500 to """{"code":"internal","message":"сбой"}""", over, "e-7").first.dangerEnds.isEmpty())
    }

    /** Сняли не всё или опасность назвали снова: авария идёт, успокаивать «устранена» нельзя. */
    @Test fun flatIsNotNamedTwice() {
        fun address(premise: String) = CoreTasks.address(JSONObject().put("address", JSONObject().put("text", "ул. Учебная, 1").put("premise", premise)))
        assertEquals(listOf("кв. 7", "кв. 7", "офис 2").map { "ул. Учебная, 1, $it" }, listOf("7", "кв. 7", "офис 2").map(::address))
        assertEquals("ул. Учебная, 1, кв. 7", CoreDebts.place(JSONObject().put("address", "ул. Учебная, 1").put("premise", "кв. 7")))
    }

    @Test fun whileEmergencyGoesOnNothingIsCalledResolved() {
        val again = ended.replaceFirst("[", """[{"id":"d5","title":"газ","state":"active","places":["подъезд 2"],"endedAt":null,"endedBy":null},""")
        val opened = details(200 to again, ""","hazard":"gas","emergency":true""", "e-8").first
        assertEquals(listOf("газ (подъезд 2)"), opened.dangers)
        assertTrue(opened.dangerEnds.isEmpty())
    }

    @Test fun withoutVisitSendsTheChosenKind() {
        val stub = CoreStub(mapOf(
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("new")}]}"""),
            "POST /tasks/$TASK/resolve" to (200 to CoreStub.task("closed", ""","resolution":"solved_by_phone"""")),
        ))
        val closed = StaffMobileApi(ROOT) { stub.open(it) }.closeWithoutVisit("e-4", 41, ResolveKind.SOLVED_BY_PHONE, "Подсказали по телефону", "k")
        assertEquals("closed", closed.status)
        val sent = JSONObject(stub.calls.last().text())
        assertEquals("solved_by_phone", sent.getString("kind"))
        assertEquals("Подсказали по телефону", sent.getString("note"))
        assertEquals(3, sent.getInt("expectedVersion"))
        assertEquals("k", stub.calls.last().getRequestProperty("Idempotency-Key"))
    }

    /** Администратор заявок не видит: ни одного запроса к /tasks, иначе ядро ответит 403 и карточка не откроется. */
    @Test fun adminOpensPeopleWithoutAskingForTasks() {
        val person = """{"id":"$PERSON","name":"Пётр","memberships":[{"serviceId":"$SERVICE"}],"active":true,"hasLogin":true,"roles":["worker"]}"""
        val stub = CoreStub(mapOf(
            "GET /me" to (200 to CoreStub.me("self.view" to "own", "people.manage" to "org", "people.view" to "org", "services.view" to "org")),
            "GET /services" to (200 to """{"items":[{"id":"$SERVICE","title":"ЖЭУ-1"}]}"""),
            "GET /people" to (200 to """{"items":[$person]}"""),
            "GET /people/$PERSON" to (200 to person),
        ))
        val api = StaffMobileApi(ROOT) { stub.open(it) }
        assertEquals(setOf("workers.manage"), api.me("e-5").capabilities)
        val listed = api.workers("e-5", CoreIds.number(SERVICE)).single()
        assertEquals("На связи" to true, listed.statusLabel to listed.tasksHidden)
        assertTrue(api.worker("e-5", listed.id).applications.isEmpty())
        assertFalse(stub.paths().any { "/tasks" in it })
    }
}

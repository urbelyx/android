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
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Отложить заявку с причиной и днём возврата: что уходит в ядро и как показано. */
class TaskWaitTest {
    private val waiting = ""","wait":{"reason":"material","until":"2030-12-30","note":"насос","since":"2030-12-26T10:00:00Z","by":{"id":"$PERSON","name":"Пётр"}}"""
    private val list = "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned")}]}""")
    private val shown = TaskWait("material", "2030-12-30", "насос", "Пётр")

    @Test
    fun chiefSendsReasonDayAndSeenVersion() {
        val stub = CoreStub(mapOf(list, "POST /tasks/$TASK/wait" to (200 to CoreStub.task("assigned", waiting)), "DELETE /tasks/$TASK/wait?expectedVersion=5" to (200 to CoreStub.task("assigned"))))
        val api = StaffMobileApi(ROOT) { stub.open(it) }
        val fresh = api.waitTask("n-w1", 41, WaitReason.MATERIAL, "2030-12-30", " насос ", "key-w", 4)
        assertEquals(shown, fresh.wait)
        assertEquals("Ждёт материал до 30.12.2030", fresh.wait!!.text())
        val sent = JSONObject(stub.calls.last().text())
        assertEquals(listOf<Any>("material", "2030-12-30", "насос", 4), listOf("reason", "until", "note", "expectedVersion").map { sent.get(it) })
        assertEquals("key-w", stub.calls.last().getRequestProperty("Idempotency-Key"))
        assertNull(api.resumeTask("n-w1", 41, "key-r", 5).wait)
        assertEquals("DELETE /tasks/$TASK/wait?expectedVersion=5", stub.paths().last())
        assertEquals("key-r", stub.calls.last().getRequestProperty("Idempotency-Key"))
    }

    /** Отказали, но об опасности из пояснения уже знают: это должно дойти до экрана. */
    @Test
    fun refusalKeepsDangerHeard() {
        val refused = 409 to """{"code":"stale_version","message":"Заявку уже изменили","requestId":"r","dangerHeard":true}"""
        val stub = CoreStub(mapOf(list, "POST /tasks/$TASK/wait" to refused))
        val failure = runCatching { StaffMobileApi(ROOT) { stub.open(it) }.waitTask("n-w9", 41, WaitReason.MATERIAL, "2030-12-30", "Пахнет газом", "k", 4) }.exceptionOrNull()
        assertTrue((failure as WorkerApiException).dangerHeard)
    }

    @Test
    fun workerPostponesOwnTaskWithoutNote() {
        val stub = CoreStub(mapOf(list, "POST /tasks/$TASK/wait" to (200 to CoreStub.task("in_progress", waiting)), "DELETE /tasks/$TASK/wait" to (200 to CoreStub.task("in_progress"))))
        val api = WorkerApi(ROOT) { stub.open(it) }
        assertEquals(shown, api.waitTask("n-w2", 41, WaitReason.RESIDENT, "2030-12-30", "  ", "k").wait)
        assertFalse(JSONObject(stub.calls.last().text()).has("note"))
        assertNull(api.resumeTask("n-w2", 41, "k2").wait)
        // Ядро не отложило: в пояснении была опасность.
        assertNull(TaskWait.fromJson(JSONObject("""{"wait":null}""").optJSONObject("wait")))
    }

    /** Работу отдали подрядчику: заявка открыта, видно, кто работает. Без поля (прежнее ядро) — пусто. */
    @Test
    fun partnerWorkIsShown() {
        val given = JSONObject(CoreStub.task("assigned", ""","partnerWork":{"partnerTitle":"Лифтовая"}"""))
        assertEquals("Лифтовая", CoreTasks.toWorker(given).partner)
        assertEquals("Лифтовая", CoreTasks.toForeman(given).partner)
        assertEquals("", CoreTasks.toWorker(JSONObject(CoreStub.task("assigned", ""","partnerWork":null"""))).partner)
        assertEquals("", CoreTasks.toForeman(JSONObject(CoreStub.task("assigned"))).partner)
    }

    @Test
    fun wordsAndSavedCopy() {
        assertEquals("Отложена до 02.01.2031", TaskWait("no_time", "2031-01-02").text())
        assertEquals("в этом году год не нужен", "Отложена до 02.01", TaskWait("no_time", "2031-01-02").text(java.time.LocalDate.of(2031, 1, 1)))
        assertEquals("неизвестную причину не выдумываем", "Отложена до 02.01.2031", TaskWait("новая", "2031-01-02").text())
        assertEquals(shown, TaskWait.fromJson(JSONObject(shown.toJson().toString())))
        assertEquals("Отложена: ждёт материал до 30.12.2030", CoreReports.label("wait", JSONObject("""{"reason":"material","waitUntil":"2030-12-30"}""")))
        assertEquals(listOf("Больше не ждёт", "Пришёл день возврата", "Больше не ждёт: началась авария"),
            listOf("returned", "expired", "danger").map { CoreReports.label("wait_ended", JSONObject().put("reason", it)) })
    }

    @Test
    fun onlyOwnServicePostponesForOthers() {
        fun can(vararg grants: Pair<String, String>) = "application.wait" in CoreSessions.capabilities(JSONObject(CoreStub.me(*grants)))
        assertTrue("мастер", can("tasks.assign" to "service"))
        assertTrue("начальник", can("tasks.confirm" to "service"))
        assertFalse("диспетчер", can("tasks.assign" to "org"))
        assertFalse("работник свою откладывает по праву выполнять", can("tasks.complete" to "own"))
    }

    @Test
    fun waitingIsNotCurrentLoad() {
        val stub = CoreStub(mapOf(
            "GET /me" to (200 to CoreStub.me("tasks.assign" to "service")),
            "GET /tasks/workload" to (200 to """{"items":[{"personId":"$PERSON","name":"Пётр","open":0,"inProgress":0,"waiting":2},{"personId":"$ME","name":"Иван","open":1,"inProgress":1,"waiting":0}]}"""),
        ))
        val api = StaffMobileApi(ROOT) { stub.open(it) }
        api.me("n-w3")
        assertEquals(listOf("Свободен, ждут 2", "Занят: 1 в работе"), api.assignees("n-w3", CoreIds.number(SERVICE)).map { it.availabilityLabel })
    }
}

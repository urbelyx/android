package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.SERVICE
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

/** Завести, отменить и передать заявку (договор 0.49.0) на поддельном ядре. */
class CoreNewTaskTest {
    private val other = "55555555-5555-4555-8555-555555555555"
    private val type = "66666666-6666-4666-8666-666666666666"
    private val house = "77777777-7777-4777-8777-777777777777"
    private val leak = WorkTypeChoice(type, "Течь")
    private val chief = NewTaskOptions(listOf(leak), listOf(HandoverService(SERVICE, "ЖЭУ-1")), everywhere = false)

    private fun core(vararg routes: Pair<String, Pair<Int, String>>) = CoreStub(mapOf(*routes))

    @Test
    fun optionsSkipNoticesAndKnowOwnServices() {
        val stub = core(
            "GET /me" to (200 to CoreStub.me("tasks.create" to "service")),
            "GET /work-types" to (200 to """{"items":[{"id":"$type","title":"Течь","serviceId":null,"notification":false,"overHouse":false},
                {"id":"$other","title":"Плановое отключение","notification":true,"overHouse":false}]}"""),
        )
        val options = StaffMobileApi(ROOT) { stub.open(it) }.newTaskOptions("n-o")
        assertEquals(listOf(leak), options.workTypes)
        assertEquals(listOf(HandoverService(SERVICE, "ЖЭУ-1")), options.own)
        assertFalse(options.everywhere)
    }

    /** Мастер ЖЭУ-1, у соседей работник: завести заявку соседям приложение не предлагает. */
    @Test
    fun ownAreOnlyServicesWhereTheRightActs() {
        val me = JSONObject(CoreStub.me("tasks.create" to "service"))
        me.getJSONArray("memberships").put(JSONObject().put("serviceId", other).put("serviceName", "Соседи"))
        val stub = core("GET /me" to (200 to me.toString()), "GET /work-types" to (200 to """{"items":[]}"""))
        val options = StaffMobileApi(ROOT) { stub.open(it) }.newTaskOptions("n-two")
        assertEquals(listOf(HandoverService(SERVICE, "ЖЭУ-1")), options.own)
        assertEquals(NewTaskTarget(serviceId = SERVICE), newTaskTarget(options, null, leak))
    }

    @Test
    fun housesAreSearchedByWords() {
        val stub = core("GET /houses?q=%D0%A3%D1%87%D0%B5%D0%B1%D0%BD%D0%B0%D1%8F+1&limit=6" to (200 to """{"items":[{"id":"$house","addressText":"ул. Учебная, 1","serviceId":"$SERVICE","active":true},
            {"id":"$other","addressText":"ул. Учебная, 12","serviceId":null,"active":true}]}"""))
        val found = StaffMobileApi(ROOT) { stub.open(it) }.findHouses("n-h", " Учебная 1 ")
        assertEquals(listOf(HouseChoice(house, "ул. Учебная, 1", SERVICE), HouseChoice(other, "ул. Учебная, 12", null)), found)
    }

    @Test
    fun targetFollowsThePanelRule() {
        val own = HouseChoice(house, "д. 1", SERVICE)
        val foreign = HouseChoice(house, "д. 2", other)
        val free = HouseChoice(house, "д. 3")
        // Диспетчер: службу выбирает ядро, чей бы ни был дом.
        assertEquals(NewTaskTarget(), newTaskTarget(chief.copy(everywhere = true), foreign, leak))
        // Начальник: свой дом — ядро, без участка или без дома — своя служба, чужой дом — стоп.
        assertEquals(NewTaskTarget(), newTaskTarget(chief, own, leak))
        assertEquals(NewTaskTarget(serviceId = SERVICE), newTaskTarget(chief, free, leak))
        assertEquals(NewTaskTarget(serviceId = SERVICE), newTaskTarget(chief, null, null))
        assertTrue(newTaskTarget(chief, foreign, leak).stop!!.contains("другим ЖЭУ"))
        // Свет всегда делает другая служба, даже в своём доме.
        assertTrue(newTaskTarget(chief, own, leak.copy(serviceId = other, overHouse = true)).stop!!.contains("другая служба"))
        assertNull(newTaskTarget(chief, own, leak.copy(serviceId = other)).stop)
        // Служб две или ни одной — выбирает человек.
        assertTrue(newTaskTarget(chief.copy(own = chief.own + HandoverService(other, "ЖЭУ-2")), null, leak).choose)
        assertTrue(newTaskTarget(chief.copy(own = emptyList()), null, leak).choose)
    }

    @Test
    fun repeatSendsTheSameBytesAndKey() {
        val stub = core("POST /tasks" to (201 to CoreStub.task("new")))
        val api = StaffMobileApi(ROOT) { stub.open(it) }
        val body = newTaskBody(leak, HouseChoice(house, "ул. Учебная, 1"), "учебн 1", " 5 ", "+79990000000", " Капает с потолка ", SERVICE)
        assertEquals(41L, api.createTask("n-c", body, "key-1"))
        api.createTask("n-c", body, "key-1")
        val (first, second) = stub.calls
        assertEquals(body, first.text())
        assertEquals(first.text(), second.text())
        assertEquals(listOf("key-1", "key-1"), stub.calls.map { it.getRequestProperty("Idempotency-Key") })
        assertTrue(first.getRequestProperty("Content-Type").startsWith("application/json"))
        val sent = JSONObject(body)
        assertEquals(listOf("Течь", type, "Капает с потолка", "+79990000000", SERVICE), listOf("title", "workTypeId", "description", "applicantPhone", "serviceId").map(sent::getString))
        assertEquals(listOf("ул. Учебная, 1", house, "5"), listOf("text", "houseId", "premise").map(sent.getJSONObject("address")::getString))
    }

    @Test
    fun emptyFieldsAreNotSent() {
        val sent = JSONObject(newTaskBody(leak, null, " Учебная 9 ", " ", "", "Засор", null))
        assertEquals(setOf("title", "workTypeId", "description", "address"), sent.keySet())
        assertEquals(setOf("text"), sent.getJSONObject("address").keySet())
        assertEquals("Учебная 9", sent.getJSONObject("address").getString("text"))
    }

    @Test
    fun cancelAndTransferCarryTheVersionOnScreen() {
        val stub = core(
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("new")}]}"""),
            "POST /tasks/$TASK/cancel" to (200 to CoreStub.task("cancelled")),
            "POST /tasks/$TASK/transfer" to (200 to CoreStub.task("new")),
        )
        val api = StaffMobileApi(ROOT) { stub.open(it) }
        assertEquals("cancelled", api.cancelTask("n-a", 41, "Ошибка при вводе", "key-c", 2).status)
        val cancel = JSONObject(stub.calls.last().text())
        assertEquals("Ошибка при вводе" to 2, cancel.getString("reason") to cancel.getInt("expectedVersion"))
        assertEquals("key-c", stub.calls.last().getRequestProperty("Idempotency-Key"))
        api.transferTask("n-a", 41, other, "Стояк в подвале", "key-t", 3)
        val transfer = JSONObject(stub.calls.last().text())
        assertEquals(listOf<Any>(other, "Стояк в подвале", 3), listOf(transfer.getString("serviceId"), transfer.getString("reason"), transfer.getInt("expectedVersion")))
    }

    @Test
    fun coreRefusalKeepsItsWords() {
        val stub = core("POST /tasks" to (409 to """{"code":"foreign_house","message":"Дом другой организации"}"""))
        try {
            StaffMobileApi(ROOT) { stub.open(it) }.createTask("n-r", "{}", "k")
            fail("ядро отказало")
        } catch (error: WorkerApiException) {
            assertEquals(409 to "Дом другой организации", error.status to error.message)
        }
    }

    @Test
    fun rightsOpenTheActions() {
        fun can(vararg grants: Pair<String, String>) = CoreSessions.capabilities(JSONObject(CoreStub.me(*grants)))
        val dispatcher = can("tasks.create" to "org", "tasks.cancel" to "org", "tasks.handover" to "org", "tasks.assign" to "org")
        assertTrue(dispatcher.containsAll(setOf("application.create", "application.cancel", "application.transfer")))
        assertFalse("application.handover" in dispatcher)
        val head = can("tasks.create" to "service", "tasks.cancel" to "service", "tasks.handover" to "service", "tasks.assign" to "service")
        assertTrue(head.containsAll(setOf("application.create", "application.cancel", "application.handover")))
        assertFalse("application.transfer" in head)
        val master = can("tasks.create" to "service", "tasks.assign" to "service")
        assertTrue("application.create" in master)
        assertFalse("application.cancel" in master || "application.transfer" in master)
        assertTrue(can("tasks.view" to "org").none { it in setOf("application.create", "application.cancel", "application.transfer") })
    }
}

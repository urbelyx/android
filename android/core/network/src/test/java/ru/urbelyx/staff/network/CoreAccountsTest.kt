package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT

/** «Жители» и карточка дома (договор accounts.yaml, house-standing.yaml, house-chats.yaml) на поддельном ядре. */
class CoreAccountsTest {
    private val id = "77777777-7777-4777-8777-777777777777"
    private fun api(vararg routes: Pair<String, String>): Pair<StaffMobileApi, CoreStub> {
        val stub = CoreStub(routes.associate { it.first to (200 to it.second) })
        return StaffMobileApi(ROOT) { stub.open(it) } to stub
    }

    @Test fun sectionFollowsTheRight() {
        fun modules(vararg grants: Pair<String, String>) = CoreSessions.modules(JSONObject(CoreStub.me(*grants)))
        val dispatcher = modules("accounts.view" to "org", "accounts.confirm" to "org").single { it.id == "accounts" }
        assertTrue(dispatcher.isPanel)
        assertEquals(setOf("accounts.read", "accounts.confirm"), dispatcher.capabilities)
        assertEquals(setOf("accounts.read"), modules("accounts.view" to "service").single { it.id == "accounts" }.capabilities)
        assertTrue(modules("tasks.view" to "own", "accounts.confirm" to "org").none { it.id == "accounts" })
    }

    @Test fun findsByPages() {
        val (api, stub) = api("GET /accounts" to """{"items":[{"id":"$id","number":"100200","houseId":null,"address":"ул. Учебная, 1","premise":"5","active":false}],"total":51}""")
        val found = api.findAccounts("t", " учебная 1 ", 50)
        assertEquals(AccountRow(id, "100200", null, "ул. Учебная, 1, кв. 5", false), found.items.single())
        assertEquals(51, found.total)
        assertTrue(stub.paths().single().endsWith("&limit=50&offset=50"))
    }

    @Test fun cardKeepsEmptyFieldsEmpty() {
        val (api, _) = api("GET /accounts/$id" to """{"id":"$id","number":"100200","houseId":"$id","address":"ул. Учебная, 1","premise":"5","active":true,"entrance":null,"floor":"2",
            "serviceName":"ЖЭУ-1","payerName":null,"payerDeceased":false,"phones":[{"number":"+7 999 000-00-00","kind":"mobile","actualizedOn":null}],"debt":null,
            "receipt":{"period":"2030-01","openingBalance":null,"charged":null,"paid":null,"toPay":1200.5,"closingBalance":null},"payments":[],
            "meters":[{"id":"m","service":"Холодная вода","serialNumber":null,"verifiedOn":null,"nextVerificationOn":"2030-01-01","overdue":true,"tariffs":null,"lastReading":null}],
            "tasks":[{"id":"a","number":null,"title":"Течь","status":"new","createdAt":"2030-01-01T10:00:00Z"}],"botLink":null,"dataAt":null}""")
        val card = api.account("t", id)
        assertNull(card.payerName); assertNull(card.entrance); assertNull(card.debt); assertNull(card.botLink); assertNull(card.receipt!!.charged)
        assertEquals(false, card.debtHidden)
        assertEquals("2", card.floor)
        assertNull(card.meters.single().lastValue)
        assertNull(card.tasks.single().number)
    }

    @Test fun hiddenMoneyIsNotZero() {
        val (api, _) = api("GET /accounts/$id" to """{"id":"$id","number":"100200","houseId":null,"address":"ул. Учебная, 1","premise":"5","active":true,"payerDeceased":false,"phones":[],
            "debt":{"period":"2030-01","amount":null,"months":3,"powerOffSince":null},"receipt":null,"payments":[],"hidden":["debt","charges","payments","receipts"],"meters":[],"tasks":[]}""",
            "GET /houses/$id/card" to """{"id":"$id","address":"ул. Учебная, 1","accounts":10,"debtors":{"accounts":2,"amount":null},"metersOverdue":0,"openTasks":0,"tasks":[]}""")
        assertEquals(AccountDebt(null, 3, null), api.account("t", id).debt)
        assertTrue(api.account("t", id).debtHidden)
        assertNull(api.houseCard("t", id).debtorAmount)
    }

    @Test fun ownRecordsAloneAreNotShown() {
        val own = """{"address":"Учебная 1","role":"own","live":true,"partner":null}"""
        assertTrue(api("GET /houses/$id/standing" to """{"records":[$own]}""").first.houseRecords("t", id).isEmpty())
        val other = """{"address":"Учебная 1","role":"other","live":false,"partner":{"id":"p","title":"Соседи","kinds":[]}}"""
        val lines = api("GET /houses/$id/standing" to """{"records":[$own,$other]}""").first.houseRecords("t", id)
        assertEquals(listOf("наш раздел", "Соседи, функция не подтверждена"), lines.map { it.who })
    }

    @Test fun chatTopicSaysWhatHappenedToTheTask() {
        assertEquals("заявка №7", CoreHouseInfo.topicState("task", 7, null))
        assertEquals("заявка №7, отменена", CoreHouseInfo.topicState("muted", 7, null))
        assertEquals("заявки нет: пока мало жителей", CoreHouseInfo.topicState("open", null, "few_reporters"))
        assertEquals("заявки нет", CoreHouseInfo.topicState("open", null, null))
    }

    @Test fun decisionGoesToItsOwnAddress() {
        val (api, stub) = api("POST /account-links/$id/reject" to "{}")
        api.decideAccountLink("t", id, LinkDecision.REJECT)
        assertEquals(listOf("POST /account-links/$id/reject"), stub.paths())
    }
}

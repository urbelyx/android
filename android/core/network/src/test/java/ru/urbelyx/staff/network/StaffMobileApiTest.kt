package ru.urbelyx.staff.network

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.ArrayDeque
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class StaffMobileApiTest {
    @Test
    fun masterFlowUsesScopedStaffContractAndIdempotentAssignment() {
        val replies = ArrayDeque(listOf(
            Reply(200, """{"accessToken":"staff-token","user":{"id":7,"login":"master","displayName":"Мастер"},"capabilities":["queue.read","application.update"],"departmentIds":[3]}"""),
            Reply(200, """{"departments":[{"id":3,"name":"ЖЭУ № 1"}]}"""),
            Reply(200, """{"items":[{"id":100,"publicNumber":"URB-100","status":"in_progress","topic":"Протечка","address":"Ленина, 1","dueAt":null,"createdAt":null,"updatedAt":null,"departmentId":3,"assigneeUserId":24,"assigneeName":"Иванов"}]}"""),
            Reply(200, """{"assignees":[{"id":24,"name":"Иванов","departmentId":3,"available":true,"availabilityLabel":"Доступен"}]}"""),
            Reply(200, """{"application":{"id":100,"publicNumber":"URB-100","status":"in_progress","topic":"Протечка","address":"Ленина, 1","departmentId":3,"assigneeUserId":24,"assigneeName":"Иванов"},"replayed":false}"""),
            Reply(204, ""),
        ))
        val calls = mutableListOf<StubConnection>()
        val api = StaffMobileApi("https://staff.example.test", appVersionName = "1.2.3") { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }
        val login = api.login("master", "password", "123456")
        assertEquals(listOf(3L), login.departmentIds)
        assertEquals(setOf("queue.read", "application.update"), login.capabilities)
        assertEquals("ЖЭУ № 1", api.departments(login.token).single().name)
        api.queue(login.token, 3).single().also {
            assertEquals(100L, it.id)
            assertEquals("", it.dueAt)
            assertEquals("", it.createdAt)
            assertEquals("", it.updatedAt)
        }
        assertEquals("Иванов", api.assignees(login.token, 3).single().name)
        assertEquals(24L, api.assign(login.token, 100, 24, "stable-operation-id").assigneeUserId)
        api.logout(login.token)
        assertEquals(listOf(
            "/api/staff-mobile/v1/auth/login", "/api/staff-mobile/v1/departments",
            "/api/staff-mobile/v1/queue", "/api/staff-mobile/v1/departments/3/assignees",
            "/api/staff-mobile/v1/applications/100/assignment", "/api/staff-mobile/v1/auth/logout",
        ), calls.map { it.url.path })
        assertEquals("Bearer staff-token", calls[2].getRequestProperty("Authorization"))
        assertEquals("1.2.3", calls.first().getRequestProperty("X-Staff-App-Version"))
        assertEquals("1.2.3", calls.last().getRequestProperty("X-Staff-App-Version"))
        assertEquals("stable-operation-id", calls[4].getRequestProperty("Idempotency-Key"))
        assertEquals("{\"assigneeUserId\":24}", calls[4].body.toString(Charsets.UTF_8.name()))
    }

    @Test
    fun serverDescribedSectionComesFromMeAndRendersFromViewRoutes() {
        val replies = ArrayDeque(listOf(
            Reply(200, """{"user":{"id":7,"login":"m","displayName":"М"},"capabilities":["debts.read"],"departmentIds":[3],"modules":[{"id":"debts","version":1,"capabilities":["debts.read"],"title":"Должники","icon":"money","order":50,"screen":"view"},{"id":"push","version":1,"capabilities":["queue.read"]}]}"""),
            Reply(200, """{"title":"Должники","search":{"placeholder":"Улица, дом"},"filters":[{"id":"debtors","label":"От 3 месяцев"},{"id":"all","label":"Все"}],"filter":"all","summary":"Найдено: 31","items":[{"id":"1","title":"Ленина, 1, кв. 2","subtitle":"Долг 100,00 ₽","lines":["ЖЭУ № 1"],"badge":{"text":"Свет отключён","tone":"danger"}},{"id":"2","title":"Ленина, 3","subtitle":null,"lines":[],"badge":null}],"total":31,"nextOffset":30,"emptyText":"Пусто"}"""),
            Reply(200, """{"title":"Ленина, 1, кв. 2","subtitle":null,"badge":null,"fields":[{"label":"Долг","value":"100,00 ₽"},{"label":"Пусто","value":null}],"actions":[]}"""),
        ))
        val calls = mutableListOf<StubConnection>()
        val api = StaffMobileApi("https://staff.example.test") { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }
        val me = api.me("staff-token")
        val debts = me.modules.first { it.id == "debts" }
        assertEquals(true, debts.isServerView)
        assertEquals("Должники" to "money", debts.title to debts.icon)
        assertEquals(false, me.modules.first { it.id == "push" }.isServerView)
        val page = api.sectionView("staff-token", "debts", query = "кв 2", filter = "all", offset = 30)
        assertEquals("/api/staff-mobile/v1/debts/view", calls[1].url.path)
        assertEquals("q=%D0%BA%D0%B2+2&filter=all&offset=30", calls[1].url.query)
        assertEquals("Улица, дом", page.searchPlaceholder)
        assertEquals(listOf("debtors", "all"), page.filters.map { it.id })
        assertEquals(30, page.nextOffset)
        assertEquals(SectionBadge("Свет отключён", "danger"), page.items[0].badge)
        assertEquals(null, page.items[1].subtitle)
        val card = api.sectionItem("staff-token", "debts", "1")
        assertEquals(listOf(SectionField("Долг", "100,00 ₽")), card.fields)
        assertThrows(IllegalArgumentException::class.java) { api.sectionView("staff-token", "../admin") }
        assertThrows(IllegalArgumentException::class.java) { api.sectionItem("staff-token", "debts", "1/../2") }
        assertEquals(3, calls.size)
    }

    @Test
    fun cardActionsSendReasonOrTextWithTheSameOperationKey() {
        val replies = ArrayDeque(listOf(
            Reply(200, """{"application":{"id":100,"publicNumber":"URB-100","status":"closed","topic":"Т","address":"А","closureType":"manual_exception","residentReachable":true},"replayed":false}"""),
            Reply(200, """{"status":"queued","replayed":true}"""),
        ))
        val calls = mutableListOf<StubConnection>()
        val api = StaffMobileApi("https://staff.example.test") { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }
        val closed = api.closeWithoutReport("staff-token", 100, "Житель сообщил, что всё исправно", "a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d")
        assertEquals("manual_exception" to true, closed.closureType to closed.residentReachable)
        assertEquals("/api/staff-mobile/v1/applications/100/close-exception", calls[0].url.path)
        assertEquals("a1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d", calls[0].getRequestProperty("Idempotency-Key"))
        assertEquals("Житель сообщил, что всё исправно", org.json.JSONObject(calls[0].body.toString(Charsets.UTF_8.name())).getString("reason"))
        assertEquals(true, api.replyToResident("staff-token", 100, "Мастер придёт завтра", "b1b2c3d4-e5f6-4a7b-8c9d-0e1f2a3b4c5d"))
        assertEquals("/api/staff-mobile/v1/applications/100/resident-reply", calls[1].url.path)
    }

    @Test
    fun historyCarriesTheWorkerInterimReportNoteOnlyWhenCoreSendsIt() {
        val replies = ArrayDeque(listOf(
            Reply(200, """{"items":[{"eventType":"work_progress_reported","label":"Промежуточный отчёт исполнителя","createdAt":"2026-11-09T10:00:00Z","staffName":"Иванов","note":"Заменил кран: жду деталь"},{"eventType":"work_started","label":"Работа начата","createdAt":"2026-11-09T09:00:00Z","staffName":null}],"nextOffset":null}"""),
        ))
        val api = StaffMobileApi("https://staff.example.test") { url -> StubConnection(url, replies.removeFirst()) }
        val events = api.history("staff-token", 100)
        assertEquals("Заменил кран: жду деталь", events[0].note)
        assertEquals(null, events[1].note)
        assertEquals("Иванов", events[0].staffName)
    }

    @Test
    fun requiresHttpsForStaffContract() {
        assertThrows(IllegalArgumentException::class.java) { StaffMobileApi("http://staff.example.test") }
    }

    @Test
    fun meListsModulesAndAiSuggestionsUseTheModuleRoutes() {
        val replies = ArrayDeque(listOf(
            Reply(200, """{"user":{"id":7,"login":"master","displayName":"Мастер"},"capabilities":["application.update"],"departmentIds":[3],
              "modules":[{"id":"ai","version":1,"capabilities":["application.update"]},{"id":"","version":1}]}"""),
            Reply(200, """{"items":[{"id":12,"applicationId":50,"applicationNumber":"1-0050","kind":"topic_change","title":"Сменить тему заявки",
              "text":"ИИ-инженер: сменить тему «Лифт» на «Течь»?","acceptLabel":"Сменить тему","rejectLabel":"Оставить как есть"},{"id":13,"text":""}]}"""),
            Reply(200, """{"items":[]}"""),
            Reply(200, """{"status":"outdated"}"""),
        ))
        val calls = mutableListOf<StubConnection>()
        val api = StaffMobileApi("https://staff.example.test", appVersionName = "1.2.3") { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }
        val me = api.me("t")
        assertEquals(listOf("ai"), me.modules.map { it.id })
        assertEquals(true, me.hasModule("ai"))
        assertEquals(false, me.hasModule("debts"))
        val suggestion = api.aiSuggestions("t").single()
        assertEquals("Сменить тему", suggestion.acceptLabel)
        assertEquals(50L, suggestion.applicationId)
        assertEquals(emptyList<AiSuggestion>(), api.aiApplicationSuggestions("t", 50))
        assertEquals("outdated", api.decideAiSuggestion("t", 12, accept = true))
        assertEquals(listOf("/api/staff-mobile/v1/me", "/api/staff-mobile/v1/ai/suggestions", "/api/staff-mobile/v1/ai/applications/50/suggestions",
            "/api/staff-mobile/v1/ai/suggestions/12/decision"), calls.map { it.url.path })
        assertEquals("""{"decision":"accept"}""", calls[3].body.toString(Charsets.UTF_8.name()))
    }

    @Test
    fun assigneeStateComesFromTheServer() {
        val replies = ArrayDeque(listOf(Reply(200, """{"assignees":[
            {"id":1,"name":"Петров","departmentId":3,"available":false,"availabilityLabel":"В отпуске","state":"leave","statusLabel":"В отпуске до 25.11",
             "statusUntil":"2026-11-25","assignable":false,"notAssignableReason":"В отпуске до 25.11"},
            {"id":2,"name":"Сидоров","departmentId":3,"available":true,"availabilityLabel":"Доступен","state":"busy","statusLabel":"Занят: 3 в работе",
             "statusUntil":null,"assignable":true,"notAssignableReason":null},
            {"id":3,"name":"Старый Core","departmentId":3,"available":false,"availabilityLabel":"На больничном"}]}""")))
        val api = StaffMobileApi("https://staff.example.test", appVersionName = "1.2.3") { url -> StubConnection(url, replies.removeFirst()) }
        val (leave, busy, legacy) = api.assignees("t", 3)
        assertEquals(false, leave.canAssign)
        assertEquals("В отпуске до 25.11", leave.stateText)
        assertEquals("2026-11-25", leave.statusUntil)
        assertEquals(true, busy.canAssign)
        assertEquals("Занят: 3 в работе", busy.stateText)
        assertEquals(null, legacy.assignable)
        assertEquals(false, legacy.canAssign)
        assertEquals("На больничном", legacy.stateText)
    }

    @Test
    fun workersModuleListCardAndCommands() {
        val worker = """{"id":12,"name":"Иванов И.","phone":null,"departmentIds":[3],"departments":[{"id":3,"name":"ЖЭУ-3"}],"state":"leave",
          "statusLabel":"В отпуске до 25.11","statusUntil":"2026-11-25","assignable":false,"notAssignableReason":"В отпуске до 25.11","manualAvailability":"available",
          "load":{"active":3,"inProgress":2,"overdue":1,"awaitingReview":0},"specialties":[{"code":"plumber","label":"Сантехник"}],
          "channels":[{"kind":"max","label":"MAX","linked":true,"enabled":true,"lastDeliveredAt":null,"lastError":null}],"active":true,"test":false}"""
        val replies = ArrayDeque(listOf(
            Reply(200, """{"items":[$worker]}"""),
            Reply(200, """{"worker":$worker,"applications":[{"id":101,"publicNumber":"1-0101","topic":"Течь","status":"in_progress","dueAt":null,"overdue":true,"transferable":true}]}"""),
            Reply(200, """{"transferred":[101],"skipped":[{"id":102,"reason":"not_transferable"}],"awaitingReview":1,"replayed":false}"""),
        ))
        val calls = mutableListOf<StubConnection>()
        val api = StaffMobileApi("https://staff.example.test", appVersionName = "1.2.3") { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }
        val listed = api.workers("t", 3).single()
        assertEquals("В отпуске до 25.11", listed.statusLabel)
        assertEquals(false, listed.assignable)
        assertEquals(null, listed.phone)
        assertEquals("Сантехник", listed.specialties.single().label)
        val card = api.worker("t", 12)
        assertEquals(true, card.applications.single().transferable)
        val result = StaffTransferResult.from(api.command("t", "POST", "/workers/12/transfer",
            org.json.JSONObject().put("targetWorkerId", 15), "11111111-1111-4111-8111-111111111111"))
        assertEquals("Передано заявок: 1; не передано: 1 (отчёт на проверке или заявка закрыта — 1); отчёт на проверке: 1.", result.summary())
        assertEquals(listOf("/api/staff-mobile/v1/workers", "/api/staff-mobile/v1/workers/12", "/api/staff-mobile/v1/workers/12/transfer"), calls.map { it.url.path })
        assertEquals("departmentId=3", calls[0].url.query)
        assertEquals("11111111-1111-4111-8111-111111111111", calls[2].getRequestProperty("Idempotency-Key"))
    }

    @Test
    fun masterGetsALoginCodeForAWorkerAndItsQrText() {
        val calls = mutableListOf<StubConnection>()
        val replies = ArrayDeque(listOf(
            Reply(200, """{"code":"04567890","codeDisplay":"0456 7890","expiresAt":"2026-11-19T10:10:00.000Z"}"""),
            Reply(200, """{"code":"oops","codeDisplay":"","expiresAt":""}"""),
        ))
        val api = StaffMobileApi("https://staff.example.test") { url -> StubConnection(url, replies.removeFirst()).also(calls::add) }
        val code = api.workerLoginCode("t", 12)
        assertEquals("04567890", code.code)
        assertEquals("0456 7890", code.codeDisplay)
        assertEquals("URBELYX-STAFF-LOGIN:04567890", code.qrText)
        assertEquals("/api/staff-mobile/v1/workers/12/login-code", calls.single().url.path)
        assertEquals("POST", calls.single().requestMethod)
        org.junit.Assert.assertThrows(IllegalStateException::class.java) { api.workerLoginCode("t", 12) }
    }

    private data class Reply(val status: Int, val text: String)
    private class StubConnection(url: URL, private val reply: Reply) : HttpURLConnection(url) {
        val body = ByteArrayOutputStream()
        override fun connect() = Unit
        override fun disconnect() = Unit
        override fun usingProxy() = false
        override fun getResponseCode(): Int = reply.status
        override fun getInputStream(): InputStream = ByteArrayInputStream(reply.text.toByteArray(Charsets.UTF_8))
        override fun getErrorStream(): InputStream = ByteArrayInputStream(reply.text.toByteArray(Charsets.UTF_8))
        override fun getOutputStream(): OutputStream = body
    }
}

package ru.urbelyx.app.network

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import ru.urbelyx.app.model.Permission
import ru.urbelyx.app.model.Scope
import ru.urbelyx.app.model.TaskStatus

/** Разбор запросов и ответов по договору, без сети. Данные выдуманные. */
class PlatformApiTest {
    private data class Sent(val method: String, val url: String, val headers: Map<String, String>, val body: String?)

    private val sent = mutableListOf<Sent>()

    private fun api(status: Int, body: String) = PlatformApi("https://core.example/", "2.0.0") { method, url, headers, payload ->
        sent += Sent(method, url, headers, payload)
        HttpResponse(status, body)
    }

    private val task = """
        {"id":"t-1","orgId":"o-1","workTypeId":null,"title":"Течь в подвале","description":null,
         "address":{"houseId":null,"text":"ул. Учебная, 1","premise":"5","entrance":null},
         "applicantPhone":null,"serviceId":"s-1","status":"assigned","source":{"kind":"call","externalId":"x"},
         "assigneeId":"u-1","needsAttention":true,"attentionReason":"unknown_topic","quiet":false,"escalationLevel":2,
         "escalatedAt":null,"startedAt":null,"dueAt":"2026-12-20T10:00:00Z","externalDueAt":null,
         "receivedAt":"2026-12-20T07:00:00Z","emergencyGroup":null,"externalState":"dispatcher_closed",
         "resultNote":null,"createdAt":"2026-12-20T07:00:00Z","closedAt":null}
    """.trimIndent()

    @Test fun loginSendsClientAndheadersWithoutToken() {
        val session = api(200, """{"token":"k","expiresAt":"2027-01-19T00:00:00Z","mustChangePassword":true}""").login("ivan.test", "secret")
        assertEquals("k", session.token)
        assertTrue(session.mustChangePassword)
        val request = sent.single()
        assertEquals("POST", request.method)
        assertEquals("https://core.example/auth/login", request.url)
        assertTrue(request.body!!.contains("\"client\":\"android\""))
        assertNull(request.headers["Authorization"])
    }

    @Test fun meParsesGrantsAndScopes() {
        val me = api(200, """{"userId":"u-1","orgId":"o-1","name":"Тест Мастер","roles":["master"],
            "grants":[{"permission":"tasks.view","scope":"service"},{"permission":"tasks.view","scope":"own"},{"permission":"x","scope":"weird"}]}""").me("k")
        assertEquals(Scope.SERVICE, me.scopeOf(Permission.TASKS_VIEW))
        assertEquals(2, me.grants.size)
        assertEquals("Bearer k", sent.single().headers["Authorization"])
    }

    @Test fun taskNullsStayNull() {
        val t = api(200, task).task("k", "t-1")
        assertNull(t.workTypeId)
        assertNull(t.description)
        assertEquals(TaskStatus.ASSIGNED, t.status)
        assertEquals("call", t.sourceKind)
        assertEquals("ул. Учебная, 1, кв. 5", t.address.line())
        assertEquals(2, t.escalationLevel)
    }

    @Test fun actionWithoutBodyHasNoContentType() {
        api(200, task).start("k", "t-1")
        val request = sent.single()
        assertEquals("https://core.example/tasks/t-1/start", request.url)
        assertNull(request.body)
        assertFalse(request.headers.containsKey("Content-Type"))
    }

    @Test fun listUsesContractQuery() {
        api(200, """{"items":[$task],"nextCursor":"c2"}""").tasks("k", TaskFilter(status = TaskStatus.NEW, emergency = true), cursor = "c 1", limit = 200)
        assertEquals("https://core.example/tasks?status=new&emergency=true&cursor=c+1&limit=200", sent.single().url)
    }

    @Test fun errorKeepsServerMessage() {
        try {
            api(409, """{"code":"conflict","message":"Из статуса done действие start невозможно","requestId":"r1"}""").start("k", "t-1")
            fail()
        } catch (e: ApiError) {
            assertTrue(e.conflict)
            assertEquals("Из статуса done действие start невозможно", e.message)
            assertEquals("r1", e.requestId)
        }
    }

    @Test fun networkFailureBecomesOffline() {
        val api = PlatformApi("https://core.example", "2.0.0") { _, _, _, _ -> throw java.net.SocketTimeoutException() }
        try { api.me("k"); fail() } catch (e: ApiError) { assertTrue(e.offline) }
    }

    @Test fun createSendsOnlyFilledFields() {
        api(201, task).createTask("k", ru.urbelyx.app.model.NewTask("w-1", " Течь ", "", "h-1", "ул. Учебная, 1", "5", " ", null))
        val body = org.json.JSONObject(sent.single().body!!)
        assertEquals("Течь", body.getString("title"))
        assertFalse(body.has("description"))
        assertFalse(body.has("applicantPhone"))
        val address = body.getJSONObject("address")
        assertEquals("h-1", address.getString("houseId"))
        assertEquals("5", address.getString("premise"))
        assertFalse(address.has("entrance"))
    }

    @Test fun housesSkipInactive() {
        val list = api(200, """{"items":[{"id":"h-1","addressText":"ул. Учебная, 1","active":true,"serviceId":null},
            {"id":"h-2","addressText":"ул. Учебная, 2","active":false}]}""").houses("k", "учебная")
        assertEquals(listOf("h-1"), list.map { it.id })
        assertEquals("https://core.example/houses?q=%D1%83%D1%87%D0%B5%D0%B1%D0%BD%D0%B0%D1%8F&limit=20", sent.single().url)
    }

    @Test fun dutyNowAndNotices() {
        val shifts = api(200, """{"items":[{"id":"d-1","serviceId":"s-1","personId":"u-2","startsAt":"2026-12-20T00:00:00Z","endsAt":"2026-12-21T00:00:00Z"}]}""").dutyNow("k", "s-1")
        assertEquals("u-2", shifts.single().personId)
        assertEquals("https://core.example/services/s-1/duty/now", sent.last().url)
        val notices = api(200, """{"items":[{"id":"n-1","houseId":null,"addressText":"ул. Учебная, 1","title":"Отключение воды","text":null,
            "status":"draft","source":{"kind":"call"},"receivedAt":"2026-12-20T07:00:00Z","untilAt":null,"createdAt":"2026-12-20T07:00:00Z"}]}""").notices("k")
        assertNull(notices.single().text)
        assertNull(notices.single().untilAt)
    }
}

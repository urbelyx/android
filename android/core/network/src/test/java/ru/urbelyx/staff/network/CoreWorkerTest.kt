package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.ME
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

class CoreWorkerTest {
    private val worker = CoreStub.me("self.view" to "own", "tasks.view" to "own", "tasks.complete" to "own")

    @Test
    fun workerSignsInAndWorksTaskThroughCoreRoutes() {
        val stub = CoreStub(mapOf(
            "POST /auth/login" to (200 to """{"token":"w-1","expiresAt":"2030-01-01T00:00:00Z","mustChangePassword":false,"mustSetUpSecondFactor":false}"""),
            "GET /me" to (200 to worker),
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned")}]}"""),
            "POST /tasks/$TASK/start" to (200 to CoreStub.task("in_progress")),
            "POST /tasks/$TASK/notes" to (201 to """{"id":"n"}"""),
            "GET /tasks/$TASK" to (200 to CoreStub.task("in_progress")),
            "POST /tasks/$TASK/photos" to (201 to """{"id":"55555555-5555-4555-8555-555555555555"}"""),
            "POST /tasks/$TASK/complete" to (200 to CoreStub.task("done", ""","resultNote":"Заменил кран"""")),
            "POST /auth/logout" to (204 to ""),
        ))
        val api = WorkerApi(ROOT, appVersionName = "2.0.0") { stub.open(it) }
        val login = StaffAppLoginApi(ROOT, "2.0.0") { stub.open(it) }.login("worker.1", "secret-pass")
        assertEquals("worker", login.accountType)
        val session = login.workerSession!!
        assertEquals(ME, session.login)
        assertEquals("Иван", session.displayName)

        val list = api.applications(session.token)
        assertEquals(41L, list.single().id)
        assertEquals("№41", list.single().publicNumber)
        assertEquals("new", list.single().status)
        assertEquals("ЖЭУ-1", list.single().departmentName)
        assertEquals("ул. Учебная, 1, кв. 5", list.single().address)
        assertEquals("in_progress", api.start(session.token, 41, "start-key").status)
        api.reportProgress(session.token, 41, "progress-key", "Жду прокладку")
        api.uploadPhoto(session.token, 41, "photo-key", "image/jpeg", byteArrayOf(1, 2, 3))
        val done = api.complete(session.token, 41, "complete-key", "Заменил кран")
        assertEquals("awaiting_review", done.status)
        assertEquals("pending", done.completionReportState)
        api.logout(session.token)

        val calls = stub.calls.associateBy { "${it.requestMethod} ${it.url.path}" }
        assertTrue(stub.paths().contains("GET /tasks?assigneeId=$ME&status=assigned&status=in_progress&status=done&sort=due&limit=200"))
        assertEquals("start-key", calls["POST /tasks/$TASK/start"]!!.getRequestProperty("Idempotency-Key"))
        assertEquals(3, JSONObject(calls["POST /tasks/$TASK/start"]!!.text()).getInt("expectedVersion"))
        assertEquals("Жду прокладку", JSONObject(calls["POST /tasks/$TASK/notes"]!!.text()).getString("text"))
        assertEquals("image/jpeg", calls["POST /tasks/$TASK/photos"]!!.getRequestProperty("Content-Type"))
        assertEquals("Заменил кран", JSONObject(calls["POST /tasks/$TASK/complete"]!!.text()).getString("note"))
        assertEquals("android", JSONObject(calls["POST /auth/login"]!!.text()).getString("client"))
        assertEquals("2.0.0", calls["POST /auth/login"]!!.getRequestProperty("X-App-Version"))
        assertEquals("application/json; charset=utf-8", calls["POST /auth/logout"]!!.getRequestProperty("Content-Type"))
        assertEquals("{}", calls["POST /auth/logout"]!!.text())
    }

    @Test
    fun returnedTaskShowsWhatToFix() {
        val stub = CoreStub(mapOf(
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned", ""","returnReason":"Нет фото","transferReason":"Нужна замена трубы"""")}]}"""),
            "GET /tasks/$TASK" to (200 to CoreStub.task("assigned", ""","returnReason":"Нет фото","transferReason":"Нужна замена трубы"""")),
            "GET /tasks/$TASK/photos" to (200 to """{"items":[]}"""),
        ))
        val details = WorkerApi(ROOT) { stub.open(it) }.application("w-2", 41).application
        assertEquals("needs_clarification", details.status)
        assertEquals("returned", details.completionReportState)
        assertEquals("Нет фото", details.completionReviewNote)
        assertEquals("Нужна замена трубы", details.transferReason)
        assertEquals("Нужна замена трубы", CoreTasks.toForeman(JSONObject(CoreStub.task("new", ""","transferReason":"Нужна замена трубы""""))).transferReason)
    }

    @Test
    fun residentPhoneComesOnlyWithTheTaskItself() {
        val mine = CoreStub(mapOf(
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned", ""","applicantPhone":"+70000000001"""")}]}"""),
            "GET /me" to (200 to worker),
        ))
        assertEquals("+70000000001", WorkerApi(ROOT) { mine.open(it) }.applications("w-7").single().residentPhone)
        // Прежнему исполнителю ядро заявку не отдаёт совсем, а без номера в ответе кнопке взяться неоткуда.
        val hidden = CoreStub(mapOf(
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned", ""","applicantPhone":null""")}]}"""),
            "GET /me" to (200 to worker),
        ))
        assertEquals("", WorkerApi(ROOT) { hidden.open(it) }.applications("w-8").single().residentPhone)
    }

    @Test
    fun staleVersionKeepsCoreCode() {
        val stub = CoreStub(mapOf(
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned")}]}"""),
            "POST /tasks/$TASK/start" to (409 to """{"code":"stale_version","message":"Задачу уже изменили"}"""),
        ))
        val failure = assertThrows(WorkerApiException::class.java) { WorkerApi(ROOT) { stub.open(it) }.start("w-3", 41, "k") }
        assertEquals(409, failure.status)
        assertEquals("stale_version", failure.code)
    }

    /** Заявку, которой нет в списке, телефон считает чужой и стирает, поэтому список нужен весь. */
    @Test
    fun workerGetsEveryPageOfOwnTasks() {
        val own = "/tasks?assigneeId=$ME&status=assigned&status=in_progress&status=done&sort=due&limit=200"
        val second = CoreStub.task("in_progress").replace(TASK, "99999999-1111-4111-8111-111111111111").replace("\"number\":41", "\"number\":9170")
        val stub = CoreStub(mapOf(
            "GET /me" to (200 to CoreStub.me("tasks.complete" to "own")),
            "GET $own" to (200 to """{"items":[${CoreStub.task("assigned")}],"total":2,"nextCursor":"дальше"}"""),
            "GET $own&cursor=${CoreHttp.q("дальше")}" to (200 to """{"items":[$second],"total":2,"nextCursor":null}"""),
        ))
        assertEquals(listOf(41L, 9170L), WorkerApi(ROOT) { stub.open(it) }.applications("w-9170").map { it.id })
    }

    @Test
    fun requiredUpdateIsReported() {
        val stub = CoreStub(mapOf("GET /tasks" to (426 to """{"code":"app_update_required","message":"Обновитесь",
            "update":{"platform":"android","latestBuild":9,"latestVersion":"2.1.0","minBuild":9,"downloadUrl":"https://core.example.test/a.apk","sha256":"${"a".repeat(64)}"}}""")))
        var update: StaffAppUpdate? = null
        CoreClient.appBuild = 7
        val api = WorkerApi(ROOT, onAppUpdate = { update = it }) { stub.open(it) }
        assertEquals(426, assertThrows(WorkerApiException::class.java) { api.start("w-4", 999, "k") }.status)
        assertEquals("2.1.0", update?.version)
        assertTrue(update!!.mandatory)
        assertEquals("7", stub.calls.first().getRequestProperty("X-App-Build"))
        CoreClient.appBuild = 0
    }

    @Test
    fun pushGoesToMeDeviceAndRuStoreIsSkipped() {
        val stub = CoreStub(mapOf("PUT /me/device" to (204 to ""), "DELETE /me/device" to (204 to "")))
        val api = WorkerApi(ROOT) { stub.open(it) }
        assertTrue(api.registerPushDevice("w-5", "fcm", "f".repeat(30)))
        assertEquals(false, api.registerPushDevice("w-5", "rustore", "r".repeat(30)))
        api.unregisterPushDevice("w-5")
        assertEquals(listOf("PUT /me/device", "DELETE /me/device"), stub.paths())
        assertEquals("fcm", JSONObject(stub.calls.first().text()).getString("provider"))
    }

    @Test
    fun codeLoginAndSecondStep() {
        val stub = CoreStub(mapOf(
            "POST /auth/code" to (200 to """{"token":"w-6","expiresAt":"x","mustChangePassword":false,"mustSetUpSecondFactor":false}"""),
            "GET /me" to (200 to worker),
        ))
        val api = StaffAppLoginApi(ROOT) { stub.open(it) }
        assertNotNull(api.loginWithCode("URBELYX-STAFF-LOGIN:12345678").workerSession)
        assertEquals("12345678", JSONObject(stub.calls.first().text()).getString("code"))
        assertEquals("invalid_code_format", assertThrows(StaffAppLoginException::class.java) { api.loginWithCode("12") }.code)

        val second = CoreStub(mapOf("POST /auth/login" to (401 to """{"code":"second_factor_required","message":"Нужен код"}""")))
        val failure = assertThrows(StaffAppLoginException::class.java) { StaffAppLoginApi(ROOT) { second.open(it) }.login("chief", "pass") }
        assertEquals("totp_required", failure.code)
        assertNotNull(failure.challengeToken)
        assertNull(JSONObject(second.calls.first().text()).optString("code").takeIf { it.isNotBlank() })
    }

    @Test
    fun rejectsNonHttpsServerAddress() {
        assertThrows(IllegalArgumentException::class.java) { WorkerApi("http://core.example.test") }
    }

    /** Заявку передали: прежний исполнитель карточку уже не видит, но запись принята и повторять её не нужно. */
    @Test
    fun noteOfAFormerPerformerGoesByRememberedTask() {
        val stub = CoreStub(mapOf("POST /tasks/$TASK/notes" to (201 to "{}")))
        assertEquals(null, WorkerApi(ROOT) { stub.open(it) }.reportProgress("w-9", 987654, "progress-key", "Пахнет газом", TASK))
        assertEquals(listOf("POST /tasks/$TASK/notes"), stub.paths().take(1))
    }
}

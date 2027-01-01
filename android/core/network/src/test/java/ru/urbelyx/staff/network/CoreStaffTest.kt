package ru.urbelyx.staff.network

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.CoreStub.Companion.PERSON
import ru.urbelyx.staff.network.CoreStub.Companion.ROOT
import ru.urbelyx.staff.network.CoreStub.Companion.SERVICE
import ru.urbelyx.staff.network.CoreStub.Companion.TASK

class CoreStaffTest {
    private val NOTE = "66666666-6666-4666-8666-666666666661"
    private val chief = CoreStub.me(
        "self.view" to "own", "tasks.view" to "service", "tasks.assign" to "service", "tasks.confirm" to "service",
        "tasks.resolve" to "service", "people.view" to "service", "people.manage" to "service",
    )

    private fun stub(extra: Map<String, Pair<Int, String>> = emptyMap()) = CoreStub(mapOf(
        "POST /auth/login" to (200 to """{"token":"c-1","expiresAt":"x","mustChangePassword":false,"mustSetUpSecondFactor":false}"""),
        "GET /me" to (200 to chief),
        "GET /tasks" to (200 to """{"items":[${CoreStub.task("done")}]}"""),
    ) + extra)

    @Test
    fun chiefGetsQueueAndReviewRightsFromGrants() {
        val core = stub()
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("chief", "pass").staffSession!!
        assertTrue("queue.read" in session.capabilities)
        assertTrue("application.update" in session.capabilities)
        assertTrue("application.completion_review" in session.capabilities)
        assertTrue(session.hasModule("workers"))
        assertEquals(listOf(CoreIds.number(SERVICE)), session.departmentIds)

        val api = StaffMobileApi(ROOT) { core.open(it) }
        assertEquals("ЖЭУ-1", api.departments(session.token).single().name)
        val queue = api.wholeQueue(session.token, CoreIds.number(SERVICE), "awaiting_review").items
        assertEquals("awaiting_review", queue.single().status)
        assertTrue(core.paths().contains("GET /tasks?serviceId=$SERVICE&sort=due&status=done&limit=200"))
    }

    /** Б6: мастер ЖЭУ-1, в соседней службе работник. Где действует право, называет ядро. */
    @Test
    fun rightsActOnlyInServicesNamedByCore() {
        val other = "55555555-5555-4555-8555-555555555555"
        fun me(where: String) = """{"userId":"${CoreStub.ME}","orgId":"o","name":"Иван","roles":["master"],"grants":[
            {"permission":"tasks.view","scope":"service","serviceIds":[$where]},{"permission":"tasks.assign","scope":"service","serviceIds":[$where]},
            {"permission":"tasks.confirm","scope":"service","serviceIds":[]},{"permission":"tasks.complete","scope":"service","serviceIds":[$where]},
            {"permission":"tasks.create","scope":"service","serviceIds":[$where]},{"permission":"tasks.cancel","scope":"service","serviceIds":[$where]}],
            "memberships":[{"serviceId":"$SERVICE","serviceName":"ЖЭУ-1"},{"serviceId":"$other","serviceName":"Аварийная"}]}"""
        val routes = mutableMapOf("GET /me" to (200 to me("\"$SERVICE\"")))
        val core = CoreStub(routes)
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val session = api.me("two-services")
        val (own, foreign) = CoreIds.number(SERVICE) to CoreIds.number(other)
        assertTrue("application.update" in session.capabilitiesIn(own))
        assertTrue("application.update" !in session.capabilitiesIn(foreign))
        listOf("application.wait", "application.cancel", "application.create").forEach {
            assertTrue(it, it in session.capabilitiesIn(own))
            assertTrue("$it у соседей", it !in session.capabilitiesIn(foreign))
        }
        assertTrue("своя работа есть в обеих", "application.work" in session.capabilitiesIn(foreign))
        assertTrue("пустой список: нигде", "application.completion_review" !in session.capabilitiesIn(own))
        assertTrue(!session.canEverywhere("application.update", listOf(own, foreign)))
        // Замещение началось, пока приложение открыто: права перечитываются, а не берутся из памяти.
        routes["GET /me"] = 200 to me("\"$SERVICE\",\"$other\"")
        assertTrue("application.update" in api.me("two-services").capabilitiesIn(foreign))
    }

    @Test
    fun masterStartsAndCompletesOwnTaskThroughCoreRoutes() {
        val master = CoreStub.me("tasks.view" to "service", "tasks.assign" to "service", "tasks.complete" to "service")
        assertTrue("application.work" in CoreSessions.capabilities(JSONObject(master)))
        assertTrue("application.work" !in CoreSessions.capabilities(JSONObject(chief)))
        val mine = ""","assigneeId":"${CoreStub.ME}","assigneeName":"Иван","applicantPhone":"+70000000001""""
        val core = CoreStub(mapOf(
            "GET /me" to (200 to master),
            "GET /tasks" to (200 to """{"items":[${CoreStub.task("assigned", mine)}]}"""),
            "POST /tasks/$TASK/start" to (200 to CoreStub.task("in_progress", mine)),
            "POST /tasks/$TASK/complete" to (200 to CoreStub.task("done", mine)),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val started = api.startOwn("m-1", 41, "s1")
        assertEquals("in_progress", started.status)
        assertEquals(api.me("m-1").id, started.assigneeUserId)
        assertEquals("+70000000001", started.residentPhone)
        assertEquals("awaiting_review", api.completeOwn("m-1", 41, "Заменил кран", null, "d1").status)
        val done = core.calls.single { it.url.path.endsWith("/complete") }
        assertEquals("Заменил кран", JSONObject(done.text()).getString("note"))
        assertEquals("d1", done.getRequestProperty("Idempotency-Key"))
        assertEquals(3, JSONObject(done.text()).getInt("expectedVersion"))
    }

    @Test
    fun workerIsNotStaff() {
        val core = CoreStub(mapOf(
            "POST /auth/login" to (200 to """{"token":"c-2","expiresAt":"x","mustChangePassword":false,"mustSetUpSecondFactor":false}"""),
            "GET /me" to (200 to CoreStub.me("tasks.view" to "own", "tasks.complete" to "own")),
        ))
        assertEquals("worker", StaffAppLoginApi(ROOT) { core.open(it) }.login("w", "p").accountType)
    }

    @Test
    fun reviewConfirmsOrReturnsWithReason() {
        val core = stub(mapOf(
            "POST /tasks/$TASK/confirm" to (200 to CoreStub.task("closed")),
            "POST /tasks/$TASK/return" to (200 to CoreStub.task("assigned", ""","returnReason":"Нет фото"""")),
            "GET /tasks/$TASK/notes" to (200 to """{"items":[{"id":"$NOTE","kind":"complete","text":"Готово","createdAt":"2030-01-01T01:00:00Z"}]}"""),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val report = CoreIds.number(NOTE)
        assertEquals("closed", api.reviewCompletion("c-3", 41, report, "accept", "", "k1").status)
        assertEquals("needs_clarification", api.reviewCompletion("c-3", 41, report, "return", "Нет фото", "k2").status)
        val returned = core.calls.single { it.url.path.endsWith("/return") }
        assertEquals("Нет фото", JSONObject(returned.text()).getString("reason"))
        assertEquals("k2", returned.getRequestProperty("Idempotency-Key"))
        val empty = runCatching { api.reviewCompletion("c-3", 41, report, "return", "  ", "k3") }.exceptionOrNull() as WorkerApiException
        assertEquals("reason_required", empty.code)
        assertEquals(1, core.calls.count { it.url.path.endsWith("/return") })
    }

    @Test
    fun assigneesComeFromWorkloadAndAssignUsesPersonId() {
        val core = stub(mapOf(
            "GET /tasks/workload" to (200 to """{"items":[{"personId":"$PERSON","name":"Пётр","position":"worker","onDuty":true,"absent":false,"open":2,"inProgress":1}]}"""),
            "POST /tasks/$TASK/assign" to (200 to CoreStub.task("assigned", ""","assigneeId":"$PERSON","assigneeName":"Пётр"""")),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        api.me("c-4")
        val people = api.assignees("c-4", CoreIds.number(SERVICE))
        assertEquals("Пётр", people.single().name)
        assertEquals("2 заявки, на смене", people.single().statusLabel)
        val assigned = api.assign("c-4", 41, people.single().id, "k")
        assertEquals("Пётр", assigned.assigneeName)
        assertEquals(PERSON, JSONObject(core.calls.last().text()).getString("assigneeId"))
    }

    @Test
    fun workerCommandsBecomeCoreRequests() {
        val core = stub(mapOf(
            "GET /people" to (200 to """{"items":[{"id":"$PERSON","name":"Пётр","memberships":[{"serviceId":"$SERVICE"}],"active":true,"hasLogin":true,"roles":["worker"]}]}"""),
            "PUT /people/$PERSON/availability" to (200 to "{}"),
            "POST /absences" to (201 to "{}"),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val id = CoreIds.number(PERSON)
        api.command("c-5", "POST", "/workers/$id/availability", JSONObject().put("availability", "offline"), "k1")
        api.command("c-5", "POST", "/workers/$id/absence", JSONObject().put("kind", "sick").put("from", "2030-01-02").put("to", "2030-01-03"), "k2")
        assertEquals("offline", JSONObject(core.calls.first { it.url.path.endsWith("/availability") }.text()).getString("availability"))
        val absence = JSONObject(core.calls.first { it.url.path == "/absences" }.text())
        assertEquals(PERSON, absence.getString("personId"))
        assertEquals("sick", absence.getString("kind"))
        // С секундами: без них ядро отвечает 400 «Неверный запрос», и больничный не записывался.
        assertTrue(absence.getString("startsAt").startsWith("2030-01-02T00:00:00"))
        assertTrue(absence.getString("endsAt").startsWith("2030-01-04T00:00:00"))
    }

    /** Директору ядро занятость не отдаёт: «Свободен» и нули были бы неправдой. */
    @Test
    fun refusedWorkloadIsNotShownAsFree() {
        val person = """{"id":"$PERSON","name":"Пётр","memberships":[{"serviceId":"$SERVICE"}],"active":true,"hasLogin":true}"""
        val core = stub(mapOf(
            "GET /people?active=true" to (200 to """{"items":[$person,{"id":"$TASK","name":"Директор","memberships":[],"active":true,"hasLogin":true}]}"""),
            "GET /people?serviceId=$SERVICE&active=true" to (200 to """{"items":[$person]}"""),
            "GET /tasks/workload?serviceId=$SERVICE" to (403 to """{"code":"forbidden","message":"Нет прав"}"""),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        api.me("c-refused")
        for (worker in api.workers("c-refused", null) + api.workers("c-refused", CoreIds.number(SERVICE))) {
            assertTrue(worker.tasksHidden)
            assertEquals("На связи", worker.statusLabel)
        }
    }

    /** Без выбранной службы и в карточке все были «Свободен», даже больной и занятый. */
    @Test
    fun workloadIsShownWithoutChosenService() {
        val other = "55555555-5555-4555-8555-555555555555"
        val sick = "66666666-6666-4666-8666-666666666666"
        val people = """{"id":"$PERSON","name":"Пётр","memberships":[{"serviceId":"$SERVICE"},{"serviceId":"$other"}],"active":true,"hasLogin":true}"""
        val core = stub(mapOf(
            "GET /people?active=true" to (200 to """{"items":[$people,{"id":"$sick","name":"Анна","memberships":[{"serviceId":"$other"}],"active":true,"hasLogin":true}]}"""),
            "GET /people/$PERSON" to (200 to people),
            "GET /tasks/workload?serviceId=$SERVICE" to (403 to """{"code":"forbidden","message":"Нет прав"}"""),
            "GET /tasks/workload?serviceId=$other" to (200 to """{"items":[{"personId":"$PERSON","name":"Пётр","absent":false,"open":3,"inProgress":1,"overdue":1},{"personId":"$sick","name":"Анна","absent":true,"open":0,"inProgress":0}]}"""),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        api.me("c-load")
        val (petr, anna) = api.workers("c-load", null)
        assertEquals("3 заявки", petr.statusLabel)
        assertEquals(1, petr.load.overdue)
        assertEquals("Отсутствует", anna.statusLabel)
        assertEquals("одной службы хватило на обоих", 1, core.calls.count { it.url.path == "/tasks/workload" })
        assertEquals("чужая служба не мешает карточке", "3 заявки", api.worker("c-load", petr.id).worker.statusLabel)
    }

    @Test
    fun reportsAreBuiltFromNotes() {
        val core = stub(mapOf(
            "GET /tasks/$TASK" to (200 to CoreStub.task("done")),
            "GET /tasks/$TASK/notes" to (200 to """{"items":[
                {"id":"66666666-6666-4666-8666-666666666661","kind":"complete","text":"Первый","authorName":"Пётр","createdAt":"2030-01-01T01:00:00Z"},
                {"id":"66666666-6666-4666-8666-666666666662","kind":"return","text":"Нет фото","authorName":"Мастер","createdAt":"2030-01-01T02:00:00Z"},
                {"id":"66666666-6666-4666-8666-666666666663","kind":"complete","text":"Второй","authorName":"Пётр","createdAt":"2030-01-01T03:00:00Z"}]}"""),
            "GET /tasks/$TASK/photos" to (200 to """{"items":[
                {"id":"77777777-7777-4777-8777-777777777777","sizeBytes":10,"width":640,"height":480,"noteId":"66666666-6666-4666-8666-666666666663","createdAt":"2030-01-01T03:00:00Z"},
                {"id":"77777777-7777-4777-8777-777777777778","sizeBytes":10,"noteId":"66666666-6666-4666-8666-666666666661","createdAt":"2030-01-01T01:00:00Z"}]}"""),
        ))
        val reports = StaffMobileApi(ROOT) { core.open(it) }.completionReports("c-6", 41)
        assertEquals(listOf("Второй" to "pending", "Первый" to "returned"), reports.map { it.result to it.state })
        assertEquals("Нет фото", reports[1].reviewNote)
        assertEquals(1, reports[0].attachments.size)
        assertEquals(640, reports[0].attachments.single().width)
        assertEquals(1, reports[1].attachments.size)
    }

    @Test
    fun queueCountsComeForAllTabsAtOnce() {
        val base = "GET /tasks?serviceId=$SERVICE&sort=due&limit=1"
        val open = "&status=new&status=assigned&status=in_progress&status=done"
        val core = stub(mapOf(
            "$base$open" to (200 to """{"items":[],"total":6}"""),
            "$base&status=new" to (200 to """{"items":[],"total":1}"""),
            "$base$open&escalated=true" to (200 to """{"items":[],"total":4}"""),
            "$base&status=done" to (200 to """{"items":[],"total":2}"""),
        ))
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("chief", "pass").staffSession!!
        val counts = StaffMobileApi(ROOT) { core.open(it) }.queueCounts(session.token, CoreIds.number(SERVICE))
        assertEquals(mapOf("active" to 6, "new" to 1, "urgent" to 4, "awaiting_review" to 2), counts)
    }

    @Test
    fun queueCountsInOneRequestFromCore027() {
        val core = stub(mapOf(
            "GET /tasks/counts?serviceId=$SERVICE" to (200 to """{"open":4,"awaitingConfirm":2,"new":1,"escalated":3,"unassigned":0,"needsAttention":0,"overdue":0,"inProgress":0,"emergency":0,"mine":0}"""),
        ))
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("chief", "pass").staffSession!!
        val counts = StaffMobileApi(ROOT) { core.open(it) }.queueCountsAtOnce(session.token, CoreIds.number(SERVICE))
        assertEquals(mapOf("active" to 6, "new" to 1, "urgent" to 3, "awaiting_review" to 2), counts)
    }

    @Test
    fun allServicesComeWholeAndWithoutServiceFilter() {
        val open = "&status=new&status=assigned&status=in_progress&status=done"
        val second = CoreStub.task("new", ""","hazard":"gas","emergency":true""").replace("\"number\":41", "\"number\":42")
        val core = CoreStub(mapOf(
            "GET /tasks?sort=due$open&limit=200" to (200 to """{"items":[${CoreStub.task("new")}],"total":2,"nextCursor":"next"}"""),
            "GET /tasks?sort=due$open&limit=200&cursor=next" to (200 to """{"items":[${CoreStub.task("new")},$second],"total":2,"nextCursor":null}"""),
            "GET /tasks/counts" to (200 to """{"open":2,"awaitingConfirm":0,"new":2,"escalated":0,"waiting":3}"""),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val queue = api.wholeQueue("all-1", ALL_SERVICES)
        assertEquals("авария со второй страницы на месте, повтор один", listOf(41L, 42L), queue.items.map { it.id })
        assertEquals(StaffPriority.EMERGENCY, queue.items.last().priority)
        assertEquals(null, queue.cutFrom)
        assertEquals(2, api.queueCountsAtOnce("all-1", ALL_SERVICES)!!["active"])
        assertEquals(3, api.queueCountsAtOnce("all-1", ALL_SERVICES)!![WAITING_FILTER])
        assertTrue(core.paths().none { "serviceId" in it })
    }

    @Test
    fun hugeQueueSaysHowManyAreNotShown() {
        val core = CoreStub(mapOf("GET /tasks" to (200 to """{"items":[${CoreStub.task("new")}],"total":1500,"nextCursor":"more"}""")))
        val queue = StaffMobileApi(ROOT) { core.open(it) }.wholeQueue("all-2", ALL_SERVICES)
        assertEquals(1500, queue.cutFrom)
        assertEquals(5, core.calls.size)
    }

    @Test
    fun allServicesOnlyWithOrganizationWideView() {
        assertTrue("queue.all_services" in CoreSessions.capabilities(JSONObject(CoreStub.me("tasks.view" to "org"))))
        assertTrue("queue.all_services" !in CoreSessions.capabilities(JSONObject(CoreStub.me("tasks.view" to "service"))))
    }

    @Test
    fun olderCoreWithoutNewCountsFallsBack() {
        val core = stub(mapOf(
            "GET /tasks/counts?serviceId=$SERVICE" to (200 to """{"open":4,"awaitingConfirm":2,"unassigned":0}"""),
        ))
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("chief", "pass").staffSession!!
        assertEquals(null, StaffMobileApi(ROOT) { core.open(it) }.queueCountsAtOnce(session.token, CoreIds.number(SERVICE)))
    }

    @Test
    fun panelLoginRequestsComeOnlyToTrustedPhone() {
        val core = stub(mapOf(
            "GET /me/login-requests" to (200 to """{"items":[{"id":"7b4f2c1a-0d3e-4c2b-9a51-2f6d8e9b0c11","client":"web","ip":"10.0.0.5","where":"Панель, Chrome, Windows","choices":["17","42","88"],"createdAt":"x","expiresAt":"y"}]}"""),
            "POST /me/login-requests/7b4f2c1a-0d3e-4c2b-9a51-2f6d8e9b0c11" to (204 to ""),
        ))
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("chief", "pass").staffSession!!
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val request = api.loginRequests(session.token).single()
        assertEquals("Панель, Chrome, Windows", request.where)
        assertEquals(listOf("17", "42", "88"), request.choices)
        api.decideLogin(session.token, request.id, "42")
        assertTrue(core.paths().contains("POST /me/login-requests/7b4f2c1a-0d3e-4c2b-9a51-2f6d8e9b0c11"))

        val untrusted = stub(mapOf("GET /me/login-requests" to (403 to """{"code":"forbidden","message":"Нет доступа"}""")))
        val s2 = StaffAppLoginApi(ROOT) { untrusted.open(it) }.login("chief", "pass").staffSession!!
        assertTrue(StaffMobileApi(ROOT) { untrusted.open(it) }.loginRequests(s2.token).isEmpty())
    }

    @Test
    fun residentReplyAndAiFollowCoreGrantsAndOrgSwitches() {
        val off = CoreSessions.capabilities(org.json.JSONObject(chief))
        assertTrue("application.resident_reply" !in off)
        assertTrue(CoreSessions.modules(org.json.JSONObject(chief)).none { it.id == "ai" })

        val on = org.json.JSONObject(chief).put("features", org.json.JSONObject().put("residentReplies", true).put("aiSuggestions", true).put("messengerLogin", false))
        assertTrue("application.resident_reply" in CoreSessions.capabilities(on))
        assertTrue(CoreSessions.modules(on).any { it.id == "ai" })

        // Без права назначать (например, директор только смотрит) — ни ответа, ни подсказок, даже при включённых галочках.
        val viewer = org.json.JSONObject(CoreStub.me("tasks.view" to "org")).put("features", on.getJSONObject("features"))
        assertTrue("application.resident_reply" !in CoreSessions.capabilities(viewer))
        assertTrue(CoreSessions.modules(viewer).none { it.id == "ai" })
    }

    @Test
    fun debtsSectionLooksLikeTheOldOneOverCorePremises() {
        val director = CoreStub.me("tasks.view" to "org", "debts.view" to "org")
        val core = CoreStub(mapOf(
            "POST /auth/login" to (200 to """{"token":"c-debts","expiresAt":"x","mustChangePassword":false,"mustSetUpSecondFactor":false}"""),
            "GET /me" to (200 to director),
            "GET /services" to (200 to """{"items":[{"id":"${CoreStub.SERVICE}","title":"ЖЭУ-1"}]}"""),
            "GET /debts/premises" to (200 to """{"period":"2026-11","total":2,"items":[
                {"houseId":"h1","address":"Ленина, 5","premise":"12","serviceName":"ЖЭУ-1","amount":15234.5,"months":14,"powerOffSince":"2026-10-03"},
                {"houseId":null,"address":"","premise":null,"serviceName":null,"amount":800,"months":3,"powerOffSince":null}]}"""),
        ))
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("director", "pass").staffSession!!
        val module = session.modules.single { it.id == "debts" }
        assertEquals("Должники", module.title)
        assertTrue(module.isServerView)
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val page = api.sectionView(session.token, "debts", "ленина 5 кв 12")
        assertEquals("debtors", page.filter)
        assertTrue(core.paths().any { it.startsWith("GET /debts/premises?minMonths=3&sort=amount&limit=50&q=") })
        val first = page.items.first()
        assertEquals("Ленина, 5, кв. 12", first.title)
        assertTrue(first.subtitle!!.startsWith("Долг 15") && first.subtitle!!.endsWith("₽ · 14 месяцев"))
        assertEquals("Свет отключён", first.badge?.text)
        assertEquals("Дом не найден в реестре", page.items[1].title)
        assertEquals(null, page.nextOffset)
        val detail = api.sectionItem(session.token, "debts", first.id)
        assertEquals("03.10.2026", detail.fields.single { it.label == "Свет отключён с" }.value)
    }

    @Test
    fun debtsTabsAndCardFollowCoreFiltersAndPremiseNumber() {
        val core = CoreStub(mapOf(
            "POST /auth/login" to (200 to """{"token":"c-debts-2","expiresAt":"x","mustChangePassword":false,"mustSetUpSecondFactor":false}"""),
            "GET /me" to (200 to CoreStub.me("tasks.view" to "org", "debts.view" to "org")),
            "GET /services" to (200 to """{"items":[{"id":"${CoreStub.SERVICE}","title":"ЖЭУ-1"}]}"""),
            "GET /debts/premises" to (200 to """{"total":1,"items":[{"id":"pr-77","houseId":"h1","address":"Ленина, 5","premise":"12","amount":0,"months":0,"powerOffSince":"2026-10-03","firstSeenAt":"2026-12-11"}]}"""),
            "GET /debts/premises/pr-77" to (200 to """{"id":"pr-77","address":"Ленина, 5","premise":"12","amount":0,"months":0,"powerOffSince":"2026-10-03","firstSeenAt":"2026-12-11","entrance":"2","floor":"4","period":"2026-11"}"""),
        ))
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("director", "pass").staffSession!!
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val power = api.sectionView(session.token, "debts", "", "power")
        assertEquals(listOf("debtors", "power", "fresh", "all"), power.filters.map { it.id })
        assertTrue(core.paths().any { it == "GET /debts/premises?power=off&sort=amount&limit=50" })
        api.sectionView(session.token, "debts", "", "fresh")
        assertTrue(core.paths().any { it == "GET /debts/premises?newDays=7&minMonths=1&sort=seen&limit=50" })
        val item = power.items.single()
        assertEquals("ppr-77", item.id)
        val card = api.sectionItem(session.token, "debts", item.id)
        assertTrue(core.paths().contains("GET /debts/premises/pr-77"))
        assertEquals("2", card.fields.single { it.label == "Подъезд" }.value)
        assertEquals("11.12.2026", card.fields.single { it.label == "В реестре с" }.value)
    }

    @Test
    fun offlineDecisionGoesOnlyForTheReportThePersonSaw() {
        val newer = "66666666-6666-4666-8666-666666666669"
        val core = stub(mapOf(
            "GET /tasks/$TASK/notes" to (200 to """{"items":[
                {"id":"$NOTE","kind":"complete","text":"Первый","createdAt":"2030-01-01T01:00:00Z"},
                {"id":"$newer","kind":"complete","text":"Второй","createdAt":"2030-01-01T03:00:00Z"}]}"""),
            "POST /tasks/$TASK/confirm" to (200 to CoreStub.task("closed")),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        api.wholeQueue("c-6", CoreIds.number(SERVICE))
        val stale = runCatching { api.reviewCompletion("c-6", 41, CoreIds.number(NOTE), "accept", "", "k-old") }.exceptionOrNull() as WorkerApiException
        assertEquals(409, stale.status)
        assertEquals("stale_report", stale.code)
        assertTrue(core.calls.none { it.url.path.endsWith("/confirm") })
        assertEquals("closed", api.reviewCompletion("c-6", 41, CoreIds.number(newer), "accept", "", "k-new").status)
        // Пока решение ждало сети, жителю стало опасно: уходит версия, которую человек видел, а не прочитанная перед отправкой.
        api.reviewCompletion("c-6", 41, CoreIds.number(newer), "accept", "", "k-seen", seenVersion = 2)
        assertEquals(2, JSONObject(core.calls.last().text()).getInt("expectedVersion"))
    }

    /** Работник сдал отчёт заново, пока начальник писал причину возврата: новый отчёт не трогаем, но опасность из слов доходит до ядра. */
    @Test
    fun wordsOfARefusedReturnStillReachTheCore() {
        val reports = "GET /tasks/$TASK/notes" to (200 to """{"items":[{"id":"66666666-6666-4666-8666-666666666669","kind":"complete","text":"Второй","createdAt":"2030-01-01T03:00:00Z"}]}""")
        fun refused(answer: Pair<Int, String>): Pair<CoreStub, WorkerApiException> {
            val core = stub(mapOf(reports, "POST /tasks/$TASK/return" to answer))
            val api = StaffMobileApi(ROOT) { core.open(it) }
            api.wholeQueue("c-7", CoreIds.number(SERVICE))
            return core to runCatching { api.reviewCompletion("c-7", 41, CoreIds.number(NOTE), "return", " Пахнет газом ", "key-return", seenVersion = 3) }.exceptionOrNull() as WorkerApiException
        }
        val (core, heard) = refused(409 to """{"code":"stale_version","message":"Заявку уже изменили","requestId":"r","dangerHeard":true}""")
        val sent = JSONObject(core.calls.last().text())
        assertEquals("Пахнет газом", sent.getString("reason"))
        assertEquals("заведомо прежняя версия: новый отчёт не вернуть", 1, sent.getInt("expectedVersion"))
        assertEquals("key-return-words", core.calls.last().getRequestProperty("Idempotency-Key"))
        assertEquals(listOf<Any>(409, "stale_report", true), listOf(heard.status, heard.code, heard.dangerHeard))
        assertTrue(heard.message.startsWith("Работник прислал новый отчёт") && heard.message.endsWith(WorkerApiException.HEARD))

        val (_, plain) = refused(409 to """{"code":"stale_version","message":"Заявку уже изменили","requestId":"r"}""")
        assertEquals(listOf<Any>("stale_report", false), listOf(plain.code, plain.dangerHeard))
        assertTrue(!plain.message.contains(WorkerApiException.HEARD))

        val (_, before) = refused(409 to """{"code":"stale_version","message":"Устарело. ${WorkerApiException.HEARD_BEFORE}","requestId":"r"}""")
        assertEquals(listOf<Any>("stale_report", false), listOf(before.code, before.dangerHeard))
        assertTrue(before.message.contains(WorkerApiException.HEARD_BEFORE))

        // Ядро не ответило по существу: отказом это не считаем, иначе решение ушло бы из очереди вместе со словами.
        listOf(401, 429, 503).forEach { assertEquals(it, refused(it to """{"code":"x","message":"x"}""").second.status) }
    }

    @Test
    fun lostConnectionKeepsTheWordsInTheQueue() {
        val core = stub(mapOf("GET /tasks/$TASK/notes" to (200 to """{"items":[]}""")))
        val api = StaffMobileApi(ROOT) { url -> if (url.path.endsWith("/return")) throw java.io.IOException("нет связи") else core.open(url) }
        api.wholeQueue("c-8", CoreIds.number(SERVICE))
        assertTrue(runCatching { api.reviewCompletion("c-8", 41, CoreIds.number(NOTE), "return", "Пахнет газом", "key-return") }.exceptionOrNull() is java.io.IOException)
    }

    @Test
    fun offlineAssignmentCarriesTheVersionThePersonSaw() {
        val core = stub(mapOf(
            "GET /tasks/workload" to (200 to """{"items":[{"personId":"$PERSON","name":"Пётр","position":"worker","onDuty":true,"absent":false,"open":0,"inProgress":0}]}"""),
            "POST /tasks/$TASK/assign" to (200 to CoreStub.task("assigned", ""","assigneeId":"$PERSON"""")),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        api.me("c-7")
        val person = api.assignees("c-7", CoreIds.number(SERVICE)).single().id
        api.wholeQueue("c-7", CoreIds.number(SERVICE))
        assertEquals(3, api.seenVersion(41))
        api.assign("c-7", 41, person, "k-a", seenVersion = 2)
        assertEquals(2, JSONObject(core.calls.last().text()).getInt("expectedVersion"))
        api.assign("c-7", 41, person, "k-b")
        assertEquals(3, JSONObject(core.calls.last().text()).getInt("expectedVersion"))
    }

    @Test
    fun aiDecisionAfterRestartFindsTheSuggestionAgain() {
        val suggestion = "88888888-8888-4888-8888-888888888888"
        val core = stub(mapOf(
            "GET /ai/suggestions" to (200 to """{"items":[{"id":"$suggestion","taskNumber":41,"kind":"work_type","text":"Сменить вид работ?"}]}"""),
            "POST /ai/suggestions/$suggestion/decision" to (200 to """{"status":"accepted"}"""),
        ))
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val number = CoreIds.number(suggestion)
        CoreIds.clear() // как после перезапуска: сопоставления номеров в памяти нет
        assertEquals("accepted", api.decideAiSuggestion("c-8", number, accept = true))
        assertTrue(core.paths().contains("GET /ai/suggestions"))
    }

    @Test
    fun archiveShowsContactsAndReferralAsSeparateResults() {
        fun closed(extra: String) = JSONObject("""{"id":"$TASK","number":41,"version":2,"status":"closed","title":"Течь","address":{"text":"ул. Учебная, 1"},$extra}""")
        assertEquals("Предоставлены контакты", CoreArchive.badge(closed(""""resolution":"contacts_given"""")).text)
        assertEquals("Передано другой организации", CoreArchive.badge(closed(""""resolution":"passed_to_partner"""")).text)
        assertEquals("Закрыта без выезда", CoreArchive.badge(closed(""""resolution":"consultation"""")).text)
        // Ремонтом не считается: отчёт не «принят».
        assertEquals("", CoreTasks.reportState(closed(""""resolution":"contacts_given"""")))
    }

    @Test
    fun archiveSectionListsClosedTasksAndPagesByCoreCursor() {
        val closed = CoreStub.task("closed", ""","closedAt":"2030-01-02T05:00:00Z","assigneeName":"Пётр","resultNote":"Заменили кран"""")
        val core = stub(mapOf(
            "GET /tasks" to (200 to """{"items":[$closed],"total":2,"nextCursor":"c2"}"""),
            "GET /tasks/$TASK" to (200 to closed),
        ))
        val session = StaffAppLoginApi(ROOT) { core.open(it) }.login("chief", "pass").staffSession!!
        assertEquals("Архив", session.modules.single { it.id == "archive" }.title)
        val api = StaffMobileApi(ROOT) { core.open(it) }
        val first = api.sectionView(session.token, "archive", "41")
        assertTrue(core.paths().any { it == "GET /tasks?status=closed&status=cancelled&limit=50&q=41" })
        assertEquals("№41 · Течь: стояк", first.items.single().title)
        assertEquals(listOf("ЖЭУ-1 · Пётр", "Закрыта 02.01.2030 10:00"), first.items.single().lines)
        assertEquals(1, first.nextOffset)
        api.sectionView(session.token, "archive", "41", offset = 1)
        assertTrue(core.paths().any { it.endsWith("&q=41&cursor=c2") })
        val card = api.sectionItem(session.token, "archive", "41")
        assertEquals("Заменили кран", card.fields.single { it.label == "Отчёт" }.value)
        // Исполнитель (только свои задачи) архива не видит.
        val worker = org.json.JSONObject(CoreStub.me("tasks.view" to "own", "tasks.complete" to "own"))
        assertTrue(CoreSessions.modules(worker).none { it.id == "archive" })
    }
}

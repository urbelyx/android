package ru.urbelyx.staff.network

import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

data class StaffMobileSession(
    val token: String,
    val id: Long,
    val login: String,
    val displayName: String,
    val capabilities: Set<String>,
    val departmentIds: List<Long>,
    /** Разделы модулей Core, на которые у сотрудника есть права (`GET /me` → `modules`). Неизвестные id приложение пропускает. */
    val modules: List<StaffModule> = emptyList(),
    /** Службы, где действует возможность, если не везде (`serviceIds` из `GET /me`). Нет в списке — действует везде, где есть. */
    val serviceRights: Map<String, Set<Long>> = emptyMap(),
) {
    /** Что можно делать с заявкой или людьми этой службы. Службу ядро не назвало — решит оно само. */
    fun capabilitiesIn(departmentId: Long?): Set<String> =
        if (departmentId == null) capabilities else capabilities.filterTo(mutableSetOf()) { serviceRights[it]?.contains(departmentId) ?: true }

    /** То же для сотрудника нескольких служб: право нужно в каждой. */
    fun canEverywhere(capability: String, departmentIds: List<Long>): Boolean =
        capability in capabilities && departmentIds.all { capability in capabilitiesIn(it) }

    /** Право хватает в одной из служб сотрудника: где нельзя, ядро ответит по каждой заявке отдельно. */
    fun canAnywhere(capability: String, departmentIds: List<Long>): Boolean =
        capability in capabilities && departmentIds.any { capability in capabilitiesIn(it) }

    fun hasModule(id: String): Boolean = modules.any { it.id == id }
}

/**
 * Раздел модуля из `GET /me`. Если сервер прислал пункт меню (`title`), раздел появляется в меню приложения.
 * `screen == "view"` — раздел рисуется универсальным экраном по описанию с сервера, без новой версии приложения.
 */
data class StaffModule(
    val id: String, val version: Int, val capabilities: Set<String>,
    val title: String? = null, val icon: String = "list", val order: Int = 500, val screen: String = "native",
) {
    val isServerView: Boolean get() = screen == "view" && !title.isNullOrBlank()
    /** Раздел панели со своим экраном в приложении («Жители», «Отключения», «Журнал»). */
    val isPanel: Boolean get() = screen == "panel" && !title.isNullOrBlank()
}

/** Универсальный экран раздела (`GET /<id>/view`): список с поиском, отборами и страницами. Формат — Core docs/android-staff-mobile-api.md. */
data class SectionBadge(val text: String, val tone: String)
data class SectionFilter(val id: String, val label: String)
data class SectionItem(val id: String, val title: String, val subtitle: String?, val lines: List<String>, val badge: SectionBadge?)
data class SectionPage(
    val title: String, val searchPlaceholder: String?, val filters: List<SectionFilter>, val filter: String, val summary: String?,
    val items: List<SectionItem>, val total: Int, val nextOffset: Int?, val emptyText: String,
)
data class SectionField(val label: String, val value: String)
data class SectionDetail(val title: String, val subtitle: String?, val badge: SectionBadge?, val fields: List<SectionField>)

/**
 * Подсказка ИИ-инженера «Да/Нет» (Core docs/ai-suggestions.md). Формат один для всех видов: текст и две кнопки.
 * «Да» выполняет Core, и только если заявка не изменилась с момента подсказки.
 */
data class AiSuggestion(
    val id: Long, val applicationId: Long, val applicationNumber: String, val kind: String,
    val title: String, val text: String, val acceptLabel: String, val rejectLabel: String,
)

data class StaffDepartment(val id: Long, val name: String)
data class StaffAssignee(
    val id: Long, val name: String, val departmentId: Long, val available: Boolean, val availabilityLabel: String,
    /** available | busy | leave | sick | travel | offline — тот же workerState, что в модуле workers (Core #363); null у старого Core. */
    val state: String? = null,
    /** Готовая подпись сервера: «Свободен», «3 заявки», «В отпуске до 25.11». */
    val statusLabel: String? = null,
    /** Последний день записи календаря, YYYY-MM-DD; null — без срока. */
    val statusUntil: String? = null,
    /** Можно ли назначить (считает сервер); null у старого Core — тогда решает available. */
    val assignable: Boolean? = null,
    val notAssignableReason: String? = null,
) {
    /** Можно ли назначить без подтверждения: признак сервера, у старого Core — available. */
    val canAssign: Boolean get() = assignable ?: available

    /** Подпись для выбора: причина недоступности или подпись состояния; у старого Core — availabilityLabel. */
    val stateText: String get() = (if (canAssign) statusLabel else notAssignableReason ?: statusLabel)?.takeIf { it.isNotBlank() }
        ?: availabilityLabel.ifBlank { if (canAssign) "Доступен" else "Сейчас недоступен" }
}
data class ForemanApplication(
    val id: Long, val publicNumber: String, val status: String, val priority: String, val topic: String,
    val address: String, val description: String, val createdAt: String, val updatedAt: String,
    val dueAt: String, val departmentId: Long?, val departmentName: String,
    val assigneeUserId: Long?, val assigneeName: String, val completionReportState: String,
    /** Метка реестра СТЭК в карточке («должник», «свет отключён»): без сумм и ФИО. Есть только в карточке, не в очереди. */
    val debtMark: StaffDebtMark? = null,
    /** `manual_exception` — закрыта без выезда. */
    val closureType: String? = null,
    /** У заявки есть чат жителя, куда можно ответить (сам адрес чата сервер не отдаёт). */
    val residentReachable: Boolean = false,
    /** Открытая передача в другую службу; null — её нет. До согласия заявка остаётся у прежней службы. */
    val handover: ApplicationHandover? = null,
    /** Ядро само подбирает исполнителя: `queued`, `offering` (предложена), `waiting_shift` (ждёт смены). Пусто — назначает человек. */
    val dispatch: String = "",
    /** Телефон жителя, если ядро его отдало. В сохранённую на телефоне очередь не пишется. */
    val residentPhone: String = "",
    /** Задача электромонтёру: без показаний и пломбы ядро не примет «Выполнено». */
    val fieldWork: FieldWork? = null,
    /** Версия, которую показывает эта карточка: решение по отчёту уходит с ней. null — неизвестна. */
    val version: Int? = null,
    /** Когда работник отметил «выполнено»: от этого времени заявка ждёт приёмки. Пусто — не сдана. */
    val doneAt: String = "",
    /** Отложена с причиной и днём возврата; null — не ждёт. */
    val wait: TaskWait? = null,
    /** Работу делает другая организация, заявка при этом открыта: результат проверяем мы. Пусто — делаем сами. */
    val partner: String = "",
    /** Чем закончилась авария; пусто — её не было или она идёт. Есть только в карточке, не в очереди. */
    val dangerEnds: List<DangerEnd> = emptyList(),
    /** Закрыта без выезда: что ответили жителю. Есть только в карточке, в сохранённую очередь не пишется. */
    val residentAnswer: String = "",
    /** Телефон службы заявки: без связи о беде сообщают звонком. */
    val departmentPhone: String = "",
    /** Содержание заявки, каким его видит человек ([CoreTasks.seen]): уходит с отчётом о своей работе. В списке не хранится. */
    val seenContent: String = "",
    /** Почему заявку передали в эту службу. Пусто — не передавали. Есть в карточке, в сохранённом списке нет. */
    val transferReason: String = "",
    /** Тема не распознана, заявка в очереди: сначала выбирают вид работ. Ждёт проверки отключения — решают сначала её. */
    val needsWorkType: Boolean = false,
)

/** Своя заявка мастера в том виде, в каком отчёты без связи хранит и отправляет очередь работника. */
fun ForemanApplication.toOwnWork(): WorkerApplication = WorkerApplication(
    id = id, publicNumber = publicNumber, topic = topic, priority = priority, status = status, address = address, description = description, dueAt = dueAt,
    departmentName = departmentName, departmentPhone = departmentPhone, completionReportState = completionReportState, completionResult = "",
    createdAt = createdAt, updatedAt = updatedAt, fieldWork = fieldWork, seenContent = seenContent,
)
/** Вместо номера службы: заявки всех служб, которые человеку видны. Настоящий номер службы всегда больше нуля. */
const val ALL_SERVICES = 0L
/** Очередь на экран. [cutFrom] — сколько заявок всего, если показаны не все; null — показаны все. */
data class StaffQueue(val items: List<ForemanApplication>, val cutFrom: Int? = null)
/** Чем закончилось обращение, по которому никто не выезжал. Те же два ответа, что в панели. */
enum class ResolveKind(val code: String, val label: String) {
    CONSULTATION("consultation", "Консультация, работа не нужна"),
    SOLVED_BY_PHONE("solved_by_phone", "Решено по телефону"),
}
data class StaffDebtMark(val debtor: Boolean, val powerOff: Boolean, val text: String)
data class StaffHistoryEvent(val eventType: String, val label: String, val createdAt: String, val staffName: String?, val note: String? = null)
data class StaffReportAttachment(val id: Long, val createdAt: String, val width: Int, val height: Int, val bytes: Long, val hasThumbnail: Boolean)
data class StaffCompletionReport(
    val id: Long, val result: String, val state: String, val reportedAt: String, val workerName: String,
    val reviewedAt: String?, val reviewerName: String?, val reviewNote: String?, val attachments: List<StaffReportAttachment>,
)

/**
 * Запросы сотрудника с очередью (мастер, начальник, диспетчер, директор) к ядру новой платформы.
 * Методы и данные — прежние, чтобы экраны работали как раньше; внутри — договор `urbelyx/api`.
 * Подразделение старого приложения = служба ядра, исполнитель = сотрудник, заявка = задача.
 */
class StaffMobileApi(
    private val baseUrl: String,
    private val appVersionName: String = "0.0.0",
    private val onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val http = CoreHttp(baseUrl, appVersionName, onAppUpdate, openConnection)
    private val dangers = CoreDangers(http)
    private val tasks = CoreTasks(http)
    private val people = CorePeople(http, tasks)
    private val debts = CoreDebts(http)
    private val archive = CoreArchive(http, tasks)
    private val talk = CoreResidentTalk(http, tasks)
    private val handovers = CoreHandovers(http, tasks)
    private val newTask = CoreNewTask(http)
    private val accounts = CoreAccounts(http)
    private val houseNow = CoreHouseNow(http, tasks)
    private val outages = CoreOutages(http)
    private val journal = CoreJournal(http)
    private val standIns = CoreStandIns(http)
    private val away = CoreAway(http, tasks)
    private val houseInfo = CoreHouseInfo(http)

    fun login(login: String, password: String, totp: String, deviceLabel: String = "Urbelyx Staff Android"): StaffMobileSession {
        val api = StaffAppLoginApi(baseUrl, appVersionName, onAppUpdate, openConnection)
        val result = try { api.login(login, password) } catch (error: StaffAppLoginException) {
            val challenge = error.challengeToken
            if (error.code == "totp_required" && challenge != null && totp.isNotBlank()) api.completeTotp(challenge, totp) else throw error
        }
        return result.staffSession ?: throw WorkerApiException(403, "Этот вход — для исполнителя.", "forbidden")
    }

    fun me(token: String): StaffMobileSession {
        val me = CoreSessions.fresh(http, token)
        return StaffMobileSession(
            token = token,
            id = CoreIds.number(me.getString("userId")),
            login = me.getString("userId"),
            displayName = me.optString("name"),
            capabilities = CoreSessions.capabilities(me),
            departmentIds = people.services(token, me).map { CoreIds.number(it.getString("id")) },
            modules = CoreSessions.modules(me),
            serviceRights = CoreSessions.serviceRights(me),
        )
    }

    // --- Раздел «Исполнители»: сотрудники ядра (`/people`). ---

    fun workers(token: String, departmentId: Long? = null): List<StaffWorker> = people.workers(token, departmentId)

    fun worker(token: String, id: Long): StaffWorkerCard = people.worker(token, id)

    fun workerSpecialties(token: String): List<StaffSpecialty> =
        http.json("GET", "/people/specialties", token).optJSONArray("items").objects().map { StaffSpecialty(it.optString("code"), it.optString("title")) }

    /** Новый код входа исполнителю (people.manage). Только онлайн: код должен быть свежим. */
    fun workerLoginCode(token: String, id: Long): StaffWorkerLoginCode {
        val json = http.json("POST", "/people/${people.uuid(token, id)}/login-code", token)
        val code = WorkerLoginCode.parse(json.optString("code")) ?: throw IllegalStateException("Сервер вернул неверный код входа")
        return StaffWorkerLoginCode(code, "${code.take(4)} ${code.drop(4)}", json.optString("expiresAt"))
    }

    /** Проверочное сообщение сотруднику в мессенджер (202); 429 — не чаще раза в минуту. */
    fun testWorkerChannel(token: String, id: Long, kind: String) {
        require(kind == "max") { "Проверить можно только MAX" }
        http.json("POST", "/people/${people.uuid(token, id)}/messenger/max/test", token)
    }

    /**
     * Команда раздела «Исполнители» с ключом повтора. Пути старого приложения (их же хранит офлайн-очередь)
     * переводятся в запросы ядра.
     */
    fun command(token: String, method: String, path: String, body: JSONObject?, idempotencyKey: String): JSONObject {
        require(method in setOf("POST", "PUT", "DELETE") && path.startsWith("/")) { "Unsupported staff command" }
        val input = body ?: JSONObject()
        if (path == NEW_TASK_PATH) return newTask.create(token, SavedNewTask.decode(input.toString()).request, idempotencyKey)
        val (number, action) = TASK_COMMAND.find(path)?.destructured ?: return people.command(token, method, path, input, idempotencyKey)
        val seen = input.optInt("expectedVersion").takeIf { it > 0 }
        return when {
            action == "handovers" -> handovers.requestRaw(token, number.toLong(), input.getString("serviceId"), input.getString("reason"), idempotencyKey, seen)
            method == "DELETE" -> tasks.resume(token, number.toLong(), idempotencyKey, seen)
            else -> tasks.act(token, number.toLong(), "wait", input, idempotencyKey, seen)
        }
    }

    /** На сколько часы телефона спешат против ядра: время, набранное без связи, ядро сверяет со своим. */
    val clockAheadMs: Long get() = http.clockAheadMs ?: 0L

    /** Время телефона по часам ядра; null — ядро ещё не отвечало, и насколько врут часы, неизвестно. */
    fun coreTime(phoneMs: Long): java.time.Instant? = http.clockAheadMs?.let { java.time.Instant.ofEpochMilli(phoneMs - it) }

    /** Открытые подсказки помощника по задачам сотрудника. */
    fun aiSuggestions(token: String): List<AiSuggestion> = http.json("GET", "/ai/suggestions", token).toSuggestions()

    fun aiApplicationSuggestions(token: String, applicationId: Long): List<AiSuggestion> =
        http.json("GET", "/tasks/${tasks.ref(token, applicationId).id}/ai-suggestions", token).toSuggestions()

    /** Ответ «Да» / «Нет». Возвращает accepted | rejected | outdated; 409 — уже решено кем-то другим. */
    fun decideAiSuggestion(token: String, suggestionId: Long, accept: Boolean): String {
        // После перезапуска приложения (ответ ждал сети в очереди) номер подсказки ещё не сопоставлен — берём список заново.
        val id = CoreIds.uuid(suggestionId) ?: run { aiSuggestions(token); CoreIds.uuid(suggestionId) }
            ?: throw WorkerApiException(404, "Подсказка устарела. Обновите список.", "not_found")
        return http.json("POST", "/ai/suggestions/$id/decision", token, JSONObject().put("decision", if (accept) "accept" else "reject")).optString("status")
    }

    private fun JSONObject.toSuggestions(): List<AiSuggestion> = optJSONArray("items").objects().mapNotNull { row ->
        val text = row.optString("text")
        if (text.isBlank()) null else AiSuggestion(
            id = CoreIds.number(row.getString("id")), applicationId = row.optLong("taskNumber"), applicationNumber = "№${row.optLong("taskNumber")}",
            kind = row.optString("kind"), title = row.optString("title").ifBlank { "Подсказка ИИ-инженера" }, text = text,
            acceptLabel = row.optString("acceptLabel").ifBlank { "Да" }, rejectLabel = row.optString("rejectLabel").ifBlank { "Нет" },
        )
    }

    fun logout(token: String) { http.json("POST", "/auth/logout", token); CoreSessions.forget(token) }

    /** Привязать токен push к входу. Ядро принимает только FCM; true — ядро будет присылать уведомления. */
    fun registerPushDevice(token: String, provider: String, deviceToken: String): Boolean {
        require(provider == "fcm" || provider == "rustore") { "Неизвестный поставщик push" }
        if (provider != "fcm") return false
        http.json("PUT", "/me/device", token, JSONObject().put("provider", "fcm").put("token", deviceToken))
        return true
    }

    fun unregisterPushDevice(token: String) { http.json("DELETE", "/me/device", token) }

    fun departments(token: String): List<StaffDepartment> =
        people.services(token, CoreSessions.me(http, token)).map { StaffDepartment(CoreIds.number(it.getString("id")), it.optString("title")) }

    /** Очередь для экрана: вся, а не первая сотня. Иначе одиночная авария с дальним сроком (ядро поднимает только групповые) терялась. */
    fun wholeQueue(token: String, departmentId: Long, filter: String = "active"): StaffQueue =
        tasks.listAll(token, queueQuery(serviceParam(token, departmentId), filter, null)).let { (items, cutFrom) -> StaffQueue(items.map(CoreTasks::toForeman), cutFrom) }

    /** [ALL_SERVICES] — без отбора: ядро само отдаёт только то, что человеку положено видеть. */
    private fun serviceParam(token: String, departmentId: Long): String? = if (departmentId == ALL_SERVICES) null else people.serviceUuid(token, departmentId)

    /** Начало очереди службы: active — все открытые, new — без исполнителя, urgent — поднятые выше, awaiting_review — ждут проверки. */
    fun queue(token: String, departmentId: Long, filter: String = "active"): List<ForemanApplication> =
        tasks.list(token, queueQuery(serviceParam(token, departmentId), filter, 100)).map(CoreTasks::toForeman)

    /**
     * Числа всех вкладок очереди сразу, теми же отборами, что и сами списки (по `total` ядра):
     * иначе число у вкладки появлялось только после нажатия на неё.
     */
    fun queueCounts(token: String, departmentId: Long): Map<String, Int> =
        queueFilters.associateWith { queueCount(token, departmentId, it) }.filterValues { it != null }.mapValues { it.value!! }

    /** Число одной вкладки очереди (`total` ядра); null — ядро числа не дало. Вкладки можно спрашивать параллельно. */
    fun queueCount(token: String, departmentId: Long, filter: String): Int? =
        http.json("GET", "/tasks" + queueQuery(serviceParam(token, departmentId), filter, 1), token).optInt("total", -1).takeIf { it >= 0 }

    /**
     * Все 4 числа одним запросом GET /tasks/counts (договор 0.27.0: поля new и escalated).
     * null — ядро старее и этих полей не отдаёт; тогда спрашивать по вкладке ([queueCount]).
     */
    fun queueCountsAtOnce(token: String, departmentId: Long): Map<String, Int>? {
        val c = http.json("GET", "/tasks/counts" + CoreHttp.query("serviceId" to serviceParam(token, departmentId)), token)
        if (!c.has("new") || !c.has("escalated")) return null
        val done = c.optInt("awaitingConfirm")
        return mapOf("active" to c.optInt("open") + done, "new" to c.optInt("new"), "urgent" to c.optInt("escalated"), "awaiting_review" to done) +
            (if (c.has("waiting")) mapOf(WAITING_FILTER to c.optInt("waiting")) else emptyMap())
    }

    /**
     * Ждущие входы в панель этого человека — экран «Это вы?» (GET /me/login-requests, договор 0.16.0).
     * Ядро отвечает только доверенному телефону; 403 — телефон не доверенный, ждать нечего.
     */
    fun loginRequests(token: String): List<PanelLoginRequest> = try {
        http.json("GET", "/me/login-requests", token).optJSONArray("items").objects().mapNotNull { row ->
            val id = row.optString("id").takeIf { LOGIN_REQUEST_ID.matches(it) } ?: return@mapNotNull null
            val choices = row.optJSONArray("choices")?.let { a -> (0 until a.length()).map { a.optString(it) } }.orEmpty().filter { it.isNotBlank() }
            PanelLoginRequest(id, row.coreText("where") ?: "Панель", choices, row.optString("expiresAt"))
        }
    } catch (error: WorkerApiException) {
        if (error.status == 403) emptyList() else throw error
    }

    /** «Да, это я» с нажатым числом или «Нет» (number = null). 409 not_pending — вход уже не ждёт ответа. */
    fun decideLogin(token: String, requestId: String, number: String?) {
        require(LOGIN_REQUEST_ID.matches(requestId))
        val body = JSONObject().put("decision", if (number != null) "approve" else "deny")
        number?.let { body.put("number", it) }
        http.json("POST", "/me/login-requests/$requestId", token, body)
    }

    /** Вкладки очереди мастера. */
    val queueFilters: List<String> get() = QUEUE_FILTERS

    private fun queueQuery(service: String?, filter: String, limit: Int?): String {
        val open = "&status=new&status=assigned&status=in_progress&status=done"
        return CoreHttp.query("serviceId" to service, "sort" to "due", "limit" to limit) + when (filter) {
            "new" -> "&status=new"
            "urgent" -> "$open&escalated=true"
            "awaiting_review" -> "&status=done"
            WAITING_FILTER -> "$open&waiting=true"
            else -> open
        }
    }

    fun application(token: String, id: Long): ForemanApplication =
        tasks.get(token, id).let { CoreTasks.toForeman(it).copy(dangerEnds = dangers.ended(token, it)) }

    fun history(token: String, applicationId: Long): List<StaffHistoryEvent> =
        http.json("GET", "/tasks/${tasks.ref(token, applicationId).id}/history", token).optJSONArray("items").objects().map { row ->
            val action = row.optString("action")
            StaffHistoryEvent(action, CoreReports.label(action, row), row.optString("at"), row.coreText("actorName"), CoreReports.reason(action, row))
        }

    fun completionReports(token: String, applicationId: Long): List<StaffCompletionReport> {
        val task = tasks.get(token, applicationId)
        val id = task.getString("id")
        val notes = http.json("GET", "/tasks/$id/notes", token).optJSONArray("items").objects()
        val photos = http.json("GET", "/tasks/$id/photos", token).optJSONArray("items").objects()
        return CoreReports.reports(task, notes, photos)
    }

    // --- Раздел «Жители»: лицевые счета, дома и привязки из бота. ---

    fun findAccounts(token: String, query: String, offset: Int = 0): AccountList = accounts.find(token, query, offset)
    fun account(token: String, id: String): AccountCard = accounts.card(token, id)
    fun houseCard(token: String, id: String): HouseCard = accounts.house(token, id)
    fun findHouseCards(token: String, query: String): List<HouseChoice> = accounts.houses(token, query)
    fun accountLinks(token: String, status: LinkStatus): AccountLinks = accounts.links(token, status)
    /** «По этому адресу»: что сейчас происходит в доме. */
    fun houseNow(token: String, houseId: String): HouseNow = houseNow.now(token, houseId)
    /** Дом заявки; null — адреса нет в реестре. */
    fun taskHouse(token: String, number: Long): TaskHouse? = houseNow.ofTask(token, number)
    fun houseRecords(token: String, id: String): List<HouseRecordLine> = houseInfo.records(token, id)
    fun houseChats(token: String, id: String): List<HouseChatInfo> = houseInfo.chats(token, id)
    fun decideAccountLink(token: String, linkId: String, decision: LinkDecision) = accounts.decide(token, linkId, decision)

    fun journal(token: String, filter: JournalFilter, cursor: String? = null): JournalPage = journal.page(token, filter, cursor)
    /** Имена сотрудников по номеру: для отбора и подписей журнала. */
    fun staffNames(token: String): List<Pair<String, String>> = http.json("GET", "/people", token).optJSONArray("items").objects().map { it.getString("id") to it.optString("name") }

    // --- Раздел «Замещения»: кто отвечает за службы, заместители, приёмка и полномочия по отключениям. ---

    fun serviceDuties(token: String): List<ServiceDuty> = standIns.services(token)
    fun serviceStandIns(token: String, serviceId: String): ServiceStandIns = standIns.card(token, serviceId)
    fun createStandIn(token: String, serviceId: String, fields: StandInFields) = standIns.create(token, serviceId, fields)
    fun endStandIn(token: String, serviceId: String, id: String, reason: String) = standIns.end(token, serviceId, id, reason)
    fun setDeputyOrder(token: String, serviceId: String, personIds: List<String>, reason: String) = standIns.setOrder(token, serviceId, personIds, reason)
    fun outagePowers(token: String): List<StandInRow> = standIns.powers(token)
    fun staffMembers(token: String): List<StaffMember> = standIns.members(token)
    fun giveOutagePower(token: String, fields: StandInFields, serviceId: String?, toDeputy: Boolean) = standIns.givePower(token, fields, serviceId, toDeputy)
    fun awayHeld(token: String): List<AwayHeld> = away.held(token)
    fun handout(token: String, personId: String): Handout = away.handout(token, personId)
    fun endOutagePower(token: String, id: String, reason: String) = standIns.endPower(token, id, reason)

    // --- Раздел «Отключения». ---

    fun outages(token: String, view: OutageView, cursor: String? = null): OutagePage = outages.list(token, view, cursor)
    fun outage(token: String, id: String): Outage = outages.get(token, id)
    fun outageHistory(token: String, id: String): List<OutageEvent> = outages.history(token, id)
    fun createOutage(token: String, fields: OutageFields): Outage = outages.create(token, fields)
    fun updateOutage(token: String, id: String, version: Int, fields: OutageFields): Outage = outages.update(token, id, version, fields)
    fun addOutagePlaces(token: String, seen: Outage, places: List<PlaceInput>): Outage = outages.addPlaces(token, seen, places)
    fun confirmOutage(token: String, seen: Outage): Outage = outages.confirm(token, seen)
    fun changeOutageTerms(token: String, seen: Outage, reason: String?, startAt: String?, endAt: String?, note: String): Outage = outages.terms(token, seen, reason, startAt, endAt, note)
    fun restoreOutage(token: String, seen: Outage, places: List<PlaceInput>?, at: String?, note: String): Outage = outages.restore(token, seen, places, at, note)
    fun cancelOutage(token: String, seen: Outage, reason: String): Outage = outages.cancel(token, seen, reason)
    fun outageReports(token: String, id: String): List<OutageReport> = outages.reports(token, id)
    fun linkOutageReports(token: String, id: String, reports: List<OutageReport>, note: String? = null): List<LinkRefusal> = outages.link(token, id, reports, note)
    fun repairOutageReport(token: String, report: OutageReport, operationId: String) = outages.repair(token, report, operationId)
    fun outageNotices(token: String): List<OutageNotice> = outages.notices(token)
    /** Службы для выбора ответственной. */
    fun outageServices(token: String): List<HandoverService> = http.json("GET", "/services", token).optJSONArray("items").objects().map { HandoverService(it.getString("id"), it.optString("title")) }

    fun attachment(token: String, applicationId: Long, attachmentId: Long, thumbnail: Boolean = true): ByteArray {
        val photo = CoreIds.uuid(attachmentId) ?: throw WorkerApiException(404, "Фото не найдено. Обновите карточку.", "not_found")
        return http.bytes("/tasks/${tasks.ref(token, applicationId).id}/photos/$photo" + if (thumbnail) "?size=small" else "", token)
    }

    /** Проверка отчёта: accept — подтвердить выполнение, иначе вернуть на доработку с причиной. */
    fun reviewCompletion(token: String, applicationId: Long, reportId: Long, decision: String, note: String, operationId: String, seenVersion: Int? = null): ForemanApplication {
        // Работник должен знать, что исправить: придуманную за проверяющего причину не отправляем.
        if (decision != "accept" && note.isBlank()) throw WorkerApiException(400, "Укажите, что нужно исправить.", "reason_required")
        try {
            ensureReportStillPending(token, applicationId, reportId)
        } catch (stale: WorkerApiException) {
            throw if (decision != "accept" && stale.code == STALE_REPORT) sayRefused(token, applicationId, note.trim(), operationId, stale) else stale
        }
        val task = if (decision == "accept") tasks.act(token, applicationId, "confirm", JSONObject(), operationId, seenVersion)
            else tasks.act(token, applicationId, "return", JSONObject().put("reason", note.trim()), operationId, seenVersion)
        return CoreTasks.toForeman(task)
    }

    /**
     * Решение по отчёту относится к тому отчёту, который человек открыл. Если, пока не было сети, работник прислал
     * новый отчёт, ядро приняло бы решение по нему — отказываем заранее. Повтор уже записанного решения проходит:
     * принять/вернуть новый отчёт не добавляют, последний остаётся тем же, а ядро по ключу отдаёт первый ответ.
     */
    private fun ensureReportStillPending(token: String, applicationId: Long, reportId: Long) {
        val ref = tasks.ref(token, applicationId)
        val notes = http.json("GET", "/tasks/${ref.id}/notes", token).optJSONArray("items").objects()
        val last = notes.filter { it.optString("kind") == "complete" }.maxByOrNull { it.optString("createdAt") }
        if (last == null || CoreIds.number(last.getString("id")) != reportId) {
            throw WorkerApiException(409, "Работник прислал новый отчёт, пока не было сети. Откройте заявку и проверьте заново.", STALE_REPORT)
        }
    }

    /**
     * Возврат отклонён ещё на телефоне, но в причине могла быть опасность, а слова хранит и людей зовёт только ядро. Отправляем
     * их с заведомо прежней версией: у сданной заявки она всегда больше первой, поэтому новый отчёт ядро не вернёт, а слова
     * разберёт. Нет связи или ядро недоступно — исключение уходит наружу как есть, и решение остаётся в очереди вместе со словами.
     */
    private fun sayRefused(token: String, applicationId: Long, reason: String, operationId: String, stale: WorkerApiException): WorkerApiException = try {
        tasks.act(token, applicationId, "return", JSONObject().put("reason", reason), "$operationId-words", FIRST_VERSION)
        stale
    } catch (refusal: WorkerApiException) {
        if (refusal.status in NOT_ANSWERED || refusal.status >= 500) throw refusal
        refusal.aboutDanger?.let { WorkerApiException(stale.status, "${stale.message} $it", stale.code, refusal.dangerHeard) } ?: stale
    }

    fun assignees(token: String, departmentId: Long): List<StaffAssignee> = people.assignees(token, departmentId)

    fun assign(token: String, applicationId: Long, assigneeUserId: Long, operationId: String, seenVersion: Int? = null): ForemanApplication {
        val person = people.uuid(token, assigneeUserId)
        return CoreTasks.toForeman(tasks.act(token, applicationId, "assign", JSONObject().put("assigneeId", person), operationId, seenVersion))
    }

    /** Версия заявки, которую сейчас видит человек (из последнего ответа ядра); null — заявку ещё не загружали. */
    fun seenVersion(applicationId: Long): Int? = CoreIds.task(applicationId)?.version

    /** «Без выезда»: работа не нужна. [note] — что ответили жителю. Повтор с тем же ключом не закрывает дважды. */
    fun closeWithoutVisit(token: String, applicationId: Long, kind: ResolveKind, note: String, operationId: String, seenVersion: Int? = null): ForemanApplication = CoreTasks.toForeman(
        tasks.act(token, applicationId, "resolve", JSONObject().put("kind", kind.code).put("note", note), operationId, seenVersion),
    )

    /** Виды работ и свои службы для новой заявки. */
    fun newTaskOptions(token: String): NewTaskOptions = newTask.options(token)

    /** Дома справочника по словам адреса, не больше шести. */
    fun findHouses(token: String, query: String): List<HouseChoice> = newTask.houses(token, query)

    /** Завести заявку: [body] из [newTaskBody]. Повтор с тем же ключом и телом возвращает ту же заявку. Ответ — её номер. */
    fun createTask(token: String, body: String, operationId: String): Long = newTask.create(token, body, operationId).getLong("number")

    /** Отменить заявку с причиной. Аварийную и сданную ядро отменить не даст. [seenVersion] — версия карточки на экране. */
    fun cancelTask(token: String, applicationId: Long, reason: String, operationId: String, seenVersion: Int?): ForemanApplication =
        CoreTasks.toForeman(tasks.act(token, applicationId, "cancel", JSONObject().put("reason", reason), operationId, seenVersion))

    /** Передать другой службе сразу, без её согласия (диспетчер): исполнитель снимается, срок прежний. */
    fun transferTask(token: String, applicationId: Long, serviceId: String, reason: String, operationId: String, seenVersion: Int?): ForemanApplication =
        CoreTasks.toForeman(tasks.act(token, applicationId, "transfer", JSONObject().put("serviceId", serviceId).put("reason", reason), operationId, seenVersion))

    /** Из чего выбирают вид работ нераспознанной заявки: `own` — службы, куда можно отдать. */
    fun classifyOptions(token: String): NewTaskOptions = newTask.classifyOptions(token)

    /** Указать вид работ. [serviceId] пусто — службу определяет ядро. Срок считается заново от времени обращения. */
    fun classifyTask(token: String, applicationId: Long, workTypeId: String, serviceId: String?, operationId: String, seenVersion: Int?): ForemanApplication =
        CoreTasks.toForeman(tasks.act(token, applicationId, "classify", JSONObject().put("workTypeId", workTypeId).apply { serviceId?.let { put("serviceId", it) } }, operationId, seenVersion))

    /** Отложить с причиной до дня [until] или изменить этот день. Срок заявки не двигается. */
    fun waitTask(token: String, applicationId: Long, reason: WaitReason, until: String, note: String, operationId: String, seenVersion: Int?): ForemanApplication =
        CoreTasks.toForeman(tasks.wait(token, applicationId, reason, until, note, operationId, seenVersion))

    /** «Продолжить»: заявка больше не ждёт. */
    fun resumeTask(token: String, applicationId: Long, operationId: String, seenVersion: Int?): ForemanApplication =
        CoreTasks.toForeman(tasks.resume(token, applicationId, operationId, seenVersion))

    /** «Начать работу» по заявке, назначенной на самого сотрудника. */
    fun startOwn(token: String, applicationId: Long, operationId: String): ForemanApplication =
        CoreTasks.toForeman(tasks.act(token, applicationId, "start", JSONObject(), operationId))

    /** «Выполнить» свою заявку: дальше её проверяет другой ответственный. */
    fun completeOwn(token: String, applicationId: Long, result: String, fieldResult: FieldResult?, operationId: String): ForemanApplication {
        val body = JSONObject().put("note", result).apply { fieldResult?.let { put("fieldResult", it.toJson()) } }
        return CoreTasks.toForeman(tasks.act(token, applicationId, "complete", body, operationId))
    }

    /** «Ответить жителю»: текст уходит в чат жителя. Повтор с тем же ключом не создаёт второе сообщение. */
    fun replyToResident(token: String, applicationId: Long, text: String, operationId: String): Boolean {
        http.json("POST", "/tasks/${tasks.ref(token, applicationId).id}/resident-reply", token, JSONObject().put("text", text), operationId)
        return false
    }

    /** Переписка с жителем по заявке; null — её нет. */
    fun residentTalk(token: String, applicationId: Long): ResidentTalk? = talk.load(token, applicationId)

    fun residentPhoto(token: String, applicationId: Long, photoId: String, small: Boolean): ByteArray = talk.photo(token, applicationId, photoId, small)

    /** «Прочитано»: отвечать нечего, заявка больше не ждёт ответа жителю. */
    fun markResidentRead(token: String, applicationId: Long) = talk.markRead(token, applicationId)

    /** Открытые передачи между службами: диспетчеру все, начальнику и заместителю — от своей службы и к ней. */
    fun openHandovers(token: String): List<StaffHandover> = handovers.open(token)

    fun handoverOf(token: String, applicationId: Long): StaffHandover? = handovers.ofTask(token, applicationId)

    fun handoverServices(token: String): List<HandoverService> = handovers.services(token)

    fun requestHandover(token: String, applicationId: Long, serviceId: String, reason: String, operationId: String, seenVersion: Int? = null): StaffHandover =
        handovers.request(token, applicationId, serviceId, reason, operationId, seenVersion)

    fun acceptHandover(token: String, id: String, operationId: String): StaffHandover = handovers.accept(token, id, operationId)

    fun declineHandover(token: String, id: String, reason: String, operationId: String): StaffHandover = handovers.decline(token, id, reason, operationId)

    fun withdrawHandover(token: String, id: String, operationId: String): StaffHandover = handovers.withdraw(token, id, operationId)

    /** Решение диспетчера: какая служба делает заявку. Согласия службы оно не ждёт. */
    fun settleHandover(token: String, id: String, serviceId: String, reason: String, operationId: String): StaffHandover =
        handovers.settle(token, id, serviceId, reason, operationId)

    /** Разделы старого приложения «по описанию с сервера»; новое ядро даёт данные, вид собираем здесь (CoreDebts). */
    fun sectionView(token: String, sectionId: String, query: String = "", filter: String = "", offset: Int = 0): SectionPage = when (sectionId) {
        CoreDebts.ID -> debts.page(token, query, filter, offset)
        CoreArchive.ID -> archive.page(token, query, offset)
        else -> throw WorkerApiException(404, "Раздел недоступен.", "not_found")
    }

    fun sectionItem(token: String, sectionId: String, itemId: String): SectionDetail = when (sectionId) {
        CoreDebts.ID -> debts.detail(token, itemId)
        CoreArchive.ID -> archive.detail(token, itemId)
        else -> throw WorkerApiException(404, "Раздел недоступен.", "not_found")
    }
}

/** Работник прислал новый отчёт: решение относилось к прежнему. */
private const val STALE_REPORT = "stale_report"
private const val FIRST_VERSION = 1
/** Действия по заявке из очереди телефона: «отложить», «продолжить», просьба о передаче. */
private val TASK_COMMAND = Regex("^/tasks/(\\d+)/(wait|handovers)$")
/** Не ответ по существу: вход закончился, приложение пора обновить, ядро просит подождать. Запрос надо повторить. */
private val NOT_ANSWERED = setOf(401, 408, 426, 429)
/** Отложенные с причиной и днём возврата. Вкладка видна, только когда такие есть, поэтому в общий список вкладок не входит. */
const val WAITING_FILTER = "waiting"
private val QUEUE_FILTERS = listOf("active", "new", "urgent", "awaiting_review")
private val LOGIN_REQUEST_ID = Regex("^[A-Za-z0-9_-]{1,64}$")

/** Вход в панель, который ждёт ответа на телефоне: откуда (where) и три числа на выбор. */
data class PanelLoginRequest(val id: String, val where: String, val choices: List<String>, val expiresAt: String)

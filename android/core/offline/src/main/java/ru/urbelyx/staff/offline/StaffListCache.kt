package ru.urbelyx.staff.offline

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffAssignee
import ru.urbelyx.staff.network.StaffCompletionReport
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.StaffHistoryEvent
import ru.urbelyx.staff.network.WorkTypeChoice
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.StaffQueue
import ru.urbelyx.staff.network.TaskWait

/**
 * Карточка заявки, сохранённая на телефоне. [whole] — вместе с отчётами и историей; иначе только то, что было в списке.
 * Меток СТЭК здесь нет, как и в списке.
 */
data class StaffCard(
    val application: ForemanApplication, val reports: List<StaffCompletionReport> = emptyList(), val history: List<StaffHistoryEvent> = emptyList(),
    val whole: Boolean = false, val savedAt: Long = 0,
)

/**
 * Последние загруженные очередь и подразделения сотрудника: экран открывается сразу с ними, свежие данные
 * подтягиваются следом. Метки СТЭК (debtMark) приходят только в карточке и сюда не попадают.
 */
class StaffListCache(private val dao: OfflineDao, private val now: () -> Long = System::currentTimeMillis) {
    suspend fun saveQueue(profileKey: String, departmentId: Long, filter: String, queue: StaffQueue) =
        dao.saveStaffList(StaffListCacheEntity(profileKey, queueScope(departmentId, filter), queueJson(queue), now()))

    suspend fun queue(profileKey: String, departmentId: Long, filter: String): StaffQueue? =
        dao.staffList(profileKey, queueScope(departmentId, filter))?.let { entry -> runCatching { parseSaved(entry.json) }.getOrNull() }

    suspend fun saveDepartments(profileKey: String, items: List<StaffDepartment>) =
        dao.saveStaffList(StaffListCacheEntity(profileKey, DEPARTMENTS, JSONArray(items.map { JSONObject().put("id", it.id).put("name", it.name) }).toString(), now()))

    suspend fun departments(profileKey: String): List<StaffDepartment>? = dao.staffList(profileKey, DEPARTMENTS)?.let { entry ->
        runCatching { JSONArray(entry.json).let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).let { row -> StaffDepartment(row.getLong("id"), row.getString("name")) } } } }.getOrNull()
    }

    /** Кому можно отдать заявку этой службы: без связи начальник выбирает из последнего списка, право и смену проверит ядро. */
    suspend fun saveAssignees(profileKey: String, departmentId: Long, people: List<StaffAssignee>) =
        dao.saveStaffList(StaffListCacheEntity(profileKey, "$ASSIGNEES$departmentId", JSONArray(people.map {
            JSONObject().put("id", it.id).put("name", it.name).put("departmentId", it.departmentId).put("available", it.available).put("availabilityLabel", it.availabilityLabel)
                .put("state", it.state ?: JSONObject.NULL).put("statusLabel", it.statusLabel ?: JSONObject.NULL).put("statusUntil", it.statusUntil ?: JSONObject.NULL)
                .put("assignable", it.assignable ?: JSONObject.NULL).put("notAssignableReason", it.notAssignableReason ?: JSONObject.NULL)
        }).toString(), now()))

    suspend fun assignees(profileKey: String, departmentId: Long): List<StaffAssignee>? = dao.staffList(profileKey, "$ASSIGNEES$departmentId")?.let { entry -> runCatching {
        JSONArray(entry.json).let { rows -> (0 until rows.length()).map { index ->
            val row = rows.getJSONObject(index)
            fun text(name: String): String? = if (row.isNull(name)) null else row.getString(name)
            StaffAssignee(row.getLong("id"), row.getString("name"), row.getLong("departmentId"), row.getBoolean("available"), row.getString("availabilityLabel"),
                text("state"), text("statusLabel"), text("statusUntil"), if (row.isNull("assignable")) null else row.getBoolean("assignable"), text("notAssignableReason"))
        } }
    }.getOrNull() }

    /** Службы для выбора ([kind] — для чего): без связи просьбу о передаче можно набрать по последнему списку. */
    suspend fun saveServices(profileKey: String, kind: String, items: List<HandoverService>) =
        dao.saveStaffList(StaffListCacheEntity(profileKey, "$SERVICES$kind", servicesJson(items).toString(), now()))

    suspend fun services(profileKey: String, kind: String): List<HandoverService>? =
        dao.staffList(profileKey, "$SERVICES$kind")?.let { entry -> runCatching { parseServices(JSONArray(entry.json)) }.getOrNull() }

    /** Виды работ и свои службы для новой заявки. */
    suspend fun saveNewTaskOptions(profileKey: String, options: NewTaskOptions) =
        dao.saveStaffList(StaffListCacheEntity(profileKey, NEW_TASK, JSONObject().put("everywhere", options.everywhere).put("own", servicesJson(options.own))
            .put("types", JSONArray(options.workTypes.map { JSONObject().put("id", it.id).put("title", it.title).put("serviceId", it.serviceId ?: JSONObject.NULL).put("overHouse", it.overHouse) })).toString(), now()))

    suspend fun newTaskOptions(profileKey: String): NewTaskOptions? = dao.staffList(profileKey, NEW_TASK)?.let { entry -> runCatching {
        val row = JSONObject(entry.json)
        val types = row.getJSONArray("types")
        NewTaskOptions((0 until types.length()).map { types.getJSONObject(it) }.map { WorkTypeChoice(it.getString("id"), it.getString("title"), if (it.isNull("serviceId")) null else it.getString("serviceId"), it.getBoolean("overHouse")) },
            parseServices(row.getJSONArray("own")), row.getBoolean("everywhere"))
    }.getOrNull() }

    /** Список людей старше [maxAgeMs] или его нет: пора загрузить, пока связь есть. */
    suspend fun assigneesOutdated(profileKey: String, departmentId: Long, maxAgeMs: Long = 60 * 60 * 1000L): Boolean =
        outdated(profileKey, "$ASSIGNEES$departmentId", maxAgeMs)

    /** То же для справочников новой заявки и передачи: без связи форма открывается и у того, кто её ещё не открывал. */
    suspend fun newTaskOptionsOutdated(profileKey: String): Boolean = outdated(profileKey, NEW_TASK, HOUR_MS)
    suspend fun servicesOutdated(profileKey: String, kind: String): Boolean = outdated(profileKey, "$SERVICES$kind", HOUR_MS)

    private suspend fun outdated(profileKey: String, name: String, maxAgeMs: Long) = (dao.staffList(profileKey, name)?.savedAt ?: 0) < now() - maxAgeMs

    /**
     * Кто вошёл и что ему видно: чтобы без связи открыть приложение с сохранённым списком, а не выбрасывать на экран входа.
     * Права здесь только для вида экранов, каждое действие проверяет ядро. Ключ входа не храним, только его отпечаток:
     * запись от прежнего входа к новому не подойдёт.
     */
    suspend fun saveSession(session: StaffMobileSession) =
        dao.saveStaffList(StaffListCacheEntity(SESSION, SESSION, sessionJson(session), now()))

    suspend fun session(token: String): StaffMobileSession? =
        dao.staffList(SESSION, SESSION)?.let { entry -> runCatching { parseSession(entry.json, token) }.getOrNull() }

    /** Время загрузки сохранённой очереди: без связи человек должен видеть, на какой час эти данные. */
    suspend fun queueSavedAt(profileKey: String, departmentId: Long, filter: String): Long? =
        dao.staffList(profileKey, queueScope(departmentId, filter))?.savedAt

    /** Открытая карточка со всем, что человек видел. [mine] — заявка назначена на него самого: только тогда храним телефон жителя. */
    suspend fun saveCard(profileKey: String, application: ForemanApplication, reports: List<StaffCompletionReport>, history: List<StaffHistoryEvent>, mine: Boolean) {
        dao.deleteOldStaffCards(profileKey, now() - CARD_TTL_MS)
        store(profileKey, StaffCard(application, reports, history, whole = true, savedAt = now()), mine)
    }

    /**
     * Свои заявки сохраняем сразу из списка: мастер спустится в подвал, ни разу их не открыв. Отчёты и историю
     * уже сохранённой карточки той же версии оставляем.
     */
    suspend fun saveOwnCards(profileKey: String, mine: List<ForemanApplication>) = mine.forEach { fresh ->
        val old = card(profileKey, fresh.id)?.takeIf { it.whole && it.application.version == fresh.version && fresh.version != null }
        store(profileKey, StaffCard(fresh.copy(dangerEnds = old?.application?.dangerEnds.orEmpty()), old?.reports.orEmpty(), old?.history.orEmpty(), old != null, now()), mine = true)
    }

    suspend fun card(profileKey: String, applicationId: Long): StaffCard? = dao.staffList(profileKey, cardScope(applicationId))
        ?.takeIf { it.savedAt >= now() - CARD_TTL_MS }
        ?.let { entry -> runCatching { StaffCardJson.parse(entry.json, entry.savedAt) }.getOrNull() }

    /** Заявка человеку больше не видна: и с телефона её убираем. */
    suspend fun dropCard(profileKey: String, applicationId: Long) = dao.deleteStaffList(profileKey, cardScope(applicationId))

    private suspend fun store(profileKey: String, card: StaffCard, mine: Boolean) = dao.saveStaffList(
        StaffListCacheEntity(profileKey, cardScope(card.application.id), StaffCardJson.write(card, withPhone = mine).toString(), card.savedAt),
    )

    suspend fun clear(profileKey: String) = dao.clearStaffLists(profileKey)

    /** Вход закончился: на телефоне не остаётся ни списков, ни карточек. */
    suspend fun clearAll() = dao.clearAllStaffLists()

    companion object {
        private const val DEPARTMENTS = "departments"
        private const val ASSIGNEES = "assignees:"
        private const val SESSION = "session"
        private const val SERVICES = "services:"
        private const val NEW_TASK = "new_task"
        private const val HOUR_MS = 60 * 60 * 1000L

        private fun servicesJson(items: List<HandoverService>) = JSONArray(items.map { JSONObject().put("id", it.id).put("title", it.title) })
        private fun parseServices(rows: JSONArray) = (0 until rows.length()).map { rows.getJSONObject(it) }.map { HandoverService(it.getString("id"), it.getString("title")) }

        /** Дольше недели карточка не хранится: решать по ней уже нельзя, а данные жителя лежать не должны. */
        const val CARD_TTL_MS = 7 * 24 * 60 * 60 * 1000L

        internal fun cardScope(applicationId: Long) = "card:$applicationId"

        private fun fingerprint(token: String): String =
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()).joinToString("") { "%02x".format(it) }

        internal fun sessionJson(s: StaffMobileSession): String = JSONObject().put("token", fingerprint(s.token)).put("id", s.id).put("login", s.login).put("name", s.displayName)
            .put("capabilities", JSONArray(s.capabilities)).put("departments", JSONArray(s.departmentIds))
            .put("serviceRights", JSONObject().apply { s.serviceRights.forEach { (right, ids) -> put(right, JSONArray(ids)) } })
            .put("modules", JSONArray(s.modules.map { m -> JSONObject().put("id", m.id).put("version", m.version).put("capabilities", JSONArray(m.capabilities))
                .put("title", m.title ?: JSONObject.NULL).put("icon", m.icon).put("order", m.order).put("screen", m.screen) })).toString()

        /** null — запись осталась от другого входа. */
        internal fun parseSession(json: String, token: String): StaffMobileSession? {
            val row = JSONObject(json)
            if (row.getString("token") != fingerprint(token)) return null
            fun strings(a: JSONArray) = (0 until a.length()).map { a.getString(it) }.toSet()
            val departments = row.getJSONArray("departments")
            val modules = row.getJSONArray("modules")
            return StaffMobileSession(token, row.getLong("id"), row.getString("login"), row.getString("name"), strings(row.getJSONArray("capabilities")),
                (0 until departments.length()).map { departments.getLong(it) },
                (0 until modules.length()).map { modules.getJSONObject(it) }.map { m ->
                    StaffModule(m.getString("id"), m.getInt("version"), strings(m.getJSONArray("capabilities")), if (m.isNull("title")) null else m.getString("title"),
                        m.getString("icon"), m.getInt("order"), m.getString("screen"))
                },
                row.getJSONObject("serviceRights").let { rights -> rights.keys().asSequence().associateWith { right ->
                    rights.getJSONArray(right).let { ids -> (0 until ids.length()).map { ids.getLong(it) }.toSet() }
                } })
        }

        internal fun queueScope(departmentId: Long, filter: String) = "queue:$departmentId:$filter"

        /** Одна запись базы больше 2 МБ не читается: большую очередь храним началом, аварии в него попадают всегда. */
        internal fun toStore(items: List<ForemanApplication>): List<ForemanApplication> =
            items.sortedBy { !StaffPriority.isEmergency(it.priority) }.take(200)

        /** Вместе с заявками храним, сколько их было всего: иначе без связи начало очереди выглядело бы целой. */
        internal fun queueJson(queue: StaffQueue): String {
            val stored = toStore(queue.items)
            val total = queue.cutFrom ?: queue.items.size
            return JSONObject().put("total", total).put("items", JSONArray(stored.map { it.toJson() })).toString()
        }

        internal fun parseSaved(json: String): StaffQueue {
            if (json.startsWith("[")) return StaffQueue(parseQueue(json)) // сохранено прежней версией приложения
            val row = JSONObject(json)
            val items = parseQueue(row.getJSONArray("items").toString())
            return StaffQueue(items, row.getInt("total").takeIf { it > items.size })
        }

        internal fun ForemanApplication.toJson(): JSONObject = JSONObject()
            .put("id", id).put("publicNumber", publicNumber).put("status", status).put("priority", priority).put("topic", topic)
            .put("address", address).put("description", description).put("createdAt", createdAt).put("updatedAt", updatedAt)
            .put("dueAt", dueAt).put("departmentId", departmentId ?: JSONObject.NULL).put("departmentName", departmentName)
            .put("assigneeUserId", assigneeUserId ?: JSONObject.NULL).put("assigneeName", assigneeName).put("completionReportState", completionReportState).put("dispatch", dispatch).put("doneAt", doneAt)
            .put("departmentPhone", departmentPhone).put("partner", partner).put("needsWorkType", needsWorkType)
            .apply { wait?.let { put("wait", it.toJson()) }; version?.let { put("version", it) } }

        internal fun parseQueue(json: String): List<ForemanApplication> = JSONArray(json).let { rows ->
            (0 until rows.length()).map { parseApplication(rows.getJSONObject(it)) }
        }

        internal fun parseApplication(row: JSONObject): ForemanApplication = ForemanApplication(
            id = row.getLong("id"), publicNumber = row.optString("publicNumber"), status = row.optString("status"), priority = row.optString("priority"),
            topic = row.optString("topic"), address = row.optString("address"), description = row.optString("description"),
            createdAt = row.optString("createdAt"), updatedAt = row.optString("updatedAt"), dueAt = row.optString("dueAt"),
            departmentId = if (row.isNull("departmentId")) null else row.getLong("departmentId"), departmentName = row.optString("departmentName"),
            assigneeUserId = if (row.isNull("assigneeUserId")) null else row.getLong("assigneeUserId"), assigneeName = row.optString("assigneeName"),
            completionReportState = row.optString("completionReportState"), dispatch = row.optString("dispatch"), doneAt = row.optString("doneAt"), wait = TaskWait.fromJson(row.optJSONObject("wait")), partner = row.optString("partner"),
            version = row.optInt("version").takeIf { it > 0 }, departmentPhone = row.optString("departmentPhone"), needsWorkType = row.optBoolean("needsWorkType"),
        )
    }
}

package ru.urbelyx.staff.offline

import java.security.MessageDigest
import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffModule
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.StaffQueue
import ru.urbelyx.staff.network.TaskWait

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

    /**
     * Кто вошёл и что ему видно: чтобы без связи открыть приложение с сохранённым списком, а не выбрасывать на экран входа.
     * Права здесь только для вида экранов, каждое действие проверяет ядро. Ключ входа не храним, только его отпечаток:
     * запись от прежнего входа к новому не подойдёт.
     */
    suspend fun saveSession(session: StaffMobileSession) =
        dao.saveStaffList(StaffListCacheEntity(SESSION, SESSION, sessionJson(session), now()))

    suspend fun session(token: String): StaffMobileSession? =
        dao.staffList(SESSION, SESSION)?.let { entry -> runCatching { parseSession(entry.json, token) }.getOrNull() }

    suspend fun clear(profileKey: String) = dao.clearStaffLists(profileKey)

    companion object {
        private const val DEPARTMENTS = "departments"
        private const val SESSION = "session"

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
            .put("partner", partner).apply { wait?.let { put("wait", it.toJson()) } }

        internal fun parseQueue(json: String): List<ForemanApplication> = JSONArray(json).let { rows ->
            (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                ForemanApplication(
                    id = row.getLong("id"), publicNumber = row.optString("publicNumber"), status = row.optString("status"), priority = row.optString("priority"),
                    topic = row.optString("topic"), address = row.optString("address"), description = row.optString("description"),
                    createdAt = row.optString("createdAt"), updatedAt = row.optString("updatedAt"), dueAt = row.optString("dueAt"),
                    departmentId = if (row.isNull("departmentId")) null else row.getLong("departmentId"), departmentName = row.optString("departmentName"),
                    assigneeUserId = if (row.isNull("assigneeUserId")) null else row.getLong("assigneeUserId"), assigneeName = row.optString("assigneeName"),
                    completionReportState = row.optString("completionReportState"), dispatch = row.optString("dispatch"), doneAt = row.optString("doneAt"), wait = TaskWait.fromJson(row.optJSONObject("wait")), partner = row.optString("partner"),
                )
            }
        }
    }
}

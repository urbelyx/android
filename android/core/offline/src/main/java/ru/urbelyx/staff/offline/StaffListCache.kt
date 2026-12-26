package ru.urbelyx.staff.offline

import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffPriority

/**
 * Последние загруженные очередь и подразделения сотрудника: экран открывается сразу с ними, свежие данные
 * подтягиваются следом. Метки СТЭК (debtMark) приходят только в карточке и сюда не попадают.
 */
class StaffListCache(private val dao: OfflineDao, private val now: () -> Long = System::currentTimeMillis) {
    suspend fun saveQueue(profileKey: String, departmentId: Long, filter: String, items: List<ForemanApplication>) =
        dao.saveStaffList(StaffListCacheEntity(profileKey, queueScope(departmentId, filter), JSONArray(toStore(items).map { it.toJson() }).toString(), now()))

    suspend fun queue(profileKey: String, departmentId: Long, filter: String): List<ForemanApplication>? =
        dao.staffList(profileKey, queueScope(departmentId, filter))?.let { entry -> runCatching { parseQueue(entry.json) }.getOrNull() }

    suspend fun saveDepartments(profileKey: String, items: List<StaffDepartment>) =
        dao.saveStaffList(StaffListCacheEntity(profileKey, DEPARTMENTS, JSONArray(items.map { JSONObject().put("id", it.id).put("name", it.name) }).toString(), now()))

    suspend fun departments(profileKey: String): List<StaffDepartment>? = dao.staffList(profileKey, DEPARTMENTS)?.let { entry ->
        runCatching { JSONArray(entry.json).let { rows -> (0 until rows.length()).map { rows.getJSONObject(it).let { row -> StaffDepartment(row.getLong("id"), row.getString("name")) } } } }.getOrNull()
    }

    suspend fun clear(profileKey: String) = dao.clearStaffLists(profileKey)

    companion object {
        private const val DEPARTMENTS = "departments"
        internal fun queueScope(departmentId: Long, filter: String) = "queue:$departmentId:$filter"

        /** Одна запись базы больше 2 МБ не читается: большую очередь храним началом, аварии в него попадают всегда. */
        internal fun toStore(items: List<ForemanApplication>): List<ForemanApplication> =
            items.sortedBy { !StaffPriority.isEmergency(it.priority) }.take(200)

        internal fun ForemanApplication.toJson(): JSONObject = JSONObject()
            .put("id", id).put("publicNumber", publicNumber).put("status", status).put("priority", priority).put("topic", topic)
            .put("address", address).put("description", description).put("createdAt", createdAt).put("updatedAt", updatedAt)
            .put("dueAt", dueAt).put("departmentId", departmentId ?: JSONObject.NULL).put("departmentName", departmentName)
            .put("assigneeUserId", assigneeUserId ?: JSONObject.NULL).put("assigneeName", assigneeName).put("completionReportState", completionReportState).put("dispatch", dispatch).put("doneAt", doneAt)

        internal fun parseQueue(json: String): List<ForemanApplication> = JSONArray(json).let { rows ->
            (0 until rows.length()).map { index ->
                val row = rows.getJSONObject(index)
                ForemanApplication(
                    id = row.getLong("id"), publicNumber = row.optString("publicNumber"), status = row.optString("status"), priority = row.optString("priority"),
                    topic = row.optString("topic"), address = row.optString("address"), description = row.optString("description"),
                    createdAt = row.optString("createdAt"), updatedAt = row.optString("updatedAt"), dueAt = row.optString("dueAt"),
                    departmentId = if (row.isNull("departmentId")) null else row.getLong("departmentId"), departmentName = row.optString("departmentName"),
                    assigneeUserId = if (row.isNull("assigneeUserId")) null else row.getLong("assigneeUserId"), assigneeName = row.optString("assigneeName"),
                    completionReportState = row.optString("completionReportState"), dispatch = row.optString("dispatch"), doneAt = row.optString("doneAt"),
                )
            }
        }
    }
}

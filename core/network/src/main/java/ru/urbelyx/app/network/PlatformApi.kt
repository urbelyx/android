package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.DutyShift
import ru.urbelyx.app.model.House
import ru.urbelyx.app.model.HouseNotice
import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.NewTask
import ru.urbelyx.app.model.Person
import ru.urbelyx.app.model.Service
import ru.urbelyx.app.model.Session
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskPage
import ru.urbelyx.app.model.TaskStatus
import ru.urbelyx.app.model.WorkType
import java.net.URLEncoder

/** Отбор списка задач — те же параметры, что у `GET /tasks` в договоре. */
data class TaskFilter(
    val status: TaskStatus? = null,
    val needsAttention: Boolean = false,
    val escalated: Boolean = false,
    val emergency: Boolean = false,
)

/**
 * Клиент договора платформы (`urbelyx/api`). Только переводит запросы и ответы — своих правил нет.
 * Все вызовы блокирующие: звать из фонового потока.
 */
class PlatformApi(
    baseUrl: String,
    private val appVersion: String,
    private val transport: HttpTransport = UrlConnectionTransport(),
) {
    private val root = baseUrl.trim().trimEnd('/')

    // ---------- вход ----------

    fun login(login: String, password: String): Session =
        call("POST", "/auth/login", null, JSONObject().put("login", login).put("password", password).put("client", "android")).toSession()

    fun logout(token: String) { call("POST", "/auth/logout", token) }

    fun changePassword(token: String, current: String, next: String) {
        call("POST", "/auth/password", token, JSONObject().put("currentPassword", current).put("newPassword", next))
    }

    fun me(token: String): Me = call("GET", "/me", token).toMe()

    // ---------- задачи ----------

    fun tasks(token: String, filter: TaskFilter = TaskFilter(), cursor: String? = null, limit: Int = 50): TaskPage {
        val query = buildList {
            filter.status?.let { add("status" to it.code) }
            if (filter.needsAttention) add("needsAttention" to "true")
            if (filter.escalated) add("escalated" to "true")
            if (filter.emergency) add("emergency" to "true")
            cursor?.let { add("cursor" to it) }
            add("limit" to limit.toString())
        }
        return call("GET", "/tasks" + query.toQuery(), token).toTaskPage()
    }

    fun task(token: String, id: String): Task = call("GET", "/tasks/${id.path()}", token).toTask()

    fun start(token: String, id: String): Task = call("POST", "/tasks/${id.path()}/start", token).toTask()

    fun complete(token: String, id: String, note: String): Task =
        call("POST", "/tasks/${id.path()}/complete", token, JSONObject().apply { if (note.isNotBlank()) put("note", note.trim()) }).toTask()

    fun confirm(token: String, id: String): Task = call("POST", "/tasks/${id.path()}/confirm", token).toTask()

    fun assign(token: String, id: String, assigneeId: String): Task =
        call("POST", "/tasks/${id.path()}/assign", token, JSONObject().put("assigneeId", assigneeId)).toTask()

    fun cancel(token: String, id: String, reason: String): Task =
        call("POST", "/tasks/${id.path()}/cancel", token, JSONObject().put("reason", reason.trim())).toTask()

    fun classify(token: String, id: String, workTypeId: String): Task =
        call("POST", "/tasks/${id.path()}/classify", token, JSONObject().put("workTypeId", workTypeId)).toTask()

    fun createTask(token: String, task: NewTask): Task {
        val address = JSONObject().put("text", task.addressText.trim())
        task.houseId?.let { address.put("houseId", it) }
        task.premise?.takeIf { it.isNotBlank() }?.let { address.put("premise", it.trim()) }
        task.entrance?.takeIf { it.isNotBlank() }?.let { address.put("entrance", it.trim()) }
        val body = JSONObject().put("workTypeId", task.workTypeId).put("title", task.title.trim()).put("address", address)
        task.description?.takeIf { it.isNotBlank() }?.let { body.put("description", it.trim()) }
        task.applicantPhone?.takeIf { it.isNotBlank() }?.let { body.put("applicantPhone", it.trim()) }
        return call("POST", "/tasks", token, body).toTask()
    }

    // ---------- справочники ----------

    fun houses(token: String, q: String, limit: Int = 20): List<House> =
        call("GET", "/houses" + listOf("q" to q, "limit" to limit.toString()).toQuery(), token).items { it.toHouse() }.filter { it.active }.map { it.house }

    fun people(token: String, serviceId: String? = null): List<Person> {
        val query = buildList { serviceId?.let { add("serviceId" to it) }; add("active" to "true") }
        return call("GET", "/people" + query.toQuery(), token).items { it.toPerson() }
    }

    fun dutyNow(token: String, serviceId: String): List<DutyShift> =
        call("GET", "/services/${serviceId.path()}/duty/now", token).items { it.toDutyShift() }

    fun notices(token: String): List<HouseNotice> = call("GET", "/notices", token).items { it.toNotice() }

    fun services(token: String): List<Service> = call("GET", "/services", token).items { it.toService() }

    fun workTypes(token: String): List<WorkType> = call("GET", "/work-types", token).items { it.toWorkType() }

    // ---------- общее ----------

    private fun call(method: String, path: String, token: String?, body: JSONObject? = null): JSONObject {
        val headers = buildMap {
            put("Accept", "application/json")
            put("Cache-Control", "no-store")
            put("X-App-Version", appVersion)
            token?.let { put("Authorization", "Bearer $it") }
            // Без тела — без Content-Type: иначе сервер ждёт JSON и отвечает «пустое тело».
            if (body != null) put("Content-Type", "application/json; charset=utf-8")
        }
        val response = try {
            transport.send(method, root + path, headers, body?.toString())
        } catch (error: java.io.IOException) {
            throw ApiError.offline(error)
        }
        if (response.status !in 200..299) throw ApiError.from(response.status, response.body)
        if (response.body.isBlank()) return JSONObject()
        return runCatching { JSONObject(response.body) }.getOrElse { throw ApiError(response.status, "bad_response", "Сервер ответил непонятно.") }
    }

    private fun String.path(): String = URLEncoder.encode(this, "UTF-8")

    private fun List<Pair<String, String>>.toQuery(): String =
        if (isEmpty()) "" else joinToString("&", prefix = "?") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    private fun <T> JSONObject.items(map: (JSONObject) -> T): List<T> = optJSONArray("items").objects().map(map)
}

package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.DutyShift
import ru.urbelyx.app.model.House
import ru.urbelyx.app.model.HouseNotice
import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.Person
import ru.urbelyx.app.model.Service
import ru.urbelyx.app.model.Session
import ru.urbelyx.app.model.WorkType
import java.net.URLEncoder
import java.util.UUID

/**
 * Клиент договора платформы (`urbelyx/api` 0.10.1). Только переводит запросы и ответы — своих правил нет.
 * Все вызовы блокирующие: звать из фонового потока. Запросы задач — в TaskApi.kt.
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

    // ---------- справочники ----------

    fun houses(token: String, q: String, limit: Int = 20): List<House> =
        call("GET", "/houses" + listOf("q" to q, "limit" to limit.toString()).toQuery(), token).items { it.toHouse() }.filter { it.active }.map { it.house }

    fun dutyNow(token: String, serviceId: String): List<DutyShift> =
        call("GET", "/services/${serviceId.path()}/duty/now", token).items { it.toDutyShift() }

    fun notices(token: String): List<HouseNotice> = call("GET", "/notices", token).items { it.toNotice() }

    fun services(token: String): List<Service> = call("GET", "/services", token).items { it.toService() }

    fun workTypes(token: String): List<WorkType> = call("GET", "/work-types", token).items { it.toWorkType() }

    fun people(token: String, serviceId: String? = null): List<Person> {
        val query = buildList { serviceId?.let { add("serviceId" to it) }; add("active" to "true") }
        return call("GET", "/people" + query.toQuery(), token).items { it.toPerson() }
    }

    // ---------- общее ----------

    /**
     * Один запрос. [operationKey] — ключ операции (`Idempotency-Key`): повтор с тем же ключом ядро не выполнит дважды.
     */
    internal fun call(method: String, path: String, token: String?, body: JSONObject? = null, operationKey: String? = null): JSONObject {
        val headers = buildMap {
            put("Accept", "application/json")
            put("Cache-Control", "no-store")
            put("X-App-Version", appVersion)
            token?.let { put("Authorization", "Bearer $it") }
            operationKey?.let { put("Idempotency-Key", it) }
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

    internal fun String.path(): String = URLEncoder.encode(this, "UTF-8")

    internal fun List<Pair<String, String>>.toQuery(): String =
        if (isEmpty()) "" else joinToString("&", prefix = "?") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    internal fun <T> JSONObject.items(map: (JSONObject) -> T): List<T> = optJSONArray("items").objects().map(map)

    companion object {
        fun newOperationKey(): String = UUID.randomUUID().toString()
    }
}

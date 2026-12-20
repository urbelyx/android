package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.AppVersion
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
 * Клиент договора платформы (`urbelyx/api` 0.14.0). Только переводит запросы и ответы — своих правил нет.
 * Все вызовы блокирующие: звать из фонового потока. Запросы задач — в TaskApi.kt.
 */
class PlatformApi(
    baseUrl: String,
    private val appVersion: String,
    /** Номер сборки (versionCode): ядро сравнивает его с минимальной и отвечает 426, если пора обновиться. */
    private val appBuild: Int = 0,
    private val transport: HttpTransport = UrlConnectionTransport(),
) {
    private val root = baseUrl.trim().trimEnd('/')

    /** Номер установки и название телефона — уходят при входе, чтобы ядро знало доверенный телефон (0.16.0). */
    @Volatile var device: Pair<String, String>? = null

    // ---------- вход ----------

    /** [code] — шесть цифр из приложения-аутентификатора, если ядро ответило `second_factor_required`. */
    fun login(login: String, password: String, code: String? = null): Session {
        val body = JSONObject().put("login", login).put("password", password).put("client", "android")
        if (code != null) body.put("code", code)
        return call("POST", "/auth/login", null, withDevice(body)).toSession()
    }

    fun logout(token: String) { call("POST", "/auth/logout", token) }

    fun changePassword(token: String, current: String, next: String) {
        call("POST", "/auth/password", token, JSONObject().put("currentPassword", current).put("newPassword", next))
    }

    fun me(token: String): Me = call("GET", "/me", token).toMe()

    // ---------- версия и уведомления ----------

    /** Последняя и минимальная сборка (открыто без входа). */
    fun appVersion(): AppVersion = call("GET", "/app/version?platform=android", null).toAppVersion()

    /** Ключ телефона в службе уведомлений (FCM): ядро шлёт на него уведомления о работе. */
    fun registerDevice(token: String, fcmToken: String) {
        call("PUT", "/me/device", token, JSONObject().put("provider", "fcm").put("token", fcmToken))
    }

    fun unregisterDevice(token: String) { call("DELETE", "/me/device", token) }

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
    internal fun withDevice(body: JSONObject): JSONObject = body.apply { device?.let { (id, name) -> put("deviceId", id).put("deviceName", name) } }

    internal fun call(method: String, path: String, token: String?, body: JSONObject? = null, operationKey: String? = null): JSONObject {
        val headers = buildMap {
            put("Accept", "application/json")
            put("Cache-Control", "no-store")
            put("X-App-Version", appVersion)
            if (appBuild > 0) put("X-App-Build", appBuild.toString())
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

    /** Запрос с телом-снимком или ответом-снимком (фото задачи). Ошибки — тем же видом, что у [call]. */
    internal fun callBytes(method: String, path: String, token: String, body: ByteArray?, contentType: String?, operationKey: String? = null): BinaryResponse {
        val headers = buildMap {
            put("Accept", "image/jpeg, image/png, application/json")
            put("Cache-Control", "no-store")
            put("X-App-Version", appVersion)
            if (appBuild > 0) put("X-App-Build", appBuild.toString())
            put("Authorization", "Bearer $token")
            operationKey?.let { put("Idempotency-Key", it) }
            if (body != null && contentType != null) put("Content-Type", contentType)
        }
        val response = try {
            transport.sendBytes(method, root + path, headers, body)
        } catch (error: java.io.IOException) {
            throw ApiError.offline(error)
        }
        if (response.status !in 200..299) throw ApiError.from(response.status, response.body.toString(Charsets.UTF_8))
        return response
    }

    internal fun String.path(): String = URLEncoder.encode(this, "UTF-8")

    internal fun List<Pair<String, String>>.toQuery(): String =
        if (isEmpty()) "" else joinToString("&", prefix = "?") { (k, v) -> "$k=${URLEncoder.encode(v, "UTF-8")}" }

    internal fun <T> JSONObject.items(map: (JSONObject) -> T): List<T> = optJSONArray("items").objects().map(map)

    companion object {
        fun newOperationKey(): String = UUID.randomUUID().toString()
    }
}

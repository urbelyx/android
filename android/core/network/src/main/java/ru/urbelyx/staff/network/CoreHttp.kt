package ru.urbelyx.staff.network

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Подключение к ядру новой платформы (договор `urbelyx/api`). Один корень адреса для всех запросов,
 * ошибки ядра `{ code, message }` превращаются в [WorkerApiException], как ждут экраны приложения.
 */
internal class CoreHttp(
    baseUrl: String,
    private val appVersionName: String,
    private val onAppUpdate: ((StaffAppUpdate) -> Unit)?,
    private val openConnection: (URL) -> HttpURLConnection,
) {
    /** На сколько часы телефона спешат против ядра по последнему ответу; 0 — ещё не спрашивали. */
    @Volatile var clockAheadMs: Long? = null
        private set

    val root: String = baseUrl.trim().trimEnd('/').also {
        require(it.startsWith("https://", ignoreCase = true)) { "Адрес API должен начинаться с https://" }
    }

    fun json(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
        idempotencyKey: String? = null,
        contentType: String = JSON_TYPE,
        rawBody: ByteArray? = null,
    ): JSONObject {
        val (status, bytes) = exchange(method, path, token, body, idempotencyKey, contentType, rawBody, "application/json")
        val text = bytes.toString(Charsets.UTF_8)
        if (status !in 200..299) throw failure(status, text)
        if (path != VERSION_PATH) checkVersionNow()
        if (text.isBlank()) return JSONObject()
        return runCatching { JSONObject(text) }.getOrElse { throw WorkerApiException(status, "Сервер ответил непонятно.", "bad_response") }
    }

    /** Ответ-снимок (фото задачи). */
    fun bytes(path: String, token: String): ByteArray {
        val (status, bytes) = exchange("GET", path, token, null, null, JSON_TYPE, null, "image/jpeg, image/png, application/json")
        if (status !in 200..299) throw failure(status, bytes.toString(Charsets.UTF_8))
        return bytes
    }

    /** Код ответа и тело без разбора: для запросов, где важен сам код (202 — ещё ждём). */
    fun raw(method: String, path: String, token: String?, body: JSONObject?): Pair<Int, JSONObject?> {
        val (status, bytes) = exchange(method, path, token, body, null, JSON_TYPE, null, "application/json")
        val json = runCatching { JSONObject(bytes.toString(Charsets.UTF_8)) }.getOrNull()
        if (status == 426) onAppUpdate?.let { notify -> json?.toUpdate()?.let(notify) }
        return status to json
    }

    /**
     * Не чаще раза в 30 минут спрашивает ядро о новой версии (`GET /app/version`, без входа) и, если сборка
     * новее установленной, передаёт её окну «Доступно обновление». Ошибка проверки работе не мешает.
     */
    fun checkVersionNow(force: Boolean = false) {
        val notify = onAppUpdate ?: return
        val build = CoreClient.appBuild.takeIf { it > 0 } ?: return
        val now = System.currentTimeMillis()
        synchronized(CoreHttp) {
            if (!force && now - lastVersionCheck < VERSION_CHECK_INTERVAL_MS) return
            lastVersionCheck = now
        }
        val update = runCatching {
            val (status, bytes) = exchange("GET", "$VERSION_PATH?platform=android", null, null, null, JSON_TYPE, null, "application/json")
            if (status == 200) coreAppUpdate(JSONObject(bytes.toString(Charsets.UTF_8)), build) else null
        }.getOrNull() ?: return
        notify(update)
    }

    private fun exchange(
        method: String, path: String, token: String?, body: JSONObject?, idempotencyKey: String?,
        contentType: String, rawBody: ByteArray?, accept: String,
    ): Pair<Int, ByteArray> {
        val connection = openConnection(URL(root + path))
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", accept)
            connection.setRequestProperty("Cache-Control", "no-store")
            connection.setRequestProperty("X-App-Version", appVersionName)
            CoreClient.appBuild.takeIf { it > 0 }?.let { connection.setRequestProperty("X-App-Build", it.toString()) }
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            idempotencyKey?.let { connection.setRequestProperty("Idempotency-Key", it) }
            // POST, PUT и DELETE без тела всё равно уходит как пустой JSON: иначе Android шлёт form-urlencoded и ядро отвечает 415.
            val payload = rawBody ?: body?.toString()?.toByteArray(Charsets.UTF_8)
                ?: if (method in setOf("POST", "PUT", "PATCH", "DELETE")) "{}".toByteArray() else null
            if (payload != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", if (rawBody != null) contentType else JSON_TYPE)
                connection.outputStream.use { it.write(payload) }
            }
            val status = connection.responseCode
            connection.date.takeIf { it > 0 }?.let { clockAheadMs = System.currentTimeMillis() - it }
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val bytes = stream?.use { input -> ByteArrayOutputStream().also { input.copyTo(it) }.toByteArray() } ?: ByteArray(0)
            return status to bytes
        } finally {
            connection.disconnect()
        }
    }

    private fun failure(status: Int, text: String): WorkerApiException {
        val json = runCatching { JSONObject(text) }.getOrNull()
        if (status == 426) onAppUpdate?.let { notify -> json?.toUpdate()?.let(notify) }
        val code = json?.optString("code").orEmpty()
        val message = json?.optString("message").orEmpty().ifBlank { defaultMessage(status) }
        return WorkerApiException(status, message, code, json?.optBoolean("dangerHeard") == true, json)
    }

    /** Ответ 426 ядра: `update` в виде AppVersion (с `latestBuild` и `sizeBytes`). */
    private fun JSONObject.toUpdate(): StaffAppUpdate? {
        val update = optJSONObject("update") ?: return null
        val version = update.optString("latestVersion").ifBlank { return null }
        return StaffAppUpdate(
            version = version,
            minimumSupportedVersion = version,
            changelog = update.optString("notes").lines().map(String::trim).filter(String::isNotBlank).take(30),
            downloadUrl = update.optString("downloadUrl"),
            sha256 = update.optString("sha256"),
            sizeBytes = update.optLong("sizeBytes"),
            mandatory = true,
            build = update.optInt("latestBuild"),
        )
    }

    companion object {
        const val JSON_TYPE = "application/json; charset=utf-8"
        private const val VERSION_PATH = "/app/version"
        private const val VERSION_CHECK_INTERVAL_MS = 30 * 60_000L
        @Volatile internal var lastVersionCheck = 0L

        fun q(value: String): String = URLEncoder.encode(value, "UTF-8")

        fun query(vararg pairs: Pair<String, Any?>): String = pairs.filter { it.second != null }
            .joinToString("&", prefix = "?") { (key, value) -> "$key=${q(value.toString())}" }.let { if (it == "?") "" else it }

        private fun defaultMessage(status: Int): String = when (status) {
            401 -> "Вход больше не действует. Войдите заново."
            403 -> "Нет права на это действие."
            404 -> "Не найдено."
            409 -> "Заявку уже изменили. Обновите карточку."
            413 -> "Снимок слишком большой."
            415 -> "Такой файл не подходит: нужен снимок JPEG или PNG."
            426 -> "Эта версия приложения устарела. Установите новую."
            429 -> "Слишком много попыток. Подождите минуту."
            in 500..599 -> "Сервер временно недоступен. Попробуйте позже."
            else -> "Ошибка сервера ($status)"
        }
    }
}

/** Общие настройки подключения, которые задаёт приложение при запуске. */
object CoreClient {
    /** Номер сборки (versionCode): ядро сравнивает его с минимальной и отвечает 426, если пора обновиться. */
    @Volatile var appBuild: Int = 0

    /** Номер установки и название телефона — уходят при входе, чтобы ядро знало доверенный телефон. */
    @Volatile var device: Pair<String, String>? = null
}

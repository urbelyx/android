package ru.urbelyx.staff.network

import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

data class WorkerSession(val token: String, val login: String, val displayName: String)

data class WorkerApplication(
    val id: Long,
    val publicNumber: String,
    val topic: String,
    val priority: String,
    val status: String,
    val address: String,
    val description: String,
    val dueAt: String,
    val departmentName: String,
    val departmentPhone: String,
    val completionReportState: String,
    val completionResult: String,
    val createdAt: String,
    val updatedAt: String,
    /** Задача электромонтёру (отключить / подключить), если заявка выдана по реестру должников. */
    val fieldWork: FieldWork? = null,
    /** Что исправить: причина, с которой отчёт вернули на доработку (Core отдаёт только для возвращённого отчёта). */
    val completionReviewNote: String = "",
)

data class WorkerAttachment(val id: Long, val url: String, val clientOperationId: String? = null)
data class WorkerPhotoUploadResult(val attachmentId: Long, val replayed: Boolean)
data class ApplicationDetails(val application: WorkerApplication, val attachments: List<WorkerAttachment>)

class WorkerApi(
    private val baseUrl: String,
    private val appVersionName: String = "0.0.0",
    var onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    private val openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val root: String = baseUrl.trim().trimEnd('/').also {
        require(it.startsWith("https://", ignoreCase = true)) { "Адрес API должен начинаться с https://" }
    }

    fun login(login: String, password: String, deviceLabel: String = "Urbelyx Staff Android"): WorkerSession {
        val body = JSONObject().put("login", login).put("password", password).put("deviceLabel", deviceLabel)
        val json = request("POST", "/auth/login", body = body)
        val user = json.getJSONObject("user")
        return WorkerSession(json.getString("accessToken"), user.optString("login", login), user.optString("displayName"))
    }

    fun me(token: String): WorkerSession {
        val user = request("GET", "/me", token = token).getJSONObject("user")
        return WorkerSession(token, user.optString("login"), user.optString("displayName"))
    }

    fun logout(token: String) { request("POST", "/auth/logout", token = token, allowEmpty = true) }

    /** Привязать токен push (FCM / RuStore) к текущей сессии (Core docs/staff-push.md). true — сервер сейчас отправляет push. */
    fun registerPushDevice(token: String, provider: String, deviceToken: String): Boolean {
        require(provider == "fcm" || provider == "rustore") { "Неизвестный поставщик push" }
        return request("PUT", "/push/device", token = token, body = JSONObject().put("provider", provider).put("token", deviceToken)).optBoolean("delivery", false)
    }

    /** Убрать токены push этой сессии (перед выходом). */
    fun unregisterPushDevice(token: String) { request("DELETE", "/push/device", token = token, allowEmpty = true) }

    fun applications(token: String): List<WorkerApplication> = request("GET", "/applications?status=open", token = token)
        .getJSONArray("applications").let { array ->
            (0 until array.length()).map { array.getJSONObject(it).toApplication() }
        }

    fun application(token: String, id: Long): ApplicationDetails {
        val json = request("GET", "/applications/$id", token = token)
        val attachments = json.optJSONArray("attachments")
        return ApplicationDetails(
            json.getJSONObject("application").toApplication(),
            if (attachments == null) emptyList() else (0 until attachments.length()).map {
                val item = attachments.getJSONObject(it)
                WorkerAttachment(item.getLong("id"), item.getString("url"), item.optString("clientOperationId").takeIf { it.isNotBlank() && it != "null" })
            },
        )
    }

    fun start(token: String, id: Long, operationId: String): WorkerApplication = request(
        "POST", "/applications/$id/start", token, JSONObject(), operationId,
    ).getJSONObject("application").toApplication()

    fun uploadPhoto(token: String, id: Long, operationId: String, mimeType: String, bytes: ByteArray): WorkerPhotoUploadResult {
        require(mimeType in setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif", "image/avif")) {
            "Выберите фотографию в поддерживаемом формате"
        }
        val json = request("POST", "/applications/$id/photos", token = token, idempotencyKey = operationId, contentType = mimeType, rawBody = bytes)
        return WorkerPhotoUploadResult(json.getLong("attachmentId"), json.optBoolean("replayed"))
    }

    fun complete(token: String, id: Long, operationId: String, result: String, fieldResult: FieldResult? = null): WorkerApplication = request(
        "POST", "/applications/$id/complete", token,
        JSONObject().put("completionResult", result).apply { fieldResult?.let { put("fieldResult", it.toJson()) } }, operationId,
    ).getJSONObject("application").toApplication()

    fun reportProgress(token: String, id: Long, operationId: String, report: String): WorkerApplication = request(
        "POST", "/applications/$id/progress", token, JSONObject().put("reportText", report), operationId,
    ).getJSONObject("application").toApplication()

    private fun request(
        method: String,
        path: String,
        token: String? = null,
        body: JSONObject? = null,
        idempotencyKey: String? = null,
        contentType: String = "application/json; charset=utf-8",
        rawBody: ByteArray? = null,
        allowEmpty: Boolean = false,
    ): JSONObject {
        val connection = openConnection(URL("$root/api/worker/v1$path"))
        try {
            connection.requestMethod = method
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Accept", "application/json")
            connection.setRequestProperty("Cache-Control", "no-store")
            connection.setRequestProperty("X-Staff-App-Version", appVersionName)
            token?.let { connection.setRequestProperty("Authorization", "Bearer $it") }
            idempotencyKey?.let { connection.setRequestProperty("Idempotency-Key", it) }
            if (body != null || rawBody != null) {
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", contentType)
                connection.outputStream.use { output ->
                    when {
                        rawBody != null -> output.write(rawBody)
                        body != null -> output.write(body.toString().toByteArray(Charsets.UTF_8))
                    }
                }
            }
            val status = connection.responseCode
            if (allowEmpty && status in 200..299) return JSONObject()
            val stream = if (status in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.use { input ->
                val output = ByteArrayOutputStream()
                input.copyTo(output)
                output.toString(Charsets.UTF_8.name())
            }.orEmpty()
            val responseJson = runCatching { JSONObject(response) }.getOrNull()
            StaffAppUpdate.from(responseJson ?: JSONObject(), mandatory = status == 426)?.let { onAppUpdate?.invoke(it) }
            if (status !in 200..299) {
                val message = runCatching { responseJson?.getJSONObject("error")?.getString("message") }.getOrNull()
                throw WorkerApiException(status, message ?: "Ошибка сервера ($status)")
            }
            return responseJson ?: JSONObject()
        } finally {
            connection.disconnect()
        }
    }

    private fun JSONObject.toApplication() = WorkerApplication(
        id = getLong("id"),
        publicNumber = optString("publicNumber").ifBlank { "#${getLong("id")}" },
        topic = optString("topic").ifBlank { "Заявка" },
        priority = optString("priority"),
        status = optString("status"),
        address = optString("address"),
        description = optString("description"),
        dueAt = stringOrEmpty("dueAt"),
        departmentName = stringOrEmpty("departmentName"),
        departmentPhone = stringOrEmpty("departmentPhone"),
        completionReportState = stringOrEmpty("completionReportState"),
        completionResult = stringOrEmpty("completionResult"),
        createdAt = stringOrEmpty("createdAt").ifBlank { stringOrEmpty("created_at") },
        updatedAt = stringOrEmpty("updatedAt").ifBlank { stringOrEmpty("updated_at") },
        fieldWork = FieldWork.fromJson(optJSONObject("fieldWork")),
        completionReviewNote = stringOrEmpty("completionReviewNote").trim(),
    )

    private fun JSONObject.stringOrEmpty(name: String): String = when (val value = opt(name)) {
        null, JSONObject.NULL -> ""
        else -> value.toString()
    }
}

class WorkerApiException(val status: Int, override val message: String) : Exception(message)

fun newOperationId(): String = UUID.randomUUID().toString()

package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.time.Instant
import java.util.UUID

data class TaskReportChange(val field: String, val from: String, val to: String)

/** Событие отчёта. `byPhone` — время сообщил телефон, оно может быть неточным. */
data class TaskReportEvent(val event: String, val at: String, val byPhone: Boolean)

/** Отчёт о выполнении на сервере (договор 0.38.0, `/task-reports`). Что с ним можно сделать, решает ядро: [allowed]. */
data class TaskReport(
    val id: String,
    val taskId: String,
    val taskNumber: Long,
    val workTypeTitle: String,
    val authorId: String,
    val authorName: String,
    val serviceName: String,
    val revision: Int,
    val text: String,
    val state: String,
    val holdReason: String,
    val changes: List<TaskReportChange>,
    val contentStamp: String,
    val otherWork: String,
    /** Фото, которые уже на сервере. */
    val photoIds: List<String>,
    val photosExpected: Int,
    val performedAt: String,
    val composedAt: String,
    val sentAt: String,
    val receivedAt: String,
    val clockSkewSeconds: Long,
    val timeline: List<TaskReportEvent>,
    val currentWorkStarted: Boolean,
    val opinion: String,
    val opinionByName: String,
    val decidedByName: String,
    val decisionNote: String,
    val allowed: Set<String>,
    /** Когда автора отключили до решения по отчёту (договор 0.43.0); пусто — работает или ядро старее. */
    val authorOffAt: String = "",
) {
    val waiting: Boolean get() = state in setOf("uploading", "awaiting_worker", "awaiting_review")

    companion object {
        fun fromJson(json: JSONObject): TaskReport = TaskReport(
            id = json.getString("id"),
            taskId = json.getString("taskId"),
            taskNumber = json.optLong("taskNumber"),
            workTypeTitle = json.coreText("workTypeTitle").orEmpty(),
            authorId = json.optString("authorId"),
            authorName = json.coreText("authorName").orEmpty(),
            serviceName = json.coreText("serviceName").orEmpty(),
            revision = json.optInt("revision", 1),
            text = json.coreText("text").orEmpty(),
            state = json.optString("state"),
            holdReason = json.coreText("holdReason").orEmpty(),
            changes = json.optJSONArray("changes").objects().map { TaskReportChange(it.optString("field"), it.coreText("from").orEmpty(), it.coreText("to").orEmpty()) },
            contentStamp = json.coreText("contentStamp").orEmpty(),
            otherWork = json.coreText("otherWork").orEmpty(),
            photoIds = json.optJSONArray("photos").objects().filter { it.optBoolean("uploaded") }.map { it.getString("id") },
            photosExpected = json.optInt("photosExpected"),
            performedAt = json.optString("performedAt"),
            composedAt = json.optString("composedAt"),
            sentAt = json.optString("sentAt"),
            receivedAt = json.optString("receivedAt"),
            clockSkewSeconds = json.optLong("clockSkewSeconds"),
            timeline = json.optJSONArray("timeline").objects().map { TaskReportEvent(it.optString("event"), it.optString("at"), it.optString("clock") == "phone") },
            currentWorkStarted = json.optBoolean("currentWorkStarted"),
            opinion = json.coreText("opinion").orEmpty(),
            opinionByName = json.coreText("opinionByName").orEmpty(),
            decidedByName = json.coreText("decidedByName").orEmpty(),
            decisionNote = json.coreText("decisionNote").orEmpty(),
            allowed = json.optJSONArray("allowed")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() }.orEmpty(),
            authorOffAt = json.coreText("authorOffAt").orEmpty(),
        )
    }
}

/** Отчёт, каким он лежит в очереди телефона. `id` создаёт телефон: повтор отправки второй отчёт не создаст. */
data class NewTaskReport(
    val id: String,
    /** UUID заявки; пусто — копия заявки от прежней версии приложения, тогда ищем по номеру. */
    val taskId: String,
    val text: String,
    val fieldResult: FieldResult?,
    val photoIds: List<String>,
    /** JSON TaskSeen: что работник видел в заявке; пусто — неизвестно. */
    val seen: String,
    val performedAt: Long,
    val composedAt: Long,
)

/** Отчёты: приём с телефона, досылка фото, подтверждение работником и разбор ответственным. */
class TaskReportsApi(
    baseUrl: String,
    appVersionName: String = "0.0.0",
    onAppUpdate: ((StaffAppUpdate) -> Unit)? = null,
    openConnection: (URL) -> HttpURLConnection = { it.openConnection() as HttpURLConnection },
) {
    private val http = CoreHttp(baseUrl, appVersionName, onAppUpdate, openConnection)
    private val tasks = CoreTasks(http)

    fun send(token: String, number: Long, operationId: String, report: NewTaskReport, sentAt: Long = System.currentTimeMillis()): TaskReport {
        val taskId = report.taskId.ifBlank { tasks.ref(token, number).id }
        val body = JSONObject()
            .put("id", report.id).put("text", report.text).put("photoIds", JSONArray(report.photoIds))
            .put("performedAt", iso(report.performedAt)).put("composedAt", iso(report.composedAt)).put("sentAt", iso(sentAt))
        report.fieldResult?.let { body.put("fieldResult", it.toJson()) }
        if (report.seen.isNotBlank()) body.put("seen", JSONObject(report.seen))
        return TaskReport.fromJson(http.json("POST", "/tasks/$taskId/reports", token, body, operationId))
    }

    fun sendPhoto(token: String, reportId: String, photoId: String, mimeType: String, bytes: ByteArray): TaskReport {
        require(mimeType in setOf("image/jpeg", "image/png")) { "Нужен снимок JPEG или PNG" }
        return TaskReport.fromJson(http.json("PUT", "/task-reports/${CoreHttp.q(reportId)}/photos/${CoreHttp.q(photoId)}", token, contentType = mimeType, rawBody = bytes))
    }

    /** Все отчёты заявки, новые сверху. Ядро старее 0.38.0 отвечает 404 — отчётов просто нет. */
    fun ofTask(token: String, number: Long): List<TaskReport> = orEmpty { list("/tasks/${tasks.ref(token, number).id}/reports", token) }

    /** Свои отчёты, по которым ещё есть что ждать или исправить. */
    fun mine(token: String): List<TaskReport> =
        orEmpty { list("/task-reports?mine=true&state=uploading&state=awaiting_worker&state=awaiting_review&state=rejected&limit=50", token) }

    /** Отчёты своих служб, которые ждут. */
    fun waiting(token: String): List<TaskReport> = orEmpty { list("/task-reports?limit=100", token) }

    fun get(token: String, id: String): TaskReport = TaskReport.fromJson(http.json("GET", path(id), token))

    fun photo(token: String, reportId: String, photoId: String, small: Boolean): ByteArray =
        http.bytes("${path(reportId)}/photos/${CoreHttp.q(photoId)}" + if (small) "?size=small" else "", token)

    /** «Сделал эту работу» ([otherWork] пусто) или «Сделал другое». [stamp] — метка содержания, которое было на экране. */
    fun confirm(token: String, id: String, stamp: String, otherWork: String = ""): TaskReport =
        act(token, id, "confirm", JSONObject().put("contentStamp", stamp).apply { if (otherWork.isNotBlank()) put("otherWork", otherWork.trim()) }, stamp + otherWork.trim())

    fun takeOver(token: String, id: String): TaskReport = act(token, id, "take-over", JSONObject(), "")
    fun opinion(token: String, id: String, text: String): TaskReport = act(token, id, "opinion", JSONObject().put("text", text.trim()), text.trim())
    fun reject(token: String, id: String, reason: String): TaskReport = act(token, id, "reject", JSONObject().put("reason", reason.trim()), reason.trim())

    /** [currentWork]: `close` или `continue`, если нынешний исполнитель уже приступил; иначе null. */
    fun accept(token: String, id: String, currentWork: String? = null): TaskReport =
        act(token, id, "accept", JSONObject().apply { currentWork?.let { put("currentWork", it) } }, currentWork.orEmpty())

    /** Ключ операции — из самого действия: повтор после обрыва связи не выполнится второй раз. */
    private fun act(token: String, id: String, action: String, body: JSONObject, content: String): TaskReport {
        val key = UUID.nameUUIDFromBytes("$id:$action:$content".toByteArray()).toString()
        return TaskReport.fromJson(http.json("POST", "${path(id)}/$action", token, body, key))
    }

    private fun list(path: String, token: String) = http.json("GET", path, token).optJSONArray("items").objects().map(TaskReport::fromJson)

    private fun orEmpty(load: () -> List<TaskReport>): List<TaskReport> =
        try { load() } catch (error: WorkerApiException) { if (error.status == 404) emptyList() else throw error }

    private fun path(id: String) = "/task-reports/${CoreHttp.q(id)}"
    private fun iso(millis: Long) = Instant.ofEpochMilli(millis).toString()
}

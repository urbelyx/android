package ru.urbelyx.staff.network

import org.json.JSONObject

/** Служба, которой можно передать заявку. Номер службы — код ядра, на экране не показывается. */
data class HandoverService(val id: String, val title: String)

/** Передача в карточке заявки: куда просят и до какого времени ждут ответа. */
data class ApplicationHandover(val id: String, val dispute: Boolean, val toServiceName: String, val respondBy: String)

/**
 * Передача заявки между службами. Что можно вошедшему, говорит ядро: [canAnswer] — принять или отказаться,
 * [canWithdraw] — отозвать свою просьбу, [canSettle] — решить за обе службы (диспетчер).
 */
data class StaffHandover(
    val id: String, val state: String, val cause: String,
    val fromServiceId: String, val fromServiceName: String, val toServiceId: String, val toServiceName: String,
    val reason: String, val requestedByName: String, val respondBy: String, val answerReason: String,
    val canAnswer: Boolean, val canWithdraw: Boolean, val canSettle: Boolean,
    val number: Long, val title: String, val description: String, val address: String, val dueAt: String, val emergency: Boolean,
) {
    val dispute: Boolean get() = state == "dispute"

    /** Ждёт решения этого человека. */
    val forMe: Boolean get() = canAnswer || canSettle
}

/** Договор 0.41.0, `/handovers`. Ядро старше отвечает 404 — передач просто нет. */
internal class CoreHandovers(private val http: CoreHttp, private val tasks: CoreTasks) {

    /** Все открытые передачи: сначала споры и те, у кого раньше срок ответа (порядок ядра). */
    fun open(token: String): List<StaffHandover> = buildList {
        var cursor: String? = null
        do {
            val page = page(token, CoreHttp.query("open" to "true", "limit" to PAGE, "cursor" to cursor)) ?: break
            addAll(page.optJSONArray("items").objects().map(::handover))
            cursor = page.coreText("nextCursor")
        } while (cursor != null)
    }

    /** Открытая передача одной заявки. */
    fun ofTask(token: String, number: Long): StaffHandover? =
        page(token, CoreHttp.query("open" to "true", "taskId" to tasks.ref(token, number).id))?.optJSONArray("items").objects().firstOrNull()?.let(::handover)

    fun services(token: String): List<HandoverService> =
        http.json("GET", "/handovers/services", token).optJSONArray("items").objects().map { HandoverService(it.getString("id"), it.optString("title")) }

    /** Просьба уходит с версией заявки, которую человек видел: изменённую за это время ядро передать не даст (409). */
    fun request(token: String, number: Long, serviceId: String, reason: String, operationId: String, seenVersion: Int? = null): StaffHandover =
        handover(requestRaw(token, number, serviceId, reason, operationId, seenVersion))

    fun requestRaw(token: String, number: Long, serviceId: String, reason: String, operationId: String, seenVersion: Int?): JSONObject {
        val ref = tasks.ref(token, number)
        val body = JSONObject().put("serviceId", serviceId).put("reason", reason).put("expectedVersion", seenVersion ?: ref.version)
        return http.json("POST", "/tasks/${ref.id}/handovers", token, body, operationId)
    }

    fun accept(token: String, id: String, operationId: String) = act(token, id, "accept", null, operationId)
    fun withdraw(token: String, id: String, operationId: String) = act(token, id, "withdraw", null, operationId)
    fun decline(token: String, id: String, reason: String, operationId: String) = act(token, id, "decline", JSONObject().put("reason", reason), operationId)
    fun settle(token: String, id: String, serviceId: String, reason: String, operationId: String) =
        act(token, id, "settle", JSONObject().put("serviceId", serviceId).put("reason", reason), operationId)

    private fun act(token: String, id: String, action: String, body: JSONObject?, operationId: String): StaffHandover =
        handover(http.json("POST", "/handovers/${CoreHttp.q(id)}/$action", token, body, operationId))

    private fun page(token: String, query: String): JSONObject? = try {
        http.json("GET", "/handovers$query", token)
    } catch (error: WorkerApiException) {
        if (error.status == 404) null else throw error
    }

    companion object {
        private const val PAGE = 200

        fun ofApplication(task: JSONObject): ApplicationHandover? = task.optJSONObject("handover")?.let {
            ApplicationHandover(it.getString("id"), it.optString("state") == "dispute", it.optString("toServiceName"), it.coreText("respondBy").orEmpty())
        }

        internal fun handover(row: JSONObject): StaffHandover {
            val task = row.getJSONObject("task")
            return StaffHandover(
                id = row.getString("id"), state = row.optString("state"), cause = row.coreText("cause").orEmpty(),
                fromServiceId = row.optString("fromServiceId"), fromServiceName = row.optString("fromServiceName"),
                toServiceId = row.optString("toServiceId"), toServiceName = row.optString("toServiceName"),
                reason = row.optString("reason"), requestedByName = row.coreText("requestedByName").orEmpty(),
                respondBy = row.coreText("respondBy").orEmpty(), answerReason = row.coreText("answerReason").orEmpty(),
                canAnswer = row.optBoolean("canAnswer"), canWithdraw = row.optBoolean("canWithdraw"), canSettle = row.optBoolean("canSettle"),
                number = task.optLong("number"), title = task.optString("title"), description = task.coreText("description").orEmpty(),
                address = CoreTasks.address(task), dueAt = task.coreText("dueAt").orEmpty(), emergency = task.optBoolean("emergency"),
            )
        }
    }
}

/** Ответ ядра на просьбу о передаче. */
fun readHandover(row: JSONObject): StaffHandover = CoreHandovers.handover(row)

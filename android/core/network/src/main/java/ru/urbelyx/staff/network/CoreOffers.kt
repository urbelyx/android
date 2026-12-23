package ru.urbelyx.staff.network

import org.json.JSONObject

/**
 * Заявка, предложенная исполнителю (договор 0.39.0): вид работ, срок, улица и дом. Квартиру, телефон и текст жителя
 * ядро открывает только после принятия.
 */
data class WorkerOffer(
    val taskId: String,
    /** Номер заявки — он же id заявки на экранах. */
    val number: Long,
    val topic: String,
    val address: String,
    val dueAt: String,
    /** Время ответа вышло; принять ещё можно, пока заявку не взял другой. */
    val expired: Boolean,
)

/** Почему исполнитель не может взять заявку: коды договора. */
enum class OfferDeclineReason(val code: String) {
    BUSY("busy"), NOT_MINE("not_mine"), NO_PARTS("no_parts"), SHIFT_ENDS("shift_ends"), OTHER("other")
}

/** Предложения исполнителю. Кому предлагать и кто первый — решает ядро. */
internal class CoreOffers(private val http: CoreHttp) {

    /** Ядро без распределения заявок (старая версия) или роль без этого права — предложений нет. */
    fun list(token: String): List<WorkerOffer> = try {
        parse(http.json("GET", "/me/offers", token))
    } catch (failure: WorkerApiException) {
        if (failure.status == 404 || failure.status == 403) emptyList() else throw failure
    }

    fun accept(token: String, taskId: String, operationId: String): JSONObject =
        http.json("POST", "/tasks/${CoreHttp.q(taskId)}/offer/accept", token, idempotencyKey = operationId).also { CoreIds.remember(it) }

    fun decline(token: String, taskId: String, reason: OfferDeclineReason, operationId: String): List<WorkerOffer> =
        parse(http.json("POST", "/tasks/${CoreHttp.q(taskId)}/offer/decline", token, JSONObject().put("reason", reason.code), operationId))

    private fun parse(json: JSONObject): List<WorkerOffer> = json.optJSONArray("items").objects().map {
        WorkerOffer(
            taskId = it.getString("taskId"), number = it.optLong("number"), topic = it.coreText("title") ?: "Заявка",
            address = it.coreText("address").orEmpty(), dueAt = it.coreText("dueAt").orEmpty(), expired = it.optBoolean("expired"),
        )
    }
}

package ru.urbelyx.staff.network

import org.json.JSONObject

/**
 * Заявка до принятия (договор 0.39.0): предложенная мне или свободная, которую я могу взять сам. Вид работ, срок, улица
 * и дом. Квартиру, телефон и текст жителя ядро открывает только после принятия.
 */
data class WorkerOffer(
    /** Номер предложения: ответ относится к нему. Заявку изменили — предложение будет новым. У свободной заявки пусто. */
    val id: String,
    val taskId: String,
    /** Номер заявки — он же id заявки на экранах. */
    val number: Long,
    val topic: String,
    val address: String,
    val dueAt: String,
    /** Время ответа вышло; принять ещё можно, пока заявку не взял другой. */
    val expired: Boolean = false,
    /** Кому подходит работа и насколько она сложная: «Сантехник · сложность: обычная». */
    val work: String = "",
    /** Авария, опасность или поднята выше по срокам. */
    val urgent: Boolean = false,
    /** Свободную берут с этой версией: изменили, пока человек читал, — ядро откажет. null — это предложение. */
    val version: Int? = null,
    /** Возможная авария: подтверждена ли она, до принятия ядро не говорит. */
    val emergency: Boolean = false,
    /** Что написал диспетчер для тех, кто ещё не принял (договор 0.63.0). */
    val note: String = "",
) {
    val free: Boolean get() = version != null
    val priority: String get() = if (emergency) StaffPriority.EMERGENCY else if (urgent) StaffPriority.URGENT else StaffPriority.NORMAL
    /** Различает карточки на экране: новое предложение по той же заявке — новая карточка. */
    val key: String get() = if (free) "free-$taskId" else id
}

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

    /** Принять предложение или взять свободную: ответ ядра один — заявка моя. */
    fun accept(token: String, offer: WorkerOffer, operationId: String): JSONObject {
        val path = "/tasks/${CoreHttp.q(offer.taskId)}/" + if (offer.free) "take" else "offer/accept"
        val body = if (offer.free) JSONObject().put("expectedVersion", offer.version) else JSONObject().put("offerId", offer.id)
        return http.json("POST", path, token, body, operationId).also { CoreIds.remember(it) }
    }

    fun decline(token: String, offer: WorkerOffer, reason: OfferDeclineReason, operationId: String): List<WorkerOffer> =
        parse(http.json("POST", "/tasks/${CoreHttp.q(offer.taskId)}/offer/decline", token,
            JSONObject().put("offerId", offer.id).put("reason", reason.code), operationId))

    private fun parse(json: JSONObject): List<WorkerOffer> =
        json.optJSONArray("items").objects().map { brief(it) } + json.optJSONArray("open").objects().map { brief(it).copy(version = it.getInt("version")) }

    private fun brief(it: JSONObject) = WorkerOffer(
        id = it.coreText("id").orEmpty(), taskId = it.getString("taskId"), number = it.optLong("number"),
        topic = listOfNotNull(it.coreText("title") ?: "Вид работ уточняется", it.coreText("detail")).joinToString(": "),
        address = it.coreText("address").orEmpty(), dueAt = it.coreText("dueAt").orEmpty(), expired = it.optBoolean("expired"),
        work = work(it), urgent = it.optString("urgency") in setOf("emergency", "raised"),
        emergency = it.optString("urgency") == "emergency", note = it.coreText("note").orEmpty(),
    )

    private fun work(it: JSONObject): String {
        val categories = it.optJSONArray("categories")?.let { list -> List(list.length()) { i -> list.getString(i) } }.orEmpty()
        val complexity = when (it.optInt("complexity")) { 1 -> "простая"; 2 -> "обычная"; 3 -> "сложная"; else -> null }
        return listOfNotNull(categories.joinToString(", ").ifEmpty { null }, complexity?.let { word -> "сложность: $word" }).joinToString(" · ")
    }
}

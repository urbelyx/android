package ru.urbelyx.staff.network

import org.json.JSONObject
import java.time.Instant

/** Дом из справочника. [serviceId] — участок (ЖЭУ), за которым он закреплён; null — участка нет. */
data class HouseChoice(val id: String, val address: String, val serviceId: String? = null)

/** Вид работ. [overHouse] — работу всегда делает служба вида работ, чей бы ни был дом (например, свет). */
data class WorkTypeChoice(val id: String, val title: String, val serviceId: String? = null, val overHouse: Boolean = false)

/** Из чего собирают новую заявку. [everywhere] — человек заводит заявки для любой службы; иначе только для [own]. */
data class NewTaskOptions(val workTypes: List<WorkTypeChoice>, val own: List<HandoverService>, val everywhere: Boolean)

/** В какую службу уйдёт заявка: [serviceId] — в эту, [choose] — человек выбирает из своих, [stop] — завести нельзя. Всё пусто — решает ядро. */
data class NewTaskTarget(val serviceId: String? = null, val choose: Boolean = false, val stop: String? = null)

/**
 * Правило панели (`targetForNew`), слово в слово: у мастера и начальника право действует только в своих службах.
 * Свой дом — решает ядро; дом без участка — своя служба; чужие дом и работа — к диспетчеру. Проверяет всё равно ядро.
 */
fun newTaskTarget(options: NewTaskOptions, house: HouseChoice?, workType: WorkTypeChoice?): NewTaskTarget {
    if (options.everywhere) return NewTaskTarget()
    fun mine(serviceId: String) = options.own.any { it.id == serviceId }
    val workService = workType?.serviceId
    if (workType?.overHouse == true && workService != null && !mine(workService)) return NewTaskTarget(stop = "Эту работу делает другая служба. Сообщите диспетчеру: передаёт он.")
    val houseService = house?.serviceId
    if (houseService != null) return if (mine(houseService)) NewTaskTarget() else NewTaskTarget(stop = "Дом закреплён за другим ЖЭУ. Сообщите диспетчеру: заявку заведёт он.")
    return options.own.singleOrNull()?.let { NewTaskTarget(serviceId = it.id) } ?: NewTaskTarget(choose = true)
}

/** Тело `POST /tasks` (TaskCreate). Одна строка на все повторы: другое содержимое с тем же ключом ядро не примет. */
fun newTaskBody(workType: WorkTypeChoice, house: HouseChoice?, address: String, premise: String, phone: String, description: String, serviceId: String?): String {
    val place = JSONObject().put("text", house?.address ?: address.trim())
    house?.let { place.put("houseId", it.id) }
    premise.trim().takeIf { it.isNotEmpty() }?.let { place.put("premise", it) }
    return JSONObject().put("title", workType.title).put("workTypeId", workType.id).put("description", description.trim()).put("address", place).apply {
        phone.trim().takeIf { it.isNotEmpty() }?.let { put("applicantPhone", it) }
        serviceId?.let { put("serviceId", it) }
    }.toString()
}

/** Адрес новой заявки: этим же путём она лежит в очереди телефона. */
const val NEW_TASK_PATH = "/tasks"

/**
 * Новая заявка, которая ждёт связи. [request] — тело запроса; [draft] — набранное в форме, чтобы после отказа поправить, а не набирать заново.
 * [sent] — запрос уже уходил, ответа не было: менять его нельзя, другое содержимое с тем же ключом ядро не примет.
 */
data class SavedNewTask(
    val request: String, val draft: String, val sent: Boolean,
    /** Когда заявку набрали впервые, по часам телефона: после «Исправить» житель не становится сообщившим позже. null — когда легла в очередь. */
    val typedAt: Long? = null,
) {
    /** Что показать в списке неотправленного: адрес и слова жителя. */
    val address: String get() = JSONObject(request).optJSONObject("address")?.optString("text").orEmpty()
    val words: String get() = JSONObject(request).optString("description")

    /** Житель сообщил не сейчас, а когда заявку набрали: от этого времени ядро считает срок. */
    fun received(at: Instant): SavedNewTask = copy(request = JSONObject(request).put("receivedAt", at.toString()).toString())

    fun encode(): String = JSONObject().put("request", request).put("draft", draft).put("sent", sent).put("typedAt", typedAt ?: JSONObject.NULL).toString()

    companion object {
        fun decode(text: String): SavedNewTask = JSONObject(text).let { SavedNewTask(it.getString("request"), it.getString("draft"), it.getBoolean("sent"), if (it.isNull("typedAt")) null else it.getLong("typedAt")) }
    }
}

/** Новая заявка по звонку или обращению лично (право `tasks.create`): договор ядра `/houses`, `/work-types`, `POST /tasks`. */
internal class CoreNewTask(private val http: CoreHttp) {

    fun options(token: String): NewTaskOptions {
        val me = CoreSessions.me(http, token)
        val types = types(token)
        // Не все свои службы, а те, где право действует: мастер помогает соседям работником, заявок там не заводит.
        return NewTaskOptions(types, own(me, "application.create"), everywhere = "org" in CoreSessions.grants(me)["tasks.create"].orEmpty())
    }

    /** Для заявки без вида работ. Диспетчер отдаёт в любую службу, кроме общей (`isDefault`), остальные оставляют у себя. */
    fun classifyOptions(token: String): NewTaskOptions {
        val me = CoreSessions.me(http, token)
        val everywhere = "org" in CoreSessions.grants(me)["tasks.assign"].orEmpty()
        val services = if (!everywhere) own(me, "application.update")
        else http.json("GET", "/services", token).optJSONArray("items").objects().filterNot { it.optBoolean("isDefault") }.map { HandoverService(it.getString("id"), it.optString("title")) }
        return NewTaskOptions(types(token), services, everywhere)
    }

    private fun types(token: String): List<WorkTypeChoice> = http.json("GET", "/work-types", token).optJSONArray("items").objects()
        // Оповещение жителям — не работа: заявка по нему не заводится.
        .filterNot { it.optBoolean("notification") }
        .map { WorkTypeChoice(it.getString("id"), it.optString("title"), it.coreText("serviceId"), it.optBoolean("overHouse")) }

    private fun own(me: JSONObject, capability: String): List<HandoverService> {
        val allowed = CoreSessions.serviceRights(me)[capability]
        return me.optJSONArray("memberships").objects().map { HandoverService(it.getString("serviceId"), it.optString("serviceName")) }.distinctBy { it.id }
            .filter { allowed == null || CoreIds.number(it.id) in allowed }
    }

    fun houses(token: String, query: String): List<HouseChoice> =
        http.json("GET", "/houses" + CoreHttp.query("q" to query.trim(), "limit" to HOUSES), token).optJSONArray("items").objects()
            .map { HouseChoice(it.getString("id"), it.optString("addressText"), it.coreText("serviceId")) }

    /** [body] уходит байт в байт, как собрано первый раз. */
    fun create(token: String, body: String, operationId: String): JSONObject =
        http.json("POST", "/tasks", token, idempotencyKey = operationId, rawBody = body.toByteArray(Charsets.UTF_8)).also { CoreIds.remember(it) }

    private companion object { const val HOUSES = 6 }
}

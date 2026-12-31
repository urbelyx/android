package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject

/** Место отключения: весь дом, подъезд или стояк. [confirmed] = false — добавили после подтверждения, ждёт своего. */
data class OutagePlace(val id: String, val houseId: String, val address: String, val part: String, val name: String?, val confirmed: Boolean, val restoredAt: String?)

/** Место, как его принимает ядро. Подъездов и стояков нет — весь дом. */
data class PlaceInput(val houseId: String, val entrances: List<String> = emptyList(), val risers: List<String> = emptyList())

/** Что вошедший может сделать с записью сейчас: право, службу и состояние уже учло ядро. */
data class OutageCan(val edit: Boolean = false, val supplement: Boolean = false, val confirm: Boolean = false, val terms: Boolean = false, val restore: Boolean = false, val cancel: Boolean = false) {
    val any: Boolean get() = edit || supplement || confirm || terms || restore || cancel
}

data class Outage(
    val id: String, val version: Int, val resource: String, val kind: String, val state: String, val reason: String, val sourceKind: String, val sourceNote: String?,
    val serviceId: String, val serviceName: String, val plannedStartAt: String?, val actualStartAt: String?, val plannedEndAt: String?, val actualEndAt: String?,
    val active: Boolean, val overdue: Boolean, val places: List<OutagePlace>, val toCheck: Int, val linked: Int, val cancelReason: String?, val can: OutageCan,
)

enum class OutageView(val code: String) { ACTIVE("active"), PENDING("pending"), PLANNED("planned"), FINISHED("finished") }
data class OutagePage(val items: List<Outage>, val nextCursor: String?, val active: Int, val pending: Int, val planned: Int)

data class OutageChange(val field: String, val from: String?, val to: String?)
data class OutageEvent(val at: String, val action: String, val actorName: String?, val places: List<String>, val changes: List<OutageChange>, val note: String?)

/** Обращение жителя, которое совпало с отключением и ждёт решения. [version] — какой его видел сотрудник. */
data class OutageReport(val taskId: String, val number: Long, val version: Int, val receivedAt: String, val place: String, val text: String, val residentWaiting: Boolean)
/** Почему ядро не связало обращение. [REASON_NEEDED] — можно связать с причиной, остальное только на ремонт. */
data class LinkRefusal(val taskId: String, val code: String, val message: String?) {
    companion object { const val REASON_NEEDED = "reason_needed"; const val STALE = "stale_version" }
}

/** Сообщение СТЭК о плановых работах. Само отключением не становится. */
data class OutageNotice(val id: String, val houseId: String?, val address: String, val title: String, val text: String?, val receivedAt: String)

/** Поля новой записи или исправления. Время — ISO; пустой срок — «неизвестен». */
data class OutageFields(
    val resource: String, val kind: String, val reason: String, val source: String, val sourceNote: String, val serviceId: String?,
    val startAt: String?, val endAt: String?, val places: List<PlaceInput>, val noticeId: String? = null,
)

/** Такое отключение уже зарегистрировано: вместо второй записи дополняют [existing]. */
class OutageExistsException(message: String, val existing: List<Outage>) : Exception(message)

/** Единый реестр отключений (договор `/outages`, `/notices`). Каждое действие уходит с версией, которую видел человек. */
internal class CoreOutages(private val http: CoreHttp) {

    fun list(token: String, view: OutageView, cursor: String?): OutagePage {
        val json = http.json("GET", "/outages" + CoreHttp.query("view" to view.code, "limit" to PAGE, "cursor" to cursor), token)
        val counts = json.optJSONObject("counts")
        return OutagePage(json.optJSONArray("items").objects().map(::outage), json.coreText("nextCursor"), counts?.optInt("active") ?: 0, counts?.optInt("pending") ?: 0, counts?.optInt("planned") ?: 0)
    }

    fun get(token: String, id: String): Outage = outage(http.json("GET", path(id), token))

    fun history(token: String, id: String): List<OutageEvent> = http.json("GET", path(id) + "/history", token).optJSONArray("items").objects().map { row ->
        OutageEvent(row.optString("at"), row.optString("action"), row.coreText("actorName"), strings(row.optJSONArray("places")),
            row.optJSONArray("changes").objects().map { OutageChange(it.optString("field"), it.coreText("from"), it.coreText("to")) }, row.coreText("note"))
    }

    fun create(token: String, fields: OutageFields): Outage = saved { http.json("POST", "/outages", token, body(fields).apply { fields.noticeId?.let { put("noticeId", it) } }) }

    fun update(token: String, id: String, version: Int, fields: OutageFields): Outage = saved { http.json("PATCH", path(id), token, body(fields).put("expectedVersion", version)) }

    fun addPlaces(token: String, seen: Outage, places: List<PlaceInput>): Outage = act(token, seen, "places", JSONObject().put("places", places(places)))

    fun confirm(token: String, seen: Outage): Outage = act(token, seen, "confirm", JSONObject())

    /** Уходит только то, что человек поменял. [endAt] = "" — срок стал неизвестен. */
    fun terms(token: String, seen: Outage, reason: String?, startAt: String?, endAt: String?, note: String): Outage = act(token, seen, "terms", JSONObject().apply {
        reason?.let { put("reason", it) }
        startAt?.let { put("actualStartAt", it) }
        endAt?.let { put("plannedEndAt", it.ifEmpty { null } ?: JSONObject.NULL) }
        if (note.isNotBlank()) put("note", note.trim())
    })

    /** [places] = null — восстановлено везде; [at] = null — сейчас. */
    fun restore(token: String, seen: Outage, places: List<PlaceInput>?, at: String?, note: String): Outage = act(token, seen, "restore", JSONObject().apply {
        places?.let { put("places", places(it)) }
        at?.let { put("restoredAt", it) }
        if (note.isNotBlank()) put("note", note.trim())
    })

    fun cancel(token: String, seen: Outage, reason: String): Outage = act(token, seen, "cancel", JSONObject().put("reason", reason.trim()))

    fun reports(token: String, id: String): List<OutageReport> =
        http.json("GET", "/tasks" + CoreHttp.query("outageId" to id, "outageLink" to "check", "limit" to 200), token).optJSONArray("items").objects().map { task ->
            CoreIds.remember(task)
            val address = task.optJSONObject("address")
            OutageReport(task.getString("id"), task.optLong("number"), task.optInt("version"), task.optString("receivedAt"),
                listOfNotNull(address?.coreText("text"), address?.coreText("premise")?.let(::coreFlat)).joinToString(", "), task.coreText("description").orEmpty(), task.optBoolean("residentWaiting"))
        }

    /** Связать обращения с отключением. Ответ — кого ядро не связало. [note] — только для одного, когда связь неоднозначна. */
    fun link(token: String, id: String, reports: List<OutageReport>, note: String?): List<LinkRefusal> {
        val body = JSONObject().put("taskIds", JSONArray(reports.map { it.taskId }))
        if (note != null) body.put("note", note.trim()).put("expectedVersion", reports.single().version)
        return http.json("POST", path(id) + "/tasks", token, body).optJSONArray("items").objects().filterNot { it.optBoolean("linked") }
            .map { LinkRefusal(it.getString("taskId"), it.optString("code"), it.coreText("message")) }
    }

    /** Обращение не из-за отключения: снимает совпадение и возвращает заявку в работу. */
    fun repair(token: String, report: OutageReport, operationId: String) {
        CoreIds.remember(http.json("POST", "/tasks/${CoreHttp.q(report.taskId)}/outage-repair", token, JSONObject().put("expectedVersion", report.version), operationId))
    }

    fun notices(token: String): List<OutageNotice> = http.json("GET", "/notices", token).optJSONArray("items").objects().filter { it.coreText("outageId") == null }
        .map { OutageNotice(it.getString("id"), it.coreText("houseId"), it.optString("addressText"), it.optString("title"), it.coreText("text"), it.optString("receivedAt")) }

    private fun path(id: String) = "/outages/${CoreHttp.q(id)}"

    private fun act(token: String, seen: Outage, action: String, body: JSONObject): Outage =
        saved { http.json("POST", "${path(seen.id)}/$action", token, body.put("expectedVersion", seen.version)) }

    private fun saved(call: () -> JSONObject): Outage = try { outage(call()) } catch (failure: WorkerApiException) {
        val existing = failure.body?.optJSONArray("existing").objects()
        throw if (failure.code == "outage_exists" && existing.isNotEmpty()) OutageExistsException(failure.message, existing.map(::outage)) else failure
    }

    private fun body(fields: OutageFields) = JSONObject().put("resource", fields.resource).put("kind", fields.kind).put("reason", fields.reason.trim())
        .put("source", JSONObject().put("kind", fields.source).put("note", fields.sourceNote.trim().ifEmpty { null } ?: JSONObject.NULL))
        .put("plannedStartAt", fields.startAt.takeIf { fields.kind == PLANNED } ?: JSONObject.NULL)
        .put("actualStartAt", fields.startAt.takeIf { fields.kind != PLANNED } ?: JSONObject.NULL)
        .put("plannedEndAt", fields.endAt ?: JSONObject.NULL)
        .put("places", places(fields.places)).apply { fields.serviceId?.let { put("serviceId", it) } }

    private fun places(list: List<PlaceInput>) = JSONArray(list.map { place ->
        JSONObject().put("houseId", place.houseId).apply {
            if (place.entrances.isNotEmpty()) put("entrances", JSONArray(place.entrances))
            if (place.risers.isNotEmpty()) put("risers", JSONArray(place.risers))
        }
    })

    companion object {
        const val ID = "outages"
        const val PLANNED = "planned"
        private const val PAGE = 50

        internal fun outage(json: JSONObject): Outage {
            val source = json.optJSONObject("source")
            val reports = json.optJSONObject("reports")
            val can = json.optJSONObject("can")
            fun may(name: String) = can?.optBoolean(name) == true
            return Outage(
                id = json.getString("id"), version = json.optInt("version"), resource = json.optString("resource"), kind = json.optString("kind"), state = json.optString("state"),
                reason = json.optString("reason"), sourceKind = source?.optString("kind").orEmpty(), sourceNote = source?.coreText("note"),
                serviceId = json.optString("serviceId"), serviceName = json.optString("serviceName"), plannedStartAt = json.coreText("plannedStartAt"), actualStartAt = json.coreText("actualStartAt"),
                plannedEndAt = json.coreText("plannedEndAt"), actualEndAt = json.coreText("actualEndAt"), active = json.optBoolean("active"), overdue = json.optBoolean("overdue"),
                places = json.optJSONArray("places").objects().map {
                    OutagePlace(it.getString("id"), it.getString("houseId"), it.optString("addressText"), it.optString("part"), it.coreText("name"), it.optBoolean("confirmed"), it.coreText("restoredAt"))
                },
                toCheck = reports?.optInt("check") ?: 0, linked = reports?.optInt("linked") ?: 0, cancelReason = json.coreText("cancelReason"),
                can = OutageCan(may("edit"), may("supplement"), may("confirm"), may("terms"), may("restore"), may("cancel")),
            )
        }

        private fun strings(array: JSONArray?): List<String> = (0 until (array?.length() ?: 0)).map { array!!.optString(it) }.filter { it.isNotBlank() }
    }
}

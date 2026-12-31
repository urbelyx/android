package ru.urbelyx.staff.network

import org.json.JSONObject

/** Подробности записи журнала: только безопасные поля, без телефонов, текстов и ключей (так же в панели). */
data class JournalDetails(
    val personId: String? = null, val startsAt: String? = null, val endsAt: String? = null, val kind: String? = null, val from: String? = null, val to: String? = null,
    val count: Int? = null, val deputyIn: List<String> = emptyList(), val level: Int? = null, val reason: String? = null, val items: Int? = null, val externalIds: List<String> = emptyList(), val client: String? = null,
)
data class JournalRow(val id: String, val at: String, val actorName: String?, val action: String, val objectType: String, val objectId: String?, val taskNumber: Long?, val details: JournalDetails)
data class JournalPage(val items: List<JournalRow>, val nextCursor: String?)
/** Отбор: всё пустое — журнал целиком. [section] — раздел (`tasks`) или действие; [from] и [to] — время ядра, [to] не входит. */
data class JournalFilter(val actorId: String? = null, val section: String? = null, val taskNumber: Long? = null, val from: String? = null, val to: String? = null)

/** «Журнал»: кто что сделал, только чтение (договор `/journal`, право journal.view). */
internal class CoreJournal(private val http: CoreHttp) {
    fun page(token: String, filter: JournalFilter, cursor: String?): JournalPage {
        val json = http.json("GET", "/journal" + CoreHttp.query("actorId" to filter.actorId, "action" to filter.section, "taskNumber" to filter.taskNumber, "from" to filter.from, "to" to filter.to, "limit" to PAGE, "cursor" to cursor), token)
        return JournalPage(json.optJSONArray("items").objects().map(::row), json.coreText("nextCursor"))
    }

    private fun row(json: JSONObject): JournalRow {
        val d = json.optJSONObject("details") ?: JSONObject()
        fun text(name: String) = (d.opt(name) as? String)?.takeIf { it.isNotBlank() }
        fun number(name: String) = (d.opt(name) as? Number)?.toInt()
        fun list(name: String) = d.optJSONArray(name)?.let { array -> (0 until array.length()).map { array.optString(it) } }.orEmpty()
        return JournalRow(json.getString("id"), json.optString("at"), json.coreText("actorName"), json.optString("action"), json.optString("objectType"), json.coreText("objectId"),
            json.optLong("taskNumber").takeIf { it > 0 }, JournalDetails(text("personId"), text("startsAt"), text("endsAt"), text("kind"), text("from"), text("to"), number("count"), list("deputyIn"),
                number("level"), text("reason"), number("items"), list("externalIds"), text("client")))
    }

    companion object { const val ID = "journal"; private const val PAGE = 50 }
}

/** Действие с заявкой словами истории карточки, без подробностей; null — такого действия история не знает. */
fun taskActionWords(action: String): String? = CoreReports.label(action, org.json.JSONObject()).takeUnless { it == CoreReports.UNKNOWN }

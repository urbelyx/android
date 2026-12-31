package ru.urbelyx.staff.offline

import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.network.ApplicationHandover
import ru.urbelyx.staff.network.DangerEnd
import ru.urbelyx.staff.network.FieldWork
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffCompletionReport
import ru.urbelyx.staff.network.StaffHistoryEvent
import ru.urbelyx.staff.network.StaffReportAttachment
import ru.urbelyx.staff.offline.StaffListCache.Companion.toJson

/** Запись карточки заявки в базу телефона и обратно. Самих фото здесь нет: они открываются только со связью. */
internal object StaffCardJson {
    fun write(card: StaffCard, withPhone: Boolean): JSONObject = JSONObject()
        .put("whole", card.whole)
        .put("application", application(card.application, withPhone))
        .put("reports", JSONArray(card.reports.map(::report)))
        .put("history", JSONArray(card.history.map(::event)))

    fun parse(json: String, savedAt: Long): StaffCard {
        val row = JSONObject(json)
        return StaffCard(
            application = application(row.getJSONObject("application")),
            reports = row.getJSONArray("reports").rows().map(::report),
            history = row.getJSONArray("history").rows().map(::event),
            whole = row.getBoolean("whole"), savedAt = savedAt,
        )
    }

    private fun application(a: ForemanApplication, withPhone: Boolean): JSONObject = a.toJson()
        .put("closureType", a.closureType ?: JSONObject.NULL).put("residentReachable", a.residentReachable)
        .put("seenContent", a.seenContent).put("residentAnswer", a.residentAnswer).put("transferReason", a.transferReason)
        .put("dangerEnds", JSONArray(a.dangerEnds.map { JSONObject().put("resolved", it.resolved).put("titles", JSONArray(it.titles)).put("by", it.by).put("at", it.at) }))
        .apply {
            if (withPhone) put("residentPhone", a.residentPhone)
            a.fieldWork?.let { put("fieldWork", it.toJson()) }
            a.handover?.let { put("handover", JSONObject().put("id", it.id).put("dispute", it.dispute).put("to", it.toServiceName).put("respondBy", it.respondBy)) }
        }

    private fun application(row: JSONObject): ForemanApplication = StaffListCache.parseApplication(row).copy(
        closureType = row.text("closureType"), residentReachable = row.optBoolean("residentReachable"), seenContent = row.optString("seenContent"), residentAnswer = row.optString("residentAnswer"), transferReason = row.optString("transferReason"),
        dangerEnds = row.getJSONArray("dangerEnds").rows().map { end ->
            DangerEnd(end.getBoolean("resolved"), end.getJSONArray("titles").let { t -> (0 until t.length()).map(t::getString) }, end.getString("by"), end.getString("at"))
        },
        residentPhone = row.optString("residentPhone"), fieldWork = FieldWork.fromJson(row.optJSONObject("fieldWork")),
        handover = row.optJSONObject("handover")?.let { ApplicationHandover(it.getString("id"), it.getBoolean("dispute"), it.getString("to"), it.getString("respondBy")) },
    )

    private fun report(r: StaffCompletionReport): JSONObject = JSONObject().put("id", r.id).put("result", r.result).put("state", r.state)
        .put("reportedAt", r.reportedAt).put("workerName", r.workerName).put("reviewedAt", r.reviewedAt ?: JSONObject.NULL)
        .put("reviewerName", r.reviewerName ?: JSONObject.NULL).put("reviewNote", r.reviewNote ?: JSONObject.NULL)
        .put("attachments", JSONArray(r.attachments.map {
            JSONObject().put("id", it.id).put("createdAt", it.createdAt).put("width", it.width).put("height", it.height).put("bytes", it.bytes).put("hasThumbnail", it.hasThumbnail)
        }))

    private fun report(row: JSONObject) = StaffCompletionReport(
        id = row.getLong("id"), result = row.getString("result"), state = row.getString("state"), reportedAt = row.getString("reportedAt"),
        workerName = row.getString("workerName"), reviewedAt = row.text("reviewedAt"), reviewerName = row.text("reviewerName"), reviewNote = row.text("reviewNote"),
        attachments = row.getJSONArray("attachments").rows().map {
            StaffReportAttachment(it.getLong("id"), it.getString("createdAt"), it.getInt("width"), it.getInt("height"), it.getLong("bytes"), it.getBoolean("hasThumbnail"))
        },
    )

    private fun event(e: StaffHistoryEvent): JSONObject = JSONObject().put("eventType", e.eventType).put("label", e.label).put("createdAt", e.createdAt)
        .put("staffName", e.staffName ?: JSONObject.NULL).put("note", e.note ?: JSONObject.NULL)

    private fun event(row: JSONObject) = StaffHistoryEvent(row.getString("eventType"), row.getString("label"), row.getString("createdAt"), row.text("staffName"), row.text("note"))

    private fun JSONArray.rows(): List<JSONObject> = (0 until length()).map(::getJSONObject)
    private fun JSONObject.text(name: String): String? = if (isNull(name)) null else getString(name)
}

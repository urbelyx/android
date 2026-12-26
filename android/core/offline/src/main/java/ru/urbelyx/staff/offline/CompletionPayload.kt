package ru.urbelyx.staff.offline

import org.json.JSONArray
import org.json.JSONObject
import ru.urbelyx.staff.network.FieldResult
import ru.urbelyx.staff.network.NewTaskReport

/**
 * Полезная нагрузка операции «отчёт о выполнении» в очереди. Обычный отчёт хранится как прежде — просто текст,
 * поэтому операции, сохранённые старой версией приложения, отправляются без изменений. Отчёт по задаче
 * электромонтёру хранится как JSON с текстом и результатом (показания, пломба).
 */
object CompletionPayload {
    private const val MARKER = "{\"urbelyxCompletion\":2"

    fun encode(text: String, fieldResult: FieldResult?): String = if (fieldResult == null) text
        else JSONObject().put("urbelyxCompletion", 2).put("text", text).put("fieldResult", fieldResult.toJson()).toString()

    fun decode(payload: String): Pair<String, FieldResult?> {
        if (!payload.startsWith(MARKER)) return payload to null
        val json = runCatching { JSONObject(payload) }.getOrNull() ?: return payload to null
        return json.optString("text") to FieldResult.fromJson(json.optJSONObject("fieldResult"))
    }
}

/**
 * Отчёт с собственным номером (договор 0.38.0): уходит первым, фото — следом по [NewTaskReport.id].
 * В той же строке очереди, что и прежние отчёты; прежние (без номера) отправляются старым способом.
 */
object QueuedReport {
    private const val VERSION = 3

    fun encode(report: NewTaskReport): String = JSONObject()
        .put(KEY, VERSION).put("id", report.id).put("taskId", report.taskId).put("text", report.text)
        .put("fieldResult", report.fieldResult?.toJson() ?: JSONObject.NULL).put("photoIds", JSONArray(report.photoIds))
        .put("seen", report.seen).put("performedAt", report.performedAt).put("composedAt", report.composedAt).toString()

    /** null — отчёт прежней версии приложения. */
    fun decode(payload: String): NewTaskReport? {
        if (!payload.startsWith("{")) return null
        val json = runCatching { JSONObject(payload) }.getOrNull()?.takeIf { it.optInt(KEY) == VERSION } ?: return null
        val photos = json.getJSONArray("photoIds")
        return NewTaskReport(
            id = json.getString("id"), taskId = json.optString("taskId"), text = json.optString("text"),
            fieldResult = FieldResult.fromJson(json.optJSONObject("fieldResult")), photoIds = (0 until photos.length()).map(photos::getString),
            seen = json.optString("seen"), performedAt = json.getLong("performedAt"), composedAt = json.getLong("composedAt"),
        )
    }

    /** Одинаковые отчёты: повторное нажатие «Отправить» не создаёт второго. Время составления не сравниваем. */
    fun same(a: NewTaskReport, b: NewTaskReport): Boolean = a.copy(id = "", composedAt = 0, performedAt = 0) == b.copy(id = "", composedAt = 0, performedAt = 0)

    private const val KEY = "urbelyxCompletion"
}

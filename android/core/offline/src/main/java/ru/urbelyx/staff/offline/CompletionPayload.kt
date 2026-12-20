package ru.urbelyx.staff.offline

import org.json.JSONObject
import ru.urbelyx.staff.network.FieldResult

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

package ru.urbelyx.staff.network

import org.json.JSONObject

/** Чего ждёт заявка. Список закрытый, он же в договоре; порядок — как выбирают в панели. */
enum class WaitReason(val code: String, val label: String, internal val words: String) {
    RESIDENT("resident", "Жителя нет или просит позже", "ждёт жителя"),
    MATERIAL("material", "Нужен материал", "ждёт материал"),
    OTHER_SERVICE("other_service", "Нужна другая служба", "ждёт другую службу"),
    CONTRACTOR("contractor", "Нужен подрядчик", "ждёт подрядчика"),
    SHUTDOWN("shutdown", "Нужно отключение или погода", "ждёт отключения или погоды"),
    DECISION("decision", "Нужно решение или деньги", "ждёт решения"),
    NO_TIME("no_time", "Не успели", "отложена"),
}

/** Заявка отложена: почему и до какого дня. Срок заявки при этом прежний, просрочка остаётся видна. [until] — «2026-12-30». */
data class TaskWait(val reason: String, val until: String, val note: String = "", val byName: String = "") {
    /** «Ждёт материал до 30.12». */
    val text: String get() = waitWords(reason, until).replaceFirstChar { it.uppercase() }

    fun toJson(): JSONObject = JSONObject().put("reason", reason).put("until", until).put("note", note).put("by", JSONObject().put("name", byName))

    companion object {
        fun fromJson(json: JSONObject?): TaskWait? = json?.coreText("until")?.let { until ->
            TaskWait(json.optString("reason"), until, json.coreText("note").orEmpty(), json.optJSONObject("by")?.coreText("name").orEmpty())
        }
    }
}

/** «ждёт материал до 30.12». Причину, которой приложение ещё не знает, не выдумываем: «отложена до 30.12». */
internal fun waitWords(reason: String?, until: String?): String {
    val words = (WaitReason.entries.firstOrNull { it.code == reason } ?: WaitReason.NO_TIME).words
    val day = until?.take(10)?.split("-")?.takeIf { it.size == 3 } ?: return words
    return "$words до ${day[2]}.${day[1]}"
}

/** «, ждут 2» — отложенные отдельно: сейчас они человека не занимают. */
internal fun waitingToo(count: Int): String = if (count > 0) ", ждут $count" else ""

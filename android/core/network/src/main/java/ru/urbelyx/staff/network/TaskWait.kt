package ru.urbelyx.staff.network

import org.json.JSONObject
import java.time.LocalDate
import java.time.format.DateTimeFormatter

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
    /** «Ждёт материал до 30.12», а в другом году — «до 30.12.2027»: отложить можно почти на год. */
    fun text(today: LocalDate = LocalDate.now()): String = waitWords(reason, until, today).replaceFirstChar { it.uppercase() }

    fun toJson(): JSONObject = JSONObject().put("reason", reason).put("until", until).put("note", note).put("by", JSONObject().put("name", byName))

    companion object {
        fun fromJson(json: JSONObject?): TaskWait? = json?.coreText("until")?.let { until ->
            TaskWait(json.optString("reason"), until, json.coreText("note").orEmpty(), json.optJSONObject("by")?.coreText("name").orEmpty())
        }
    }
}

/** «ждёт материал до 30.12». Причину, которой приложение ещё не знает, не выдумываем: «отложена до 30.12». */
fun waitWords(reason: String?, until: String?, today: LocalDate = LocalDate.now()): String {
    val words = (WaitReason.entries.firstOrNull { it.code == reason } ?: WaitReason.NO_TIME).words
    val day = until?.let { runCatching { LocalDate.parse(it.take(10)) }.getOrNull() } ?: return words
    return "$words до ${day.format(if (day.year == today.year) DAY else DAY_AND_YEAR)}"
}

private val DAY = DateTimeFormatter.ofPattern("dd.MM")
private val DAY_AND_YEAR = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** «, ждут 2» — отложенные отдельно: сейчас они человека не занимают. */
/** Сколько заявок за человеком, словами панели. «В работе» не говорим: сюда входят и назначенные, которые он ещё не начал. */
internal fun tasksHeld(count: Int): String {
    val word = when { count % 100 in 11..14 -> "заявок"; count % 10 == 1 -> "заявка"; count % 10 in 2..4 -> "заявки"; else -> "заявок" }
    return "$count $word"
}

internal fun waitingToo(count: Int): String = if (count > 0) ", ждут $count" else ""

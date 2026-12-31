package ru.urbelyx.staff.network

/** Запись СТЭК по адресу, как она есть. [who] — чей это раздел, словами. */
data class HouseRecordLine(val address: String, val who: String, val live: Boolean)

/** О чём пишут в домовом чате за 7 дней: только тема, без имён, цитат и квартир. */
data class HouseTopic(val id: String, val summary: String, val hazard: Boolean, val residents: Int, val state: String, val lastAt: String)
data class HouseChatInfo(val id: String, val title: String?, val topics: List<HouseTopic>)

/** Дополнение к карточке дома: записи других организаций (`/houses/{id}/standing`) и темы домовых чатов (`/houses/{id}/chats`). Слова — как в панели. */
internal class CoreHouseInfo(private val http: CoreHttp) {

    /** Пусто, если у адреса только свои записи: показывать нечего. */
    fun records(token: String, houseId: String): List<HouseRecordLine> {
        val rows = http.json("GET", "/houses/${CoreHttp.q(houseId)}/standing", token).optJSONArray("records").objects()
        if (rows.none { it.optString("role") == "other" }) return emptyList()
        return rows.map { row ->
            val partner = row.optJSONObject("partner")
            val who = when {
                partner != null -> partner.optString("title") + ", " + kinds(partner.optJSONArray("kinds"))
                row.optString("role") == "own" -> "наш раздел"
                row.optString("role") == "service" -> "служебный раздел"
                else -> "организации нет в справочнике"
            }
            HouseRecordLine(row.optString("address"), who, row.optBoolean("live"))
        }
    }

    fun chats(token: String, houseId: String): List<HouseChatInfo> =
        http.json("GET", "/houses/${CoreHttp.q(houseId)}/chats", token).optJSONArray("items").objects().map { chat ->
            HouseChatInfo(chat.getString("id"), chat.coreText("title"), chat.optJSONArray("topics").objects().map { topic ->
                HouseTopic(topic.getString("id"), topic.optString("summary"), topic.optBoolean("hazard"), topic.optInt("reporters"),
                    topicState(topic.optString("status"), if (topic.isNull("taskNumber")) null else topic.optLong("taskNumber"), topic.coreText("reason")), topic.optString("lastAt"))
            })
        }

    private fun kinds(codes: org.json.JSONArray?): String =
        (0 until (codes?.length() ?: 0)).mapNotNull { KINDS[codes!!.optString(it)] }.joinToString(", ").ifEmpty { "функция не подтверждена" }

    companion object {
        private val KINDS = mapOf(
            "management" to "управляет домами", "maintenance" to "обслуживает дома", "supply" to "поставляет ресурсы",
            "billing" to "расчёты и квитанции", "contractor" to "подрядчик", "other" to "прочее",
        )
        private val REASONS = mapOf(
            "few_reporters" to "пока мало жителей", "low_confidence" to "помощник не уверен", "not_present" to "сейчас проблемы нет", "daily_limit" to "дневной предел заявок из чата",
        )

        internal fun topicState(status: String, task: Long?, reason: String?): String = when {
            task != null && status == "task" -> "заявка №$task"
            task != null -> "заявка №$task, " + if (status == "muted") "отменена" else "закрыта"
            status == "resolved" -> "жители пишут, что решено"
            status == "closed" -> "закончено"
            else -> "заявки нет" + REASONS[reason]?.let { ": $it" }.orEmpty()
        }
    }
}

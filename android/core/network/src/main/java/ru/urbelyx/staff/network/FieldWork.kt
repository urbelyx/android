package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject

/**
 * Задача электромонтёру «отключить / подключить электроэнергию» поверх обычной заявки (Core docs/debts/power-jobs.md).
 * Приходит в поле `fieldWork` заявки исполнителя. Номер лицевого счёта сервер не отдаёт.
 */
data class FieldWork(
    val kind: String,
    val action: String,
    val holderName: String?,
    val debt: Double?,
    val months: Int?,
    val powerOffSince: String?,
    val noticeDeliveredOn: String?,
    val noticeMethod: String?,
    val allowedFrom: String?,
    val cancelled: Boolean,
    val requiresMeterReading: Boolean,
    val requiresSealNumber: Boolean,
    val outcomes: List<FieldOutcome>,
    val result: FieldResult?,
) {
    val isCutoff: Boolean get() = kind == "cutoff"

    fun toJson(): JSONObject = JSONObject()
        .put("kind", kind).put("action", action).put("holderName", holderName ?: JSONObject.NULL)
        .put("debt", debt ?: JSONObject.NULL).put("months", months ?: JSONObject.NULL)
        .put("powerOffSince", powerOffSince ?: JSONObject.NULL).put("noticeDeliveredOn", noticeDeliveredOn ?: JSONObject.NULL)
        .put("noticeMethod", noticeMethod ?: JSONObject.NULL).put("allowedFrom", allowedFrom ?: JSONObject.NULL)
        .put("cancelled", cancelled)
        .put("requires", JSONObject().put("meterReading", requiresMeterReading).put("sealNumber", requiresSealNumber))
        .put("outcomes", JSONArray(outcomes.map { JSONObject().put("code", it.code).put("label", it.label) }))
        .put("result", result?.toJson() ?: JSONObject.NULL)

    companion object {
        fun fromJson(json: JSONObject?): FieldWork? {
            if (json == null) return null
            val kind = json.optString("kind")
            if (kind !in setOf("cutoff", "restore")) return null
            val outcomes = json.optJSONArray("outcomes")?.let { rows ->
                (0 until rows.length()).mapNotNull { index -> rows.optJSONObject(index)?.let { FieldOutcome(it.optString("code"), it.optString("label")) } }
                    .filter { it.code.isNotBlank() && it.label.isNotBlank() }
            }.orEmpty()
            val requires = json.optJSONObject("requires")
            return FieldWork(
                kind = kind,
                action = json.optString("action").ifBlank { if (kind == "cutoff") "Отключить электроэнергию" else "Подключить электроэнергию" },
                holderName = json.textOrNull("holderName"),
                debt = if (json.isNull("debt") || !json.has("debt")) null else json.optDouble("debt"),
                months = if (json.isNull("months") || !json.has("months")) null else json.optInt("months"),
                powerOffSince = json.textOrNull("powerOffSince"),
                noticeDeliveredOn = json.textOrNull("noticeDeliveredOn"),
                noticeMethod = json.textOrNull("noticeMethod"),
                allowedFrom = json.textOrNull("allowedFrom"),
                cancelled = json.optBoolean("cancelled"),
                requiresMeterReading = requires?.optBoolean("meterReading", true) ?: true,
                requiresSealNumber = requires?.optBoolean("sealNumber", kind == "cutoff") ?: (kind == "cutoff"),
                outcomes = outcomes.ifEmpty { DEFAULT_OUTCOMES },
                result = FieldResult.fromJson(json.optJSONObject("result")),
            )
        }

        fun fromJsonText(text: String?): FieldWork? = text?.takeIf { it.isNotBlank() }?.let { runCatching { fromJson(JSONObject(it)) }.getOrNull() }

        val DEFAULT_OUTCOMES = listOf(
            FieldOutcome("done", "Выполнено"), FieldOutcome("no_access", "Нет доступа к щиту"), FieldOutcome("refused", "Не пустили"),
            FieldOutcome("paid", "Показали оплату"), FieldOutcome("meter_inside", "Счётчик в квартире"), FieldOutcome("unsafe", "Опасно"),
            FieldOutcome("other", "Другое"),
        )
    }
}

data class FieldOutcome(val code: String, val label: String)

/** Результат электромонтёра, уходит вместе с отчётом о выполнении. */
data class FieldResult(val outcome: String, val meterReading: String?, val sealNumber: String?) {
    fun toJson(): JSONObject = JSONObject().put("outcome", outcome)
        .put("meterReading", meterReading ?: JSONObject.NULL).put("sealNumber", sealNumber ?: JSONObject.NULL)

    /** Что заполнить, прежде чем отправить; null — всё на месте. Совпадает с проверкой на сервере. */
    fun missing(work: FieldWork): String? = when {
        work.outcomes.none { it.code == outcome } -> "Выберите результат"
        outcome == "done" && work.requiresMeterReading && meterReading.isNullOrBlank() -> "Укажите показания счётчика"
        meterReading != null && meterReading.isNotBlank() && !METER_PATTERN.matches(meterReading) -> "Показания: только цифры, например 12345 или 12345,6"
        outcome == "done" && work.requiresSealNumber && sealNumber.isNullOrBlank() -> "Укажите номер пломбы"
        else -> null
    }

    companion object {
        private val METER_PATTERN = Regex("^\\d{1,9}(?:[.,]\\d{1,3})?$")

        fun fromJson(json: JSONObject?): FieldResult? {
            val outcome = json?.optString("outcome").orEmpty()
            if (outcome.isBlank()) return null
            return FieldResult(outcome, json?.textOrNull("meterReading"), json?.textOrNull("sealNumber"))
        }
    }
}

private fun JSONObject.textOrNull(name: String): String? = if (isNull(name) || !has(name)) null else optString(name).takeIf { it.isNotBlank() && it != "null" }

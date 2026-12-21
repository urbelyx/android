package ru.urbelyx.staff.network

import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Раздел «Должники» старого приложения (универсальный экран по описанию) поверх нового ядра:
 * GET /debts/premises (договор 0.18.0, право debts.view). Вид раздела — как в старом ядре (stek-debts/mobile.js):
 * адрес с квартирой, «Долг … ₽ · N месяцев», участок, метка «Свет отключён».
 * Карточка — GET /debts/premises/{id}; у строки без номера помещения — из уже показанной строки списка.
 */
internal class CoreDebts(private val http: CoreHttp) {

    fun page(token: String, query: String, filter: String, offset: Int): SectionPage {
        val current = FILTERS.firstOrNull { it.id == filter }?.id ?: FILTERS.first().id
        // Отборы как в старом разделе (договор 0.28.0): power=off — свет отключён, в том числе без долга.
        val params = buildList {
            when (current) {
                "debtors" -> add("minMonths" to "3")
                "power" -> add("power" to "off")
                "fresh" -> { add("newDays" to "7"); add("minMonths" to "1") }
                else -> add("minMonths" to "1")
            }
            add("sort" to if (current == "fresh") "seen" else "amount")
            add("limit" to PAGE.toString())
            if (offset > 0) add("offset" to offset.toString())
            if (query.isNotBlank()) add("q" to query.trim().take(100))
        }.joinToString("&") { (k, v) -> "$k=${CoreHttp.q(v)}" }
        val json = http.json("GET", "/debts/premises?$params", token)
        val rows = json.optJSONArray("items").objects()
        val total = json.optInt("total", rows.size)
        val items = rows.map { row ->
            val id = idOf(row)
            if (seen.size > 2_000) seen.clear()
            seen[id] = row
            SectionItem(id, place(row), "Долг ${money(row.optDouble("amount"))} · ${months(row.optInt("months"))}",
                listOfNotNull(row.coreText("serviceName")), powerBadge(row))
        }
        val next = offset + rows.size
        return SectionPage(
            title = "Должники", searchPlaceholder = "Улица, дом, квартира", filters = FILTERS, filter = current,
            summary = "Найдено: $total", items = items, total = total, nextOffset = next.takeIf { rows.isNotEmpty() && it < total },
            emptyText = "Должников по этому отбору нет.",
        )
    }

    /** Карточка: у помещения с постоянным номером — GET /debts/premises/{id} (0.28.0); без номера — строка из списка. */
    fun detail(token: String, itemId: String): SectionDetail {
        val premiseId = itemId.removePrefix(PREMISE).takeIf { itemId.startsWith(PREMISE) && SAFE_ID.matches(it) }
        val row = if (premiseId != null) http.json("GET", "/debts/premises/${CoreHttp.q(premiseId)}", token)
        else seen[itemId] ?: throw WorkerApiException(404, "Запись устарела. Обновите список.", "not_found")
        return SectionDetail(place(row), row.coreText("serviceName"), powerBadge(row), listOfNotNull(
            SectionField("Долг", money(row.optDouble("amount"))),
            SectionField("Не платит", months(row.optInt("months"))),
            row.coreText("powerOffSince")?.let { SectionField("Свет отключён с", ruDate(it)) },
            row.coreText("entrance")?.let { SectionField("Подъезд", it) },
            row.coreText("floor")?.let { SectionField("Этаж", it) },
            row.coreText("firstSeenAt")?.let { SectionField("В реестре с", ruDate(it)) },
        ))
    }

    companion object {
        const val ID = "debts"
        /** Показанные строки (на время работы приложения): из них собирается карточка. */
        private val seen = ConcurrentHashMap<String, JSONObject>()
        private const val PAGE = 50
        /** Вкладки старого раздела (stek-debts/mobile.js). Счета первых снимков «в реестре» с 11.12 — раньше истории нет. */
        private val FILTERS = listOf(
            SectionFilter("debtors", "От 3 месяцев"), SectionFilter("power", "Свет отключён"),
            SectionFilter("fresh", "Новые за неделю"), SectionFilter("all", "Все"),
        )
        private const val PREMISE = "p"
        private val SAFE_ID = Regex("^[A-Za-z0-9_-]{1,100}$")

        /** Номер строки: постоянный номер помещения из ядра; если его нет — дом + квартира (карточка из списка). */
        internal fun idOf(row: JSONObject): String = row.coreText("id")?.takeIf { SAFE_ID.matches(it) }?.let { PREMISE + it }
            ?: ("d" + Integer.toHexString(listOf(row.optString("houseId"), row.optString("address"), row.optString("premise")).joinToString("|").hashCode()))

        internal fun place(row: JSONObject): String =
            listOfNotNull(row.coreText("address")?.takeIf { it.isNotBlank() } ?: "Дом не найден в реестре", row.coreText("premise")?.let { "кв. $it" }).joinToString(", ")

        internal fun money(value: Double): String =
            NumberFormat.getNumberInstance(Locale("ru", "RU")).apply { minimumFractionDigits = 2; maximumFractionDigits = 2 }.format(if (value.isNaN()) 0.0 else value) + " ₽"

        internal fun months(n: Int): String {
            val last = n % 10; val tens = n % 100
            val word = if (last == 1 && tens != 11) "месяц" else if (last in 2..4 && (tens < 12 || tens > 14)) "месяца" else "месяцев"
            return "$n $word"
        }

        private fun ruDate(iso: String): String =
            if (Regex("^\\d{4}-\\d{2}-\\d{2}").containsMatchIn(iso)) iso.take(10).split("-").reversed().joinToString(".") else iso

        private fun powerBadge(row: JSONObject): SectionBadge? = row.coreText("powerOffSince")?.let { SectionBadge("Свет отключён", "danger") }
    }
}

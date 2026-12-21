package ru.urbelyx.staff.network

import org.json.JSONObject
import java.text.NumberFormat
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Раздел «Должники» старого приложения (универсальный экран по описанию) поверх нового ядра:
 * GET /debts/premises (договор 0.18.0, право debts.view). Вид раздела — как в старом ядре (stek-debts/mobile.js):
 * адрес с квартирой, «Долг … ₽ · N месяцев», участок, метка «Свет отключён».
 * В ядре у помещения нет своего номера и отдельной карточки: карточку собираем из строки списка, которую уже показали.
 */
internal class CoreDebts(private val http: CoreHttp) {

    fun page(token: String, query: String, filter: String, offset: Int): SectionPage {
        val current = FILTERS.firstOrNull { it.id == filter }?.id ?: FILTERS.first().id
        val params = buildList {
            add("minMonths" to if (current == "debtors") "3" else "1")
            add("sort" to "amount")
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

    fun detail(itemId: String): SectionDetail {
        val row = seen[itemId] ?: throw WorkerApiException(404, "Запись устарела. Обновите список.", "not_found")
        return SectionDetail(place(row), row.coreText("serviceName"), powerBadge(row), listOfNotNull(
            SectionField("Долг", money(row.optDouble("amount"))),
            SectionField("Не платит", months(row.optInt("months"))),
            row.coreText("powerOffSince")?.let { SectionField("Свет отключён с", ruDate(it)) },
        ))
    }

    companion object {
        const val ID = "debts"
        /** Показанные строки (на время работы приложения): из них собирается карточка. */
        private val seen = ConcurrentHashMap<String, JSONObject>()
        private const val PAGE = 50
        /** «Свет отключён» и «Новые за неделю» старого раздела ядро пока не отбирает — заказано треду ядра. */
        private val FILTERS = listOf(SectionFilter("debtors", "От 3 месяцев"), SectionFilter("all", "Все"))

        /** Номер строки: у помещения в ядре своего номера нет; дом + квартира устойчивы между страницами. */
        internal fun idOf(row: JSONObject): String =
            "d" + Integer.toHexString(listOf(row.optString("houseId"), row.optString("address"), row.optString("premise")).joinToString("|").hashCode())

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

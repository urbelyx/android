package ru.urbelyx.staff.offline

import org.json.JSONObject
import ru.urbelyx.staff.network.FieldWork

/**
 * Заявка больше не у работника: данные жителя с телефона убираются (решение владельца 23.12.2026).
 * Остаётся то, по чему работник узнает заявку и сдаст готовый отчёт: номер, вид работ, улица и дом, срок.
 * Его собственный текст и снимки лежат в черновике и очереди, их это не касается.
 */
internal object ResidentPrivacy {
    private const val WORK_TYPE = "workTypeTitle"

    // «кв. 5», «подъезд № 2», «домофон 12»
    private val markerFirst = Regex("[\\s,;(]+(?:кв|квартира|подъезд|под|этаж|эт|домофон|код|комната|комн|ком|помещение|пом|офис|тел|телефон)[.:]?\\s*№?\\s*\\+?\\d.*$", RegexOption.IGNORE_CASE)
    // «2 подъезд», «3-й этаж»
    private val numberFirst = Regex("[\\s,;(]+\\d+(?:-?[а-яё]{1,2})?\\s+(?:кв|квартира|подъезд|этаж)(?![а-яё-]).*$", RegexOption.IGNORE_CASE)
    // «ул. Учебная, 5-12»: дом и квартира через дефис
    private val houseAndFlat = Regex("(\\d[а-яё]?)\\s*-\\s*\\d+\\s*$", RegexOption.IGNORE_CASE)

    /** Улица и дом без квартиры, подъезда и всего, что дописано после них. */
    fun streetAndHouse(address: String): String =
        address.replace('\n', ' ').replace(markerFirst, "").replace(numberFirst, "").replace(houseAndFlat, "$1").trim(' ', ',', ';')

    /** [seen] — что телефон помнит о содержании заявки. Заголовок бывает написан со слов жителя, поэтому берём только вид работ. */
    fun strip(row: WorkerApplicationCacheEntity, seen: String?): WorkerApplicationCacheEntity = row.copy(
        topic = workType(seen) ?: "Заявка",
        address = streetAndHouse(row.address),
        description = "",
        completionResult = "",
        completionReviewNote = null,
        // Форма результата электромонтёра остаётся: без показаний и пломбы отчёт не отправить.
        fieldWorkJson = FieldWork.fromJsonText(row.fieldWorkJson)?.copy(
            holderName = null, debt = null, months = null, powerOffSince = null, noticeDeliveredOn = null, noticeMethod = null, allowedFrom = null,
        )?.toJson()?.toString(),
    )

    /** Для отправки отчёта хватает номера задачи в ядре. */
    fun stripSeen(seen: String): String = JSONObject().put("taskId", parse(seen)?.optString("taskId").orEmpty())
        .apply { workType(seen)?.let { put(WORK_TYPE, it) } }.toString()

    /** Отчёт уже у сервера или отклонён им: копия содержания заявки в очереди больше не нужна. */
    fun stripReport(payload: String): String {
        val report = QueuedReport.decode(payload) ?: return payload
        return if (report.seen.isEmpty()) payload else QueuedReport.encode(report.copy(seen = ""))
    }

    private fun workType(seen: String?): String? {
        val json = parse(seen) ?: return null
        val from = json.optJSONObject("seen") ?: json
        return if (from.isNull(WORK_TYPE)) null else from.optString(WORK_TYPE).ifBlank { null }
    }

    private fun parse(text: String?): JSONObject? = text?.let { runCatching { JSONObject(it) }.getOrNull() }
}

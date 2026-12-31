package ru.urbelyx.staff.work

import java.time.Instant
import java.time.ZoneId
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.network.LinkRefusal
import ru.urbelyx.staff.network.Outage
import ru.urbelyx.staff.network.OutageEvent
import ru.urbelyx.staff.network.OutagePlace
import ru.urbelyx.staff.network.OutageView
import ru.urbelyx.staff.network.PlaceInput

/** Слова раздела «Отключения»: те же, что в панели. */
internal object OutageTexts {
    val RESOURCE = linkedMapOf("cold_water" to "Холодная вода", "hot_water" to "Горячая вода", "heating" to "Отопление", "electricity" to "Электричество", "gas" to "Газ")
    val KIND = linkedMapOf("emergency" to "Аварийное", "planned" to "Плановое")
    /** ПТО и приборы учёта пока не подключены: показываем, если запись пришла оттуда, но выбрать нельзя. */
    private val SOURCE = mapOf("dispatcher" to "Диспетчерская", "accounting" to "СТЭК", "resident" to "Жители", "supplier" to "Поставщик ресурса", "production" to "ПТО", "metering" to "Приборы учёта", "other" to "Другое")
    val SOURCES_TO_PICK = listOf("dispatcher", "supplier", "resident", "accounting", "other")
    val VIEWS = listOf(OutageView.ACTIVE to "Действуют", OutageView.PENDING to "Ждут подтверждения", OutageView.PLANNED to "Запланированы", OutageView.FINISHED to "Завершены")
    private val ACTION = mapOf(
        "registered" to "Зарегистрировано", "updated" to "Исправлено", "places_added" to "Добавлены места", "confirmed" to "Подтверждено", "terms" to "Изменены сроки или причина",
        "restored" to "Восстановлено частично", "finished" to "Восстановлено, отключение завершено", "cancelled" to "Отменено", "overdue" to "Срок прошёл, нужно уточнить", "tasks_linked" to "Связаны обращения",
    )
    private val FIELD = mapOf(
        "resource" to "ресурс", "kind" to "вид", "reason" to "причина", "sourceKind" to "источник", "sourceNote" to "кто сообщил", "serviceId" to "служба",
        "plannedStartAt" to "начало по плану", "actualStartAt" to "началось", "plannedEndAt" to "срок", "actualEndAt" to "восстановлено",
    )

    fun resource(code: String) = RESOURCE[code] ?: code
    fun kind(code: String) = KIND[code] ?: code
    fun source(code: String) = SOURCE[code] ?: code

    fun state(o: Outage): Pair<String, Tone> = when {
        o.state == "draft" -> "Ждёт подтверждения" to Tone.RETURNED
        o.state == "finished" -> "Восстановлено" to Tone.DONE
        o.state == "cancelled" -> "Отменено" to Tone.DONE
        o.overdue -> "Срок прошёл" to Tone.OVERDUE
        o.places.any { !it.confirmed } -> "Есть новые места" to Tone.RETURNED
        o.active -> "Действует" to Tone.ACTIVE
        else -> "Запланировано" to Tone.NEW
    }

    fun part(place: OutagePlace): String = when (place.part) { "house" -> "весь дом"; "entrance" -> "подъезд ${place.name}"; else -> "стояк ${place.name}" }

    /** Где отключено, одной строкой: первый дом и сколько ещё. */
    fun where(o: Outage): String {
        val homes = o.places.groupBy { it.houseId }.values.toList()
        val first = homes.firstOrNull()?.first()?.address ?: return "Место не указано"
        return if (homes.size > 1) "$first и ещё домов: ${homes.size - 1}" else "$first, " + if (homes.single().any { it.part != "house" }) "часть дома" else "весь дом"
    }

    fun event(e: OutageEvent): String {
        val changes = e.changes.joinToString("; ") { c -> "${FIELD[c.field] ?: c.field}: " + c.from?.let { "было ${value(c.field, it)}, стало " }.orEmpty() + value(c.field, c.to) }
        return listOfNotNull(ACTION[e.action] ?: e.action, e.places.joinToString("; "), changes, e.note).filter { it.isNotBlank() }.joinToString(". ")
    }

    private fun value(field: String, value: String?): String = when {
        value.isNullOrBlank() -> "не указано"
        field.endsWith("At") -> panelMoment(value)
        field == "resource" -> resource(value)
        field == "kind" -> kind(value)
        field == "sourceKind" -> source(value)
        else -> value
    }

    fun reports(n: Int): String {
        val last = n % 10; val tens = n % 100
        return "$n " + if (last == 1 && tens != 11) "обращение" else if (last in 2..4 && tens !in 12..14) "обращения" else "обращений"
    }

    /** Заявка с тех пор изменилась (житель дописал): писать причину по старому виду нельзя, сначала прочитать. */
    fun outdated(refusal: LinkRefusal): Boolean = refusal.code == LinkRefusal.STALE

    /** По словам причины ядро подняло тревогу: этот ответ нужно показать дословно. */
    fun heard(message: String?): Boolean = message?.contains("сигнал об аварии отправлен", ignoreCase = true) == true

    /** «1, 2 ,3» в список. */
    fun words(text: String): List<String> = text.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    /** Отмеченные места в виде, который принимает ядро: весь дом одной строкой, иначе подъезды и стояки дома вместе. */
    fun toInput(places: List<OutagePlace>): List<PlaceInput> = places.groupBy { it.houseId }.map { (house, own) ->
        if (own.any { it.part == "house" }) PlaceInput(house)
        else PlaceInput(house, own.filter { it.part == "entrance" }.mapNotNull { it.name }, own.filter { it.part == "riser" }.mapNotNull { it.name })
    }
}

private val MONTHS_OF = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")

/** «31 декабря, 12:00», у другого года ещё и год. */
internal fun panelMoment(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String {
    val at = runCatching { Instant.parse(iso).atZone(zone) }.getOrNull() ?: return iso.orEmpty()
    val year = if (at.year == StaffLanguage.clock().atZone(zone).year) "" else " ${at.year}"
    return "${at.dayOfMonth} ${MONTHS_OF[at.monthValue - 1]}$year, %02d:%02d".format(at.hour, at.minute)
}

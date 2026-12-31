package ru.urbelyx.staff.work

import java.time.Instant
import java.time.ZoneId
import ru.urbelyx.staff.network.HouseNow
import ru.urbelyx.staff.network.HouseNowOutage
import ru.urbelyx.staff.network.HouseNowTask

/** Слова блока «По этому адресу»: те же, что в панели. */
internal object HouseNowTexts {
    private val NONE = mapOf("cold_water" to "холодной воды", "hot_water" to "горячей воды", "heating" to "отопления", "electricity" to "электричества", "gas" to "газа")
    private val NAME = mapOf("cold_water" to "холодная вода", "hot_water" to "горячая вода", "heating" to "отопление", "electricity" to "электричество", "gas" to "газ")

    /** Отключение словами, которые можно сразу повторить жителю. */
    fun outage(o: HouseNowOutage, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        val where = if (o.places.isEmpty()) "" else " (${o.places.joinToString(", ")})"
        val name = NAME[o.resource] ?: o.resource
        val time = { iso: String -> shortWhen(iso, now, zone) }
        return when (o.state) {
            "unconfirmed" -> "Отключение не подтверждено: $name$where"
            "planned" -> "Будет отключение: $name$where" + o.startsAt?.let { ", с ${time(it)}" }.orEmpty() + o.endsAt?.let { " до ${time(it)}" }.orEmpty()
            else -> "Нет ${NONE[o.resource] ?: name}$where, " + (o.endsAt?.let { if (o.overdue) "обещали к ${time(it)}, срок прошёл" else "обещают к ${time(it)}" } ?: "срок не назван")
        }
    }

    /** «кв. 12», «12» и «Кв 12» — одна квартира. */
    private fun flat(premise: String?): String =
        premise.orEmpty().lowercase().replace(Regex("[^0-9a-zа-яё/]+"), "").replace(Regex("^(квартира|кв)"), "")

    class Others(val sameFlat: List<HouseNowTask>, val rest: List<HouseNowTask>, val total: Int) {
        val all: List<HouseNowTask> get() = sameFlat + rest
    }

    /** Другие заявки дома: сначала из этой же квартиры, дальше как прислало ядро — аварии и новые сверху. [own] — номер открытой сейчас заявки. */
    fun others(house: HouseNow, premise: String?, own: Long?): Others {
        val key = flat(premise)
        val list = house.tasks.filter { it.number != own }
        // Своя заявка могла не попасть в первые 200, но в общем числе она есть.
        val counted = own != null && (list.size < house.tasks.size || house.total > house.tasks.size)
        val (same, rest) = list.partition { key.isNotEmpty() && flat(it.premise) == key }
        return Others(same, rest, house.total - if (counted) 1 else 0)
    }

    /** Кто работает по заявке и начал ли. Имя есть только у заявок, которые человек вправе открыть. */
    fun progress(t: HouseNowTask, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
        if (t.status == "done") return "работа сдана"
        if (!t.assigned) return "никто не назначен"
        val who = t.assigneeName ?: "исполнитель назначен"
        if (t.status != "in_progress") return "$who, работа не начата"
        val started = t.startedAt
        return "$who, " + if (t.away) "работа начата" + started?.let { " ${shortWhen(it, now, zone)}" }.orEmpty() else "в работе" + started?.let { " ${shortSince(it, now, zone)}" }.orEmpty()
    }

    /** Ничего нет — говорим ровно о том, что проверено. */
    fun empty(house: HouseNow): String = when {
        !house.complete -> "Других заявок вашей службы в доме нет. $HIDDEN"
        house.outages?.isEmpty() == true -> "Других заявок и отключений в доме нет."
        else -> "Других заявок в доме нет."
    }

    const val HIDDEN = "Заявки остальных служб вам не видны."

    fun today(house: HouseNow): String {
        val today = house.today ?: return ""
        if (today.requests < 2) return ""
        val from = if (today.premises > 0) " из ${today.premises} ${countWord(today.premises, "квартиры", "квартир", "квартир")}" else ""
        return "Сегодня в доме ${today.requests} ${countWord(today.requests, "обращение", "обращения", "обращений")}$from"
    }

    fun owner(house: HouseNow): String = when (house.ownerKind) {
        "own" -> ""
        "unclear" -> "Чей дом, неясно, решает диспетчер."
        else -> house.partnerTitle?.let { "Дом другой организации: $it." } ?: "Дом другой организации, какой именно, неизвестно."
    }
}

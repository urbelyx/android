package ru.urbelyx.staff.work

import java.time.Instant
import java.time.ZoneId
import ru.urbelyx.staff.network.SignalWork
import ru.urbelyx.staff.network.StaffSignal

/** Работы по одной опасности. [main] — о ней зовёт сигнал; остальное присоединили к аварии сами обращения соседей. */
internal class Crew(val key: String, val title: String?, val main: Boolean, works: List<SignalWork>) {
    /** Отсутствующий первым: его работу надо передать, и под «Ещё» она спрятаться не должна. */
    val busy: List<SignalWork> = works.filter { it.assigned }.sortedWith(compareBy({ !it.away }, { ORDER.indexOf(it.status) }))
    val free: List<SignalWork> = works.filter { !it.assigned }
    /** Службы незанятых обращений: кому звонить, чтобы назначили. */
    val freeServices: String get() = free.map { it.serviceName }.distinct().joinToString(", ")

    private companion object { val ORDER = listOf("in_progress", "done", "assigned") }
}

/**
 * Кто чем занят — отдельно по каждой опасности: по газу работа идёт, а щиток могли забыть. Десять обращений об одном потопе — одна работа,
 * поэтому незанятые обращения рядом с занятым не беда, а опасность, где не занят никто, видна сразу. Те же правила, что в панели.
 */
internal fun crews(signal: StaffSignal): List<Crew> {
    val works = signal.works
    if (signal.state == "ended" || works.isEmpty()) return emptyList()
    val named = signal.dangers.map { danger -> danger to works.filter { it.taskId in danger.taskIds } }.filter { it.second.isNotEmpty() }
    if (named.isEmpty()) return listOf(Crew("all", null, true, works))
    val taken = named.flatMap { (_, own) -> own.map { it.taskId } }.toSet()
    val list = named.map { (danger, own) ->
        val title = listOf(danger.title, danger.places.joinToString("; ")).filter { it.isNotBlank() }.joinToString(", ").replaceFirstChar { it.uppercase() }
        Crew(danger.id, title.takeIf { named.size > 1 }, true, own)
    }
    val rest = works.filter { it.taskId !in taken }
    return if (rest.isEmpty()) list else list + Crew("rest", "Другие обращения этой аварии", false, rest)
}

/** «В работе» о человеке, которого нет, успокаивает зря: говорим, что начато, но не что идёт. */
internal fun crewState(work: SignalWork, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String = when (work.status) {
    "in_progress" -> if (work.away) "работа начата" + work.startedAt?.let { " ${shortWhen(it, now, zone)}" }.orEmpty() else "в работе" + work.startedAt?.let { " ${shortSince(it, now, zone)}" }.orEmpty()
    "done" -> "работа сдана"
    else -> "работа не начата"
}

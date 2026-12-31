package ru.urbelyx.staff.work

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private val CLOCK = DateTimeFormatter.ofPattern("HH:mm")
private val DAY_CLOCK = DateTimeFormatter.ofPattern("dd.MM HH:mm")

/** Время внутри фразы: «14:20», «вчера 14:20», «26.12 14:20». Как в панели. */
internal fun shortWhen(iso: String, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String {
    val moment = runCatching { OffsetDateTime.parse(iso).atZoneSameInstant(zone) }.getOrNull() ?: return iso
    val today = now.atZone(zone).toLocalDate()
    return when (moment.toLocalDate()) {
        today -> moment.format(CLOCK)
        today.minusDays(1) -> "вчера ${moment.format(CLOCK)}"
        else -> moment.format(DAY_CLOCK)
    }
}

/** «с 14:20», «со вчера 14:20», «с 26.12 14:20». */
internal fun shortSince(iso: String, now: Instant, zone: ZoneId = ZoneId.systemDefault()): String =
    shortWhen(iso, now, zone).let { if (it.startsWith("вчера")) "со $it" else "с $it" }

/** 1 обращение, 2 обращения, 5 обращений. */
internal fun countWord(n: Int, one: String, few: String, many: String): String {
    val last = n % 10; val tens = n % 100
    return if (last == 1 && tens != 11) one else if (last in 2..4 && tens !in 12..14) few else many
}

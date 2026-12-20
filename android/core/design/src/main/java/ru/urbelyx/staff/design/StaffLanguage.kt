package ru.urbelyx.staff.design

import android.content.Context
import androidx.annotation.StringRes
import java.io.IOException
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Shared display language for Core status values. Raw codes are never shown in the UI. */
object StaffLanguage {
    @StringRes
    fun statusResource(status: String): Int = when (status.lowercase(Locale.ROOT)) {
        "new" -> R.string.staff_status_new
        "in_progress", "working" -> R.string.staff_status_in_progress
        "needs_clarification", "returned" -> R.string.staff_status_needs_clarification
        "awaiting_review", "pending" -> R.string.staff_status_awaiting_review
        "closed", "completed", "accepted" -> R.string.staff_status_closed
        "cancelled", "canceled" -> R.string.staff_status_cancelled
        else -> R.string.staff_status_unknown
    }

    /** Текущее время для сроков; снимки экранов подставляют фиксированное, чтобы «сегодня» не зависело от дня запуска. */
    @Volatile var clock: () -> Instant = { Instant.now() }

    fun status(context: Context, value: String): String = context.getString(statusResource(value))

    @StringRes
    fun reportResource(state: String): Int = when (state.lowercase(Locale.ROOT)) {
        "pending", "awaiting_review" -> R.string.staff_report_pending
        "accepted", "closed" -> R.string.staff_report_accepted
        "returned", "needs_clarification" -> R.string.staff_report_returned
        else -> R.string.staff_status_unknown
    }

    fun reportState(context: Context, value: String): String = context.getString(reportResource(value))

    fun isOverdue(value: String?, now: Instant = clock(), zone: ZoneId = ZoneId.systemDefault()): Boolean {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return false
        val dateOnly = runCatching { LocalDate.parse(raw) }.getOrNull()
        if (dateOnly != null) return dateOnly.isBefore(now.atZone(zone).toLocalDate())
        val instant = runCatching { Instant.parse(raw) }.getOrElse {
            runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrElse {
                runCatching { LocalDateTime.parse(raw).atZone(zone).toInstant() }.getOrNull()
            }
        } ?: return false
        // Срок со временем просрочен, как только это время прошло (как и в тексте «Просрочено с 12:30»).
        return instant.isBefore(now)
    }

    /** Срок истекает сегодня и ещё не прошёл. */
    fun isDueToday(value: String?, now: Instant = clock(), zone: ZoneId = ZoneId.systemDefault()): Boolean = dueInstant(value, zone)?.let { due ->
        !due.isBefore(now) && due.atZone(zone).toLocalDate() == now.atZone(zone).toLocalDate()
    } ?: (runCatching { LocalDate.parse(value?.trim().orEmpty()) }.getOrNull() == now.atZone(zone).toLocalDate())

    /** Момент срока для сортировки; дата без времени — конец этого дня. null — без срока. */
    fun dueInstant(value: String?, zone: ZoneId = ZoneId.systemDefault()): Instant? {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return null
        runCatching { LocalDate.parse(raw) }.getOrNull()?.let { return it.plusDays(1).atStartOfDay(zone).toInstant().minusSeconds(1) }
        return runCatching { Instant.parse(raw) }.getOrElse {
            runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrElse { runCatching { LocalDateTime.parse(raw).atZone(zone).toInstant() }.getOrNull() }
        }
    }

    private val GENITIVE_MONTHS = listOf("января", "февраля", "марта", "апреля", "мая", "июня", "июля", "августа", "сентября", "октября", "ноября", "декабря")
    private fun daysWord(n: Long): String = when {
        n % 100 in 11..14 -> "дней"
        n % 10 == 1L -> "день"
        n % 10 in 2..4 -> "дня"
        else -> "дней"
    }

    /**
     * Срок по-человечески, как говорят на объекте: «Сегодня до 18:00», «Завтра до 12:00», «Через 3 дня, 22 ноября»,
     * «Просрочено на 2 дня», «Просрочено с 13:30». Без даты — «Без срока».
     */
    fun deadline(value: String?, now: Instant = clock(), zone: ZoneId = ZoneId.systemDefault()): String {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return "Без срока"
        val today = now.atZone(zone).toLocalDate()
        val dateOnly = runCatching { LocalDate.parse(raw) }.getOrNull()
        val instant = if (dateOnly != null) null else runCatching { Instant.parse(raw) }.getOrElse {
            runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrElse { runCatching { LocalDateTime.parse(raw).atZone(zone).toInstant() }.getOrNull() }
        }
        if (dateOnly == null && instant == null) return "Без срока"
        val target = dateOnly ?: instant!!.atZone(zone).toLocalDate()
        val time = instant?.atZone(zone)?.format(DateTimeFormatter.ofPattern("HH:mm", Locale("ru", "RU")))
        val days = java.time.temporal.ChronoUnit.DAYS.between(today, target)
        val late = if (instant != null) instant.isBefore(now) else target.isBefore(today)
        if (late) return if (days == 0L && time != null) "Просрочено с $time" else "Просрочено на ${-days} ${daysWord(-days)}"
        val dayMonth = "${target.dayOfMonth} ${GENITIVE_MONTHS[target.monthValue - 1]}" + if (target.year != today.year) " ${target.year}" else ""
        return when {
            days == 0L -> if (time != null) "Сегодня до $time" else "Сегодня"
            days == 1L -> if (time != null) "Завтра до $time" else "Завтра"
            days in 2..6 -> "Через $days ${daysWord(days)}, $dayMonth"
            else -> "До $dayMonth"
        }
    }

    /** Parses ISO timestamps and formats them in the device's current time zone. */
    fun dateTime(context: Context, value: String?, now: Instant = clock(), zone: ZoneId = ZoneId.systemDefault()): String {
        val raw = value?.trim().orEmpty()
        if (raw.isEmpty()) return context.getString(R.string.staff_no_date)
        val current = now.atZone(zone).toLocalDate()
        val dateOnly = runCatching { LocalDate.parse(raw) }.getOrNull()
        if (dateOnly != null) {
            if (dateOnly == current) return context.getString(R.string.staff_today)
            if (dateOnly == current.minusDays(1)) return context.getString(R.string.staff_yesterday)
            val month = context.getString(monthResource(dateOnly.monthValue))
            return if (dateOnly.year == current.year) {
                context.getString(R.string.staff_date_only_without_year, dateOnly.dayOfMonth, month)
            } else {
                context.getString(R.string.staff_date_only_with_year, dateOnly.dayOfMonth, month, dateOnly.year)
            }
        }
        val instant = runCatching { Instant.parse(raw) }.getOrElse {
            runCatching { OffsetDateTime.parse(raw).toInstant() }.getOrElse {
                runCatching { LocalDateTime.parse(raw).atZone(zone).toInstant() }.getOrNull()
            }
        } ?: return context.getString(R.string.staff_no_date)

        val date = instant.atZone(zone)
        val target = date.toLocalDate()
        val time = date.format(DateTimeFormatter.ofPattern("HH:mm", Locale("ru", "RU")))
        if (target == current) return context.getString(R.string.staff_date_today, time)
        if (target == current.minusDays(1)) return context.getString(R.string.staff_date_yesterday, time)

        val month = context.getString(monthResource(date.monthValue))
        return if (target.year == current.year) {
            context.getString(R.string.staff_date_without_year, target.dayOfMonth, month, time)
        } else {
            context.getString(R.string.staff_date_with_year, target.dayOfMonth, month, target.year, time)
        }
    }

    fun error(context: Context, httpStatus: Int? = null, cause: Throwable? = null, resultMayBeUnknown: Boolean = false): String {
        return when {
            httpStatus == 401 -> context.getString(R.string.staff_error_session)
            httpStatus == 403 -> context.getString(R.string.staff_error_forbidden)
            httpStatus == 404 -> context.getString(R.string.staff_error_not_found)
            httpStatus == 409 -> context.getString(R.string.staff_error_conflict)
            // Сервер временно не принимает попытки (после 5 неверных паролей вход закрыт на 30 минут). «Проверьте поля» здесь вводит в заблуждение.
            httpStatus == 429 -> context.getString(R.string.staff_error_too_many_attempts)
            httpStatus != null && httpStatus in 400..499 -> context.getString(R.string.staff_error_invalid_input)
            cause is IOException && resultMayBeUnknown -> context.getString(R.string.staff_error_action_unknown)
            cause is IOException -> context.getString(R.string.staff_error_offline_load)
            httpStatus != null && httpStatus >= 500 && resultMayBeUnknown -> context.getString(R.string.staff_error_action_unknown)
            httpStatus != null && httpStatus >= 500 -> context.getString(R.string.staff_error_server)
            cause is IllegalArgumentException -> context.getString(R.string.staff_error_invalid_input)
            else -> context.getString(R.string.staff_error_action_failed)
        }
    }

    @StringRes
    private fun monthResource(month: Int): Int = when (month) {
        1 -> R.string.staff_month_january
        2 -> R.string.staff_month_february
        3 -> R.string.staff_month_march
        4 -> R.string.staff_month_april
        5 -> R.string.staff_month_may
        6 -> R.string.staff_month_june
        7 -> R.string.staff_month_july
        8 -> R.string.staff_month_august
        9 -> R.string.staff_month_september
        10 -> R.string.staff_month_october
        11 -> R.string.staff_month_november
        else -> R.string.staff_month_december
    }
}

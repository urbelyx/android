package ru.urbelyx.staff.work

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.design.StaffLanguage
import java.time.Instant
import java.time.ZoneId

/** Сроки по-человечески и признаки «просрочено» / «сегодня»; время 19.11.2026 15:00 по Екатеринбургу (+05:00). */
class StaffLanguageDeadlineTest {
    private val now = Instant.parse("2026-11-19T10:00:00Z")
    private val zone = ZoneId.of("Asia/Yekaterinburg")
    private fun text(due: String?) = StaffLanguage.deadline(due, now, zone)

    @Test fun passedTimeTodayIsOverdueEverywhere() {
        val due = "2026-11-19T12:30:00+05:00"
        assertEquals("Просрочено с 12:30", text(due))
        assertTrue(StaffLanguage.isOverdue(due, now, zone))
        assertFalse(StaffLanguage.isDueToday(due, now, zone))
    }

    @Test fun laterTodayIsDueTodayNotOverdue() {
        val due = "2026-11-19T18:00:00+05:00"
        assertEquals("Сегодня до 18:00", text(due))
        assertFalse(StaffLanguage.isOverdue(due, now, zone))
        assertTrue(StaffLanguage.isDueToday(due, now, zone))
    }

    @Test fun earlierDaysCountWholeDays() {
        assertEquals("Просрочено на 1 день", text("2026-11-18T12:00:00+05:00"))
        assertEquals("Просрочено на 3 дня", text("2026-11-16T12:00:00+05:00"))
        assertTrue(StaffLanguage.isOverdue("2026-11-18", now, zone))
    }

    @Test fun dateWithoutTimeIsOverdueOnlyFromTheNextDay() {
        assertEquals("Сегодня", text("2026-11-19"))
        assertFalse(StaffLanguage.isOverdue("2026-11-19", now, zone))
        assertTrue(StaffLanguage.isDueToday("2026-11-19", now, zone))
    }

    @Test fun futureDates() {
        assertEquals("Завтра до 12:00", text("2026-11-20T12:00:00+05:00"))
        assertEquals("Через 2 дня, 21 ноября", text("2026-11-21T12:00:00+05:00"))
        assertEquals("Через 6 дней, 25 ноября", text("2026-11-25T12:00:00+05:00"))
        assertEquals("До 3 декабря", text("2026-12-03T12:00:00+05:00"))
        assertEquals("До 5 января 2027", text("2027-01-05T12:00:00+05:00"))
    }

    @Test fun missingOrBrokenDateHasNoDeadline() {
        assertEquals("Без срока", text(null))
        assertEquals("Без срока", text(""))
        assertEquals("Без срока", text("не дата"))
        assertFalse(StaffLanguage.isOverdue("не дата", now, zone))
    }
}

package ru.urbelyx.staff.work

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import ru.urbelyx.staff.network.HouseNow
import ru.urbelyx.staff.network.HouseNowOutage
import ru.urbelyx.staff.network.HouseNowTask
import ru.urbelyx.staff.network.HouseToday

class HouseNowTextsTest {
    private val zone = ZoneId.of("Asia/Yekaterinburg")
    private val now = Instant.parse("2030-01-02T09:00:00Z")
    private fun at(minutes: Long) = now.plusSeconds(minutes * 60).toString()
    private fun task(number: Long, premise: String? = null, status: String = "new", assigned: Boolean = false, name: String? = null, away: Boolean = false, started: String? = null) =
        HouseNowTask("t$number", number, true, "Нет воды", premise, null, "ЖЭУ-1", status, assigned, name, away, started, at(-60), false, false)
    private fun house(tasks: List<HouseNowTask> = emptyList(), total: Int = tasks.size, complete: Boolean = true, outages: List<HouseNowOutage>? = emptyList(), today: HouseToday? = null, owner: String = "own", partner: String? = null) =
        HouseNow(complete, owner, partner, outages, tasks, total, today)
    private fun outage(state: String = "active", starts: String? = at(-60), ends: String? = at(240), overdue: Boolean = false, places: List<String> = emptyList()) = HouseNowOutage("o", "cold_water", state, starts, ends, overdue, places)

    @Test fun sameFlatFirstHoweverItIsWritten() {
        val found = HouseNowTexts.others(house(listOf(task(1), task(2, "12"), task(3, "кв. 12"), task(4, "Кв 12"))), "кв. 12", 3)
        assertEquals(listOf(2L, 4L), found.sameFlat.map { it.number }); assertEquals(listOf(1L), found.rest.map { it.number }); assertEquals(3, found.total)
    }

    @Test fun ownTaskIsNotCountedEvenBeyondTheFirstPage() {
        val many = house(listOf(task(1), task(2, "1")), total = 300)
        assertEquals(299, HouseNowTexts.others(many, "", 9).total); assertTrue(HouseNowTexts.others(many, "", 9).sameFlat.isEmpty())
        assertEquals(300, HouseNowTexts.others(many, null, null).total)
        assertEquals(1, HouseNowTexts.others(house(listOf(task(1))), null, 9).total)
    }

    @Test fun outageInWordsForTheResident() {
        fun text(o: HouseNowOutage) = HouseNowTexts.outage(o, now, zone)
        assertEquals("Нет холодной воды, обещают к 18:00", text(outage()))
        assertEquals("Нет холодной воды (подъезд 2), обещали к 13:00, срок прошёл", text(outage(ends = at(-60), overdue = true, places = listOf("подъезд 2"))))
        assertEquals("Нет холодной воды, срок не назван", text(outage(ends = null)))
        assertEquals("Будет отключение: холодная вода, с 03.01 10:00 до 03.01 12:00", text(outage("planned", at(1200), at(1320))))
        assertEquals("Отключение не подтверждено: холодная вода", text(outage("unconfirmed")))
    }

    @Test fun absentWorkerIsNotAtWork() {
        fun text(t: HouseNowTask) = HouseNowTexts.progress(t, now, zone)
        assertEquals("никто не назначен", text(task(1)))
        assertEquals("исполнитель назначен, работа не начата", text(task(1, status = "assigned", assigned = true)))
        assertEquals("Петров А. С., в работе с 13:30", text(task(1, status = "in_progress", assigned = true, name = "Петров А. С.", started = at(-30))))
        assertEquals("Петров А. С., работа начата 13:30", text(task(1, status = "in_progress", assigned = true, name = "Петров А. С.", away = true, started = at(-30))))
        assertEquals("Петров А. С., в работе со вчера 13:00", text(task(1, status = "in_progress", assigned = true, name = "Петров А. С.", started = at(-1500))))
        assertEquals("работа сдана", text(task(1, status = "done", assigned = true)))
    }

    @Test fun nothingIsSaidOnlyAboutWhatWasChecked() {
        assertEquals("Других заявок и отключений в доме нет.", HouseNowTexts.empty(house()))
        assertEquals("Других заявок в доме нет.", HouseNowTexts.empty(house(outages = null)))
        assertEquals("Других заявок в доме нет.", HouseNowTexts.empty(house(outages = listOf(outage()))))
        assertTrue(HouseNowTexts.empty(house(complete = false)).contains("вам не видны"))
    }

    @Test fun todayAndOwner() {
        assertEquals("Сегодня в доме 7 обращений из 4 квартир", HouseNowTexts.today(house(today = HouseToday(7, 4))))
        assertEquals("Сегодня в доме 3 обращения из 1 квартиры", HouseNowTexts.today(house(today = HouseToday(3, 1))))
        assertEquals("Сегодня в доме 2 обращения", HouseNowTexts.today(house(today = HouseToday(2, 0))))
        assertEquals("", HouseNowTexts.today(house(today = HouseToday(1, 1)))); assertEquals("", HouseNowTexts.today(house()))
        assertEquals("", HouseNowTexts.owner(house())); assertEquals("Дом другой организации: УК «Пример».", HouseNowTexts.owner(house(owner = "foreign", partner = "УК «Пример»")))
    }
}

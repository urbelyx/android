package ru.urbelyx.staff.work

import java.time.Instant
import java.time.ZoneId
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import kotlinx.coroutines.runBlocking
import org.junit.Test
import ru.urbelyx.staff.network.HouseNow
import ru.urbelyx.staff.network.SignalDanger
import ru.urbelyx.staff.network.SignalWork
import ru.urbelyx.staff.network.StaffSignal
import ru.urbelyx.staff.network.TaskHouse

class SignalCrewsTest {
    private fun work(id: String, status: String, service: String = "ЖЭУ-1", away: Boolean = false, started: String? = null) = SignalWork(id, id.toLong(), service, status, status != "new", null, away, started, null)
    private fun danger(id: String, title: String, places: List<String>, vararg tasks: String) = SignalDanger(id, title, places, tasks.toList())
    private fun signal(works: List<SignalWork>, dangers: List<SignalDanger> = emptyList(), state: String = "open") = StaffSignal("s", "emergency", "", "1", 1, "", "", "", state, "", "", "", "", "",
        confirmed = false, reports = 1, noDuty = false, unreached = false, handover = false, canAccept = false, canRelease = false, canConfirm = false, recipients = emptyList(), dangers = dangers, works = works)

    @Test fun oneDangerWithoutATitleWorkersFirst() {
        val crew = crews(signal(listOf(work("1", "assigned"), work("2", "new"), work("3", "in_progress")), listOf(danger("d", "газ", emptyList(), "1", "2", "3")))).single()
        assertEquals(null, crew.title); assertEquals(listOf("3", "1"), crew.busy.map { it.taskId }); assertEquals(listOf("2"), crew.free.map { it.taskId })
    }

    @Test fun forgottenDangerIsSeenSeparately() {
        val list = crews(signal(listOf(work("1", "in_progress"), work("2", "new", "Электрослужба")), listOf(danger("a", "газ", listOf("подвал"), "1"), danger("b", "искрит", emptyList(), "2"))))
        assertEquals(listOf("Газ, подвал", "Искрит"), list.map { it.title }); assertTrue(list[1].busy.isEmpty()); assertEquals("Электрослужба", list[1].freeServices)
    }

    @Test fun absentIsFirst() = assertEquals(listOf("2", "1"), crews(signal(listOf(work("1", "in_progress"), work("2", "assigned", away = true)))).single().busy.map { it.taskId })

    @Test fun neighboursAreLastAndDoNotAlarm() =
        assertEquals(listOf("a" to true, "rest" to false), crews(signal(listOf(work("1", "assigned"), work("2", "new")), listOf(danger("a", "газ", emptyList(), "1")))).map { it.key to it.main })

    @Test fun endedOrOlderCoreShowsNothing() {
        assertTrue(crews(signal(listOf(work("1", "assigned")), state = "ended")).isEmpty()); assertTrue(crews(signal(emptyList())).isEmpty())
    }

    @Test fun absentWorkerIsNotAtWork() {
        val now = Instant.parse("2030-01-02T09:00:00Z"); val zone = ZoneId.of("Asia/Yekaterinburg")
        assertEquals("в работе с 13:30", crewState(work("1", "in_progress", started = "2030-01-02T08:30:00Z"), now, zone))
        assertEquals("работа начата 13:30", crewState(work("1", "in_progress", away = true, started = "2030-01-02T08:30:00Z"), now, zone))
        assertEquals("работа не начата", crewState(work("1", "assigned"), now, zone))
    }

    /** «Кто делает» стоит над кнопками сигнала: пока строки меняются, нажатие не должно попасть в соседнюю кнопку. */
    @Test fun changedCrewMovesTheButtons() {
        val before = listOf(signal(listOf(work("1", "new"))))
        assertNotEquals(before.look(), listOf(signal(listOf(work("1", "assigned")))).look())
        assertNotEquals(listOf(signal(listOf(work("1", "assigned")))).look(), listOf(signal(listOf(work("1", "assigned", away = true)))).look())
        assertEquals(before.look(), listOf(signal(listOf(work("1", "new")))).look())
    }

    /** Адреса нет в реестре: блок «Загружаем…» исчезает и поднимает кнопки. */
    @Test fun houseBlockThatDisappearsMovesTheButtons() {
        val state = HouseNowState(); var loading: Any? = null
        val source = object : HouseNowSource {
            override fun house(taskNumber: Long): TaskHouse? { loading = state.look(); return null }
            override fun now(houseId: String): HouseNow = error("дома нет")
        }
        runBlocking { state.read(HousePlace(task = 41), source) {} }
        assertNotNull(loading); assertNotEquals(loading, state.look())
    }
}

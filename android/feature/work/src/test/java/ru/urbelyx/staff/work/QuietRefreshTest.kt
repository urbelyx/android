package ru.urbelyx.staff.work

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Test

/** Найдено на контрольной сборке 26.12: назначенная авария не появлялась у работника, пока он не нажмёт «Обновить». */
class QuietRefreshTest {
    private val shown = mutableListOf<String>()

    @Test fun secondRequestWaitsForTheFirst() = runBlocking<Unit> {
        val refresh = QuietRefresh()
        val answer = CompletableDeferred<String>()
        var requests = 0
        val first = async { refresh.run({ true }, { requests++; answer.await() }) { shown += it } }
        val second = async { refresh.run({ true }, { requests++; "второй" }) { shown += it } }
        repeat(5) { yield() }
        assertEquals("второй запрос ждёт", 1, requests)
        answer.complete("первый")
        first.await(); second.await()
        assertEquals(listOf("первый", "второй"), shown)
    }

    @Test fun openedCardIsNotTouched() = runBlocking<Unit> {
        val refresh = QuietRefresh()
        var requests = 0
        refresh.run({ false }, { requests++; "список" }) { shown += it }
        assertEquals("заявка открыта: ядро не спрашиваем", 0, requests)
        var cardOpen = false
        refresh.run({ !cardOpen }, { cardOpen = true; "список" }) { shown += it }
        assertEquals("заявку открыли, пока ждали ответ", emptyList<String>(), shown)
    }

    @Test fun lateAnswerDoesNotReplaceNewerList() = runBlocking<Unit> {
        val refresh = QuietRefresh()
        refresh.run({ true }, { refresh.outdated(); "старый" }) { shown += it }
        assertEquals(emptyList<String>(), shown)
        refresh.run({ true }, { "новый" }) { shown += it }
        assertEquals(listOf("новый"), shown)
    }

    @Test fun cancelledRequestDoesNotBlockTheNext() = runBlocking<Unit> {
        val refresh = QuietRefresh()
        val stuck = launch { refresh.run({ true }, { CompletableDeferred<String>().await() }) { shown += it } }
        yield()
        stuck.cancelAndJoin()
        refresh.run({ true }, { "после возврата" }) { shown += it }
        assertEquals(listOf("после возврата"), shown)
    }

    @Test fun pauseGrowsOnFailuresOnly() {
        val pace = RefreshPace(usual = 20, longest = 60, chance = { 0.0 })
        assertEquals(listOf(20L, 40L, 60L, 60L, 20L, 40L), listOf(true, false, false, false, true, false).map(pace::next))
    }

    /** Ядро пропало у всех сразу: вернуться к нему телефоны должны вразнобой, но обычный круг не меняется. */
    @Test fun phonesComeBackAtDifferentMoments() {
        val first = RefreshPace(usual = 20, longest = 60, chance = { 0.1 })
        val second = RefreshPace(usual = 20, longest = 60, chance = { 0.9 })
        assertEquals(listOf(20L, 42L, 63L, 63L), listOf(true, false, false, false).map(first::next))
        assertEquals(listOf(20L, 58L, 87L, 87L), listOf(true, false, false, false).map(second::next))
    }
}

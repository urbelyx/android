package ru.urbelyx.staff.work

import android.os.Looper
import androidx.compose.runtime.saveable.SaverScope
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.SavedNewTask
import ru.urbelyx.staff.network.WorkTypeChoice
import ru.urbelyx.staff.network.WorkerApiException
import java.io.IOException

/** Черновик новой заявки: не теряется, не создаёт вторую заявку и не достаётся чужому. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class NewTaskStateTest {
    private val leak = WorkTypeChoice("w", "Течь")
    private val options = NewTaskOptions(listOf(leak), listOf(HandoverService("s1", "ЖЭУ-1"), HandoverService("s2", "ЖЭУ-2")), everywhere = true)
    private val scope = object : SaverScope { override fun canBeSaved(value: Any) = true }
    private val calls = mutableListOf<Pair<String, String>>()

    // Состояние меняем без экрана. Если не дать Compose узнать об этом до конца теста, он теряет уведомление, и все следующие тесты экранов не дождутся покоя.
    @After fun letComposeSeeTheChanges() = shadowOf(Looper.getMainLooper()).idle()

    private fun filled(options: NewTaskOptions = this.options) = NewTaskState().apply {
        openFor("1")
        runBlocking { loadOptions { options } }
        edit { copy(address = "Учебная 1", text = "Капает", workType = leak) }
    }

    private fun NewTaskState.send(answer: () -> Long): Long? = runBlocking { send({ body, key -> calls += body to key; answer() }, {}) }

    @Test fun nothingIsSentUntilTheFormIsReady() {
        val state = NewTaskState().apply { openFor("1") }
        assertEquals(listOf("адрес", "что случилось", "вид работ"), checkNewTask(state.draft, options).missing)
        assertEquals("недописанный телефон; городской без кода и пустой годятся", listOf(true, false, false),
            listOf("15", "5-12-34", "").map { "телефон целиком" in checkNewTask(state.draft.copy(phone = it), options).missing })
        assertNull(state.send { 1 })
        assertTrue(calls.isEmpty())
        assertTrue(checkNewTask(filled().draft, options).ready)
    }

    @Test fun ownServicesAreAskedOnlyWhenThereAreSeveral() {
        val mine = options.copy(everywhere = false)
        val state = filled(mine)
        assertEquals(listOf("служба"), checkNewTask(state.draft, mine).missing)
        state.edit { copy(serviceId = "s2") }
        assertEquals(7L, state.send { 7 })
        assertTrue(calls.single().first.contains("\"serviceId\":\"s2\""))
        assertTrue(checkNewTask(state.draft, mine.copy(own = emptyList())).stop!!.contains("не прикреплены"))
        val foreign = NewTaskDraft(address = "д. 2", house = HouseChoice("h", "д. 2", "чужая"), text = "Капает", workType = leak)
        assertFalse(checkNewTask(foreign, mine).ready)
    }

    /** Связи нет: заявка целиком уходит в очередь телефона, форма чистая, а ядро по ключу не заведёт вторую. */
    @Test fun withoutConnectionTheTaskIsKeptOnThePhone() {
        val state = filled()
        val key = state.draft.key
        val kept = mutableListOf<Triple<SavedNewTask, String, String>>()
        fun send(offline: Boolean, answer: () -> Long) = runBlocking { state.send({ _, _ -> answer() }, {}, offline) { saved, op, address -> kept += Triple(saved, op, address) } }
        assertNull(send(offline = true) { error("без связи к ядру не ходим") })
        val (saved, op, address) = kept.single()
        assertEquals(listOf(key, "Учебная 1", "Капает"), listOf(op, address, saved.words))
        assertFalse(saved.sent)
        assertTrue(state.draft.isBlank && !state.busy && state.error == null)

        // Ответ потерян: запрос мог дойти, поэтому менять его уже нельзя.
        state.edit { copy(address = "Учебная 2", text = "Нет света", workType = leak) }
        assertNull(send(offline = false) { throw IOException("обрыв") })
        assertTrue(kept.last().first.sent)
        // Отказ по существу в очередь не идёт: человек должен исправить сейчас.
        state.edit { copy(address = "Учебная 3", text = "Нет света", workType = leak) }
        assertNull(send(offline = false) { throw WorkerApiException(400, "Нет такого вида работ") })
        assertEquals(2, kept.size)
        assertEquals("Нет такого вида работ", state.error)
    }

    /** Связь оборвалась посреди отправки: время обращения уже в теле, и у повтора оно то же. */
    @Test fun lostRequestAlreadyCarriesTheTimeOfTheCall() {
        val state = filled()
        val at = java.time.Instant.parse("2026-12-31T15:54:00Z")
        val sent = mutableListOf<String>()
        var kept: SavedNewTask? = null
        runBlocking { state.send({ body, _ -> sent += body; throw IOException("обрыв") }, {}, saidAt = { at }) { saved, _, _ -> kept = saved } }
        assertTrue(sent.single().contains(at.toString()))
        assertEquals(sent.single(), kept!!.request)
    }

    @Test fun refusedTaskReturnsToTheFormWithANewKey() {
        val state = filled()
        var saved: SavedNewTask? = null
        runBlocking { state.send({ _, _ -> 1 }, {}, offline = true) { kept, _, _ -> saved = kept } }
        val old = SavedNewTask.decode(saved!!.encode())
        assertTrue(state.canTakeBack("1"))
        state.takeBack("1", old.draft, "Дом закреплён за другим ЖЭУ")
        assertEquals(listOf("Учебная 1", "Капает", leak), listOf(state.draft.address, state.draft.text, state.draft.workType))
        assertNull(state.draft.sent)
        assertEquals("Дом закреплён за другим ЖЭУ", state.error)
        assertFalse("набранное не затираем", state.canTakeBack("1"))
    }

    @Test fun lostAnswerIsRepeatedWithTheSameKeyAndBody() {
        val state = filled()
        assertNull(state.send { throw IOException("обрыв") })
        assertEquals(NEW_TASK_UNKNOWN, state.error)
        state.edit { copy(text = "Другое") }
        assertEquals("Капает", state.draft.text)
        // Отказ во входе о прошлой отправке ничего не говорит, сбой сервера тоже: повторяем то же самое.
        assertNull(state.send { throw WorkerApiException(429, "Подождите минуту") })
        assertEquals("Подождите минуту", state.error)
        assertNull(state.send { throw WorkerApiException(502, "") })
        assertEquals(12L, state.send { 12 })
        assertEquals(1, calls.toSet().size)
        assertTrue(state.draft.isBlank)
        assertNotEquals(calls.first().second, state.draft.key)
    }

    @Test fun refusalLeavesTheFormEditable() {
        val state = filled()
        assertNull(state.send { throw WorkerApiException(409, "Дом другой организации", "foreign_house") })
        assertEquals("Дом другой организации", state.error)
        assertNull(state.draft.sent)
        state.edit { copy(address = "Учебная 2") }
        assertEquals("Учебная 2" to null, state.draft.address to state.error)
        assertFalse(state.busy)
    }

    @Test fun signedOutIsReportedAndTextStays() {
        val state = filled()
        var out = false
        runBlocking { state.send({ _, _ -> throw WorkerApiException(401, "Войдите заново") }, onSignedOut = { out = true }) }
        assertTrue(out)
        assertEquals("Капает", state.draft.text)
        assertNull(state.draft.sent)
    }

    @Test fun rotationKeepsTheDraftAndTheUnansweredRequest() {
        val state = filled().apply { edit { copy(house = HouseChoice("h", "ул. Учебная, 1", null), premise = "5", phone = "+79990000000") } }
        state.send { throw IOException() }
        val restored = NewTaskState.Saver.restore(with(NewTaskState.Saver) { scope.save(state) }!!)!!
        assertEquals(state.draft, restored.draft)
        assertTrue(restored.shownTo("1"))
        assertEquals(NEW_TASK_UNKNOWN, restored.error)
        assertEquals(3L, restored.send { 3 })
        assertEquals(1, calls.toSet().size)
        assertTrue(NewTaskState.Saver.restore("мусор")!!.draft.isBlank)
    }

    @Test fun closingKeepsTheTextButAnotherPersonStartsClean() {
        val state = filled()
        state.close()
        assertFalse(state.shownTo("1"))
        state.openFor("1")
        assertEquals("Капает", state.draft.text)
        state.openFor("2")
        assertTrue(state.draft.isBlank)
        assertFalse(state.shownTo("1") || state.shownTo(null))
    }

    @Test fun secondTapAndLateAnswerDoNothing() = filled().let { state -> runBlocking {
        val answer = CompletableDeferred<Long>()
        val first = async(start = CoroutineStart.UNDISPATCHED) { state.send({ _, _ -> answer.await() }, {}) }
        assertTrue(state.busy)
        assertNull(state.send({ _, _ -> error("второй отправки быть не должно") }, {}))
        // Пока ждали, человек вышел, вошёл другой: чужое ему не возвращается.
        state.clear(); state.openFor("2"); state.edit { copy(text = "Моё") }
        answer.completeExceptionally(IOException())
        assertNull(first.await())
        assertEquals("Моё" to null, state.draft.text to state.error)
    } }
}

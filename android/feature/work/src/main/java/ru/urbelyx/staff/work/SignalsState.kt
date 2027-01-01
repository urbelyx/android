package ru.urbelyx.staff.work

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.network.SignalAction
import ru.urbelyx.staff.network.SignalDigest
import ru.urbelyx.staff.network.SignalVerdict
import ru.urbelyx.staff.network.SignalsApi
import ru.urbelyx.staff.network.StaffSignal
import ru.urbelyx.staff.network.WorkerApiException

internal enum class SignalTab(val title: String) { MINE("Мне"), ALL("Все открытые"), ENDED("Завершённые"), DIGEST("Сводка") }

/** Сигналы с сервера: мои, по открытой заявке и раздел «Сигналы». Принять можно только при связи: ядро решает, не принял ли уже другой. */
internal class SignalsState(private val api: SignalsApi?) {
    var mine by mutableStateOf<List<StaffSignal>>(emptyList()); private set
    var ofTask by mutableStateOf<List<StaffSignal>>(emptyList()); private set
    /** По открытой заявке идёт авария. Сигналы обновляются сами, а сама заявка нет: её пометка может отстать. */
    val alarmOfTask: Boolean get() = ofTask.any { it.kind == "emergency" && it.state != "ended" }
    var tab by mutableStateOf<SignalTab?>(null); private set
    /** null — ещё не загрузилось. */
    var list by mutableStateOf<List<StaffSignal>?>(null); private set
    var digest by mutableStateOf<SignalDigest?>(null); private set
    /** Последняя загрузка не удалась: список мог измениться. */
    var stale by mutableStateOf(false); private set
    /** Ядро больше не признаёт этот вход: его закрыли, пока телефон был без связи или приложение открыто. */
    var signedOut = false; private set
    /** Последний запрос не дошёл до ядра: связи нет. Отказ или сбой самого ядра сюда не входит. */
    var unreachable = false; private set
    /** Список закрыт, а не устарел: телефон ждёт подтверждения или нужен новый пароль. Слова ядра, что делать. */
    var closed by mutableStateOf<String?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null); private set
    /** О какой опасности сообщение: на приёмке аварии стоят над списком, остальные сигналы под ним. */
    var aboutAlarm by mutableStateOf(false); private set
    /** Которым в своём списке был нажатый сигнал. */
    var pressedAt by mutableStateOf(0)
    private var noticeAt = 0L
    private var taskNumber: Long? = null
    /** Ключи нажатий, на которые ответ не пришёл: повтор уйдёт с тем же ключом и не выполнится дважды. */
    private val unanswered = mutableMapOf<String, String>()

    fun clear() { mine = emptyList(); unanswered.clear(); leaveTask(); close() }
    fun close() { tab = null; list = null; digest = null; stale = false; closed = null; forgetMessage() }
    fun forgetMessage() { error = null; notice = null }

    /** Без ответа сервера остаётся прежнее: из-за сбоя связи авария с экрана не пропадает. */
    suspend fun refresh(token: String) {
        if (notice != null && System.currentTimeMillis() - noticeAt > NOTICE_MS) notice = null
        signedOut = false; unreachable = false
        val loaded = quietly { it.mine(token) }
        stale = loaded == null
        if (signedOut) return
        loaded?.let { mine = SignalTexts.sorted(it) }
        taskNumber?.let { loadTask(token, it) }
        tab?.let { loadTab(token, it) }
    }

    suspend fun show(token: String, next: SignalTab) {
        if (tab != next) { list = if (next == SignalTab.MINE) mine else null; digest = null }
        tab = next
        forgetMessage()
        loadTab(token, next)
    }

    private suspend fun loadTab(token: String, wanted: SignalTab) {
        if (wanted == SignalTab.DIGEST) {
            val loaded = quietly { it.digest(token) }
            if (tab == wanted) { stale = loaded == null; loaded?.let { digest = it } }
            return
        }
        val loaded = quietly { source ->
            when (wanted) { SignalTab.ALL -> SignalTexts.sorted(source.all(token)); SignalTab.ENDED -> source.ended(token); else -> SignalTexts.sorted(source.mine(token)) }
        }
        if (tab == wanted) { stale = loaded == null; loaded?.let { list = it } }
    }

    suspend fun loadTask(token: String, number: Long) {
        if (taskNumber != number) { taskNumber = number; ofTask = emptyList(); forgetMessage() }
        val loaded = quietly { it.ofTask(token, number) } ?: return
        if (taskNumber == number) ofTask = SignalTexts.sorted(loaded)
    }

    fun leaveTask() { if (taskNumber != null) forgetMessage(); taskNumber = null; ofTask = emptyList() }

    suspend fun act(token: String, signal: StaffSignal, action: SignalAction, verdict: SignalVerdict, onSessionLost: (Exception) -> Unit) {
        val source = api ?: return
        if (busy) return
        val press = "${signal.id}:${action.path}:${signal.dangersVersion}:${verdict.dangers.joinToString(",")}:${verdict.basis}"
        val key = unanswered.getOrPut(press) { UUID.randomUUID().toString() }
        busy = true; forgetMessage(); aboutAlarm = SignalTexts.goingOn(signal)
        try {
            withContext(Dispatchers.IO) { source.act(token, signal.id, action, key, signal.dangersVersion, verdict) }
            unanswered.remove(press)
            notice = if (verdict.dangers.size < signal.dangers.size && (action == SignalAction.RESOLVE || action == SignalAction.DISMISS)) "Отмечено. Об остальных опасностях сигнал продолжается." else done(action); noticeAt = System.currentTimeMillis()
        } catch (failure: WorkerApiException) {
            unanswered.remove(press)
            if (failure.status == 401) { onSessionLost(failure); return }
            error = failure.message
        } catch (_: IOException) {
            error = "Сервер не ответил. Нажмите ещё раз, когда появится связь: дважды действие не выполнится."
        } finally { busy = false }
        refresh(token)
    }

    private companion object { const val NOTICE_MS = 10_000L }

    private fun done(action: SignalAction) = when (action) {
        SignalAction.ACCEPT -> "Сигнал принят. Он теперь за вами."
        SignalAction.RELEASE -> "Сигнал передан дальше."
        SignalAction.CONFIRM -> "Авария подтверждена."
        SignalAction.DISMISS -> "Пометка аварии снята."
        SignalAction.RESOLVE -> "Авария устранена. Работу можно принимать."
    }

    private suspend fun <T> quietly(load: (SignalsApi) -> T): T? = api?.let { source ->
        try { withContext(Dispatchers.IO) { load(source) }.also { closed = null } } catch (failure: CancellationException) { throw failure } catch (failure: Exception) {
            if (failure is WorkerApiException && failure.status == 401) signedOut = true
            if (failure is IOException) unreachable = true
            closed = signInClosedText(failure)
            null
        }
    }
}

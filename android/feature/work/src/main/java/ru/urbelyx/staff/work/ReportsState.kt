package ru.urbelyx.staff.work

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.network.TaskReport
import ru.urbelyx.staff.network.TaskReportsApi
import ru.urbelyx.staff.network.WorkerApiException

/** Отчёт на разборе или уже решён в пользу работника: новый по тому же назначению ядро не примет. */
internal val SETTLED_REPORTS = setOf("awaiting_review", "accepted", "recheck")

/** Отчёты с сервера: что ждёт, отчёты открытой заявки и открытый отчёт. Решения — только при связи: они опираются на свежие данные. */
internal class ReportsState(private val api: TaskReportsApi?) {
    var waiting by mutableStateOf<List<TaskReport>>(emptyList()); private set
    var ofTask by mutableStateOf<List<TaskReport>>(emptyList()); private set
    var open by mutableStateOf<TaskReport?>(null); private set
    var busy by mutableStateOf(false); private set
    var error by mutableStateOf<String?>(null); private set
    var notice by mutableStateOf<String?>(null); private set
    private var taskNumber: Long? = null
    /** Последний отчёт по заявке, дошедший с этого телефона. Заявку могли забрать: её отчётов ядро уже не отдаст, а свой отдаст всегда. */
    var sentReport: (Long) -> String? = { null }

    fun clear() { waiting = emptyList(); ofTask = emptyList(); taskNumber = null; close() }
    fun close() { open = null; error = null; notice = null }
    fun show(report: TaskReport) { open = report; error = null; notice = null }

    /** Дополнение к списку заявок: не загрузилось — остаётся прежнее, сам список не ломается. */
    suspend fun refresh(token: String, staff: Boolean) {
        val source = api ?: return
        quietly { if (staff) source.waiting(token) else source.mine(token) }?.let { waiting = it }
        taskNumber?.let { loadTask(token, it) }
    }

    suspend fun loadTask(token: String, number: Long) {
        if (taskNumber != number) { taskNumber = number; ofTask = emptyList() }
        val loaded = quietly { api?.ofTask(token, number)?.ifEmpty { own(api, token, number) } } ?: return
        if (taskNumber == number) ofTask = loaded.filter { it.state !in setOf("submitted", "replaced") }
    }

    private fun own(source: TaskReportsApi, token: String, number: Long): List<TaskReport> =
        sentReport(number)?.let { listOf(source.get(token, it)) } ?: waiting.filter { it.taskNumber == number }

    fun leaveTask() { taskNumber = null; ofTask = emptyList() }

    /** Лента событий и право решать приходят только с одним отчётом, поэтому открытый перечитываем. */
    suspend fun load(token: String, id: String, onSessionLost: (Exception) -> Unit) = run(onSessionLost, null) { it.get(token, id) }

    suspend fun act(token: String, done: String, staff: Boolean, onSessionLost: (Exception) -> Unit, call: (TaskReportsApi) -> TaskReport) {
        run(onSessionLost, done, onConflict = { open?.let { report -> quietly { api?.get(token, report.id) }?.let { open = it } } }, call = call)
        refresh(token, staff)
    }

    fun photo(token: String, photoId: String, small: Boolean): ByteArray = api!!.photo(token, open!!.id, photoId, small)

    /** Фото прежней версии отчёта, которую работник сейчас исправляет: они уже на сервере, снимать заново не нужно. */
    fun photosToKeep(number: Long, userId: String): List<String> =
        (waiting + ofTask).firstOrNull { it.taskNumber == number && it.authorId == userId && it.state != "awaiting_review" }?.photoIds.orEmpty()

    private suspend fun run(onSessionLost: (Exception) -> Unit, done: String?, onConflict: suspend () -> Unit = {}, call: (TaskReportsApi) -> TaskReport) {
        val source = api ?: return
        busy = true; error = null; notice = null
        try {
            open = withContext(Dispatchers.IO) { call(source) }
            notice = done
        } catch (failure: WorkerApiException) {
            if (failure.status == 401) { close(); onSessionLost(failure) } else {
                // Отчёт или заявку успели изменить: показываем свежее, прежнее решение молча не повторяем.
                if (failure.status == 409) onConflict()
                error = failure.message
            }
        } catch (_: IOException) {
            error = "Нет связи с сервером. Попробуйте ещё раз, когда связь появится."
        } finally { busy = false }
    }

    private suspend fun <T> quietly(load: () -> T): T? = try {
        withContext(Dispatchers.IO) { load() }
    } catch (failure: CancellationException) { throw failure } catch (_: Exception) { null }
}

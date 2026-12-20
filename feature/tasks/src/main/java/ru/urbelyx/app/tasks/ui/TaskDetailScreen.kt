package ru.urbelyx.app.tasks.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import ru.urbelyx.app.design.ui.EmptyState
import ru.urbelyx.app.design.ui.InfoField
import ru.urbelyx.app.design.ui.Panel
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.StatusPill
import ru.urbelyx.app.design.ui.Tone
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskEvent
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.tasks.Format
import ru.urbelyx.app.tasks.SignedIn
import ru.urbelyx.app.tasks.TaskAction
import ru.urbelyx.app.tasks.TaskActions

/** Карточка задачи: всё, что отдаёт ядро, и кнопки действий по правам. После действия — ответ ядра как есть. */
@Composable
fun TaskDetailScreen(session: SignedIn, taskId: String, onChanged: () -> Unit, onSignedOut: () -> Unit) {
    var task by remember { mutableStateOf<Task?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var sheet by remember { mutableStateOf<TaskAction?>(null) }
    var history by remember { mutableStateOf<List<TaskEvent>?>(null) }
    val scope = rememberCoroutineScope()
    fun reload() = scope.launch {
        runCatching { session.task(taskId) }.onSuccess { task = it }
        history = runCatching { session.history(taskId) }.getOrNull() ?: history
    }
    fun run(block: suspend () -> Task) {
        busy = true; error = null
        scope.launch {
            runCatching { block() }
                .onSuccess { task = it; sheet = null; onChanged(); reload() }
                .onFailure { e ->
                    when {
                        e is ApiError && e.signedOut -> onSignedOut()
                        // Кто-то успел изменить задачу: показываем свежую, решать человеку заново.
                        e is ApiError && e.staleVersion -> { sheet = null; error = "Заявку уже изменили. Ниже — как она выглядит сейчас."; reload(); onChanged() }
                        // Лист закрываем, иначе сообщение (например, «нет связи») окажется под ним.
                        else -> { sheet = null; error = e.message }
                    }
                }
            busy = false
        }
    }
    LaunchedEffect(taskId) {
        runCatching { session.task(taskId) }.onSuccess { task = it }
            .onFailure { e -> if (e is ApiError && e.signedOut) onSignedOut() else error = e.message }
        history = runCatching { session.history(taskId) }.getOrNull()
    }
    val current = task
    if (current == null) {
        Box(Modifier.fillMaxSize().padding(32.dp)) {
            if (error != null) EmptyState("Не удалось открыть заявку", error) else CircularProgressIndicator(color = staffPalette.accent)
        }
        return
    }
    val actions = TaskActions.of(session.me, current)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (error != null) ErrorText(error!!)
            TaskFacts(current)
            PhotosPanel(session, current, onChanged = { onChanged(); reload() }, onSignedOut = onSignedOut)
            history?.takeIf { it.isNotEmpty() }?.let { HistoryPanel(it) }
        }
        ActionButtons(actions, busy) { action ->
            when (action) {
                TaskAction.TAKE -> run { session.take(current) }
                TaskAction.START -> run { session.start(current) }
                TaskAction.CONFIRM -> run { session.confirm(current) }
                else -> sheet = action
            }
        }
    }
    val close = { sheet = null }
    when (sheet) {
        TaskAction.COMPLETE -> TextSheet("Что сделано", "Коротко: что сделали", "Выполнено", required = false, busy = busy,
            onDismiss = close) { note -> run { session.complete(current, note) } }
        TaskAction.RETURN -> TextSheet("Вернуть на доработку", "Что не так", "Вернуть исполнителю", required = true, busy = busy,
            onDismiss = close) { reason -> run { session.giveBack(current, reason) } }
        TaskAction.CANCEL -> TextSheet("Отменить заявку", "Причина: повтор, ошибка и т. п.", "Отменить заявку", required = true, busy = busy,
            onDismiss = close) { reason -> run { session.cancel(current, reason) } }
        TaskAction.ASSIGN -> AssignSheet(session, current, busy, onDismiss = close) { personId -> run { session.assign(current, personId) } }
        TaskAction.CLASSIFY -> ClassifySheet(session, busy, onDismiss = close) { workTypeId -> run { session.classify(current, workTypeId) } }
        TaskAction.RESOLVE -> ResolveSheet(busy, onDismiss = close) { kind, note -> run { session.resolve(current, kind, note) } }
        TaskAction.TRANSFER -> TransferSheet(session, current, busy, onDismiss = close) { serviceId, reason -> run { session.transfer(current, serviceId, reason) } }
        else -> Unit
    }
}

@Composable
private fun TaskFacts(task: Task) {
    val p = staffPalette
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusPill(task.status.title, Format.tone(task.status))
        if (Format.overdue(task)) StatusPill("Просрочена", Tone.OVERDUE)
        if (task.emergencyGroup != null) StatusPill("Возможная авария", Tone.OVERDUE)
    }
    Panel {
        InfoField("Заявка №${task.number}", task.title)
        InfoField("Адрес", task.address.line())
        task.description?.let { InfoField("Подробности", it) }
        InfoField("Служба (участок)", task.serviceName ?: "—")
        InfoField("Вид работ", task.workTypeTitle ?: "Не указан", if (task.workTypeTitle == null) p.warning else null)
        Format.hint(task)?.let { InfoField("Уточнение", it) }
        InfoField("Исполнитель", task.assigneeName ?: "Не назначен")
        InfoField("Срок", Format.time(task.dueAt), if (Format.overdue(task)) p.danger else null)
    }
    val clarify = Format.needsClarifying(task)
    if (clarify != null || task.escalationLevel > 0) Panel {
        clarify?.let { InfoField("Нужно уточнить", it.removePrefix("Нужно уточнить: "), p.warning) }
        Format.escalation(task.escalationLevel)?.let { InfoField("Передана выше", it, p.danger) }
    }
    Panel {
        InfoField("Откуда", Format.source(task.sourceKind))
        InfoField("Поступила", Format.time(task.receivedAt))
        task.startedAt?.let { InfoField("Взята в работу", Format.time(it)) }
        Format.externalState(task.externalState)?.let { InfoField("В учётной системе", it) }
        Format.resolution(task.resolution)?.let { InfoField("Закрыта без выезда", it) }
        task.resultNote?.let { InfoField("Что сделано", it) }
        task.returnReason?.let { InfoField("Возвращена на доработку", it, p.warning) }
        task.transferReason?.let { InfoField("Почему передана", it) }
        task.cancelReason?.let { InfoField("Причина отмены", it) }
    }
    task.applicantPhone?.let { phone -> CallButton(phone) }
}

@Composable
private fun CallButton(phone: String) {
    val context = LocalContext.current
    SecondaryButton("Позвонить заявителю", onClick = {
        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' })))
    }, modifier = Modifier.testTag("call_applicant"))
}

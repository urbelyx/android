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
    val scope = rememberCoroutineScope()
    fun run(block: suspend () -> Task) {
        busy = true; error = null
        scope.launch {
            runCatching { block() }
                .onSuccess { task = it; sheet = null; onChanged() }
                .onFailure { e -> if (e is ApiError && e.signedOut) onSignedOut() else error = e.message }
            busy = false
        }
    }
    LaunchedEffect(taskId) { run { session.task(taskId) } }
    val current = task
    if (current == null) {
        Box(Modifier.fillMaxSize().padding(32.dp)) {
            if (error != null) EmptyState("Не удалось открыть задачу", error) else CircularProgressIndicator(color = staffPalette.accent)
        }
        return
    }
    val actions = TaskActions.of(session.me, current)
    Column(Modifier.fillMaxSize()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            TaskFacts(current, session)
            if (error != null) ErrorText(error!!)
        }
        ActionButtons(actions, busy) { action ->
            when (action) {
                TaskAction.START -> run { session.start(current.id) }
                TaskAction.CONFIRM -> run { session.confirm(current.id) }
                else -> sheet = action
            }
        }
    }
    when (sheet) {
        TaskAction.COMPLETE -> TextSheet("Что сделано", "Коротко: что сделали", "Выполнено", required = false, busy = busy,
            onDismiss = { sheet = null }) { note -> run { session.complete(current.id, note) } }
        TaskAction.CANCEL -> TextSheet("Отменить задачу", "Причина отмены", "Отменить задачу", required = true, busy = busy,
            onDismiss = { sheet = null }) { reason -> run { session.cancel(current.id, reason) } }
        TaskAction.ASSIGN -> AssignSheet(session, current, busy, onDismiss = { sheet = null }) { personId -> run { session.assign(current.id, personId) } }
        TaskAction.CLASSIFY -> ClassifySheet(session, busy, onDismiss = { sheet = null }) { workTypeId -> run { session.classify(current.id, workTypeId) } }
        else -> Unit
    }
}

@Composable
private fun TaskFacts(task: Task, session: SignedIn) {
    val p = staffPalette
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusPill(task.status.title, Format.tone(task.status))
        if (Format.overdue(task)) StatusPill("Просрочена", Tone.OVERDUE)
        if (task.emergencyGroup != null) StatusPill("Возможная авария", Tone.OVERDUE)
    }
    Panel {
        InfoField("Задача", task.title)
        InfoField("Адрес", task.address.line())
        task.description?.let { InfoField("Подробности", it) }
        InfoField("Вид работ", session.workTypeTitle(task.workTypeId))
        InfoField("Служба", session.serviceTitle(task.serviceId))
        InfoField("Исполнитель", session.personName(task.assigneeId) ?: "Не назначен")
        InfoField("Срок", Format.time(task.dueAt), if (Format.overdue(task)) p.danger else null)
    }
    if (task.needsAttention || task.escalationLevel > 0) Panel {
        if (task.needsAttention) InfoField("Внимание", Format.attention(task.attentionReason), p.warning)
        Format.escalation(task.escalationLevel)?.let { InfoField("Подъём", it, p.danger) }
    }
    Panel {
        InfoField("Откуда", Format.source(task.sourceKind))
        InfoField("Поступила", Format.time(task.receivedAt))
        task.startedAt?.let { InfoField("Взята в работу", Format.time(it)) }
        Format.externalState(task.externalState)?.let { InfoField("В учётной системе", it) }
        task.resultNote?.let { InfoField("Что сделано", it) }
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

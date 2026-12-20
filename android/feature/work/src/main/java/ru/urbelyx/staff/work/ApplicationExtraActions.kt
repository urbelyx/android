package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ForemanApplication

const val EXCEPTION_CLOSE_CAPABILITY = "application.exception_close"
const val RESIDENT_REPLY_CAPABILITY = "application.resident_reply"
private val EXCEPTION_CLOSABLE = setOf("new", "in_progress", "needs_clarification")
internal const val EXCEPTION_REASON_MIN = 20
internal const val EXCEPTION_REASON_MAX = 1000
internal const val RESIDENT_REPLY_MAX = 3500

/** Какие из двух действий видны: по правам с сервера и состоянию заявки. Сервер всё равно проверяет каждое действие. */
internal fun extraActionsFor(application: ForemanApplication, capabilities: Set<String>): Pair<Boolean, Boolean> =
    (EXCEPTION_CLOSE_CAPABILITY in capabilities && application.status in EXCEPTION_CLOSABLE) to
        (RESIDENT_REPLY_CAPABILITY in capabilities && application.residentReachable)

/**
 * «Закрыть без отчёта» и «Ответить жителю» в карточке заявки. Обе кнопки — с окном подтверждения:
 * закрытие требует причину (от 20 символов), ответ уходит жителю в его чат.
 */
@Composable
fun ApplicationExtraActions(
    application: ForemanApplication, capabilities: Set<String>, busy: Boolean,
    onExceptionClose: (reason: String) -> Unit, onResidentReply: (text: String) -> Unit,
) {
    val (canClose, canReply) = extraActionsFor(application, capabilities)
    if (!canClose && !canReply) return
    val p = staffPalette
    var closing by rememberSaveable(application.id) { mutableStateOf(false) }
    var replying by rememberSaveable(application.id) { mutableStateOf(false) }
    var reason by rememberSaveable(application.id) { mutableStateOf("") }
    var reply by rememberSaveable(application.id) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canReply) SecondaryButton("Ответить жителю", onClick = { replying = true }, enabled = !busy, icon = Icons.AutoMirrored.Outlined.Reply,
            modifier = Modifier.testTag("card_resident_reply"), height = 52.dp)
        if (canClose) SecondaryButton("Закрыть без отчёта", onClick = { closing = true }, enabled = !busy, icon = Icons.Outlined.Lock,
            modifier = Modifier.testTag("card_exception_close"), height = 52.dp)
    }
    if (closing) AlertDialog(
        onDismissRequest = { closing = false },
        title = { Text("Закрыть без отчёта?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Только если отчёт исполнителя получить невозможно. Причина попадёт в историю, жителю придёт уведомление о закрытии.", color = p.muted, fontSize = 14.sp)
                StaffTextField(reason, { reason = it.take(EXCEPTION_REASON_MAX) }, "Причина", singleLine = false, minLines = 3, modifier = Modifier.testTag("exception_reason"))
                val left = EXCEPTION_REASON_MIN - reason.trim().length
                if (left > 0) Text("Ещё хотя бы $left симв.", color = p.muted, fontSize = 12.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = { closing = false; onExceptionClose(reason.trim()); reason = "" }, enabled = !busy && reason.trim().length >= EXCEPTION_REASON_MIN,
                modifier = Modifier.testTag("exception_confirm")) { Text("Закрыть заявку", color = p.danger, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = { closing = false }) { Text("Отмена") } },
    )
    if (replying) AlertDialog(
        onDismissRequest = { replying = false },
        title = { Text("Ответ жителю") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Сообщение уйдёт жителю в чат, из которого пришла заявка.", color = p.muted, fontSize = 14.sp)
                StaffTextField(reply, { reply = it.take(RESIDENT_REPLY_MAX) }, "Текст ответа", singleLine = false, minLines = 3, modifier = Modifier.testTag("resident_reply_text"))
            }
        },
        confirmButton = {
            TextButton(onClick = { replying = false; onResidentReply(reply.trim()); reply = "" }, enabled = !busy && reply.isNotBlank(),
                modifier = Modifier.testTag("resident_reply_send")) { Text("Отправить", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = { replying = false }) { Text("Отмена") } },
    )
}

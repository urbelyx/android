package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.ResolveKind

const val EXCEPTION_CLOSE_CAPABILITY = "application.exception_close"
const val RESIDENT_REPLY_CAPABILITY = "application.resident_reply"
/** Работа ещё не начата. Начатую ядро без выезда не закроет: по ней нужен отчёт. */
private val NOT_STARTED = setOf("new", "needs_clarification")
internal const val RESOLVE_NOTE_MAX = 2000
internal const val RESIDENT_REPLY_MAX = 3500

/** Какие из двух действий видны: по правам с сервера и состоянию заявки. Сервер всё равно проверяет каждое действие. */
internal fun extraActionsFor(application: ForemanApplication, capabilities: Set<String>): Pair<Boolean, Boolean> =
    (EXCEPTION_CLOSE_CAPABILITY in capabilities && application.status in NOT_STARTED) to
        (RESIDENT_REPLY_CAPABILITY in capabilities && application.residentReachable)

/**
 * «Без выезда» и «Ответить жителю» в карточке заявки. Обе кнопки — с окном: в первом выбирают, чем закончилось,
 * и пишут, что ответили жителю; во втором ответ уходит жителю в его чат.
 */
@Composable
fun ApplicationExtraActions(
    application: ForemanApplication, capabilities: Set<String>, busy: Boolean,
    onWithoutVisit: (ResolveKind, note: String) -> Unit, onResidentReply: (text: String) -> Unit,
) {
    val (canClose, canReply) = extraActionsFor(application, capabilities)
    if (!canClose && !canReply) return
    val p = staffPalette
    var closing by rememberSaveable(application.id) { mutableStateOf(false) }
    var replying by rememberSaveable(application.id) { mutableStateOf(false) }
    var kind by rememberSaveable(application.id) { mutableStateOf(ResolveKind.CONSULTATION) }
    var note by rememberSaveable(application.id) { mutableStateOf("") }
    var reply by rememberSaveable(application.id) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (canReply) SecondaryButton("Ответить жителю", onClick = { replying = true }, enabled = !busy, icon = Icons.AutoMirrored.Outlined.Reply,
            modifier = Modifier.testTag("card_resident_reply"), height = 52.dp)
        if (canClose) SecondaryButton("Без выезда", onClick = { closing = true }, enabled = !busy, icon = Icons.Outlined.Lock,
            modifier = Modifier.testTag("card_without_visit"), height = 52.dp)
    }
    if (closing) AlertDialog(
        onDismissRequest = { closing = false },
        title = { Text("Закрыть без выезда") },
        text = { WithoutVisitForm(kind, { kind = it }, note) { note = it.take(RESOLVE_NOTE_MAX) } },
        // Текст остаётся в поле: если ядро откажет, его не придётся писать заново.
        confirmButton = {
            TextButton(onClick = { closing = false; onWithoutVisit(kind, note.trim()) }, enabled = !busy && note.isNotBlank(),
                modifier = Modifier.testTag("resolve_confirm")) { Text("Закрыть заявку", color = p.danger, fontWeight = FontWeight.SemiBold) }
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

/** Чем закончилось обращение и что ответили жителю: тот же выбор, что в панели. При крупном шрифте листается. */
@Composable
internal fun WithoutVisitForm(kind: ResolveKind, onKind: (ResolveKind) -> Unit, note: String, onNote: (String) -> Unit) {
    val p = staffPalette
    Column(Modifier.verticalScroll(rememberScrollState())) {
        Column(Modifier.selectableGroup()) {
            ResolveKind.entries.forEach { option ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = option == kind, role = Role.RadioButton) { onKind(option) }.testTag("resolve_${option.code}"),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = option == kind, onClick = null)
                    Text(option.label, Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), color = p.ink, fontSize = 16.sp, lineHeight = 21.sp)
                }
            }
        }
        StaffTextField(note, onNote, "Что ответили жителю", singleLine = false, minLines = 3, modifier = Modifier.padding(top = 8.dp).testTag("resolve_note"))
        Text("Если работу делает другая служба, не закрывайте заявку: её надо передать.", Modifier.padding(top = 8.dp), color = p.muted, fontSize = 14.sp, lineHeight = 19.sp)
    }
}

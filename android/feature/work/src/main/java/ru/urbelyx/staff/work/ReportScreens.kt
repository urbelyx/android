package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.design.ui.ActionBar
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.StatusPill
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.TaskReport

/** Отчёты над списком заявок или в карточке. Нет отчётов — нет и блока: обычный вид списка не меняется. */
@Composable
internal fun ReportList(title: String, reports: List<TaskReport>, userId: String, modifier: Modifier = Modifier, onOpen: (TaskReport) -> Unit) {
    if (reports.isEmpty()) return
    Column(modifier.fillMaxWidth().testTag("report_list"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        reports.forEach { ReportRow(it, own = it.authorId == userId) { onOpen(it) } }
    }
}

@Composable
private fun ReportRow(report: TaskReport, own: Boolean, onClick: () -> Unit) {
    val p = staffPalette
    val (label, tone) = ReportTexts.state(report, own)
    val shape = RoundedCornerShape(16.dp)
    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.line, shape).clickable(onClickLabel = "Открыть отчёт", onClick = onClick)
        .padding(horizontal = 16.dp, vertical = 12.dp).testTag("report_row_${report.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        // Крупный шрифт: рядом с меткой номеру не хватает ширины, метка встаёт под ним.
        val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Отчёт по №${report.taskNumber}", Modifier.weight(1f), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = if (large) 2 else 1, overflow = TextOverflow.Ellipsis)
            if (!large) { Spacer(Modifier.width(8.dp)); StatusPill(label, tone) }
        }
        if (large) StatusPill(label, tone)
        if (!own && report.authorName.isNotBlank()) Text(report.authorName, color = p.muted, fontSize = 14.sp)
        Text(ReportTexts.line(report, own), color = p.ink, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
    }
}

/** Что решил человек на экране отчёта. */
internal sealed interface ReportAction {
    data object SameWork : ReportAction
    data class OtherWork(val text: String) : ReportAction
    data object Correct : ReportAction
    data object TakeOver : ReportAction
    data class Opinion(val text: String) : ReportAction
    data class Accept(val currentWork: String?) : ReportAction
    data class Reject(val reason: String) : ReportAction
}

private enum class ReportDialog { OTHER_WORK, OPINION, REJECT, ACCEPT }

/** Отчёт целиком: что изменилось, что сделано, в каком порядке всё было и что можно решить. Кнопки — по `allowed` ядра. */
@Composable
internal fun ReportScreen(
    report: TaskReport, userId: String, busy: Boolean, error: String?, notice: String?,
    loadPhoto: suspend (photoId: String, small: Boolean) -> ByteArray, onAction: (ReportAction) -> Unit,
) {
    var dialog by rememberSaveable(report.id) { mutableStateOf<ReportDialog?>(null) }
    val own = report.authorId == userId
    val can = { action: String -> action in report.allowed }
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).testTag("report_screen"), contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            item { ReportTop(report, own) }
            if (error != null) item { ErrorMessage(error) }
            if (notice != null) item { SuccessMessage(notice) }
            if (report.changes.isNotEmpty()) item { ReportChanges(report) }
            item { ReportBody(report, loadPhoto) }
            item { ReportTimeline(report) }
            if (can("take_over")) item { SecondaryButton("Забрать на разбор", onClick = { onAction(ReportAction.TakeOver) }, enabled = !busy, height = 48.dp, modifier = Modifier.testTag("report_take_over")) }
            if (can("opinion")) item { SecondaryButton(if (report.opinion.isBlank()) "Написать заключение" else "Изменить заключение", onClick = { dialog = ReportDialog.OPINION }, enabled = !busy, height = 48.dp, modifier = Modifier.testTag("report_opinion")) }
        }
        when {
            can("confirm") -> ActionBar("Сделал эту работу", "Сделал другое", primaryEnabled = !busy, primaryTag = "report_same_work", onPrimary = { onAction(ReportAction.SameWork) },
                secondaryEnabled = !busy, secondaryTag = "report_other_work", onSecondary = { dialog = ReportDialog.OTHER_WORK })
            can("correct") -> ActionBar("Исправить отчёт", primaryEnabled = !busy, primaryTag = "report_correct", onPrimary = { onAction(ReportAction.Correct) })
            can("accept") -> ActionBar("Принять отчёт", "Не принимать", primaryEnabled = !busy, primaryTag = "report_accept", onPrimary = { dialog = ReportDialog.ACCEPT },
                secondaryEnabled = !busy, secondaryTag = "report_reject", onSecondary = { dialog = ReportDialog.REJECT })
            can("reject") -> ActionBar("Не принимать", primaryEnabled = !busy, primaryTag = "report_reject", onPrimary = { dialog = ReportDialog.REJECT })
        }
    }
    val act = { action: ReportAction -> dialog = null; onAction(action) }
    when (dialog) {
        ReportDialog.OTHER_WORK -> TextDialog("Что вы сделали?", "Отчёт уйдёт на разбор начальнику. Заявка останется открытой.", "Отправить", 2000, { dialog = null }) { act(ReportAction.OtherWork(it)) }
        ReportDialog.OPINION -> TextDialog("Заключение", "Его увидит начальник, когда будет решать. Заявку заключение не закрывает.", "Сохранить", 1000, { dialog = null }) { act(ReportAction.Opinion(it)) }
        ReportDialog.REJECT -> TextDialog("Почему отчёт не принят?", ReportTexts.rejectHint(report), "Не принимать", 500, { dialog = null }) { act(ReportAction.Reject(it)) }
        ReportDialog.ACCEPT -> AcceptDialog(report, { dialog = null }) { act(ReportAction.Accept(it)) }
        null -> Unit
    }
}

@Composable
private fun ReportTop(report: TaskReport, own: Boolean) {
    val p = staffPalette
    val (label, tone) = ReportTexts.state(report, own)
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(label, tone, Modifier.testTag("report_state"))
            if (report.revision > 1) { Spacer(Modifier.width(10.dp)); Text("Версия ${report.revision}", color = p.muted, fontSize = 13.sp) }
        }
        if (!own) Text(listOf(report.authorName, report.serviceName).filter { it.isNotBlank() }.joinToString(" · "), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (report.waiting && report.holdReason.isNotBlank()) StaffMessage(ReportTexts.hold(report.holdReason), StatusTone.WARNING)
        val received = ReportTexts.received(report)
        if (received.isNotBlank()) StaffMessage(received, if (report.photoIds.size < report.photosExpected) StatusTone.WARNING else StatusTone.INFO)
        else if (report.state == "uploading" && report.authorOffAt.isBlank()) StaffMessage("Пришло фото: ${report.photoIds.size} из ${report.photosExpected}. Принять отчёт можно, когда придут все.", StatusTone.INFO)
        if (report.state == "rejected") StaffMessage("Не принят. ${report.decisionNote}", StatusTone.WARNING)
        if (report.state == "recheck") StaffMessage(listOf("Назначена повторная проверка", report.decisionNote).filter { it.isNotBlank() }.joinToString(". "), StatusTone.INFO)
        if (report.state == "accepted") StaffMessage(listOf("Отчёт принят", report.decidedByName).filter { it.isNotBlank() }.joinToString(" · "), StatusTone.SUCCESS)
    }
}

@Composable
private fun ReportChanges(report: TaskReport) {
    val p = staffPalette
    Panel {
        Text("Что изменилось в заявке", Modifier.padding(top = 4.dp), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        report.changes.forEach { change ->
            Column(Modifier.fillMaxWidth().padding(vertical = 8.dp).testTag("report_change_${change.field}")) {
                Text(ReportTexts.field(change.field), color = p.muted, fontSize = 13.sp)
                Text("Было: ${change.from.ifBlank { "не указано" }}", color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
                Text("Стало: ${change.to.ifBlank { "не указано" }}", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun ReportBody(report: TaskReport, loadPhoto: suspend (String, Boolean) -> ByteArray) {
    Panel {
        InfoField("Что сделано", report.text.ifBlank { "Не указано" })
        if (report.otherWork.isNotBlank()) InfoField("Сделал другое", report.otherWork)
        if (report.photoIds.isNotEmpty()) { PhotoStrip(report.photoIds, "Фото из отчёта", loadPhoto); Spacer(Modifier.height(8.dp)) }
        if (report.opinion.isNotBlank()) InfoField(listOf("Заключение", report.opinionByName).filter { it.isNotBlank() }.joinToString(" · "), report.opinion)
    }
}

@Composable
private fun ReportTimeline(report: TaskReport) {
    val p = staffPalette
    val context = LocalContext.current
    Panel {
        Text("Порядок событий", Modifier.padding(top = 4.dp), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        report.timeline.forEach { event ->
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                Text(ReportTexts.event(event.event), color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
                Text(StaffLanguage.dateTime(context, event.at) + if (event.byPhone) " · по часам телефона" else "", color = p.muted, fontSize = 13.sp)
            }
        }
        // Часы телефона могут отставать: тогда порядок событий обманывает, и начальник должен это видеть.
        if (kotlin.math.abs(report.clockSkewSeconds) >= 300) Text("Часы телефона расходятся с сервером на ${kotlin.math.abs(report.clockSkewSeconds) / 60} мин.",
            Modifier.padding(vertical = 6.dp), color = p.warning, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

/** Причина или пояснение: ядро принимает не короче трёх знаков, пробелы не в счёт. */
internal fun isExplained(text: String): Boolean = text.trim().length >= 3

@Composable
private fun TextDialog(title: String, hint: String, confirm: String, max: Int, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    val p = staffPalette
    var text by rememberSaveable { mutableStateOf("") }
    AlertDialog(onDismissRequest = onDismiss, containerColor = p.surface, shape = RoundedCornerShape(24.dp),
        title = { Text(title, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(hint, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                StaffTextField(text, { text = it.take(max) }, label = "Не меньше 3 символов", singleLine = false, minLines = 2, modifier = Modifier.testTag("report_dialog_text"))
            }
        },
        confirmButton = { TextButton(onClick = { onConfirm(text.trim()) }, enabled = isExplained(text), modifier = Modifier.testTag("report_dialog_confirm")) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = p.ink) } })
}

@Composable
private fun AcceptDialog(report: TaskReport, onDismiss: () -> Unit, onAccept: (String?) -> Unit) {
    val p = staffPalette
    val choice = ReportTexts.needsCurrentWorkChoice(report)
    AlertDialog(onDismissRequest = onDismiss, containerColor = p.surface, shape = RoundedCornerShape(24.dp),
        title = { Text("Принять отчёт?", color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(ReportTexts.acceptEffect(report), color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
                if (choice) {
                    SecondaryButton("Закрыть заявку этим отчётом", onClick = { onAccept("close") }, height = 48.dp, modifier = Modifier.testTag("report_accept_close"))
                    SecondaryButton("Принять, работа продолжается", onClick = { onAccept("continue") }, height = 48.dp, modifier = Modifier.testTag("report_accept_continue"))
                }
            }
        },
        confirmButton = { if (!choice) TextButton(onClick = { onAccept(null) }, modifier = Modifier.testTag("report_accept_confirm")) { Text("Принять") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = p.ink) } })
}

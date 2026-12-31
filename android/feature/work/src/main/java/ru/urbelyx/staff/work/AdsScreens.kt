package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.staffPalette
import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffInfoBlock
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffCompletionReport
import ru.urbelyx.staff.network.StaffHistoryEvent
import ru.urbelyx.staff.network.StaffAssignee
import ru.urbelyx.staff.offline.PendingCompletionReviewEntity

private fun reportStateLabel(context: android.content.Context, state: String) = StaffLanguage.reportState(context, state)
private fun formatStaffDate(value: String?, context: android.content.Context) = StaffLanguage.dateTime(context, value)

@Composable
fun AdsReviewScreen(
    application: ForemanApplication, reports: List<StaffCompletionReport>, history: List<StaffHistoryEvent>, photos: Map<Long, ByteArray>,
    pending: PendingCompletionReviewEntity?, canReview: Boolean, loading: Boolean, error: String?, notice: String?,
    onOpenPhoto: (Long) -> Unit, onAccept: (StaffCompletionReport) -> Unit, onReturn: (StaffCompletionReport, String) -> Unit,
    onRetry: (PendingCompletionReviewEntity) -> Unit, onBack: () -> Unit,
    canAssign: Boolean = false,
    onAssigneePickerOpen: () -> Unit = {}, onLoadAssignees: () -> Unit = {},
    aiSuggestions: List<ru.urbelyx.staff.network.AiSuggestion> = emptyList(), pendingAiIds: Set<Long> = emptySet(),
    onAiDecide: (ru.urbelyx.staff.network.AiSuggestion, Boolean) -> Unit = { _, _ -> },
    /** «Без выезда» / «Ответить жителю»; null — у роли нет этих прав, пустого места в карточке нет. */
    extraActions: (@Composable () -> Unit)? = null,
    /** Авария пришла, пока карточка открыта: [application] о ней ещё не знает. */
    alarm: Boolean = false,
    /** Верх карточки без связи: время данных и куда звонить при опасности. */
    offlineNotice: (@Composable () -> Unit)? = null,
    /** Слова по заявке застряли на телефоне: «Тревога не ушла». */
    alarmNotSent: (@Composable () -> Unit)? = null,
    /** Отчёты этой заявки телефон знает; иначе без связи «отчётов нет» было бы неправдой. */
    reportsKnown: Boolean = true,
    /** Кого выбрали, но назначение ещё на телефоне. */
    pendingAssignee: String? = null,
) {
    val context = LocalContext.current
    var selectedForDecision by remember { mutableStateOf<StaffCompletionReport?>(null) }
    var returnReason by rememberSaveable { mutableStateOf("") }
    var showReturn by remember { mutableStateOf(false) }
    val p = staffPalette
    // Авария поднимается над отчётом сама: нажатие, которое метило в «Вернуть», не должно принять сигнал.
    val places = listOf(alarm, application.status, application.priority, reports.map { it.id to it.state }, pending != null, error, notice, aiSuggestions.map { it.id }, offlineNotice != null, alarmNotSent != null)
    Column(Modifier.fillMaxSize()) {
    LazyColumn(Modifier.weight(1f).fillMaxWidth().settledTaps(application.id, places).padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 14.dp)) {
        item { ForemanApplicationHeader(application) }
        if (offlineNotice != null) item(key = "offline_notice") { offlineNotice() }
        aiSuggestions.forEach { suggestion -> item(key = "ai-${suggestion.id}") {
            AiSuggestionCard(suggestion, pending = suggestion.id in pendingAiIds, enabled = !loading,
                onAccept = { onAiDecide(suggestion, true) }, onReject = { onAiDecide(suggestion, false) })
        } }
        item {
            Panel {
                InfoField(stringResource(R.string.staff_address), application.address)
                if (application.description.isNotBlank()) InfoField(stringResource(R.string.staff_description), application.description)
                if (application.transferReason.isNotBlank()) InfoField("Почему передали", application.transferReason)
                AssigneeLine(application, pendingAssignee)
                if (application.dueAt.isNotBlank()) InfoField(stringResource(R.string.staff_due_date), formatStaffDate(application.dueAt, context))
                if (application.residentAnswer.isNotBlank()) InfoField("Что ответили жителю", application.residentAnswer)
            }
        }
        // Работа сдана: главное — решить по отчёту, сигналы и остальное под ним. Пока идёт авария, она выше: сначала её.
        val reportFirst = application.status == "awaiting_review" && !alarm && !ru.urbelyx.staff.network.StaffPriority.isEmergency(application.priority)
        if (extraActions != null && !reportFirst) item(key = "extra") { extraActions() }
        // Мастер (может назначать, но не принимать отчёт) раньше видел отчёт без кнопок и без объяснения.
        if (!canReview && application.completionReportState == "pending") item {
            ru.urbelyx.staff.design.ui.EmptyState(stringResource(R.string.staff_read_only_title), stringResource(R.string.staff_report_waits_for_leader))
        }
        if (canAssign && application.status in setOf("new", "in_progress", "needs_clarification")) item {
            ru.urbelyx.staff.design.ui.PrimaryButton(if (application.assigneeUserId == null) stringResource(R.string.staff_assign_worker) else stringResource(R.string.staff_change_assignee),
                onClick = { onAssigneePickerOpen(); onLoadAssignees() }, enabled = !loading, modifier = Modifier.testTag("foreman_assign"))
        }
        if (pending != null) item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.warning.copy(alpha = .12f)).padding(14.dp)) {
                Text("⏳ " + stringResource(R.string.staff_review_pending_title), color = p.warning, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.staff_review_pending_body), color = p.ink, fontSize = 14.sp)
            }
        }
        if (pending != null) item {
            ru.urbelyx.staff.design.ui.SecondaryButton(stringResource(R.string.staff_retry_safe), onClick = { onRetry(pending) }, enabled = !loading && canReview,
                modifier = Modifier.testTag("ads_review_retry"), height = 48.dp)
        }
        item { ru.urbelyx.staff.design.ui.SectionTitle(stringResource(R.string.staff_reports)) }
        if (loading && reports.isEmpty()) item { androidx.compose.material3.CircularProgressIndicator(Modifier.padding(20.dp)) }
        if (!loading && !reportsKnown) item(key = "reports_unknown") { Text("Отчёты откроются, когда появится связь.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
        else if (!loading && reports.isEmpty()) item { ru.urbelyx.staff.design.ui.EmptyState(stringResource(R.string.staff_no_reports), stringResource(R.string.staff_no_reports_hint)) }
        items(reports, key = { it.id }) { report ->
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).testTag("ads_report_${report.id}")) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReportHeader(report.workerName, reportStateLabel(context, report.state), when (report.state) {
                        "accepted", "closed" -> ru.urbelyx.staff.design.ui.Tone.DONE
                        "returned", "needs_clarification" -> ru.urbelyx.staff.design.ui.Tone.RETURNED
                        else -> ru.urbelyx.staff.design.ui.Tone.REVIEW
                    })
                    Text(formatStaffDate(report.reportedAt, context), color = p.muted, fontSize = 13.sp)
                    Text(report.result, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
                    report.reviewNote?.takeIf { it.isNotBlank() }?.let { StaffInfoBlock(stringResource(R.string.staff_return_reason), it) }
                    report.attachments.forEach { attachment ->
                        val bytes = photos[attachment.id]
                        if (bytes == null) ru.urbelyx.staff.design.ui.SecondaryButton(stringResource(R.string.staff_view_photo), onClick = { onOpenPhoto(attachment.id) },
                            modifier = Modifier.testTag("ads_photo_${attachment.id}"), height = 48.dp)
                        else {
                            val bitmap = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap() }
                            if (bitmap != null) Image(bitmap, contentDescription = stringResource(R.string.staff_photo_description), modifier = Modifier.fillMaxWidth().height(220.dp).clickable { onOpenPhoto(attachment.id) }.testTag("ads_photo_${attachment.id}"))
                        }
                    }
                    if (report.state == "pending" && canReview && pending == null && application.status == "awaiting_review") {
                        // Accept first and full width, return below it: both labels fit on one line.
                        Column(Modifier.fillMaxWidth().padding(top = 4.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            // При аварии ядро отчёт не примет. Говорим это на самой кнопке: карточка могла быть прокручена, и сигнал выше не виден.
                            ru.urbelyx.staff.design.ui.PrimaryButton(if (alarm) "Сначала авария: сигнал выше" else stringResource(R.string.staff_accept_report), onClick = { selectedForDecision = report; onAccept(report) },
                                enabled = !loading && !alarm, modifier = Modifier.testTag("ads_accept_${report.id}"))
                            ru.urbelyx.staff.design.ui.SecondaryButton(stringResource(R.string.staff_return_for_revision), onClick = { selectedForDecision = report; showReturn = true; returnReason = "" },
                                enabled = !loading, modifier = Modifier.testTag("ads_return_${report.id}"), height = 52.dp)
                        }
                    }
                }
            }
        }
        if (extraActions != null && reportFirst) item(key = "extra") { extraActions() }
        item { ru.urbelyx.staff.design.ui.SectionTitle(stringResource(R.string.staff_history)) }
        if (history.isEmpty()) item { ru.urbelyx.staff.design.ui.EmptyState(stringResource(R.string.staff_history_unavailable)) }
        // History is one panel: events as a timeline with a dot and a thin line between entries.
        if (history.isNotEmpty()) item {
            ru.urbelyx.staff.design.ui.Panel {
                history.forEachIndexed { index, event ->
                    if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                        Box(Modifier.padding(top = 6.dp).size(8.dp).clip(androidx.compose.foundation.shape.CircleShape).background(if (index == history.lastIndex) p.accent else p.muted))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(event.label, fontWeight = FontWeight.SemiBold, color = p.ink, fontSize = 15.sp)
                            Text(listOfNotNull(event.createdAt.takeIf { it.isNotBlank() }?.let { formatStaffDate(it, context) }, event.staffName).joinToString(" · "), color = p.muted, fontSize = 13.sp)
                            event.note?.let { note -> Text(note, Modifier.padding(top = 2.dp), color = p.ink, fontSize = 14.sp, lineHeight = 20.sp) }
                        }
                    }
                }
            }
        }
        if (loading) item { androidx.compose.material3.CircularProgressIndicator(Modifier.padding(16.dp)) }
    }
    PinnedMessages(error, notice, alarmNotSent)
    }
    if (showReturn) AlertDialog(
        onDismissRequest = { showReturn = false }, containerColor = p.surface, shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.staff_return_report_title), color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = { OutlinedTextField(value = returnReason, onValueChange = { returnReason = it.take(ru.urbelyx.staff.offline.WorkerOfflineRepository.MAX_RETURN_REASON) }, label = { Text(stringResource(R.string.staff_return_reason_label)) }, supportingText = { Text(stringResource(R.string.staff_return_reason_min)) }, modifier = Modifier.fillMaxWidth().testTag("ads_return_reason"),
            shape = ru.urbelyx.staff.design.ui.StaffFieldShape, colors = ru.urbelyx.staff.design.ui.staffFieldColors(), minLines = 2) },
        confirmButton = { TextButton(onClick = { val report = selectedForDecision ?: return@TextButton; showReturn = false; onReturn(report, returnReason) }, enabled = returnReason.trim().length >= 3 && !loading, modifier = Modifier.testTag("ads_confirm_return")) { Text(stringResource(R.string.staff_return_for_revision)) } },
        dismissButton = { TextButton(onClick = { showReturn = false }) { Text(stringResource(R.string.staff_cancel), color = p.ink) } },
    )
}

/**
 * Имя исполнителя и состояние отчёта в одну строку. Длинное имя сокращается многоточием, а плашка не переносится:
 * раньше «Возвращён на доработку» ломалась на две строки и упиралась в имя.
 */
@Composable
internal fun ReportHeader(workerName: String, stateLabel: String, tone: ru.urbelyx.staff.design.ui.Tone) {
    val p = staffPalette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(workerName, Modifier.weight(1f).testTag("report_worker_name"), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Spacer(Modifier.width(8.dp))
        ru.urbelyx.staff.design.ui.StatusPill(stateLabel, tone, Modifier.testTag("report_state"))
    }
}

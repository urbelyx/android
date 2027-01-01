package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.Icon
import ru.urbelyx.staff.design.ui.ActionBar
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StaffFieldShape
import ru.urbelyx.staff.design.ui.staffFieldColors
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffPalette
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.FieldResult
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.offline.WorkerDraftEntity
import ru.urbelyx.staff.offline.WorkerOutboxEntity
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.StaffLanguage

@Composable
fun DetailScreen(
    details: ApplicationDetails,
    busy: Boolean,
    error: String?,
    notice: String?,
    onBack: () -> Unit,
    onStart: (Long) -> Unit,
    onProgress: (Long, String) -> Unit,
    /** Последнее — «Когда выполнено»; null — только что. */
    onComplete: (Long, String, FieldResult?, Long?) -> Unit,
    draft: WorkerDraftEntity?,
    queued: List<WorkerOutboxEntity>,
    attachmentCount: Int,
    offline: Boolean,
    accessRevoked: Boolean = false,
    onDraftChanged: (String, String) -> Unit,
    onPhotosSelected: (Long, List<Uri>) -> Unit,
    createCameraCaptureUri: (Long) -> Uri?,
    cleanupCameraCapture: (Uri) -> Unit,
    /** Снимок, который камера записала для этой заявки и который ещё не прикреплён (в том числе после выгрузки приложения). */
    takePendingCameraCapture: (Long) -> Uri? = { null },
    /** Переписка с жителем; null — её нет, пустого места в карточке не остаётся. */
    residentTalk: (@Composable () -> Unit)? = null,
    /** Отчёты по этой заявке, которые ждут или решены: свои и прежнего исполнителя. */
    reports: (@Composable () -> Unit)? = null,
    /** «Отложить» или «Продолжить»; null — сейчас нельзя: авария, сдана, нет связи. */
    waiting: (@Composable () -> Unit)? = null,
    /** Снимки, которые не удалось сохранить на телефоне: отчёт уйдёт без них. */
    failedPhotos: Int = 0,
    /** Сколько снимков уйдёт с отчётом: сохранённые на телефоне, а не просто выбранные. */
    readyPhotos: Int = 0,
    /** Что не открылось из выбранных сейчас файлов. */
    photoProblem: String? = null,
    /** Время, на которое показана сохранённая заявка; null — неизвестно. */
    savedAt: Long? = null,
    /** Слова по этой заявке застряли на телефоне: об опасности надо звонить. */
    wordsStuck: Boolean = false,
    /** Аварии, которые назначили, пока открыта эта заявка. */
    newAlarms: List<WorkerApplication> = emptyList(),
    /** Авария началась по этой самой заявке, пока она открыта: пометка стоит вверху, а человек может печатать отчёт внизу. */
    alarmHere: Boolean = false,
    /** Заявка уже не у работника, а его отчёт по ней сохранён: второй ядро не возьмёт, начинать тоже нечего. */
    reported: Boolean = false,
) {
    val task = details.application
    // Черновик другой заявки сюда попасть не должен: его текст ушёл бы в чужой отчёт.
    @Suppress("NAME_SHADOWING") val draft = draft?.takeIf { it.applicationId == task.id }
    val context = LocalContext.current
    var report by remember(task.id) { mutableStateOf(draft?.completionText.orEmpty()) }
    var progressReport by remember(task.id) { mutableStateOf(draft?.progressText.orEmpty()) }
    // Задача электромонтёру: результат на месте (показания, пломба) уходит вместе с отчётом.
    val fieldWork = task.fieldWork?.takeIf { !it.cancelled }
    var fieldOutcome by rememberSaveable(task.id) { mutableStateOf(task.fieldWork?.result?.outcome.orEmpty()) }
    var fieldMeter by rememberSaveable(task.id) { mutableStateOf(task.fieldWork?.result?.meterReading.orEmpty()) }
    var fieldSeal by rememberSaveable(task.id) { mutableStateOf(task.fieldWork?.result?.sealNumber.orEmpty()) }
    val fieldResult = fieldWork?.let { fieldOutcome.takeIf { it.isNotBlank() }?.let { FieldResult(it, fieldMeter.ifBlank { null }, fieldSeal.ifBlank { null }) } }
    var performedAt by rememberSaveable(task.id) { mutableStateOf<Long?>(null) }
    LaunchedEffect(task.id, draft?.revision) {
        if (draft != null) {
            progressReport = draft.progressText
            report = draft.completionText
        }
    }
    val photoPicker = rememberPhotoPicker(task.id, createCameraCaptureUri, takePendingCameraCapture, onPhotosSelected)
    val p = staffPalette
    val canReport = !reported && task.status in setOf("new", "in_progress", "needs_clarification") && task.completionReportState != "awaiting_review"
    // «Начать» уже нажато и ждёт связи: второй раз не предлагаем, что оно ждёт, видно в строке отправки.
    val canStart = !reported && task.status in setOf("new", "needs_clarification") && queued.none { it.applicationId == task.id && it.kind == "START" && it.state in setOf("PENDING", "SENDING", "UNKNOWN") }
    // Заявка уже не у работника: действия с ней закрыты, но отчёт о сделанном он сдать может — решит ответственный.
    val reportReady = !busy && if (fieldWork != null) fieldResult != null && fieldResult.missing(fieldWork) == null else report.trim().length >= 5
    val sendReport = { onComplete(task.id, if (fieldWork != null && fieldResult != null) fieldReportText(fieldWork, fieldResult, report) else report, fieldResult, performedAt) }
    val overdue = StaffLanguage.isOverdue(task.dueAt) && workerTone(task) !in setOf(Tone.DONE, Tone.REVIEW)
    val queuedOps = queued.filter { it.applicationId == task.id }
    // Об аварии говорим и тому, кто печатает отчёт: строка встаёт над клавиатурой. Отступ под полосу навигации уже дал Scaffold.
    val aboveKeyboard = if (newAlarms.isEmpty() && !alarmHere) Modifier else Modifier.consumeWindowInsets(WindowInsets.navigationBars).imePadding()
    Column(Modifier.fillMaxSize().then(aboveKeyboard)) {
    // Network and access state stay pinned above the scrolling card, visible at any scroll position.
    // С крупным шрифтом или под «Тревога не ушла» закреплённое закрыло бы всю заявку: тогда «Нет связи» прокручивается вместе с ней.
    val offlineText = stringResource(R.string.staff_offline_saved_data) + savedAt?.let { " Заявка показана на ${dataTime(it)}." }.orEmpty()
    val pinOffline = offline && !wordsStuck && LocalDensity.current.fontScale < 1.5f
    if (pinOffline || accessRevoked) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (pinOffline) StaffMessage(offlineText, StatusTone.WARNING)
        if (accessRevoked) StaffMessage(stringResource(if (reported) R.string.staff_assignment_revoked_reported else R.string.staff_assignment_access_revoked), StatusTone.WARNING)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).testTag("application_detail_list"), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 14.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Ключ у каждого блока: иначе появившаяся выше «Опасность» сдвигает номера, форма отчёта собирается заново,
        // клавиатура закрывается, и набранное дальше в отчёт не попадает.
        item(key = "topic") {
            Text(task.topic, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 25.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ru.urbelyx.staff.design.ui.StatusPill(StaffLanguage.status(context, task.status), workerTone(task))
                UrgencyMark(task.priority)
            }
        }
        if (offline && !pinOffline) item(key = "offline_text") { StaffMessage(offlineText, StatusTone.WARNING) }
        if (offline && savedAt != null && !wordsStuck) item(key = "danger_by_phone") { DangerByPhone(stuck = false, departmentPhone = task.departmentPhone) }
        if (details.dangers.isNotEmpty()) item(key = "dangers") {
            Text("Опасность: ${details.dangers.joinToString(", ")}", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).padding(14.dp).testTag("task_dangers"),
                color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        if (details.dangerEnds.isNotEmpty()) item(key = "danger_ends") { DangerEndNote(details.dangerEnds) }
        // Отчёт вернули: исполнитель должен видеть, что именно переделать (раньше видел только «Возвращён на доработку»). Наверху: с этого начинается работа.
        if (task.completionReviewNote.isNotBlank()) item(key = "return_reason") {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.warning.copy(alpha = .12f)).padding(14.dp).testTag("worker_return_reason")) {
                Text(stringResource(R.string.staff_return_what_to_fix), color = p.warning, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(task.completionReviewNote, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
            }
        }
        task.fieldWork?.let { work -> item(key = "field_work") { FieldWorkInfo(work) } }
        if (overdue) item(key = "overdue") {
            Text("Срок истёк: ${formatWorkDeadline(task.dueAt)}", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).padding(14.dp), color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        task.wait?.let { item(key = "wait_mark") { WaitMark(it) } }
        if (task.partner.isNotBlank()) item(key = "partner_mark") { PartnerMark(task.partner) }
        if (attachmentCount > 0) item(key = "photo_count") {
            Text(stringResource(R.string.staff_local_and_uploaded_photos, attachmentCount), Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 13.sp)
        }
        // While a report can be sent the sync panel lives in the action item below, so it is composed next to the fields.
        if (queuedOps.isNotEmpty() && !canReport) item(key = "sync_panel") { SyncPanel(queuedOps) }
        item(key = "about") {
            Panel {
                InfoField(stringResource(R.string.staff_address), task.address.ifBlank { stringResource(R.string.staff_address_unavailable) })
                if (task.description.isNotBlank()) InfoField(stringResource(R.string.staff_description), task.description)
                if (task.transferReason.isNotBlank()) InfoField("Почему передали", task.transferReason)
                if (task.dueAt.isNotBlank() && !overdue) InfoField(stringResource(R.string.staff_due_date), formatWorkDeadline(task.dueAt))
                if (task.departmentName.isNotBlank()) InfoField(stringResource(R.string.staff_department), task.departmentName)
                if (details.attachments.isNotEmpty()) InfoField("Фото", stringResource(R.string.staff_photos_in_application, details.attachments.size))
            }
        }
        if (task.residentPhone.isNotBlank() && !accessRevoked) item(key = "resident_phone") { CallResidentButton(task.residentPhone) }
        if (reports != null) item(key = "task_reports") { reports() }
        if (residentTalk != null) item(key = "resident_talk") { residentTalk() }
        if (task.departmentPhone.isNotBlank()) item(key = "department_phone") {
            SecondaryButton("Позвонить в ЖЭУ · ${task.departmentPhone}", onClick = {
                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:${task.departmentPhone}"))) }
            }, modifier = Modifier.testTag("worker_call_department"), icon = Icons.Filled.Call, height = 50.dp)
        }
        if (waiting != null) item(key = "wait_actions") { waiting() }
        if (task.completionReportState.isNotBlank()) item(key = "report_state") {
            Text(stringResource(R.string.staff_report_state_line, StaffLanguage.reportState(context, task.completionReportState)),
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.accentSoft).padding(14.dp), color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        // One item on purpose: E2E tests use performScrollTo(), which needs both fields composed together.
        if (canReport) item(key = "report_form") {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (queuedOps.isNotEmpty()) SyncPanel(queuedOps)
            SectionTitle(stringResource(R.string.staff_work_action))
            Panel {
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = progressReport,
                onValueChange = { progressReport = it.take(2000); onDraftChanged(progressReport, report) },
                modifier = Modifier.fillMaxWidth().testTag("worker_progress_field"),
                label = { Text(stringResource(R.string.staff_progress_message)) },
                placeholder = { Text(stringResource(R.string.staff_progress_placeholder)) },
                minLines = 2, maxLines = 4, shape = StaffFieldShape, colors = staffFieldColors(), readOnly = accessRevoked,
            )
            Spacer(Modifier.height(8.dp))
            SecondaryButton(stringResource(R.string.staff_send_dispatcher), onClick = { onProgress(task.id, progressReport.trim()) },
                enabled = !busy && !accessRevoked && progressReport.trim().length >= 3, height = 48.dp)
            Spacer(Modifier.height(10.dp))
            }
            Panel {
            Spacer(Modifier.height(8.dp))
            if (fieldWork != null) {
                FieldResultForm(fieldWork, fieldOutcome, fieldMeter, fieldSeal, enabled = !busy,
                    onOutcome = { fieldOutcome = it }, onMeterReading = { fieldMeter = it }, onSealNumber = { fieldSeal = it })
                Spacer(Modifier.height(10.dp))
            }
            OutlinedTextField(
                value = report,
                onValueChange = { report = it.take(2000); onDraftChanged(progressReport, report) },
                modifier = Modifier.fillMaxWidth().testTag("worker_result_field"),
                label = { Text(if (fieldWork != null) "Комментарий (необязательно)" else stringResource(R.string.staff_completion_result)) },
                placeholder = { Text(stringResource(R.string.staff_completion_placeholder)) },
                minLines = 3, maxLines = 5, shape = StaffFieldShape, colors = staffFieldColors(),
            )
            PerformedAtRow(performedAt, enabled = !busy) { performedAt = it }
            Spacer(Modifier.height(6.dp))
            PhotoButtons(photoPicker, enabled = !busy, ready = readyPhotos, failed = failedPhotos, problem = photoProblem)
            Text(stringResource(R.string.staff_report_does_not_close), Modifier.padding(top = 8.dp, bottom = 12.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
            }
        }
    }
    if (alarmHere) AlarmHereNote(details.dangers)
    if (newAlarms.isNotEmpty()) NewAlarmNote(newAlarms)
    PinnedMessages(error, notice, if (wordsStuck) ({ DangerByPhone(stuck = true, departmentPhone = task.departmentPhone) }) else null)
    // The main action stays at the thumb on the first screen; the rest of the card scrolls above it.
    when {
        canStart -> ActionBar(
            primary = stringResource(R.string.staff_start_work), primaryTag = "worker_start", primaryEnabled = !busy && !accessRevoked, onPrimary = { onStart(task.id) },
            secondary = if (canReport) "Отправить отчёт" else null, secondaryTag = "worker_submit_report", secondaryEnabled = reportReady,
            onSecondary = sendReport,
        )
        canReport -> ActionBar(
            primary = stringResource(R.string.staff_send_report_for_review), primaryTag = "worker_submit_report", primaryEnabled = reportReady,
            primaryIcon = Icons.Filled.Done, onPrimary = sendReport,
        )
    }
    }
}

/** What this application has waiting to be sent and what Core already confirmed. Убранное человеком и заменённое новым не показываем. */
@Composable
internal fun SyncPanel(all: List<WorkerOutboxEntity>) {
    val operations = all.filter { it.state != "CANCELLED" }
    if (operations.isEmpty()) return
    val context = LocalContext.current
    val p = staffPalette
    Panel {
        val waiting = operations.count { it.state in setOf("PENDING", "SENDING", "UNKNOWN", "BLOCKED_AUTH_UNKNOWN", "RECONCILE_REQUIRED", "CONFLICT", "BLOCKED_AUTH", "BLOCKED") }
        val sent = operations.count { it.state == "ACKED" }
        Text(stringResource(R.string.staff_sync_line, waiting, sent), Modifier.padding(top = 8.dp, bottom = 4.dp), color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        operations.forEach { operation ->
            val label = context.getString(when (operation.state) {
                "PENDING" -> R.string.staff_sync_pending
                "SENDING" -> R.string.staff_sync_sending
                "UNKNOWN", "BLOCKED_AUTH_UNKNOWN" -> R.string.staff_sync_checking
                "ACKED" -> R.string.staff_sync_confirmed
                "RECONCILE_REQUIRED", "CONFLICT" -> R.string.staff_sync_conflict
                "BLOCKED_AUTH" -> R.string.staff_sync_access_ended
                "BLOCKED" -> R.string.staff_sync_failed_saved
                else -> R.string.staff_sync_pending
            })
            val action = context.getString(when (operation.kind) {
                "START" -> R.string.staff_sync_action_start
                "PROGRESS" -> R.string.staff_sync_action_progress
                "PHOTO" -> R.string.staff_sync_action_photo
                "COMPLETE" -> R.string.staff_sync_action_report
                "WAIT" -> R.string.staff_sync_action_wait
                "RESUME" -> R.string.staff_sync_action_resume
                else -> R.string.staff_sync_action_report
            })
            Text("${if (operation.state == "ACKED") "✓" else "⏳"} $action · $label", Modifier.padding(bottom = 6.dp), color = if (operation.state == "ACKED") p.success else p.warning, fontSize = 13.sp)
            // Причину отказа называем сразу: иначе «нужно проверить заявку» не говорит, что именно не принято.
            operation.error?.takeIf { operation.state in setOf("CONFLICT", "RECONCILE_REQUIRED", "BLOCKED") }?.let { Text(it, Modifier.padding(bottom = 6.dp), color = p.danger, fontSize = 13.sp, lineHeight = 18.sp) }
        }
    }
}

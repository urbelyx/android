package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.Arrangement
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
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.network.ApplicationDetails
import ru.urbelyx.staff.network.FieldResult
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
    onComplete: (Long, String, List<Uri>, FieldResult?, Long?) -> Unit,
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
) {
    val task = details.application
    // Черновик другой заявки сюда попасть не должен: его текст ушёл бы в чужой отчёт.
    @Suppress("NAME_SHADOWING") val draft = draft?.takeIf { it.applicationId == task.id }
    val context = LocalContext.current
    var report by remember(task.id) { mutableStateOf(draft?.completionText.orEmpty()) }
    var progressReport by remember(task.id) { mutableStateOf(draft?.progressText.orEmpty()) }
    var selectedPhotos by remember(task.id) { mutableStateOf<List<Uri>>(emptyList()) }
    var cameraCaptureUri by rememberSaveable(task.id) { mutableStateOf<Uri?>(null) }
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
    val photoPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) {
        selectedPhotos = it.take(8)
        onPhotosSelected(task.id, selectedPhotos)
    }
    val attachCameraCapture = { uri: Uri ->
        selectedPhotos = (selectedPhotos + uri).take(8)
        onPhotosSelected(task.id, listOf(uri))
    }
    // Ответ камеры: снимок забирается по записке, а не по флагу камеры (некоторые камеры возвращают «нет», хотя файл записан).
    // Пустой файл записка удаляет сама. Если ответ пришёл, а записку уже забрали при открытии экрана, — снимок уже прикреплён.
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { _ ->
        cameraCaptureUri = null
        takePendingCameraCapture(task.id)?.let(attachCameraCapture)
    }
    // Android выгрузил приложение, пока была открыта камера: экран заявки открылся заново — забрать снимок, если он есть.
    LaunchedEffect(task.id) {
        takePendingCameraCapture(task.id)?.let { cameraCaptureUri = null; attachCameraCapture(it) }
    }
    val p = staffPalette
    val canReport = task.status in setOf("new", "in_progress", "needs_clarification") && task.completionReportState != "awaiting_review"
    val canStart = task.status in setOf("new", "needs_clarification")
    // Заявка уже не у работника: действия с ней закрыты, но отчёт о сделанном он сдать может — решит ответственный.
    val reportReady = !busy && if (fieldWork != null) fieldResult != null && fieldResult.missing(fieldWork) == null else report.trim().length >= 5
    val sendReport = { onComplete(task.id, if (fieldWork != null && fieldResult != null) fieldReportText(fieldWork, fieldResult, report) else report, selectedPhotos, fieldResult, performedAt) }
    val overdue = StaffLanguage.isOverdue(task.dueAt) && workerTone(task) !in setOf(Tone.DONE, Tone.REVIEW)
    val queuedOps = queued.filter { it.applicationId == task.id }
    Column(Modifier.fillMaxSize()) {
    // Network and access state stay pinned above the scrolling card, visible at any scroll position.
    if (offline || accessRevoked) Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (offline) StaffMessage(stringResource(R.string.staff_offline_saved_data), StatusTone.WARNING)
        if (accessRevoked) StaffMessage(stringResource(R.string.staff_assignment_access_revoked), StatusTone.WARNING)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp).testTag("application_detail_list"), contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 14.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            Text(task.topic, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 25.sp)
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ru.urbelyx.staff.design.ui.StatusPill(StaffLanguage.status(context, task.status), workerTone(task))
                UrgencyMark(task.priority)
            }
        }
        if (details.dangers.isNotEmpty()) item(key = "dangers") {
            Text("Опасность: ${details.dangers.joinToString(", ")}", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).padding(14.dp).testTag("task_dangers"),
                color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        if (details.dangerEnds.isNotEmpty()) item(key = "danger_ends") { DangerEndNote(details.dangerEnds) }
        task.fieldWork?.let { work -> item { FieldWorkInfo(work) } }
        if (overdue) item {
            Text("Срок истёк: ${formatWorkDeadline(task.dueAt)}", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).padding(14.dp), color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        task.wait?.let { item(key = "wait_mark") { WaitMark(it) } }
        if (task.partner.isNotBlank()) item(key = "partner_mark") { PartnerMark(task.partner) }
        if (attachmentCount > 0) item {
            Text(stringResource(R.string.staff_local_and_uploaded_photos, attachmentCount), Modifier.padding(horizontal = 4.dp), color = p.muted, fontSize = 13.sp)
        }
        // While a report can be sent the sync panel lives in the action item below, so it is composed next to the fields.
        if (queuedOps.isNotEmpty() && !canReport) item { SyncPanel(queuedOps) }
        item {
            Panel {
                InfoField(stringResource(R.string.staff_address), task.address.ifBlank { stringResource(R.string.staff_address_unavailable) })
                if (task.description.isNotBlank()) InfoField(stringResource(R.string.staff_description), task.description)
                if (task.dueAt.isNotBlank() && !overdue) InfoField(stringResource(R.string.staff_due_date), formatWorkDeadline(task.dueAt))
                if (task.departmentName.isNotBlank()) InfoField(stringResource(R.string.staff_department), task.departmentName)
                if (details.attachments.isNotEmpty()) InfoField("Фото", stringResource(R.string.staff_photos_in_application, details.attachments.size))
            }
        }
        if (task.residentPhone.isNotBlank() && !accessRevoked) item(key = "resident_phone") { CallResidentButton(task.residentPhone) }
        if (reports != null) item(key = "task_reports") { reports() }
        if (residentTalk != null) item(key = "resident_talk") { residentTalk() }
        if (task.departmentPhone.isNotBlank()) item {
            SecondaryButton("Позвонить в ЖЭУ · ${task.departmentPhone}", onClick = {
                runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:${task.departmentPhone}"))) }
            }, modifier = Modifier.testTag("worker_call_department"), icon = Icons.Filled.Call, height = 50.dp)
        }
        if (waiting != null) item(key = "wait_actions") { waiting() }
        if (task.completionReportState.isNotBlank()) item {
            Text(stringResource(R.string.staff_report_state_line, StaffLanguage.reportState(context, task.completionReportState)),
                Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.accentSoft).padding(14.dp), color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        // Отчёт вернули: исполнитель должен видеть, что именно переделать (раньше видел только «Возвращён на доработку»).
        if (task.completionReviewNote.isNotBlank()) item {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.warning.copy(alpha = .12f)).padding(14.dp).testTag("worker_return_reason")) {
                Text(stringResource(R.string.staff_return_what_to_fix), color = p.warning, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(4.dp))
                Text(task.completionReviewNote, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
            }
        }
        // One item on purpose: E2E tests use performScrollTo(), which needs both fields composed together.
        if (canReport) item {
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
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(stringResource(R.string.staff_take_photo), onClick = {
                    val uri = createCameraCaptureUri(task.id)
                    if (uri == null) {
                        android.widget.Toast.makeText(context, context.getString(R.string.staff_camera_unavailable), android.widget.Toast.LENGTH_LONG).show()
                    } else {
                        cameraCaptureUri = uri
                        camera.launch(uri)
                    }
                }, enabled = !busy, modifier = Modifier.weight(1f).testTag("worker_take_photo"), height = 50.dp)
                SecondaryButton(if (selectedPhotos.isEmpty()) stringResource(R.string.staff_choose_photos) else stringResource(R.string.staff_selected_photos, selectedPhotos.size),
                    onClick = { photoPicker.launch("image/*") }, enabled = !busy, modifier = Modifier.weight(1f).testTag("worker_add_photos"), height = 50.dp)
            }
            if (failedPhotos > 0) Text("Не сохранилось фото: $failedPhotos. Снимите ещё раз, отчёт уйдёт без него.", Modifier.padding(top = 8.dp), color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
            if (selectedPhotos.isNotEmpty()) Text(stringResource(R.string.staff_photo_upload_note), Modifier.padding(top = 8.dp), color = p.muted, fontSize = 13.sp)
            Text(stringResource(R.string.staff_report_does_not_close), Modifier.padding(top = 8.dp, bottom = 12.dp), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            }
            }
        }
        if (error != null) item { ErrorMessage(error) }
        if (notice != null) item { SuccessMessage(notice) }
    }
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

/** What this application has waiting to be sent and what Core already confirmed. */
@Composable
private fun SyncPanel(operations: List<WorkerOutboxEntity>) {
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
                else -> R.string.staff_sync_action_report
            })
            Text("${if (operation.state == "ACKED") "✓" else "⏳"} $action · $label", Modifier.padding(bottom = 6.dp), color = if (operation.state == "ACKED") p.success else p.warning, fontSize = 13.sp)
        }
    }
}

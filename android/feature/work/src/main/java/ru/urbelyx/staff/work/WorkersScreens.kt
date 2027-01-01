@file:OptIn(ExperimentalLayoutApi::class)

package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.InitialsAvatar
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.QuickFilters
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StatusPill
import ru.urbelyx.staff.design.ui.SummaryTiles
import ru.urbelyx.staff.design.ui.Tile
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.StaffDepartment
import ru.urbelyx.staff.network.StaffSpecialty
import ru.urbelyx.staff.network.StaffWorker
import ru.urbelyx.staff.network.StaffWorkerCard
import ru.urbelyx.staff.network.StaffWorkerLoad
import ru.urbelyx.staff.network.WorkerAbsence
import ru.urbelyx.staff.offline.PendingStaffCommandEntity
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Состояние исполнителя одним бейджем: недоступен — предупреждение, занят — в работе, свободен — зелёный. */
private fun StaffWorker.stateTone() = when {
    !assignable -> Tone.RETURNED
    state == "busy" -> Tone.ACTIVE
    else -> Tone.DONE
}

private fun StaffWorker.stateText() = if (assignable) statusLabel else notAssignableReason ?: statusLabel

private fun applicationTone(status: String) = when (status) {
    "new" -> Tone.NEW
    "needs_clarification" -> Tone.RETURNED
    "awaiting_review" -> Tone.REVIEW
    else -> Tone.ACTIVE
}

private val CardShape = RoundedCornerShape(16.dp)

/** Карточка-контейнер в общем стиле: белая поверхность, тонкая рамка, скругление 16 dp. */
@Composable
private fun Modifier.staffCard(): Modifier {
    val p = staffPalette
    return fillMaxWidth().clip(CardShape).background(p.surface).border(1.dp, p.line, CardShape)
}

/** «В работе 2 из 3 · просрочено 1 · на проверке 1» — просрочка красным, проверка фиолетовым. */
@Composable
private fun LoadLine(load: StaffWorkerLoad, fontSize: Int = 14) {
    val p = staffPalette
    Text(buildAnnotatedString {
        withStyle(SpanStyle(color = p.muted)) { append(if (load.active == 0) "Заявок нет" else "В работе ${load.inProgress} из ${load.active}") }
        if (load.overdue > 0) { withStyle(SpanStyle(color = p.muted)) { append("  ·  ") }; withStyle(SpanStyle(color = p.danger, fontWeight = FontWeight.SemiBold)) { append("просрочено ${load.overdue}") } }
        if (load.awaitingReview > 0) { withStyle(SpanStyle(color = p.muted)) { append("  ·  ") }; withStyle(SpanStyle(color = p.review)) { append("на проверке ${load.awaitingReview}") } }
        if (load.waiting > 0) withStyle(SpanStyle(color = p.muted)) { append("  ·  ждут ${load.waiting}") }
    }, fontSize = fontSize.sp)
}

@Composable
private fun SpecialtyChip(label: String) {
    val p = staffPalette
    Text(label, Modifier.clip(CircleShape).border(1.dp, p.line, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp), color = p.ink.copy(alpha = .8f), fontSize = 12.sp)
}

/** Команды раздела, ждущие связи или отклонённые сервером. */
@Composable
private fun PendingCommands(commands: List<PendingStaffCommandEntity>, onDrop: (PendingStaffCommandEntity) -> Unit) {
    if (commands.isEmpty()) return
    val p = staffPalette
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.warning.copy(alpha = .1f)).padding(horizontal = 14.dp, vertical = 10.dp).testTag("workers_pending"),
        verticalArrangement = Arrangement.spacedBy(6.dp)) {
        commands.forEach { command ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (command.error == null) "⏳ ${command.label}: отправим, когда появится связь" else "⚠ ${command.label}: ${command.error}",
                    Modifier.weight(1f), color = if (command.error == null) p.warning else p.danger, fontSize = 13.sp, lineHeight = 18.sp)
                if (command.error != null) TextButton(onClick = { onDrop(command) }) { Text("Убрать", color = p.ink) }
            }
        }
    }
}

@Composable
private fun EmptyNote(text: String) = EmptyState(text, modifier = Modifier.padding(horizontal = 16.dp))

/** Список исполнителей с состоянием (с учётом календаря) и нагрузкой; фильтр по ЖЭУ. Шапку с меткой сети рисует оболочка. */
@Composable
fun WorkersListScreen(
    workers: List<StaffWorker>, departments: List<StaffDepartment>, selectedDepartmentId: Long?, loading: Boolean, error: String?,
    pending: List<PendingStaffCommandEntity>, onDepartmentSelected: (Long?) -> Unit, onSelect: (StaffWorker) -> Unit, onDropPending: (PendingStaffCommandEntity) -> Unit,
    /** Для администратора и ответственного за сотрудников это главный экран: сказать, где остальное. */
    onlySection: Boolean = false,
) {
    val p = staffPalette
    val tasksHidden = workers.isNotEmpty() && workers.all { it.tasksHidden }
    LazyColumn(Modifier.fillMaxSize().testTag("workers_list"), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)) {
        // Пока список не загружен, вместо чисел прочерк: нули читались бы как «людей нет».
        // Место под плитки занято сразу: появись они после загрузки, список сдвинулся бы, и числа оказались бы выше экрана.
        item {
            val known = workers.isNotEmpty()
            fun number(count: Int) = if (known) "$count" else "–"
            if (tasksHidden) SummaryTiles(listOf(
                Tile(number(workers.size), "Всего"),
                Tile(number(workers.count { !it.assignable }), "Не на связи", Tone.RETURNED),
            )) else SummaryTiles(listOf(
                Tile(number(workers.size), "Всего"),
                Tile(number(workers.count { it.assignable && it.state != "busy" && !it.tasksHidden }), "Свободны", Tone.DONE),
                Tile(number(workers.count { !it.assignable }), "Вне работы", Tone.RETURNED),
                Tile(number(workers.sumOf { it.load.overdue }), "Истёк срок", Tone.OVERDUE),
            ))
        }
        if (onlySection) item(key = "only_section") {
            Text("В приложении для вас открыты исполнители и сигналы. Остальное пока в панели на компьютере.", Modifier.padding(horizontal = 16.dp).testTag("workers_only_section"),
                color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
        if (departments.size > 1) item {
            val options = listOf<StaffDepartment?>(null) + departments
            Box(Modifier.padding(top = 4.dp)) {
                QuickFilters(options.map { (it?.name ?: "Все ЖЭУ") to null }, options.indexOfFirst { it?.id == selectedDepartmentId }.coerceAtLeast(0),
                    onSelect = { onDepartmentSelected(options[it]?.id) }, tags = options.map { "workers_department_${it?.id ?: "all"}" })
            }
        }
        if (pending.isNotEmpty()) item { Column(Modifier.padding(horizontal = 16.dp)) { PendingCommands(pending, onDropPending) } }
        if (error != null) item { Column(Modifier.padding(horizontal = 16.dp)) { ErrorMessage(error) } }
        if (loading && workers.isEmpty()) item { EmptyNote("Загружаем исполнителей…") }
        if (!loading && workers.isEmpty() && error == null) item { EmptyNote("Исполнителей в ваших ЖЭУ нет.") }
        items(workers, key = { it.id }) { worker ->
            Row(
                Modifier.padding(horizontal = 16.dp).staffCard().clickable { onSelect(worker) }.padding(start = 14.dp, end = 8.dp, top = 14.dp, bottom = 14.dp)
                    .testTag("worker_row_${worker.id}"),
                verticalAlignment = Alignment.Top,
            ) {
                InitialsAvatar(worker.name, 44.dp, worker.stateTone())
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(worker.name, color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (!worker.tasksHidden) LoadLine(worker.load, 13)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        StatusPill(worker.stateText(), worker.stateTone(), Modifier.testTag("worker_state_${worker.id}"))
                        worker.specialties.forEach { SpecialtyChip(it.label) }
                    }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.padding(top = 10.dp).size(24.dp), tint = p.muted)
            }
        }
    }
}

/** Карточка исполнителя: состояние, нагрузка, каналы, открытые заявки и действия (управление человеком и передача заявок: у каждого своё право). Шапку с «Назад» рисует оболочка. */
@Composable
fun WorkerCardScreen(
    card: StaffWorkerCard, canManage: Boolean, peers: List<StaffWorker>, specialtiesCatalog: List<StaffSpecialty>,
    pending: List<PendingStaffCommandEntity>, busy: Boolean, error: String?, notice: String?,
    onBack: () -> Unit, onAvailability: (String) -> Unit, onAbsence: (kind: String, from: String, to: String, note: String) -> Unit,
    onSpecialties: (List<String>) -> Unit, onTransfer: (targetWorkerId: Long, applicationIds: List<Long>?) -> Unit,
    onTestChannel: (String) -> Unit, onUnlinkChannel: (String) -> Unit, onDropPending: (PendingStaffCommandEntity) -> Unit,
    loginCode: ru.urbelyx.staff.network.StaffWorkerLoginCode? = null, onLoginCode: () -> Unit = {}, onCloseLoginCode: () -> Unit = {},
    canHandOut: Boolean = canManage, onOpenApplication: ((Long) -> Unit)? = null,
    /** «На связи» и отсутствия — право вести график (duty.manage), а не управлять сотрудником. */
    canReach: Boolean = canManage, canSchedule: Boolean = canManage,
    onAbsenceEnd: (WorkerAbsence, to: String) -> Unit = { _, _ -> }, onAbsenceRemove: (WorkerAbsence) -> Unit = {},
) {
    val p = staffPalette
    val worker = card.worker
    var absence by remember { mutableStateOf(false) }
    var transfer by remember { mutableStateOf(false) }
    var specialties by remember { mutableStateOf(false) }
    val padded = Modifier.padding(horizontal = 16.dp)
    Column(Modifier.fillMaxSize()) {
    // Кто это и в каком он состоянии — закреплено над списком и видно при любой прокрутке.
    Row(Modifier.fillMaxWidth().background(p.surface).padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
        InitialsAvatar(worker.name, 48.dp, worker.stateTone())
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(worker.name, color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 21.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                StatusPill(worker.stateText(), worker.stateTone(), Modifier.testTag("worker_card_state"))
                Text(worker.phone ?: "Телефон не указан", Modifier.padding(top = 4.dp), color = if (worker.phone != null) p.ink.copy(alpha = .8f) else p.muted, fontSize = 13.sp)
            }
        }
    }
    Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
    // Итог действия закреплён под шапкой: мастер видит его, даже если прокрутил карточку вниз к кнопке.
    if (error != null || notice != null) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(top = 10.dp).testTag("worker_card_message")) {
        if (error != null) ErrorMessage(error) else if (notice != null) SuccessMessage(notice)
    }
    LazyColumn(Modifier.weight(1f).fillMaxWidth().testTag("worker_card"), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(top = 14.dp, bottom = 24.dp)) {
        if (!worker.tasksHidden) item {
            SummaryTiles(listOf(
                Tile("${worker.load.inProgress}", "В работе", Tone.ACTIVE),
                Tile("${worker.load.active}", "Всего"),
                Tile("${worker.load.overdue}", "Истёк срок", Tone.OVERDUE),
                Tile("${worker.load.awaitingReview}", "Проверка", Tone.REVIEW),
            ))
        }
        if (pending.isNotEmpty()) item { Column(padded) { PendingCommands(pending, onDropPending) } }
        item {
            Column(padded) {
                Panel {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text("Специальности", Modifier.weight(1f), color = p.muted, fontSize = 13.sp)
                        if (canManage) TextButton(onClick = { specialties = true }, enabled = !busy && specialtiesCatalog.isNotEmpty(),
                            modifier = Modifier.heightIn(min = 40.dp).testTag("worker_specialties")) { Text("Изменить", fontWeight = FontWeight.SemiBold) }
                    }
                    if (worker.specialties.isEmpty()) Text("Не указаны", Modifier.padding(bottom = 10.dp), color = p.muted, fontSize = 16.sp)
                    else FlowRow(Modifier.padding(top = 2.dp, bottom = 12.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        worker.specialties.forEach { SpecialtyChip(it.label) }
                    }
                }
            }
        }
        if (canReach || canSchedule) item {
            Column(padded, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle(if (canReach) "Связь" else "Отсутствие")
                if (canReach) Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    listOf("available" to "На связи", "offline" to "Не на связи").forEach { (code, label) ->
                        val on = worker.manualAvailability == code
                        Box(Modifier.weight(1f).heightIn(min = 44.dp).clip(RoundedCornerShape(10.dp)).background(if (on) p.ink else Color.Transparent)
                            .clickable(enabled = !busy && !on) { onAvailability(code) }.testTag("worker_availability_$code"), contentAlignment = Alignment.Center) {
                            Text(label, color = if (on) p.canvas else if (busy) p.muted else p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
                if (canSchedule) AbsenceList(withUnsent(card.absences, pending), enabled = !busy, onAbsenceEnd, onAbsenceRemove)
                if (canSchedule) Button(onClick = { absence = true }, enabled = !busy, modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp).testTag("worker_absence"), shape = RoundedCornerShape(14.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent)) { Text("Отпуск или больничный…", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        // Вход в приложение без пароля: мастер показывает QR и 8 цифр, исполнитель сканирует (Core docs/worker-login-code.md).
        if (canManage && worker.active) item { Column(padded) { WorkerLoginCodeRow(enabled = !busy, onClick = onLoginCode) } }
        item {
            Column(padded, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                SectionTitle("Каналы связи")
                Panel {
                    worker.channels.forEachIndexed { index, channel ->
                        if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                        Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("worker_channel_${channel.kind}")) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(channel.label, Modifier.weight(1f), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                                if (channel.linked) StatusPill("Подключён", Tone.DONE)
                                else Text("Не подключён", color = p.muted, fontSize = 13.sp)
                            }
                            channel.lastError?.let { Text(it, Modifier.padding(top = 4.dp), color = p.danger, fontSize = 13.sp) }
                            if (canManage && channel.linked && channel.kind in setOf("max", "vk")) Row(Modifier.padding(top = 2.dp)) {
                                TextButton(onClick = { onTestChannel(channel.kind) }, enabled = !busy, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Проверить", fontWeight = FontWeight.SemiBold) }
                                Spacer(Modifier.width(16.dp))
                                TextButton(onClick = { onUnlinkChannel(channel.kind) }, enabled = !busy, contentPadding = PaddingValues(horizontal = 0.dp)) { Text("Отвязать", color = p.danger, fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                    if (worker.channels.isEmpty()) Text("Каналов нет", Modifier.padding(vertical = 10.dp), color = p.muted, fontSize = 15.sp)
                }
            }
        }
        // Занятость могли не показать, а сами заявки видны: тогда список остаётся с заголовком.
        if (!worker.tasksHidden || card.applications.isNotEmpty()) item {
            SectionTitle("Заявки · ${card.applications.size}", padded) {
                if (canHandOut && card.applications.any { it.transferable }) TextButton(onClick = { transfer = true }, enabled = !busy && peers.isNotEmpty(),
                    modifier = Modifier.testTag("worker_transfer")) { Text("Передать…", fontWeight = FontWeight.SemiBold) }
            }
        }
        if (!worker.tasksHidden && card.applications.isEmpty()) item { EmptyNote("Открытых заявок нет.") }
        items(card.applications, key = { "app-${it.id}" }) { application ->
            Column(padded.staffCard().clip(CardShape).then(if (onOpenApplication == null) Modifier else Modifier.clickable(enabled = !busy) { onOpenApplication(application.id) })
                .padding(14.dp).testTag("worker_application_${application.id}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(application.publicNumber, color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    if (application.overdue) { Spacer(Modifier.width(8.dp)); Text("Срок истёк", color = p.danger, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
                    Spacer(Modifier.weight(1f))
                    if (application.status.isNotBlank()) StatusPill(statusRu(application.status), applicationTone(application.status))
                }
                Text(application.topic, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                val footer = listOfNotNull(application.dueAt?.let { "Срок: ${formatWorkDeadline(it)}" }, "передать нельзя".takeIf { !application.transferable })
                if (footer.isNotEmpty()) Text(footer.joinToString("  ·  "), color = if (application.overdue) p.danger else p.muted, fontSize = 13.sp)
            }
        }
    }
    }
    if (loginCode != null) WorkerLoginCodeDialog(worker.name, loginCode, busy, onNewCode = onLoginCode, onDismiss = onCloseLoginCode)
    if (absence) AbsenceDialog(worker.name, onDismiss = { absence = false }, onSave = { kind, from, to, note -> absence = false; onAbsence(kind, from, to, note) })
    if (specialties) SpecialtiesDialog(specialtiesCatalog, worker.specialties.map { it.code }.toSet(), onDismiss = { specialties = false },
        onSave = { codes -> specialties = false; onSpecialties(codes) })
    if (transfer) TransferDialog(card, peers.filter { it.id != worker.id }, onDismiss = { transfer = false },
        onTransfer = { target, ids -> transfer = false; onTransfer(target, ids) })
}

private fun statusRu(status: String) = when (status) {
    "new" -> "Новая"; "in_progress" -> "В работе"; "needs_clarification" -> "Уточнение"; "awaiting_review" -> "На проверке"; else -> status
}

internal val RU_DATE: DateTimeFormatter = DateTimeFormatter.ofPattern("dd.MM.yyyy")

/** «ДД.ММ.ГГГГ» → «ГГГГ-ММ-ДД» или null. */
fun parseRuDate(text: String): String? = runCatching { LocalDate.parse(text.trim(), RU_DATE).toString() }.getOrNull()

/** Окно выбора в общем стиле: заголовок 19 sp, поверхность палитры, главная кнопка залита акцентом. */
@Composable
internal fun StaffDialog(
    title: String, onDismiss: () -> Unit, confirm: String, confirmEnabled: Boolean, confirmTag: String, onConfirm: () -> Unit, content: @Composable () -> Unit,
) {
    val p = staffPalette
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = p.surface, shape = RoundedCornerShape(24.dp),
        title = { Text(title, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = { content() },
        confirmButton = {
            Button(onClick = onConfirm, enabled = confirmEnabled, modifier = Modifier.heightIn(min = 44.dp).testTag(confirmTag), shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent)) { Text(confirm, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена", color = p.ink) } },
    )
}

/** Строка выбора: подсветка мягким акцентом, как в шторке назначения. */
@Composable
private fun ChoiceRow(selected: Boolean, enabled: Boolean = true, tag: String, onClick: () -> Unit, content: @Composable () -> Unit) {
    val p = staffPalette
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) p.accentSoft else Color.Transparent).clickable(enabled = enabled, onClick = onClick)
        .padding(horizontal = 10.dp, vertical = 10.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) { content() }
}

@Composable
private fun AbsenceDialog(name: String, onDismiss: () -> Unit, onSave: (kind: String, from: String, to: String, note: String) -> Unit) {
    val p = staffPalette
    var kind by remember { mutableStateOf("leave") }
    var from by remember { mutableStateOf(LocalDate.now().format(RU_DATE)) }
    var to by remember { mutableStateOf(LocalDate.now().plusDays(6).format(RU_DATE)) }
    var note by rememberSaveable { mutableStateOf("") }
    val fromIso = parseRuDate(from); val toIso = parseRuDate(to)
    val problem = when {
        fromIso == null || toIso == null -> "Даты в виде ДД.ММ.ГГГГ"
        toIso < fromIso -> "«По» не раньше «с»"
        else -> null
    }
    StaffDialog("Отсутствие", onDismiss, "Сохранить", problem == null, "absence_save", onConfirm = { onSave(kind, fromIso!!, toIso!!, note.trim()) }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(name, color = p.muted, fontSize = 14.sp)
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp)).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                listOf("leave" to "Отпуск", "sick" to "Больничный").forEach { (code, label) ->
                    val on = kind == code
                    Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(9.dp)).background(if (on) p.ink else Color.Transparent).clickable { kind = code }
                        .testTag("absence_kind_$code"), contentAlignment = Alignment.Center) {
                        Text(label, color = if (on) p.canvas else p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
            val fieldShape = RoundedCornerShape(12.dp)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(from, { from = it.take(10) }, label = { Text("С") }, placeholder = { Text("ДД.ММ.ГГГГ") }, singleLine = true, shape = fieldShape,
                    modifier = Modifier.weight(1f).testTag("absence_from"))
                OutlinedTextField(to, { to = it.take(10) }, label = { Text("По, включительно") }, placeholder = { Text("ДД.ММ.ГГГГ") }, singleLine = true, shape = fieldShape,
                    modifier = Modifier.weight(1f).testTag("absence_to"))
            }
            OutlinedTextField(note, { note = it.take(300) }, label = { Text("Комментарий (необязательно)") }, shape = fieldShape, modifier = Modifier.fillMaxWidth())
            problem?.let { Text(it, color = p.danger, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun SpecialtiesDialog(catalog: List<StaffSpecialty>, current: Set<String>, onDismiss: () -> Unit, onSave: (List<String>) -> Unit) {
    val p = staffPalette
    var chosen by remember { mutableStateOf(current) }
    StaffDialog("Специальности", onDismiss, "Сохранить", true, "specialties_save", onConfirm = { onSave(catalog.map { it.code }.filter { it in chosen }) }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            catalog.forEach { item ->
                val on = item.code in chosen
                ChoiceRow(on, enabled = on || chosen.size < 9, tag = "specialty_${item.code}", onClick = { chosen = if (on) chosen - item.code else chosen + item.code }) {
                    Checkbox(checked = on, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = p.accent)); Spacer(Modifier.width(10.dp))
                    Text(item.label, color = p.ink, fontSize = 16.sp)
                }
            }
            Text("Выбрано ${chosen.size} из 9 возможных", Modifier.padding(top = 6.dp, start = 10.dp), color = p.muted, fontSize = 13.sp)
        }
    }
}

@Composable
private fun TransferDialog(card: StaffWorkerCard, peers: List<StaffWorker>, onDismiss: () -> Unit, onTransfer: (Long, List<Long>?) -> Unit) {
    val p = staffPalette
    val transferable = card.applications.filter { it.transferable }
    var target by remember { mutableStateOf(peers.firstOrNull { it.assignable }?.id) }
    var chosen by remember { mutableStateOf(transferable.map { it.id }.toSet()) }
    StaffDialog("Передать заявки", onDismiss, "Передать", target != null && chosen.isNotEmpty(), "transfer_confirm",
        onConfirm = { onTransfer(target!!, if (chosen.size == transferable.size) null else chosen.toList()) }) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("Кому", Modifier.padding(start = 10.dp, bottom = 4.dp), color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            peers.sortedWith(compareBy<StaffWorker> { !it.assignable }.thenBy { it.name }).forEach { peer ->
                ChoiceRow(target == peer.id, tag = "transfer_target_${peer.id}", onClick = { target = peer.id }) {
                    InitialsAvatar(peer.name, 40.dp, peer.stateTone())
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(peer.name, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(peer.stateText(), color = if (peer.assignable) p.muted else p.warning, fontSize = 13.sp)
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Какие заявки", Modifier.padding(start = 10.dp, bottom = 4.dp), color = p.muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            transferable.forEach { application ->
                val on = application.id in chosen
                ChoiceRow(on, tag = "transfer_application_${application.id}", onClick = { chosen = if (on) chosen - application.id else chosen + application.id }) {
                    Checkbox(checked = on, onCheckedChange = null, colors = CheckboxDefaults.colors(checkedColor = p.accent)); Spacer(Modifier.width(10.dp))
                    Column {
                        Text(application.publicNumber, color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Text(application.topic, color = p.ink, fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

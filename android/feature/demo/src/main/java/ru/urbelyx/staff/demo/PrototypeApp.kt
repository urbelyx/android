package ru.urbelyx.staff.demo

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffColors
import ru.urbelyx.staff.design.StaffInfoBlock
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StaffArea
import ru.urbelyx.staff.design.StaffBottomNavigation
import ru.urbelyx.staff.design.StaffSectionHeader
import ru.urbelyx.staff.design.StaffSpacing
import ru.urbelyx.staff.design.StaffStatusTag
import ru.urbelyx.staff.design.StatusTone

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrototypeApp(onExit: () -> Unit) {
    val repository = remember { SyntheticDemoRepository() }
    val data = repository.state
    var roleMenu by remember { mutableStateOf(false) }
    var showResetDialog by remember { mutableStateOf(false) }
    val title = when (data.morePage) {
        MorePage.NOTICES -> "Уведомления"
        MorePage.SYNC -> "Отправка действий"
        MorePage.PROFILE -> "Профиль"
        null -> data.area.label
    }

    MaterialTheme(
        colorScheme = MaterialTheme.colorScheme.copy(primary = StaffColors.Teal, onPrimary = androidx.compose.ui.graphics.Color.White, background = StaffColors.Canvas, surface = androidx.compose.ui.graphics.Color.White, onSurface = StaffColors.Ink),
    ) {
        Scaffold(
            containerColor = StaffColors.Canvas,
            topBar = {
                TopAppBar(
                    title = {
                        Text(title, color = StaffColors.Ink, fontWeight = FontWeight.Bold, fontSize = 19.sp, maxLines = 1)
                    },
                    navigationIcon = {
                        val isBack = data.morePage != null || data.selectedWorkId != null
                        IconButton(onClick = if (isBack) repository::back else onExit, modifier = Modifier.semantics { contentDescription = if (isBack) "Назад" else "Закрыть демо" }) {
                            Text(if (isBack) "←" else "×", fontSize = 24.sp, fontWeight = FontWeight.Medium)
                        }
                    },
                    actions = {
                        Box {
                            TextButton(onClick = { roleMenu = true }, modifier = Modifier.testTag("role_picker")) {
                                Text("${data.role.shortLabel()} ▾", maxLines = 1, color = StaffColors.Ink)
                            }
                            DropdownMenu(expanded = roleMenu, onDismissRequest = { roleMenu = false }) {
                                DemoRole.entries.forEach { role ->
                                    DropdownMenuItem(
                                        text = { Text(role.label) },
                                        onClick = { repository.selectRole(role); roleMenu = false },
                                    )
                                }
                            }
                        }
                    },
                )
            },
            bottomBar = {
                StaffBottomNavigation(
                    selected = StaffArea.entries.first { it.name == data.area.name },
                    onSelect = { selected -> repository.navigate(DemoArea.valueOf(selected.name)) },
                )
            },
        ) { insets ->
            Column(Modifier.fillMaxSize().padding(insets)) {
                DemoNoticeBanner(data.online)
                data.notice?.let { StaffMessage(it, StatusTone.SUCCESS); Spacer(Modifier.height(8.dp)) }
                when {
                    data.selectedWorkId != null -> WorkDetails(data, repository)
                    data.morePage != null -> MoreDetail(data, repository, showResetDialog = { showResetDialog = true })
                    else -> when (data.area) {
                        DemoArea.HOME -> HomeScreen(data, repository)
                        DemoArea.WORK -> WorkScreen(data, repository)
                        DemoArea.OBJECTS -> ObjectsScreen(data, repository)
                        DemoArea.MESSAGES -> MessagesScreen(data, repository)
                        DemoArea.MORE -> MoreScreen(data, repository)
                    }
                }
            }
        }
    }

    if (showResetDialog) {
        AlertDialog(
            onDismissRequest = { showResetDialog = false },
            title = { Text("Сбросить учебные данные?") },
            text = { Text("Будут удалены только данные учебного режима.") },
            confirmButton = { TextButton(onClick = { repository.reset(); showResetDialog = false }) { Text("Сбросить") } },
            dismissButton = { TextButton(onClick = { showResetDialog = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun DemoNoticeBanner(online: Boolean) {
    Surface(color = if (online) androidx.compose.ui.graphics.Color(0xFFEAF2F2) else androidx.compose.ui.graphics.Color(0xFFFFF4DD)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
            StaffStatusTag(if (online) "Учебный режим" else "Нет связи", if (online) StatusTone.INFO else StatusTone.WARNING)
            Spacer(Modifier.width(7.dp))
            Text("Учебные данные", color = StaffColors.Muted, fontSize = 11.sp)
        }
    }
}

@Composable
private fun HomeScreen(data: DemoSnapshot, repository: SyntheticDemoRepository) {
    val listState = remember(data.role) { LazyListState() }
    val personalWorks = data.works.filter { data.role != DemoRole.EXECUTOR || it.assignee == "Алексей Петров" }
    val attention = when (data.role) {
        DemoRole.EXECUTOR -> personalWorks.filter { it.status == "Назначена" || it.status == "На доработке" || it.overdue }
        DemoRole.MASTER -> data.works.filter { it.status == "Назначена" || it.status == "На доработке" || it.overdue }
        DemoRole.DISPATCHER -> data.works.filter { it.status == "Новое" || it.status == "На проверке" || it.overdue }
        DemoRole.MANAGER -> data.works.filter { it.overdue || it.status == "На доработке" || it.status == "На проверке" }
    }.sortedWith(compareByDescending<DemoWork> { it.overdue }.thenBy { it.updatedOrder })
    val latest = data.works.maxByOrNull { it.updatedOrder }
    val assigned = personalWorks.count { it.status == "Назначена" }
    val newCases = data.works.count { it.status == "Новое" }
    val active = personalWorks.count { it.status == "В работе" }
    val overdue = personalWorks.count { it.overdue }
    val returned = personalWorks.count { it.status == "На доработке" }
    val unassigned = data.works.count { it.assignee == "Не назначено" }
    val review = data.works.count { it.status == "На проверке" }
    val headline = when (data.role) {
        DemoRole.EXECUTOR -> "Моя смена"
        DemoRole.MASTER -> "Работа участка"
        DemoRole.DISPATCHER -> "Сводка АДС"
        DemoRole.MANAGER -> "Контроль подразделения"
    }
    LazyColumn(state = listState, modifier = Modifier.fillMaxSize().testTag("home_list"), contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            StaffSectionHeader(headline, "Сегодня · ${data.role.label}")
            Spacer(Modifier.height(2.dp))
            RoleMetrics(data.role, assigned, active, overdue, returned, data.operations.size, unassigned, review, data.works.count { it.status != "Принята диспетчером" }, newCases)
        }
        item {
            StaffSectionHeader("Требуют внимания", "${attention.size} рабочих записей")
            Spacer(Modifier.height(2.dp))
            if (attention.isEmpty()) {
                StaffMessage("Срочных действий нет. Проверьте рабочую очередь позже.", StatusTone.SUCCESS)
            } else {
                attention.take(2).forEach { work ->
                    WorkCard(work, onClick = { repository.openWork(work.id) })
                }
            }
        }
        item {
            StaffSectionHeader("Последнее обновление", latest?.let { "${it.id} · ${it.address}" } ?: "Нет записей")
            Spacer(Modifier.height(2.dp))
            if (latest == null) StaffMessage("Здесь появятся последние изменения по вашим работам.", StatusTone.INFO)
            else WorkCard(latest, onClick = { repository.openWork(latest.id) }, tag = "latest_work_card")
        }
        item {
            Button(onClick = { repository.navigate(DemoArea.WORK) }, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("home_open_work"), shape = RoundedCornerShape(12.dp)) {
                Text(if (data.role == DemoRole.EXECUTOR) "Мои работы" else "Открыть рабочую очередь")
            }
        }
    }
}

@Composable
private fun RoleMetrics(role: DemoRole, assigned: Int, active: Int, overdue: Int, returned: Int, pendingSync: Int, unassigned: Int, review: Int, open: Int, newCases: Int) {
    val cards = when (role) {
        DemoRole.EXECUTOR -> listOf("Назначено" to assigned, "В работе" to active, "Возврат" to returned, "Просрочено" to overdue)
        DemoRole.MASTER -> listOf("Открыто" to open, "В работе" to active, "Не назначено" to unassigned, "Просрочено" to overdue)
        DemoRole.DISPATCHER -> listOf("Новые" to newCases, "На проверке" to review, "Возвраты" to returned, "Просрочено" to overdue)
        DemoRole.MANAGER -> listOf("Открыто" to open, "В работе" to active, "Возвраты" to returned, "Просрочено" to overdue)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cards.take(2).forEach { (label, value) -> Metric(label, value.toString(), Modifier.weight(1f)) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            cards.drop(2).forEach { (label, value) -> Metric(label, value.toString(), Modifier.weight(1f)) }
        }
        if (pendingSync > 0) StaffMessage("Нет связи: действий ждут отправки — $pendingSync", StatusTone.WARNING)
    }
}

@Composable
private fun Metric(label: String, value: String, modifier: Modifier = Modifier) {
    // Same tile as SummaryTiles in core:design: thin border, value coloured by meaning.
    val p = ru.urbelyx.staff.design.ui.staffPalette
    val tone = when {
        label.startsWith("Просроч") -> p.danger
        label.startsWith("Возврат") -> p.warning
        label == "В работе" -> p.accent
        label == "На проверке" -> p.review
        label == "Не назначено" -> p.warning
        else -> p.ink
    }
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = tone)
        Text(label, fontSize = 11.sp, lineHeight = 14.sp, color = p.muted)
    }
}

@Composable
private fun WorkScreen(data: DemoSnapshot, repository: SyntheticDemoRepository) {
    var filter by remember(data.role) { mutableStateOf(WorkFilter.ALL) }
    var kindFilter by remember(data.role) { mutableStateOf(WorkKind.ALL) }
    val roleWorks = if (data.role == DemoRole.EXECUTOR) data.works.filter { it.assignee == "Алексей Петров" } else data.works
    val statusFiltered = when (filter) {
        WorkFilter.ALL -> roleWorks
        WorkFilter.ACTIVE -> roleWorks.filter { it.status == "В работе" }
        WorkFilter.ATTENTION -> roleWorks.filter { it.status == "На проверке" || it.status == "На доработке" || it.overdue }
    }
    val filtered = when (kindFilter) {
        WorkKind.ALL -> statusFiltered
        WorkKind.APPLICATION -> statusFiltered.filter { it.kind == "Заявка" }
        WorkKind.APPEAL -> statusFiltered.filter { it.kind == "Обращение" }
        WorkKind.TASK -> statusFiltered.filter { it.kind == "Поручение" }
    }
    LazyColumn(Modifier.testTag("work_list"), contentPadding = PaddingValues(StaffSpacing.page), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            StaffSectionHeader("Рабочая очередь", when (data.role) {
                DemoRole.EXECUTOR -> "Учебная очередь исполнителя"
                DemoRole.MASTER -> "Учебная очередь мастера"
                DemoRole.DISPATCHER -> "Учебные обращения и отчёты"
                DemoRole.MANAGER -> "Учебный обзор подразделения"
            })
            Spacer(Modifier.height(10.dp))
            KindFilterRow(kindFilter, onFilter = { kindFilter = it })
            Spacer(Modifier.height(5.dp))
            FilterRow(data.role, filter = filter, onFilter = { filter = it })
        }
        if (data.loadFailure != null) item {
            StaffMessage(data.loadFailure, StatusTone.DANGER)
            OutlinedButton(onClick = repository::retryLoad, modifier = Modifier.fillMaxWidth().testTag("demo_retry_queue")) { Text("Повторить загрузку") }
        } else if (filtered.isEmpty()) item { StaffMessage("По этому фильтру работ нет. Очередь доступна после обновления списка.", StatusTone.INFO) }
        if (data.loadFailure == null) items(filtered, key = { it.id }) { item -> WorkCard(item, onClick = { repository.openWork(item.id) }) }
    }
}

private enum class WorkFilter { ALL, ACTIVE, ATTENTION }
private enum class WorkKind { ALL, APPLICATION, APPEAL, TASK }

@Composable
private fun KindFilterRow(selected: WorkKind, onFilter: (WorkKind) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        listOf(
            WorkKind.ALL to "Все записи",
            WorkKind.APPLICATION to "Заявки",
            WorkKind.APPEAL to "Обращения",
            WorkKind.TASK to "Поручения",
        ).forEach { (kind, label) ->
            FilterChip(selected == kind, onClick = { onFilter(kind) }, label = { Text(label) }, modifier = Modifier.testTag("kind_${kind.name.lowercase()}"))
        }
    }
}

@Composable
private fun FilterRow(role: DemoRole, filter: WorkFilter, onFilter: (WorkFilter) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        FilterChip(selected = filter == WorkFilter.ALL, onClick = { onFilter(WorkFilter.ALL) }, label = { Text("Все") }, modifier = Modifier.testTag("filter_all"))
        FilterChip(selected = filter == WorkFilter.ACTIVE, onClick = { onFilter(WorkFilter.ACTIVE) }, label = { Text(if (role == DemoRole.DISPATCHER) "В работе" else "Активные") }, modifier = Modifier.testTag("filter_active"))
        FilterChip(selected = filter == WorkFilter.ATTENTION, onClick = { onFilter(WorkFilter.ATTENTION) }, label = { Text("Требуют внимания") }, modifier = Modifier.testTag("filter_attention"))
    }
}

@Composable
private fun WorkCard(work: DemoWork, onClick: () -> Unit, tag: String = "work_${work.id}") {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = ru.urbelyx.staff.design.ui.staffPalette.surface),
        border = androidx.compose.foundation.BorderStroke(1.dp, ru.urbelyx.staff.design.ui.staffPalette.line),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(work.id, Modifier.weight(1f), color = StaffColors.Muted, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                StaffStatusTag(work.status, toneFor(work.status))
            }
            Spacer(Modifier.height(7.dp))
            Text(work.title, color = StaffColors.Ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(4.dp))
            Text(work.address, color = StaffColors.Ink.copy(alpha = .8f), fontSize = 14.sp)
            Text("${work.kind} · ${work.assignee}", color = StaffColors.Muted, fontSize = 13.sp)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Срок: ${work.deadline}", Modifier.weight(1f), color = if (work.overdue) StaffColors.Danger else StaffColors.Muted, fontSize = 13.sp, maxLines = 1, softWrap = false, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                if (work.overdue) StaffStatusTag("Просрочено", StatusTone.DANGER)
            }
        }
    }
}

@Composable
private fun WorkDetails(data: DemoSnapshot, repository: SyntheticDemoRepository) {
    val work = data.works.find { it.id == data.selectedWorkId } ?: return
    LazyColumn(Modifier.fillMaxSize().testTag("work_detail_list"), contentPadding = PaddingValues(StaffSpacing.page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        item {
            TextButton(onClick = repository::back) { Text("‹ К очереди") }
            Text(work.id, color = StaffColors.Teal, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(5.dp))
            Text(work.title, color = StaffColors.Ink, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(7.dp))
            StaffStatusTag(work.status, toneFor(work.status))
            Spacer(Modifier.height(12.dp))
            StaffInfoBlock("Адрес", work.address)
            StaffInfoBlock("Срок", "${work.deadline}${if (work.overdue) " · просрочено" else ""}")
            StaffInfoBlock("Ответственный", work.assignee)
            StaffInfoBlock("Тип записи", "${work.kind} · учебная запись")
            Text("История действий", fontWeight = FontWeight.Bold, color = StaffColors.Ink)
            data.events.take(4).forEach { Text("• ${it.time} — ${it.text}", Modifier.padding(top = 4.dp), color = StaffColors.Muted, fontSize = 12.sp) }
        }
        when (data.role) {
            DemoRole.EXECUTOR -> item {
                val isAssignedHere = work.assignee == "Алексей Петров"
                Button(onClick = { repository.startWork(work.id) }, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_start"), enabled = isAssignedHere && work.status == "Назначена") { Text("Начать работу") }
                var report by remember(work.id) { mutableStateOf("") }
                OutlinedTextField(
                    value = report,
                    onValueChange = { report = it.take(500) },
                    modifier = Modifier.fillMaxWidth().testTag("demo_report_field"),
                    label = { Text("Результат выполнения") },
                    placeholder = { Text("Опишите выполненную работу") },
                    minLines = 3,
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    shape = RoundedCornerShape(14.dp),
                )
                OutlinedButton(onClick = { repository.submitReport(work.id) }, enabled = isAssignedHere && work.status == "В работе" && report.trim().length >= 5, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_submit_report")) { Text("Отправить на проверку") }
            }
            DemoRole.MASTER -> item {
                Text("Текущий исполнитель: ${work.assignee}", color = StaffColors.Muted)
                Button(onClick = { repository.assign(work.id) }, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_assign")) { Text("Назначить другого работника") }
            }
            DemoRole.DISPATCHER -> item {
                Button(onClick = { repository.routeAppeal(work.id) }, enabled = work.kind == "Обращение" && work.status == "Новое", modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_route")) { Text("Направить в ЖЭУ") }
                if (work.status == "На проверке") {
                    Button(onClick = { repository.review(work.id, true) }, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_accept")) { Text("Принять отчёт") }
                    OutlinedButton(onClick = { repository.review(work.id, false) }, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_return")) { Text("Вернуть на доработку") }
                }
            }
            DemoRole.MANAGER -> item {
                StaffMessage("В учебном режиме доступен обзор участка. Назначения работников здесь не выполняются.", StatusTone.INFO)
                Button(onClick = { repository.navigate(DemoArea.OBJECTS) }, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight)) { Text("Перейти к объектам") }
            }
        }
    }
}

@Composable
private fun ObjectsScreen(data: DemoSnapshot, repository: SyntheticDemoRepository) {
    LazyColumn(Modifier.fillMaxSize().testTag("objects_list"), contentPadding = PaddingValues(StaffSpacing.page), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        item {
            StaffSectionHeader("Объекты и дома", "Учебные дома и адреса")
            Spacer(Modifier.height(9.dp))
            StaffMessage("Осмотры и дефекты показаны для обучения и не попадут в рабочие заявки.", StatusTone.WARNING)
        }
        itemsIndexed(data.houses, key = { _, house -> house.id }) { index, house ->
            val houseInspections = data.inspections.filter { it.houseId == house.id }
            val houseDefects = data.defects.filter { it.houseId == house.id }
            Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White), shape = RoundedCornerShape(16.dp)) {
                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                    Text(house.address, fontWeight = FontWeight.SemiBold, color = StaffColors.Ink, fontSize = 16.sp, lineHeight = 21.sp)
                    Text("Осмотров: ${houseInspections.size} · дефектов: ${houseDefects.size}", Modifier.testTag("demo_house_stats_$index"), color = StaffColors.Muted, fontSize = 12.sp)
                    if (data.role == DemoRole.MANAGER || data.role == DemoRole.MASTER) {
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            OutlinedButton(onClick = { repository.addInspection(house.id) }, modifier = Modifier.fillMaxWidth().testTag("demo_inspection_$index")) { Text("Новый осмотр") }
                            Button(onClick = { repository.addDefect(house.id) }, modifier = Modifier.fillMaxWidth().testTag("demo_defect_$index")) { Text("Зафиксировать дефект") }
                        }
                    }
                    houseInspections.forEach { Text("Осмотр · ${it.room}: ${it.result}", Modifier.padding(top = 7.dp), color = StaffColors.Muted, fontSize = 12.sp, lineHeight = 17.sp) }
                    houseDefects.forEach { Text("Дефект · ${it.title}", Modifier.padding(top = 5.dp), color = StaffColors.Warning, fontSize = 12.sp) }
                }
            }
        }
    }
}

@Composable
private fun MessagesScreen(data: DemoSnapshot, repository: SyntheticDemoRepository) {
    var draft by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(StaffSpacing.page), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StaffSectionHeader("Рабочие сообщения", "Учебный диалог. Сообщения не отправляются.")
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(data.messages) { message ->
                Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White), shape = RoundedCornerShape(14.dp)) {
                    Column(Modifier.fillMaxWidth().padding(14.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(message.from, Modifier.weight(1f), fontWeight = FontWeight.SemiBold, color = StaffColors.Ink)
                            if (message.unread) StaffStatusTag("Новое", StatusTone.INFO)
                        }
                        Text(message.text, Modifier.padding(top = 5.dp), color = StaffColors.Muted, fontSize = 13.sp)
                    }
                }
            }
        }
        OutlinedTextField(draft, { draft = it.take(300) }, Modifier.fillMaxWidth(), label = { Text("Сообщение") }, singleLine = true)
        Button(onClick = { repository.sendMessage(draft); draft = "" }, enabled = draft.isNotBlank(), modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_send_message")) { Text("Добавить сообщение") }
    }
}

@Composable
private fun MoreScreen(data: DemoSnapshot, repository: SyntheticDemoRepository) {
    Column(Modifier.fillMaxSize().padding(StaffSpacing.page), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        StaffSectionHeader("Сервисы сотрудника", "Выберите раздел рабочего инструмента")
        MoreRow("Уведомления", "Непрочитано: ${data.unreadNotices}", "more_notices") { repository.openMore(MorePage.NOTICES) }
        MoreRow("Отправка действий", "Учебных действий ждут отправки: ${data.operations.size}", "more_sync") { repository.openMore(MorePage.SYNC) }
        MoreRow("Профиль и данные", "Учебный режим · ${data.role.label}", "more_profile") { repository.openMore(MorePage.PROFILE) }
    }
}

@Composable
private fun MoreRow(title: String, detail: String, tag: String, onClick: () -> Unit) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick).testTag(tag), colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White), shape = RoundedCornerShape(15.dp)) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontWeight = FontWeight.SemiBold, color = StaffColors.Ink)
            Text(detail, Modifier.padding(top = 4.dp), color = StaffColors.Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun MoreDetail(data: DemoSnapshot, repository: SyntheticDemoRepository, showResetDialog: () -> Unit) {
    when (data.morePage) {
        MorePage.NOTICES -> Column(Modifier.fillMaxSize().padding(StaffSpacing.page), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StaffSectionHeader("Уведомления", "Непрочитано: ${data.unreadNotices}")
            data.messages.take(3).forEach { StaffMessage("${it.from}: ${it.text}", if (it.unread) StatusTone.WARNING else StatusTone.INFO) }
            Button(onClick = repository::markAllRead, modifier = Modifier.fillMaxWidth().testTag("demo_mark_all_read")) { Text("Прочитать все") }
        }
        MorePage.SYNC -> SyncScreen(data, repository)
        MorePage.PROFILE -> Column(Modifier.fillMaxSize().padding(StaffSpacing.page), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            StaffSectionHeader("Профиль", "Текущий сценарий: ${data.role.label}")
            StaffInfoBlock("Режим", "Учебный")
            StaffInfoBlock("Учебные данные", "Очищаются при закрытии приложения и не затрагивают рабочие заявки.")
            Button(onClick = showResetDialog, modifier = Modifier.fillMaxWidth().testTag("demo_reset")) { Text("Сбросить учебные данные") }
        }
        null -> Unit
    }
}

@Composable
private fun SyncScreen(data: DemoSnapshot, repository: SyntheticDemoRepository) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(StaffSpacing.page).testTag("sync_content"), verticalArrangement = Arrangement.spacedBy(11.dp)) {
        StaffSectionHeader("Отправка действий", "Проверка работы без связи")
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected = data.online, onClick = { repository.setOnline(true) }, label = { Text("Сеть есть") }, modifier = Modifier.testTag("demo_online"))
            FilterChip(selected = !data.online, onClick = { repository.setOnline(false) }, label = { Text("Нет связи") }, modifier = Modifier.testTag("demo_offline"))
        }
        Text("Операций ожидают отправки: ${data.operations.size}", color = StaffColors.Ink, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = repository::showEmptyQueue, modifier = Modifier.weight(1f).testTag("demo_empty_queue")) { Text("Пустой список") }
            OutlinedButton(onClick = repository::simulateLoadFailure, modifier = Modifier.weight(1f).testTag("demo_load_error")) { Text("Ошибка загрузки") }
        }
        if (data.works.isEmpty()) OutlinedButton(onClick = repository::restoreQueue, modifier = Modifier.fillMaxWidth().testTag("demo_restore_queue")) { Text("Восстановить учебные данные") }
        data.loadFailure?.let { StaffMessage(it, StatusTone.DANGER) }
        if (data.operations.isEmpty()) StaffMessage("Пока нет действий для отправки. Отключите связь и сохраните отчёт, чтобы проверить этот режим.", StatusTone.INFO)
        data.operations.forEach { operation ->
            Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White), shape = RoundedCornerShape(14.dp)) {
                Column(Modifier.fillMaxWidth().padding(13.dp)) {
                    Text(operation.title, color = StaffColors.Ink, fontSize = 13.sp)
                    StaffStatusTag(if (operation.conflict) "Конфликт" else "Ожидает отправки", if (operation.conflict) StatusTone.DANGER else StatusTone.WARNING)
                    if (operation.conflict) {
                        Row {
                            TextButton(onClick = { repository.resolveConflict(true) }, modifier = Modifier.testTag("demo_keep_draft")) { Text("Сохранить для повтора") }
                            TextButton(onClick = { repository.resolveConflict(false) }, modifier = Modifier.testTag("demo_drop_conflict")) { Text("Удалить") }
                        }
                    }
                }
            }
        }
        OutlinedButton(onClick = repository::simulateConflict, enabled = data.operations.isNotEmpty(), modifier = Modifier.fillMaxWidth().testTag("demo_conflict")) { Text("Проверить изменение заявки") }
        Button(onClick = repository::sync, enabled = data.online && data.operations.isNotEmpty() && data.operations.none { it.conflict }, modifier = Modifier.fillMaxWidth().height(StaffSpacing.controlHeight).testTag("demo_sync_now")) { Text("Обработать учебные действия") }
        Text("Учебная очередь очищается при закрытии приложения и не отправляет реальные данные.", color = StaffColors.Muted, fontSize = 12.sp, lineHeight = 17.sp)
    }
}

private fun toneFor(status: String) = when (status) {
    "Назначена", "Передано в ЖЭУ" -> StatusTone.INFO
    "В работе" -> StatusTone.ACTIVE
    "На проверке" -> StatusTone.REVIEW
    "На доработке", "Ожидает отправки" -> StatusTone.WARNING
    "Принята диспетчером" -> StatusTone.SUCCESS
    else -> StatusTone.NEUTRAL
}

private fun DemoRole.shortLabel() = when (this) {
    DemoRole.EXECUTOR -> "Исполнитель"
    DemoRole.MASTER -> "Мастер"
    DemoRole.DISPATCHER -> "Оператор АДС"
    DemoRole.MANAGER -> "Начальник"
}

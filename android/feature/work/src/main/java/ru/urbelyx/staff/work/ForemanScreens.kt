package ru.urbelyx.staff.work

import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.ui.draw.clip
import ru.urbelyx.staff.design.ui.ActionBar
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.QuickFilters
import ru.urbelyx.staff.design.ui.Req
import ru.urbelyx.staff.design.ui.RequestCard
import ru.urbelyx.staff.design.ui.SummaryTiles
import ru.urbelyx.staff.design.ui.Tile
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffPalette
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.CheckCircle
import ru.urbelyx.staff.design.ui.FilterTabs
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffColors
import ru.urbelyx.staff.design.StaffInfoBlock
import ru.urbelyx.staff.design.StaffSectionHeader
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.gist
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.StaffAssignee
import ru.urbelyx.staff.offline.PendingCompletionReviewEntity

@Composable
fun ForemanDashboard(
    applications: List<ForemanApplication>, departmentName: String, loading: Boolean, error: String?,
    onOpenQueue: () -> Unit, onSelect: (ForemanApplication) -> Unit,
) {
    val context = LocalContext.current
    val active = applications.count { it.status in setOf("new", "in_progress", "needs_clarification") }
    val unassigned = applications.count { it.assigneeUserId == null }
    val awaiting = applications.count { it.status == "awaiting_review" }
    val padded = Modifier.padding(horizontal = 16.dp)
    val attention = applications.filter { it.assigneeUserId == null || it.status == "needs_clarification" || it.status == "awaiting_review" || StaffPriority.isEmergency(it.priority) }.sortedWith(foremanUrgencyOrder).take(5)
    LazyColumn(Modifier.fillMaxSize().settledTaps(null, attention.rows() + listOf(error, loading)), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp)) {
        item {
            Column(Modifier.testTag("foreman_summary"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(stringResource(R.string.staff_department_work) + " · " + departmentName.ifBlank { stringResource(R.string.staff_department) }, padded, color = staffPalette.muted, fontSize = 13.sp)
                if (loading && applications.isEmpty()) {
                    Column(padded) {
                        Text(stringResource(R.string.staff_loading_queue), color = staffPalette.muted, fontSize = 14.sp)
                        Spacer(Modifier.height(8.dp))
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth(), color = staffPalette.accent, trackColor = staffPalette.line)
                    }
                } else ru.urbelyx.staff.design.ui.SummaryTiles(listOf(
                    ru.urbelyx.staff.design.ui.Tile(active.toString(), stringResource(R.string.staff_active), Tone.ACTIVE),
                    ru.urbelyx.staff.design.ui.Tile(unassigned.toString(), stringResource(R.string.staff_without_assignee), Tone.RETURNED),
                    ru.urbelyx.staff.design.ui.Tile(awaiting.toString(), stringResource(R.string.staff_under_review), Tone.REVIEW),
                ))
            }
        }
        if (error != null) item { Column(padded) { ErrorMessage(error) } }
        item { ru.urbelyx.staff.design.ui.PrimaryButton(stringResource(R.string.staff_open_queue), onClick = onOpenQueue, modifier = padded.testTag("foreman_open_queue")) }
        item { ru.urbelyx.staff.design.ui.SectionTitle(stringResource(R.string.staff_needs_attention), padded) }
        if (loading && applications.isEmpty()) item { ru.urbelyx.staff.design.ui.EmptyState(stringResource(R.string.staff_queue_updated), stringResource(R.string.staff_loading_queue), padded) }
        else if (attention.isEmpty()) item { ru.urbelyx.staff.design.ui.EmptyState(stringResource(R.string.staff_needs_attention), stringResource(R.string.staff_no_attention_items), padded) }
        items(attention, key = { it.id }) { item -> ForemanApplicationCard(item, onClick = { onSelect(item) }) }
        if (loading && applications.isNotEmpty()) item { CircularProgressIndicator(Modifier.padding(16.dp), color = staffPalette.accent) }
    }
}

/** Shared tone of an application in the department queue. */
internal fun foremanTone(application: ForemanApplication): Tone = when {
    application.status in setOf("closed", "completed", "accepted") -> Tone.DONE
    application.status == "awaiting_review" -> Tone.REVIEW
    application.status in setOf("needs_clarification", "returned") -> Tone.RETURNED
    application.status in setOf("in_progress", "working") -> Tone.ACTIVE
    else -> Tone.NEW
}

private val queueFilters = listOf("active" to R.string.staff_active, "new" to R.string.staff_filter_new, "urgent" to R.string.staff_filter_urgent, "awaiting_review" to R.string.staff_under_review)
private val waitingFilter = ru.urbelyx.staff.network.WAITING_FILTER to R.string.staff_filter_waiting

/**
 * Department queue in the new look: summary tiles (also the former dashboard, tag foreman_summary),
 * department and quick filters, the shared request card. Tags of the previous screens are kept.
 */
@Composable
fun ForemanQueueScreen(
    applications: List<ForemanApplication>, departments: List<ru.urbelyx.staff.network.StaffDepartment>, selectedDepartmentId: Long?, loading: Boolean, error: String?,
    onDepartmentSelected: (Long) -> Unit, onRefresh: () -> Unit, onSelect: (ForemanApplication) -> Unit,
    filter: String = "active", onFilter: (String) -> Unit = {}, showDispatchFilters: Boolean = false, filterCounts: Map<String, Int> = emptyMap(),
    pendingReviews: List<PendingCompletionReviewEntity> = emptyList(), onOpenPendingReview: (PendingCompletionReviewEntity) -> Unit = {},
    aiSuggestions: List<ru.urbelyx.staff.network.AiSuggestion> = emptyList(), pendingAiIds: Set<Long> = emptySet(), aiEnabled: Boolean = true,
    onAiDecide: (ru.urbelyx.staff.network.AiSuggestion, Boolean) -> Unit = { _, _ -> }, onAiOpen: (ru.urbelyx.staff.network.AiSuggestion) -> Unit = {},
    canAssign: Boolean = false, onAssign: (ForemanApplication) -> Unit = {}, canReview: Boolean = false,
    /** Права в службе заявки; пусто — действуют canAssign и canReview. */
    rightsIn: ((Long?) -> Set<String>)? = null,
    /** Просьбы других служб и споры, которые ждут решения этого человека; null — таких нет. */
    handovers: (@Composable () -> Unit)? = null,
    /** Отчёты с телефонов, которые ждут подтверждения или решения; null — таких нет. */
    reports: (@Composable () -> Unit)? = null,
    /**
     * Среди сигналов в [reports] идёт авария, принятая или нет: тогда они первые. После «Принять» место не меняется:
     * переезд закрыл бы вопрос «Что устранено?» вместе с набранным.
     */
    alarmOpen: Boolean = false,
    /** На приёмке список важнее сигналов: над ним только аварии, отчёты с телефонов и передачи, остальные сигналы под ним. */
    reviewTop: (@Composable () -> Unit)? = null,
    reviewRest: (@Composable () -> Unit)? = null,
    /** Заявки отсутствующих, которые надо раздать; null — таких нет. */
    away: (@Composable () -> Unit)? = null,
    /** Первым выбором — «Все службы»; тогда в карточке видно, чья заявка. */
    allServices: Boolean = false,
    /** Сколько заявок всего, если показаны не все. */
    cutFrom: Int? = null,
    /** Этот ли список просили: без связи новую вкладку или службу не загрузить, и «заявок нет» говорить нельзя. */
    listKnown: Boolean = true,
    offline: Boolean = false,
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
) {
    val context = LocalContext.current
    val p = staffPalette
    // Мастер: вкладки считаются по загруженной очереди. Диспетчер и руководитель: вкладки — серверные фильтры (теги ads_filter_*).
    var localTab by remember { mutableStateOf(0) }
    val open: (ForemanApplication) -> Boolean = { foremanTone(it) !in setOf(Tone.DONE, Tone.REVIEW) }
    val unassigned = applications.filter { it.assigneeUserId == null && foremanTone(it) != Tone.DONE }
    val urgent = applications.filter { open(it) && (StaffLanguage.isOverdue(it.dueAt) || StaffLanguage.isDueToday(it.dueAt) || StaffPriority.isUrgent(it.priority)) }
    val review = applications.filter { foremanTone(it) == Tone.REVIEW }
    // Число у вкладки остаётся, пока грузится другая: без этого подписи то теряют, то получают число и строка дёргается.
    val knownCounts = remember(selectedDepartmentId) { mutableStateMapOf<String, Int>() }
    val loadedCount = cutFrom ?: applications.size
    if (!loading && listKnown) androidx.compose.runtime.SideEffect { knownCounts[filter] = loadedCount }
    fun countFor(key: String): Int? = if (key == filter && !loading && listKnown) loadedCount else filterCounts[key] ?: knownCounts[key]
    // Отложенные отбираются отдельно, как в панели: вкладка есть, пока есть что показать или пока она открыта.
    val tabs = if (filter == waitingFilter.first || (filterCounts[waitingFilter.first] ?: 0) > 0) queueFilters + waitingFilter else queueFilters
    val reviewing = if (showDispatchFilters) filter == "awaiting_review" else localTab == 3
    // Порядок разбирает даты каждой заявки: при всех службах их сотни, на каждую перерисовку это заметно.
    val shown = remember(applications, showDispatchFilters, localTab, reviewing) {
        (if (showDispatchFilters) applications else when (localTab) { 1 -> unassigned; 2 -> urgent; 3 -> review; else -> applications })
            .sortedWith(if (reviewing) reviewOrder else foremanUrgencyOrder)
    }
    // Службу выбрали прямо здесь, и заявок в ней мало: место под списком держит строку выбора под пальцем.
    // Иначе она съезжала, и второе касание попадало на «Подтвердить аварию» в сигнале выше.
    // Новая вкладка открывается с начала, там это место не нужно: короткий список пролистывался бы до пустого экрана.
    var serviceChosen by remember(filter) { mutableStateOf(false) }
    val card: @Composable (ForemanApplication) -> Unit = { item ->
        val here = rightsIn?.invoke(item.departmentId)
        val assignable = canAssign && (here == null || "application.update" in here) && item.assigneeUserId == null && open(item) && item.status != "closed"
        val reviewable = canReview && (here == null || "application.completion_review" in here) && foremanTone(item) == Tone.REVIEW
        ForemanApplicationCard(item, showService = allServices && selectedDepartmentId == ru.urbelyx.staff.network.ALL_SERVICES, onClick = { onSelect(item) }, action = when {
            // Как в панели: сначала вид работ, от него зависят служба и срок. Без связи его не выбрать, назначить можно.
            assignable && item.needsWorkType && !offline -> ({ CardButton(CHOOSE_WORK_TYPE, Icons.Filled.Build, primary = true, tag = "foreman_classify_inline_${item.id}") { onSelect(item) } })
            assignable -> ({ CardButton("Назначить", Icons.Filled.PersonAdd, primary = true, tag = "foreman_assign_inline_${item.id}") { onAssign(item) } })
            reviewable -> ({ CardButton("Проверить отчёт", Icons.Filled.CheckCircle, primary = true, tag = "foreman_review_inline_${item.id}") { onSelect(item) } })
            else -> null
        })
    }
    val lifted = if (alarmOpen || reviewing || (reports == null && away == null && handovers == null && aiSuggestions.isEmpty())) emptyList()
        else shown.filter { StaffPriority.isEmergency(it.priority) && foremanTone(it) != Tone.DONE }
    val reportsSlot = reports?.let { slot -> @Composable { Column(Modifier.padding(horizontal = 16.dp)) { slot() } } }
    /** Всё, что ждёт решения, но не авария: над списком, а на приёмке под ним. */
    fun androidx.compose.foundation.lazy.LazyListScope.below() {
        if (away != null) item(key = "away") { Column(Modifier.padding(horizontal = 16.dp)) { away() } }
        if (handovers != null && !reviewing) item(key = "handovers") { Column(Modifier.padding(horizontal = 16.dp)) { handovers() } }
        // Подсказки ИИ-инженера по заявкам подразделений: «Да / Нет» прямо из очереди.
        if (aiSuggestions.isNotEmpty()) item {
            Column(Modifier.padding(horizontal = 16.dp).testTag("ai_suggestions"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Подсказки ИИ-инженера · ${aiSuggestions.size}", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                aiSuggestions.forEach { suggestion ->
                    AiSuggestionCard(suggestion, pending = suggestion.id in pendingAiIds, enabled = aiEnabled,
                        onAccept = { onAiDecide(suggestion, true) }, onReject = { onAiDecide(suggestion, false) }, onOpenApplication = { onAiOpen(suggestion) })
                }
            }
        }
        if (reviewing && reviewRest != null) item(key = "review_rest") { Column(Modifier.padding(horizontal = 16.dp)) { reviewRest() } }
        else if (reportsSlot != null && !alarmOpen && !(reviewing && reviewTop != null)) item(key = "reports") { reportsSlot() }
    }
    LazyColumn(Modifier.fillMaxSize().settledTaps(listOf(filter, localTab, selectedDepartmentId), shown.rows()).testTag("foreman_queue"), state = listState, verticalArrangement = Arrangement.spacedBy(8.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 24.dp)) {
        item {
            Column(Modifier.testTag("foreman_summary")) {
                if (showDispatchFilters) FilterTabs(tabs.map { (key, label) -> context.getString(label) to countFor(key) },
                    tabs.indexOfFirst { it.first == filter }.coerceAtLeast(0), tags = tabs.map { "ads_filter_${it.first}" }, reserveCounts = true) { onFilter(tabs[it].first) }
                else FilterTabs(listOf("Все" to applications.size, "Новые" to unassigned.size, "Срочно" to urgent.size, "Проверка" to review.size), localTab,
                    tags = listOf("foreman_tab_all", "foreman_tab_unassigned", "foreman_tab_urgent", "foreman_tab_review")) { localTab = it }
                if (loading && applications.isEmpty()) {
                    Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp)) {
                        Text(stringResource(R.string.staff_loading_queue), color = p.muted, fontSize = 14.sp)
                        Spacer(Modifier.height(10.dp))
                        androidx.compose.material3.LinearProgressIndicator(Modifier.fillMaxWidth(), color = p.accent, trackColor = p.line)
                    }
                }
            }
        }
        // Сразу под вкладками: всё, что ниже, появляется и пропадает само и сдвигало бы выбор из-под пальца.
        if (departments.size > 1) item(key = "services") {
            val choices = if (allServices) listOf(ru.urbelyx.staff.network.StaffDepartment(ru.urbelyx.staff.network.ALL_SERVICES, ALL_SERVICES_TITLE)) + departments else departments
            QuickFilters(choices.map { it.name to null }, choices.indexOfFirst { it.id == selectedDepartmentId }.coerceAtLeast(0),
                onSelect = { serviceChosen = true; onDepartmentSelected(choices[it].id) }, tags = choices.map { "foreman_department_${it.id}" })
        }
        // Авария важнее передач и раздачи: ниже них её не видно без прокрутки.
        if (reportsSlot != null && alarmOpen && !reviewing) item(key = "reports") { reportsSlot() }
        if (reviewing && reviewTop != null) item(key = "review_top") { Column(Modifier.padding(horizontal = 16.dp)) { reviewTop() } }
        // Ответ другой службе ждут минуты: и на приёмке он над списком.
        if (reviewing && handovers != null) item(key = "handovers") { Column(Modifier.padding(horizontal = 16.dp)) { handovers() } }
        // Сигнал об аварии получают диспетчер и начальник. Мастеру его не шлют, и без этого заявка с газом стояла бы ниже «Не взяли в работу».
        items(lifted, key = { it.id }) { card(it) }
        if (!reviewing) below()
        items(pendingReviews, key = { "pending-review-${it.applicationId}" }) { operation ->
            Row(Modifier.padding(horizontal = 16.dp).fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.warning.copy(alpha = .12f))
                .clickable { onOpenPendingReview(operation) }.padding(14.dp).testTag("ads_pending_review_${operation.applicationId}"), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("⏳ Решение по отчёту ещё не подтверждено", color = p.warning, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Text(stringResource(R.string.staff_pending_review_open), color = p.ink, fontSize = 13.sp)
                }
            }
        }
        if (error != null) item { Column(Modifier.padding(horizontal = 16.dp)) { ErrorMessage(error) } }
        if (loading && applications.isEmpty()) item {
            // Высота в экран: иначе на пустом списке строка выбора службы съезжала бы вниз прямо под пальцем.
            androidx.compose.foundation.layout.Box(Modifier.fillParentMaxHeight()) { CircularProgressIndicator(Modifier.padding(24.dp).testTag("foreman_queue_loading"), color = p.accent) }
        }
        if (!loading && applications.isEmpty() && error == null) item {
            Column(Modifier.padding(horizontal = 16.dp)) { Panel {
                if (!listKnown) Text("Список ещё не загружен. Нажмите «Обновить», когда появится связь.", Modifier.padding(vertical = 8.dp).testTag("queue_unknown"), color = p.ink, fontSize = 15.sp)
                else {
                Text(stringResource(R.string.staff_queue_empty), Modifier.padding(top = 8.dp), color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                Text(stringResource(R.string.staff_queue_empty_filter), Modifier.padding(top = 4.dp, bottom = 10.dp), color = p.muted, fontSize = 14.sp)
                }
            } }
        }
        if (cutFrom != null && !loading) item(key = "queue_cut") {
            Text(if (offline) "Без связи видно ${applications.size} заявок из $cutFrom. Остальные загрузятся, когда она появится."
                else "Показаны ${applications.size} заявок из $cutFrom. Чтобы увидеть остальные, выберите " + if (allServices && selectedDepartmentId == ru.urbelyx.staff.network.ALL_SERVICES) "одну службу." else "другую вкладку.",
                Modifier.padding(horizontal = 16.dp).testTag("queue_cut"), color = p.muted, fontSize = 14.sp)
        }
        items(shown - lifted.toSet(), key = { it.id }) { card(it) }
        if (reviewing) below()
        if (serviceChosen && shown.size < SHORT_LIST) item(key = "short_list_space") { Spacer(Modifier.fillParentMaxHeight()) }
    }
}

/** Столько карточек заведомо выше экрана телефона: места под списком уже не нужно. */
private const val SHORT_LIST = 10

internal const val ALL_SERVICES_TITLE = "Все службы"

@Composable
fun ForemanApplicationScreen(
    application: ForemanApplication, canAssign: Boolean, loading: Boolean, error: String?, notice: String?,
    onAssigneePickerOpen: () -> Unit, onLoadAssignees: () -> Unit, onBack: () -> Unit,
    aiSuggestions: List<ru.urbelyx.staff.network.AiSuggestion> = emptyList(), pendingAiIds: Set<Long> = emptySet(),
    onAiDecide: (ru.urbelyx.staff.network.AiSuggestion, Boolean) -> Unit = { _, _ -> },
    /** «Без выезда» / «Ответить жителю»; null — у роли нет этих прав, пустого места в карточке нет. */
    extraActions: (@Composable () -> Unit)? = null,
    /** Верх карточки без связи: время данных и куда звонить при опасности. */
    offlineNotice: (@Composable () -> Unit)? = null,
    /** Слова по заявке застряли на телефоне: «Тревога не ушла». */
    alarmNotSent: (@Composable () -> Unit)? = null,
    /** Кого выбрали, но назначение ещё на телефоне. */
    pendingAssignee: String? = null,
) {
    val context = LocalContext.current
    val p = staffPalette
    val assignable = canAssign && application.status !in setOf("closed", "awaiting_review")
    Column(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.weight(1f).fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp), contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp)) {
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
                    if (application.dueAt.isNotBlank()) InfoField(stringResource(R.string.staff_due_date), StaffLanguage.dateTime(context, application.dueAt))
                    if (application.departmentName.isNotBlank()) InfoField(stringResource(R.string.staff_department), application.departmentName)
                    if (application.residentAnswer.isNotBlank()) InfoField("Что ответили жителю", application.residentAnswer)
                }
            }
            if (extraActions != null) item { extraActions() }
            if (loading) item { CircularProgressIndicator(Modifier.padding(16.dp), color = p.accent) }
        }
        PinnedMessages(error, notice, alarmNotSent)
        if (assignable) ActionBar(
            primary = if (application.assigneeUserId == null) stringResource(R.string.staff_assign_worker) else stringResource(R.string.staff_change_assignee),
            primaryTag = "foreman_assign", primaryEnabled = !loading, onPrimary = { onAssigneePickerOpen(); onLoadAssignees() },
        )
    }
}

/** Ядро само подбирает исполнителя: что сказать вместо «Не назначен». */
private fun dispatchLabel(application: ForemanApplication): Int? = when (application.dispatch) {
    "waiting_shift" -> R.string.staff_dispatch_waiting_shift
    "queued", "offering" -> R.string.staff_dispatch_offering
    else -> null
}

/** «Исполнитель · имя» as one line (the text E2E tests look for); without an assignee a label and a status pill. */
@Composable
internal fun AssigneeLine(application: ForemanApplication, pending: String? = null) {
    val p = staffPalette
    if (application.assigneeName.isBlank()) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.staff_assignee), Modifier.weight(1f), color = p.muted, fontSize = 13.sp)
            ru.urbelyx.staff.design.ui.StatusPill(stringResource(dispatchLabel(application) ?: R.string.staff_assignee_none), if (application.dispatch.isEmpty()) Tone.RETURNED else Tone.NEW, Modifier.testTag("staff_assignee_none"))
        }
    } else Text(stringResource(R.string.staff_assignee_label, application.assigneeName),
        Modifier.padding(vertical = 8.dp), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
    if (pending != null) Text("Выбран: $pending, ждёт отправки", Modifier.padding(bottom = 8.dp).testTag("assignee_waiting"), color = p.muted, fontSize = 15.sp, lineHeight = 20.sp)
}

/** Topic, status and urgency on top of every staff application screen. */
@Composable
internal fun ForemanApplicationHeader(application: ForemanApplication) {
    val context = LocalContext.current
    val p = staffPalette
    Text(application.topic, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold, lineHeight = 25.sp)
    Spacer(Modifier.height(8.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        ru.urbelyx.staff.design.ui.StatusPill(StaffLanguage.status(context, application.status), foremanTone(application))
        UrgencyMark(application.priority)
    }
    if (StaffLanguage.isOverdue(application.dueAt) && foremanTone(application) !in setOf(Tone.DONE, Tone.REVIEW)) {
        Spacer(Modifier.height(10.dp))
        Text("Срок истёк: ${StaffLanguage.dateTime(context, application.dueAt)}", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).padding(14.dp),
            color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    }
    application.wait?.let {
        Spacer(Modifier.height(10.dp))
        WaitMark(it)
    }
    if (application.partner.isNotBlank()) { Spacer(Modifier.height(10.dp)); PartnerMark(application.partner) }
    if (application.dangerEnds.isNotEmpty()) { Spacer(Modifier.height(10.dp)); DangerEndNote(application.dangerEnds) }
    // Метка реестра должников, как у оператора в панели: учитывать при разговоре с жителем, заявку она не отменяет.
    application.debtMark?.let { mark ->
        Spacer(Modifier.height(10.dp))
        Text(mark.text, Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.warning.copy(alpha = .12f)).padding(14.dp).testTag("staff_debt_mark"),
            color = p.warning, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
fun ForemanAssigneePickerDialog(
    assignees: List<StaffAssignee>, selectedAssigneeId: Long?, loading: Boolean, error: String?,
    onDismiss: () -> Unit, onAssign: (Long) -> Unit,
) {
    // Отпуск, больничный, командировка приходят с сервера (available=false, подпись с причиной). Свободные — наверху;
    // недоступного всё ещё можно назначить (аварийный случай), но только после явного «да».
    var confirmUnavailable by remember { mutableStateOf<StaffAssignee?>(null) }
    val ordered = remember(assignees) { assignees.sortedWith(compareBy<StaffAssignee> { !it.canAssign }.thenBy { it.name }) }
    val p = staffPalette
    AlertDialog(
        onDismissRequest = onDismiss, containerColor = p.surface, shape = RoundedCornerShape(24.dp),
        title = { Text(stringResource(R.string.staff_choose_assignee), modifier = Modifier.testTag("foreman_assignee_dialog_title"), color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            when {
                loading -> CircularProgressIndicator(Modifier.testTag("foreman_assignee_loading"), color = p.accent)
                error != null -> ErrorMessage(error)
                assignees.isEmpty() -> Text(stringResource(R.string.staff_no_assignees), color = p.muted)
                else -> Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    ordered.forEach { person ->
                        val choose = { if (person.canAssign) { onDismiss(); onAssign(person.id) } else confirmUnavailable = person }
                        val selected = person.id == selectedAssigneeId
                        Row(
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (selected) p.accentSoft else androidx.compose.ui.graphics.Color.Transparent)
                                .testTag("foreman_assignee_option_${person.id}").clickable { choose() }.padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            ru.urbelyx.staff.design.ui.InitialsAvatar(person.name, 40.dp, if (person.canAssign) Tone.ACTIVE else Tone.RETURNED)
                            Spacer(Modifier.width(12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(person.name, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, color = if (person.canAssign) p.ink else p.muted)
                                Text(if (person.canAssign) person.stateText else "⚠ ${person.stateText}",
                                    color = if (person.canAssign) p.muted else p.warning, fontSize = 13.sp,
                                    fontWeight = if (person.canAssign) FontWeight.Normal else FontWeight.SemiBold,
                                    modifier = Modifier.testTag("foreman_assignee_state_${person.id}"))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.staff_done), color = p.ink) } },
    )
    confirmUnavailable?.let { person ->
        AlertDialog(
            onDismissRequest = { confirmUnavailable = null },
            title = { Text("${person.name} сейчас недоступен") },
            text = { Text("${person.stateText}. Всё равно назначить?") },
            confirmButton = { TextButton(onClick = { confirmUnavailable = null; onDismiss(); onAssign(person.id) }, modifier = Modifier.testTag("foreman_assignee_confirm_unavailable")) { Text("Назначить") } },
            dismissButton = { TextButton(onClick = { confirmUnavailable = null }) { Text("Выбрать другого") } },
        )
    }
}

@Composable
private fun ForemanApplicationCard(application: ForemanApplication, showService: Boolean = false, onClick: () -> Unit, action: (@Composable () -> Unit)? = null) {
    val context = LocalContext.current
    val overdue = StaffLanguage.isOverdue(application.dueAt) && foremanTone(application) !in setOf(Tone.DONE, Tone.REVIEW)
    RequestCard(
        Req(
            number = application.publicNumber, topic = application.gist, address = application.address,
            due = StaffLanguage.deadline(application.dueAt),
            dueSoon = !overdue && foremanTone(application) !in setOf(Tone.DONE, Tone.REVIEW) && StaffLanguage.isDueToday(application.dueAt),
            status = StaffLanguage.status(context, application.status), tone = foremanTone(application), overdue = overdue,
            assignee = application.assigneeName.ifBlank { dispatchLabel(application)?.let { stringResource(it) } ?: "Не назначен" },
            urgent = urgencyWord(application.priority),
            work = if (showService) application.departmentName else "", waiting = application.wait?.shown,
        ),
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clickable(onClick = onClick).testTag("foreman_application_${application.id}"),
        assigneeTag = "foreman_assignee_${application.id}",
        action = action,
    )
}

/** Кнопка действия внутри карточки очереди: на всю ширину, видимая высота 40 dp (растёт при крупном шрифте); зону нажатия до 48 dp добирает сама кнопка Material. */
@Composable
private fun CardButton(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector, primary: Boolean, tag: String, onClick: () -> Unit) {
    val p = staffPalette
    androidx.compose.material3.Button(onClick = onClick, Modifier.fillMaxWidth().heightIn(min = 40.dp).testTag(tag), shape = RoundedCornerShape(10.dp),
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(containerColor = if (primary) p.accent else p.surface, contentColor = if (primary) p.onAccent else p.ink)) {
        androidx.compose.material3.Icon(icon, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SummaryValue(label: String, value: String) {
    Column(horizontalAlignment = Alignment.Start) { Text(value, color = androidx.compose.ui.graphics.Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold); Text(label, color = androidx.compose.ui.graphics.Color.White.copy(alpha = .82f), fontSize = 10.sp) }
}

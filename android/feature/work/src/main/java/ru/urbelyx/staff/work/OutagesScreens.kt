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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.ActionBar
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.FilterTabs
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.StatusPill
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.LinkRefusal
import ru.urbelyx.staff.network.Outage
import ru.urbelyx.staff.network.OutageEvent
import ru.urbelyx.staff.network.OutageNotice
import ru.urbelyx.staff.network.OutageReport
import ru.urbelyx.staff.network.OutageView

private val CardShape = RoundedCornerShape(16.dp)
/** Как в панели: список сам обновляется раз в полминуты, пока его видно. */
private const val OUTAGES_EVERY = 30_000L
private const val NOTE_MAX = 400

/** Пока экран на глазах — [load] повторяется тихо. */
@Composable
internal fun RefreshWhileVisible(vararg keys: Any?, load: suspend () -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, *keys) { while (true) { delay(OUTAGES_EVERY); if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) load() } }
}

/** «Отключения»: единый реестр. Заводят, подтверждают и завершают те, кому это назначено; остальные смотрят. */
@Composable
internal fun OutagesScreen(panel: PanelState, source: OutagesSource, rights: Set<String>, onSignedOut: (Exception) -> Unit) {
    val state = panel.outages
    val scope = rememberCoroutineScope()
    val fromStek = "outages.notices" in rights
    val views: List<Pair<OutageView?, String>> = OutageTexts.VIEWS + if (fromStek) listOf(null to "Из СТЭК") else emptyList()
    val view = if (state.view == null && !fromStek) OutageView.ACTIVE else state.view
    val canRegister = "outages.register" in rights
    // Вернулись из карточки: прежний список сразу на месте, а свежий подменит его без полосы.
    LaunchedEffect(view, panel.refresh) {
        if (view != state.view) state.show(view)
        if (view == null) state.notices.load(onSignedOut, panel.refresh, quiet = state.notices.has(panel.refresh)) { source.notices() }
        else state.load(source, panel.refresh, onSignedOut, quiet = state.list.has(listOf(view, panel.refresh)))
    }
    RefreshWhileVisible(view, panel.refresh) { if (view == null) state.notices.load(onSignedOut, panel.refresh, quiet = true) { source.notices() } else state.load(source, panel.refresh, onSignedOut, quiet = true) }
    val load = if (view == null) state.notices else state.list
    val counts = state.list.value?.result
    Column(Modifier.fillMaxSize()) {
        FilterTabs(views.map { (key, title) -> title to when (key) { OutageView.ACTIVE -> counts?.active; OutageView.PENDING -> counts?.pending; OutageView.PLANNED -> counts?.planned; else -> null }?.takeIf { it > 0 } },
            views.indexOfFirst { it.first == view }, tags = views.map { "outages_${it.first?.code ?: "notices"}" }, reserveCounts = true) { state.show(views[it].first) }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("outages_list"), state = state.scroll, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp)) {
                load.error?.let { text -> item(key = "failed") { LoadFailed(text, panel::reload) } }
                if (view == null) notices(state.notices, canRegister) { panel.show(PanelCard(PanelPage.OUTAGE_FORM, state.startDraft(OutageDraft.of(it)))) }
                else outages(panel, view) { scope.launch { state.more(source, panel.refresh, onSignedOut) } }
            }
            LoadingLine(load.loading)
        }
        if (canRegister && view != null) ActionBar(if (OutageDraft.NEW in state.drafts) "Продолжить черновик" else "Новое отключение", primaryTag = "outage_new",
            onPrimary = { panel.show(PanelCard(PanelPage.OUTAGE_FORM, state.startDraft(OutageDraft.new(StaffLanguage.clock())))) })
    }
}

private fun LazyListScope.outages(panel: PanelState, view: OutageView, onMore: () -> Unit) {
    val load = panel.outages.list
    // Строки прошлой вкладки под новой не показываем.
    val page = load.value?.takeIf { it.query == view.code }?.result
    when {
        page == null -> if (load.error == null) item(key = "wait") { EmptyState("Загружаем…") }
        page.items.isEmpty() -> item(key = "empty") { EmptyState("Отключений нет", modifier = Modifier.testTag("outages_empty")) }
        else -> {
            items(page.items, key = { it.id }) { o -> OutageRow(o) { panel.outages.forgetMessage(); panel.show(PanelCard(PanelPage.OUTAGE, o.id)) } }
            if (page.nextCursor != null) item(key = "more") {
                TextButton(onClick = onMore, enabled = !load.loading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("outages_more")) { Text("Показать ещё", fontSize = 16.sp) }
            }
        }
    }
}

@Composable
private fun OutageRow(o: Outage, onOpen: () -> Unit) {
    val p = staffPalette
    val (label, tone) = OutageTexts.state(o)
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(p.surface).border(1.dp, p.line, CardShape).clickable(role = Role.Button, onClick = onOpen)
            .padding(16.dp).testTag("outage_${o.id}"), verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        StatusPill(label, tone)
        Text(OutageTexts.resource(o.resource), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(OutageTexts.where(o), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
        Text(o.reason, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
        Text(termLine(o), color = if (o.overdue) p.danger else p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        if (o.toCheck > 0) Text("Ждут проверки: ${OutageTexts.reports(o.toCheck)}", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    }
}

internal fun termLine(o: Outage): String = when {
    o.actualEndAt != null -> "Дали ${panelMoment(o.actualEndAt)}"
    o.plannedEndAt != null -> "Срок: ${panelMoment(o.plannedEndAt)}"
    else -> "Срок неизвестен"
}

private fun LazyListScope.notices(load: Loaded<List<OutageNotice>>, canRegister: Boolean, onPick: (OutageNotice) -> Unit) {
    item(key = "how") { Text("Сообщения о плановых работах из СТЭК. Жителям пока ничего не отправляется.", color = staffPalette.muted, fontSize = 14.sp, lineHeight = 20.sp) }
    val list = load.value
    when {
        list == null -> if (load.error == null) item(key = "wait") { EmptyState("Загружаем…") }
        list.isEmpty() -> item(key = "empty") { EmptyState("Новых сообщений нет", "Сюда попадут плановые работы из СТЭК.", Modifier.testTag("outages_empty")) }
        else -> items(list, key = { it.id }) { notice ->
            val p = staffPalette
            Panel {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("notice_${notice.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(notice.address, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                    Text(notice.title, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
                    notice.text?.let { Text(it, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
                    Text("Поступило ${panelMoment(notice.receivedAt)}", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                    if (canRegister) SecondaryButton("Оформить", onClick = { onPick(notice) }, height = 48.dp, modifier = Modifier.testTag("notice_take_${notice.id}"))
                }
            }
        }
    }
}

// --- Карточка ---

/** Запись для карточки и для действий с ней: одна и та же загрузка. */
@Composable
internal fun outageSlot(panel: PanelState, id: String, source: OutagesSource, onSignedOut: (Exception) -> Unit): Loaded<Outage> {
    val load = panel.slot<Outage>("outage", id)
    LaunchedEffect(id, panel.refresh) { if (!load.has(panel.refresh)) load.load(onSignedOut, panel.refresh) { source.get(id) } }
    return load
}

@Composable
internal fun OutageScreen(panel: PanelState, id: String, source: OutagesSource, rights: Set<String>, onTask: (Long) -> Unit, onSignedOut: (Exception) -> Unit) {
    val state = panel.outages
    val scope = rememberCoroutineScope()
    val load = outageSlot(panel, id, source, onSignedOut)
    val o = load.value
    val history = panel.slot<List<OutageEvent>>("outage_history", id)
    val reports = panel.slot<List<OutageReport>>("outage_reports", id)
    LaunchedEffect(id, o?.version, panel.refresh) {
        val wanted = o?.version to panel.refresh
        if (o != null && !history.has(wanted)) history.load(onSignedOut, wanted) { source.history(id) }
    }
    val seesReports = "outages.notices" in rights
    LaunchedEffect(id, o?.version, o?.toCheck, panel.refresh) {
        val wanted = listOf(o?.version, o?.toCheck, panel.refresh)
        if (o != null && seesReports && (o.toCheck > 0 || reports.value != null) && !reports.has(wanted)) reports.load(onSignedOut, wanted, quiet = reports.value != null) { source.reports(id) }
    }
    suspend fun reread() { load.load(onSignedOut, quiet = true) { source.get(id) }; if (seesReports) reports.load(onSignedOut, quiet = true) { source.reports(id) } }
    RefreshWhileVisible(id, panel.refresh) { if (!state.busy) load.load(onSignedOut, quiet = true) { source.get(id) } }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            LoadedCard(load, panel::reload) { outage ->
                OutageBody(outage)
                if (seesReports) ReportsBlock(outage, reports, state, rights, onTask,
                    onLink = { chosen, note -> scope.launch { state.link(source, id, chosen, note, onSignedOut); reread() } },
                    onRepair = { report -> scope.launch { state.repair(source, report, onSignedOut); reread() } })
                HistoryBlock(history)
            }
        }
        state.error?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("outage_error")) { ErrorMessage(it) } }
        state.notice?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("outage_notice")) { SuccessMessage(it) } }
        if (o != null && o.can.any) OutageActions(o, state.busy,
            onConfirm = { scope.launch { state.send(onSignedOut, { "Отключение подтверждено." }, onStale = { reread() }) { source.confirm(o) }?.let { load.put(it) } } },
            onAct = { kind -> state.startAct(OutageAct(id, kind)); panel.show(PanelCard(PanelPage.OUTAGE_ACT, id)) },
            onEdit = { panel.show(PanelCard(PanelPage.OUTAGE_FORM, state.startDraft(OutageDraft.of(o)))) })
    }
}

@Composable
private fun OutageBody(o: Outage) {
    val p = staffPalette
    val (label, tone) = OutageTexts.state(o)
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        StatusPill(label, tone)
        Text(OutageTexts.resource(o.resource), color = p.ink, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
        Text(o.reason, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
    if (o.overdue) Text("Срок прошёл, но восстановление не отмечено. Уточните и укажите новый срок либо отметьте восстановление.", color = p.danger, fontSize = 16.sp, lineHeight = 22.sp)
    Panel {
        InfoField("Вид", OutageTexts.kind(o.kind))
        InfoField(if (o.actualStartAt != null) "Началось" else "Начнётся", (o.actualStartAt ?: o.plannedStartAt)?.let { panelMoment(it) } ?: "Не указано")
        InfoField("Срок", o.plannedEndAt?.let { panelMoment(it) } ?: "Неизвестен", valueColor = if (o.overdue) p.danger else null)
        o.actualEndAt?.let { InfoField("Дали", panelMoment(it)) }
        InfoField("Отвечает", o.serviceName)
        InfoField("Источник", listOfNotNull(OutageTexts.source(o.sourceKind), o.sourceNote).joinToString(", "))
        o.cancelReason?.let { InfoField("Отменено", it) }
    }
    LinesBlock("Где отключено", o.places) { place ->
        InfoLine(place.address, note = OutageTexts.part(place) + when {
            place.restoredAt != null -> " · дали ${panelMoment(place.restoredAt)}"
            !place.confirmed && o.state == "confirmed" -> " · ждёт подтверждения"
            else -> ""
        })
    }
}

@Composable
private fun HistoryBlock(load: Loaded<List<OutageEvent>>) {
    val events = load.value
    if (events != null) LinesBlock("История", events.reversed()) { e -> InfoLine(OutageTexts.event(e), note = "${panelMoment(e.at)} · ${e.actorName ?: "программа"}") }
    else load.error?.let { Text("История сейчас недоступна.", color = staffPalette.muted, fontSize = 14.sp) }
}

/** Обращения жителей, совпавшие с отключением: связать сразу несколько или отдать на ремонт. Решает диспетчер. */
@Composable
private fun ReportsBlock(
    o: Outage, load: Loaded<List<OutageReport>>, state: OutagesState, rights: Set<String>, onTask: (Long) -> Unit,
    onLink: (List<OutageReport>, String?) -> Unit, onRepair: (OutageReport) -> Unit,
) {
    val p = staffPalette
    val list = load.value.orEmpty()
    val canLink = "outages.link" in rights
    var off by rememberSaveable(o.id) { mutableStateOf(emptyList<String>()) }
    if (list.isEmpty() && o.linked == 0 && load.error == null) return
    // Пропущенное ядром следующим нажатием само не уйдёт.
    val chosen = list.filter { it.taskId !in off && it.taskId !in state.refusals }
    SectionTitle("Обращения жителей")
    load.error?.let { Text("Обращения не загрузились. Нажмите «Обновить».", color = p.danger, fontSize = 14.sp) }
    if (list.isNotEmpty()) {
        Text("Ждут проверки. Подтверждённые закроются как отключение, ремонтом не считаются.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        list.forEach { report ->
            Panel {
                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("report_${report.taskId}")) {
                    val on = chosen.any { it.taskId == report.taskId }
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).then(if (canLink) Modifier.toggleable(on, enabled = !state.busy && report.taskId !in state.refusals, role = Role.Checkbox) { off = if (on) off + report.taskId else off - report.taskId } else Modifier)
                        .testTag("report_check_${report.taskId}"), verticalAlignment = Alignment.CenterVertically) {
                        if (canLink) { Checkbox(on, onCheckedChange = null); Box(Modifier.width(12.dp)) }
                        Column(Modifier.weight(1f)) {
                            Text("№${report.number} · ${panelMoment(report.receivedAt)}", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                            Text(report.place, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                            if (report.text.isNotBlank()) Text(report.text, color = p.ink, fontSize = 14.sp, lineHeight = 20.sp, maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                            if (report.residentWaiting) Text("Житель написал, ждёт ответа", color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
                        }
                    }
                    state.refusals[report.taskId]?.let { Refused(it.first, outdated = OutageTexts.outdated(it.first) || it.second != report.version, state.busy) { note -> onLink(listOf(report), note) } }
                    Row {
                        TextButton(onClick = { onTask(report.number) }, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("report_open_${report.taskId}")) { Text("Открыть", color = p.accent, fontSize = 16.sp) }
                        if ("outages.repair" in rights) TextButton(onClick = { onRepair(report) }, enabled = !state.busy, modifier = Modifier.weight(1f).heightIn(min = 48.dp).testTag("report_repair_${report.taskId}")) { Text("На ремонт", fontSize = 16.sp) }
                    }
                }
            }
        }
        if (canLink) PrimaryButton("Подтвердить связь: ${chosen.size}", onClick = { onLink(chosen, null) }, enabled = chosen.isNotEmpty() && !state.busy, modifier = Modifier.fillMaxWidth().testTag("reports_link"))
    }
    if (o.linked > 0) Text("Подтверждено: ${OutageTexts.reports(o.linked)}.", color = p.muted, fontSize = 14.sp)
}

/** Почему ядро не связало. С причиной можно связать только неоднозначное; тревогу и прочие отказы показываем как есть. */
@Composable
private fun Refused(refusal: LinkRefusal, outdated: Boolean, busy: Boolean, onNote: (String) -> Unit) {
    // Отказали, но по словам причины подняли тревогу: ответ ядра показываем дословно.
    val heard = OutageTexts.heard(refusal.message)
    var note by rememberSaveable(refusal.taskId) { mutableStateOf("") }
    Column(Modifier.padding(vertical = 6.dp).testTag("report_refused_${refusal.taskId}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ErrorMessage(if (outdated && !heard) "Заявка изменилась, пока вы решали. Прочитайте её и обновите карточку." else refusal.message ?: "Связать не получилось.")
        if (refusal.code == LinkRefusal.REASON_NEEDED && !outdated && !heard) {
            StaffTextField(note, { note = it.take(NOTE_MAX) }, "Почему это из-за отключения", singleLine = false, minLines = 2, modifier = Modifier.testTag("report_note"))
            SecondaryButton("Связать с причиной", onClick = { onNote(note) }, enabled = note.isNotBlank() && !busy, height = 48.dp, modifier = Modifier.testTag("report_note_send"))
        }
    }
}

/** Кнопки — по полю can из ядра. Главная одна: подтвердить, а если нечего — отметить восстановление. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OutageActions(o: Outage, busy: Boolean, onConfirm: () -> Unit, onAct: (OutageActKind) -> Unit, onEdit: () -> Unit) {
    val p = staffPalette
    val can = o.can
    val rest = buildList {
        if (can.confirm && can.restore) add(Triple("Восстановлено", "outage_restore") { onAct(OutageActKind.RESTORE) })
        if (can.terms) add(Triple("Сроки", "outage_terms") { onAct(OutageActKind.TERMS) })
        if (can.edit) add(Triple("Исправить", "outage_edit", onEdit))
        if (can.supplement) add(Triple("Дополнить", "outage_add") { onAct(OutageActKind.ADD) })
        if (can.cancel) add(Triple("Отменить", "outage_cancel") { onAct(OutageActKind.CANCEL) })
    }
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        if (rest.isNotEmpty()) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        // Ширина по слову, а не пополам: при крупном шрифте длинное слово не рвётся, а кнопка переходит на новую строку.
        FlowRow(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.SpaceAround, maxItemsInEachRow = 2) {
            rest.forEach { (text, tag, onClick) ->
                TextButton(onClick = onClick, enabled = !busy, modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) { Text(text, color = if (tag == "outage_cancel") p.danger else p.accent, fontSize = 16.sp) }
            }
        }
        if (can.confirm) ActionBar(if (busy) "Отправляем…" else if (o.state == "draft") "Подтвердить" else "Подтвердить новые места", onPrimary = onConfirm, primaryEnabled = !busy, primaryTag = "outage_confirm")
        else if (can.restore) ActionBar("Восстановлено", onPrimary = { onAct(OutageActKind.RESTORE) }, primaryEnabled = !busy, primaryTag = "outage_restore")
    }
}

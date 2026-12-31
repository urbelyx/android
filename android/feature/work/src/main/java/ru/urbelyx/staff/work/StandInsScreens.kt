package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.urbelyx.staff.design.ui.ActionBar
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.FilterTabs
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ServiceDuty
import ru.urbelyx.staff.network.ServiceStandIns
import ru.urbelyx.staff.network.StandInPower
import ru.urbelyx.staff.network.StandInRow
import ru.urbelyx.staff.network.WorkerApiException

private val CardShape = RoundedCornerShape(16.dp)

/** «Замещения»: кто отвечает за каждую службу сейчас. Полномочия по отключениям видит тот, кто их раздаёт. */
@Composable
internal fun StandInsScreen(panel: PanelState, source: StandInsSource, givesPowers: Boolean, onSignedOut: (Exception) -> Unit) {
    val state = panel.standIns
    val tab = if (givesPowers) state.tab else StandInsTab.SERVICES
    val wanted = panel.refresh to state.changes
    LaunchedEffect(tab, wanted) {
        if (!state.services.has(wanted)) state.services.load(onSignedOut, wanted) { source.services() }
        if (tab == StandInsTab.POWERS && !state.powers.has(wanted)) state.powers.load(onSignedOut, wanted) { source.powers() }
    }
    val load = if (tab == StandInsTab.POWERS) state.powers else state.services
    Column(Modifier.fillMaxSize()) {
        if (givesPowers) FilterTabs(StandInsTab.entries.map { it.title to null }, tab.ordinal, tags = StandInsTab.entries.map { "standins_${it.name}" }) { state.tab = StandInsTab.entries[it]; state.forgetMessage() }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("standins_list"), state = state.scroll, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp)) {
                load.error?.let { text -> item(key = "failed") { LoadFailed(text, panel::reload) } }
                if (tab == StandInsTab.POWERS) powers(state) { id, reason -> state.send(onSignedOut) { source.endPower(id, reason) }.also { if (it) state.say("Полномочие прекращено.") } } else services(panel)
            }
            LoadingLine(load.loading)
        }
        Messages(state)
        if (tab == StandInsTab.POWERS) ActionBar("Дать полномочие", onPrimary = { state.forgetMessage(); panel.show(PanelCard(PanelPage.POWER_FORM, StandInDraft.POWER)) }, primaryTag = "power_new")
    }
}

private fun LazyListScope.services(panel: PanelState) {
    val load = panel.standIns.services
    val list = load.value
    when {
        list == null -> if (load.error == null) item(key = "wait") { EmptyState("Загружаем…") }
        list.isEmpty() -> item(key = "empty") { EmptyState("Служб нет", "Службы заводит администратор.", Modifier.testTag("standins_empty")) }
        else -> {
            // Временное отсутствие сюда не входит: оно видно в самой службе.
            val nobody = list.filter { it.now?.acceptors?.isEmpty() == true }.map { it.title }
            if (nobody.isNotEmpty()) item(key = "nobody") {
                Text("Некому принимать работу: ${nobody.joinToString(", ")}. Выполненные заявки останутся незакрытыми.", color = staffPalette.danger, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.testTag("standins_nobody"))
            }
            items(list, key = { it.id }) { ServiceRow(it) { panel.standIns.forgetMessage(); panel.show(PanelCard(PanelPage.STAND_IN, it.id)) } }
        }
    }
}

@Composable
private fun ServiceRow(service: ServiceDuty, onOpen: () -> Unit) {
    val p = staffPalette
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(p.surface).border(1.dp, p.line, CardShape).clickable(role = Role.Button, onClick = onOpen).padding(16.dp).testTag("standins_${service.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(service.title, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        Duty(service)
    }
}

/** Начальник, кто замещает и кто примет работу прямо сейчас. */
@Composable
private fun Duty(service: ServiceDuty) {
    val p = staffPalette
    val now = service.now
    if (now == null) { Text("Кто отвечает, узнать не получилось. Обновите.", color = p.danger, fontSize = 14.sp, lineHeight = 20.sp); return }
    val free = now.acceptors.filter { it.available }
    Text("Начальник: ${StandInTexts.names(now.chiefs, "не назначен")}", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
    Text("Замещает: ${StandInTexts.names(now.deputies, "никто")}", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
    if (free.isEmpty()) Text("Принять работу сейчас некому", color = p.danger, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
    else Text("Примет работу: ${free.joinToString(", ") { it.name }}", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun Messages(state: StandInsState) {
    state.error?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("standins_error")) { ErrorMessage(it) } }
    state.notice?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("standins_notice")) { SuccessMessage(it) } }
}

// --- Служба ---

@Composable
private fun standInSlot(panel: PanelState, id: String, source: StandInsSource, onSignedOut: (Exception) -> Unit): Loaded<ServiceStandIns> {
    val load = panel.slot<ServiceStandIns>("stand_ins", id)
    val state = panel.standIns
    val wanted = panel.refresh to state.changes
    LaunchedEffect(id, wanted) {
        // После поворота или возврата служб в памяти может не быть: без них не видно, что можно менять.
        if (!state.services.has(wanted)) state.services.load(onSignedOut, wanted) { source.services() }
        if (!load.has(wanted)) load.load(onSignedOut, wanted) { source.card(id) }
    }
    return load
}

@Composable
internal fun StandInScreen(panel: PanelState, id: String, source: StandInsSource, onSignedOut: (Exception) -> Unit) {
    val p = staffPalette
    val state = panel.standIns
    val load = standInSlot(panel, id, source, onSignedOut)
    val service = state.services.value?.firstOrNull { it.id == id }
    val power = service?.power ?: StandInPower.LOOK
    var past by rememberSaveable(id) { mutableStateOf(false) }
    val end: suspend (String, String) -> Boolean = { row, reason -> state.send(onSignedOut) { source.end(id, row, reason) }.also { if (it) state.say("Назначение прекращено.") } }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            LoadedCard(load, panel::reload) { card ->
                val (old, now) = card.rows.partition { it.state == "ended" }
                Text(service?.title.orEmpty(), color = p.ink, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
                service?.let { Panel { Column(Modifier.padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) { Duty(it) } } }
                SectionTitle("Назначены")
                if (now.isEmpty()) Text("Никто не назначен.", color = p.muted, fontSize = 16.sp)
                now.forEach { row -> StandInCard(row, null, power == StandInPower.FULL || (power == StandInPower.TEMPORARY && row.kind == StandInTexts.DEPUTY && row.endsAt != null), state, end) }
                SectionTitle("Кто заменит при внезапном отсутствии")
                if (card.order.isEmpty()) Text("Список пуст. При внезапном отсутствии начальника его никто не заменит.", color = p.muted, fontSize = 16.sp, lineHeight = 22.sp)
                else Panel { card.order.forEachIndexed { index, (_, name) -> InfoLine("${index + 1}. $name") } }
                if (power == StandInPower.FULL) SecondaryButton("Изменить порядок", onClick = { state.startOrder(id, card.order.map { it.first }); panel.show(PanelCard(PanelPage.STAND_IN_ORDER, id)) }, enabled = !state.busy, height = 48.dp, modifier = Modifier.testTag("standin_order"))
                if (old.isNotEmpty()) {
                    TextButton(onClick = { past = !past }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("standin_past")) { Text(if (past) "Скрыть законченные" else "Законченные: ${old.size}", fontSize = 16.sp) }
                    if (past) old.forEach { StandInCard(it, null, false, state, end) }
                }
            }
        }
        Messages(state)
        if (load.value != null && power != StandInPower.LOOK) ActionBar("Назначить", onPrimary = { state.forgetMessage(); panel.show(PanelCard(PanelPage.STAND_IN_FORM, id)) }, primaryEnabled = !state.busy, primaryTag = "standin_new")
    }
}

/** Одно назначение. [where] — место у полномочия; у замещения место и так известно. */
@Composable
private fun StandInCard(row: StandInRow, where: String?, canEnd: Boolean, state: StandInsState, onEnd: suspend (String, String) -> Boolean) {
    val p = staffPalette
    var asking by rememberSaveable(row.id) { mutableStateOf(false) }
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("standin_row_${row.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(row.personName, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(StandInTexts.kind(row.kind).replaceFirstChar { it.uppercase() } + where?.let { ": $it" }.orEmpty() + if (row.toDeputy) ", и заместителю" else "", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
            Text("${StandInTexts.state(row)}, ${StandInTexts.term(row)}", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            Text("Основание: ${row.reason}", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            row.endReason?.let { Text("Почему прекращено: $it", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
            if (canEnd) TextButton(onClick = { state.forgetMessage(); asking = true }, enabled = !state.busy, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("standin_end_${row.id}")) { Text("Прекратить", color = p.danger, fontSize = 16.sp) }
        }
    }
    if (asking) EndDialog(row, where, state, onClose = { asking = false }) { onEnd(row.id, it) }
}

@Composable
private fun EndDialog(row: StandInRow, where: String?, state: StandInsState, onClose: () -> Unit, onEnd: suspend (String) -> Boolean) {
    val p = staffPalette
    val scope = rememberCoroutineScope()
    var reason by rememberSaveable(row.id) { mutableStateOf("") }
    LocalQuestionWindow.current(Question(
        close = { if (!state.busy) onClose() },
        title = { Text("Прекратить?", color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("${row.personName}, ${StandInTexts.kind(row.kind).lowercase()}${where?.let { ": $it" }.orEmpty()}. Права снимутся сразу.", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
                ReasonField(reason, !state.busy) { reason = it }
                state.error?.let { ErrorMessage(it) }
            }
        },
        confirm = { TextButton(onClick = { scope.launch { if (onEnd(reason)) onClose() } }, enabled = reason.isNotBlank() && !state.busy, modifier = Modifier.testTag("standin_end_yes")) { Text(if (state.busy) "Отправляем…" else "Прекратить", fontWeight = FontWeight.SemiBold) } },
        dismiss = { TextButton(onClick = onClose, enabled = !state.busy) { Text("Оставить") } }))
}

/** Основание попадает в журнал, поэтому без личных подробностей. */
@Composable
private fun ReasonField(value: String, enabled: Boolean, onChange: (String) -> Unit) =
    StaffTextField(value, { onChange(it.take(StandInTexts.REASON_MAX)) }, "Основание", singleLine = false, minLines = 2, enabled = enabled, placeholder = "Приказ или распоряжение, без личных подробностей", readableWhenDisabled = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.testTag("standin_reason"))

// --- Формы ---

@Composable
internal fun StandInFormScreen(panel: PanelState, id: String, source: StandInsSource, onSignedOut: (Exception) -> Unit) {
    val p = staffPalette
    val state = panel.standIns
    val scope = rememberCoroutineScope()
    val load = standInSlot(panel, id, source, onSignedOut)
    val card = load.value
    val power = state.services.value?.firstOrNull { it.id == id }?.power
    if (card == null || power == null) { LoadedCard(load, panel::reload) { EmptyState("Загружаем…") }; return }
    val full = power == StandInPower.FULL
    // Начальник поручает только замещение, даже если черновик остался от другой роли.
    val draft = state.draft(id).let { if (full) it else it.copy(kind = StandInTexts.DEPUTY) }
    val people = StandInTexts.candidates(card, id, draft.kind, power)
    if (!full && people.isEmpty()) { Box(Modifier.padding(16.dp)) { EmptyState("Назначить некого", "Список замещающих ещё не утверждён. Его составляет ответственный за сотрудников.", Modifier.testTag("standin_nobody")) }; return }
    val enabled = !state.busy
    fun edit(change: StandInDraft.() -> StandInDraft) = state.edit(id, change)
    FormPage(state.error, if (state.busy) "Отправляем…" else "Назначить", "standin_send", enabled && people.any { it.first == draft.person } && draft.reason.isNotBlank() && !draft.wrongDates && (full || draft.to.isNotEmpty()), onSend = {
        scope.launch {
            if (!state.send(onSignedOut) { source.create(id, draft.fields()) }) return@launch
            state.dropDraft(id); panel.back(); state.say(if (draft.kind == StandInTexts.DEPUTY) "Заместитель назначен." else "Приёмка поручена.")
        }
    }) {
        if (full) Choice("Что поручить", StandInTexts.KINDS, draft.kind, enabled, "standin_kind") { edit { copy(kind = it, person = "") } }
        PersonRow(people, draft.person, enabled) { edit { copy(person = it) } }
        if (people.isEmpty()) Text(if (draft.kind == StandInTexts.ACCEPTANCE) "В службе нет мастера." else "В службе больше никого нет.", color = p.muted, fontSize = 14.sp)
        Panel {
            DayRow("С какого дня", draft.from, "standin_from", "Сегодня", enabled) { edit { copy(from = it) } }
            DayRow("По какой день включительно", draft.to, "standin_to", if (full) "Бессрочно" else "Не указан", enabled) { edit { copy(to = it) } }
        }
        if (!full) Text("Последний день обязателен. Бессрочно назначает ответственный за сотрудников.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        if (draft.wrongDates) Text("Последний день раньше первого.", color = p.danger, fontSize = 14.sp, modifier = Modifier.testTag("standin_dates"))
        ReasonField(draft.reason, enabled) { edit { copy(reason = it) } }
    }
}

@Composable
private fun PersonRow(people: List<Pair<String, String>>, chosen: String, enabled: Boolean, onPick: (String) -> Unit) =
    PickRow("Кто", people, chosen, enabled, "person", other = "Не выбран", onPick = onPick)

/** Порядок замещения: если начальник внезапно недоступен, программа ставит первого доступного из списка. */
@Composable
internal fun DeputyOrderScreen(panel: PanelState, id: String, source: StandInsSource, onSignedOut: (Exception) -> Unit) {
    val p = staffPalette
    val state = panel.standIns
    val scope = rememberCoroutineScope()
    val load = standInSlot(panel, id, source, onSignedOut)
    val card = load.value
    val draft = state.order?.takeIf { it.service == id }
    if (card == null || draft == null) { LoadedCard(load, panel::reload) { EmptyState("Действие закончено", "Нажмите «Назад».") }; return }
    val enabled = !state.busy
    val names = card.order.toMap() + card.people.associate { it.id to it.name }
    val free = card.people.filter { !it.me && it.id !in draft.ids && it.positions[id].let { position -> position != null && position != "chief" } }
    FormPage(state.error, if (state.busy) "Отправляем…" else "Утвердить список", "order_send", enabled && draft.reason.isNotBlank() && draft.ids != card.order.map { it.first }, onSend = {
        scope.launch {
            if (!state.send(onSignedOut) { source.setOrder(id, draft.ids, draft.reason) }) return@launch
            state.dropOrder(); panel.back(); state.say("Порядок замещения утверждён.")
        }
    }) {
        Text("Если начальник внезапно недоступен, его заменит первый доступный из списка.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        if (draft.ids.isEmpty()) Text("Список пуст.", color = p.ink, fontSize = 16.sp)
        else Panel {
            draft.ids.forEachIndexed { index, person ->
                val name = names[person] ?: "Сотрудник"
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("order_$person")) {
                    Text("${index + 1}. $name", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
                    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        TextButton(onClick = { state.editOrder { copy(ids = ids.toMutableList().apply { add(index - 1, removeAt(index)) }) } }, enabled = enabled && index > 0, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("order_up_$person")) { Text("Выше", fontSize = 16.sp) }
                        TextButton(onClick = { state.editOrder { copy(ids = ids - person) } }, enabled = enabled, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("order_drop_$person")) { Text("Убрать", color = p.danger, fontSize = 16.sp) }
                    }
                }
            }
        }
        if (free.isNotEmpty()) PickRow("Добавить в список", free.map { it.id to it.name }, "", enabled, "order_add", other = "Выберите сотрудника") { state.editOrder { copy(ids = ids + it) } }
        ReasonField(draft.reason, enabled) { state.editOrder { copy(reason = it) } }
    }
}

// --- Полномочия по отключениям ---

private fun LazyListScope.powers(state: StandInsState, onEnd: suspend (String, String) -> Boolean) {
    val list = state.powers.value?.filter { it.state != "ended" }
    val titles = state.services.value.orEmpty().associate { it.id to it.title }
    when {
        list == null -> if (state.powers.error == null) item(key = "wait") { EmptyState("Загружаем…") }
        list.isEmpty() -> item(key = "empty") { EmptyState("Пока никому не назначено", "До назначения регистрировать отключения некому.", Modifier.testTag("powers_empty")) }
        else -> items(list, key = { it.id }) { row -> StandInCard(row, row.serviceId?.let { titles[it] ?: "служба" } ?: "вся организация", true, state, onEnd) }
    }
}

/** Право назначается человеку, а не должности; служба ограничивает его домами участка. Каждое право — отдельная запись. */
@Composable
internal fun PowerFormScreen(panel: PanelState, source: StandInsSource, onSignedOut: (Exception) -> Unit) {
    val p = staffPalette
    val state = panel.standIns
    val scope = rememberCoroutineScope()
    val wanted = panel.refresh
    LaunchedEffect(wanted) {
        if (!state.people.has(wanted)) state.people.load(onSignedOut, wanted) { source.people() }
        if (state.services.value == null) state.services.load(onSignedOut, wanted to state.changes) { source.services() }
    }
    val people = state.people.value
    val services = state.services.value
    if (people == null) { LoadedCard(state.people, panel::reload) {}; return }
    if (services == null) { LoadedCard(state.services, panel::reload) {}; return }
    val key = StandInDraft.POWER
    val draft = state.draft(key)
    val enabled = !state.busy
    fun edit(change: StandInDraft.() -> StandInDraft) = state.edit(key, change)
    val inService = draft.where.isNotEmpty() && draft.where != StandInTexts.ORG
    FormPage(state.error, if (state.busy) "Отправляем…" else "Дать полномочие", "power_send", enabled && draft.person.isNotEmpty() && draft.where.isNotEmpty() && draft.kinds.isNotEmpty() && draft.reason.isNotBlank() && !draft.wrongDates, onSend = {
        scope.launch {
            // Уже выданное снимаем с выбора: повтор после отказа не споткнётся о него.
            // Ядро ответило «уже есть» (например, прошлый ответ потерялся): остальные выбранные всё равно даём, а об этом говорим.
            val before = mutableListOf<String>()
            for ((kind, title) in StandInTexts.POWERS.filter { it.first in draft.kinds }) {
                if (!state.send(onSignedOut) {
                        try { source.givePower(draft.fields(kind), draft.where.takeIf { inService }, draft.toDeputy) }
                        catch (refused: WorkerApiException) { if (refused.code != "already_assigned") throw refused; before += title }
                    }) return@launch
                edit { copy(kinds = kinds - kind) }
            }
            state.dropDraft(key); panel.back()
            // Новая запись встаёт сверху: показываем её, а не то место, где список остановили.
            state.scroll.requestScrollToItem(0)
            state.say(if (before.isEmpty()) "Полномочия даны." else "Уже было: ${before.joinToString(", ") { it.lowercase() }}. Проверьте срок в списке.")
        }
    }) {
        PersonRow(people.filter { !it.me }.map { it.id to it.name }, draft.person, enabled) { edit { copy(person = it) } }
        PickRow("Где", services.map { it.id to it.title } + (StandInTexts.ORG to "Вся организация"), draft.where, enabled, "where", other = "Не выбрано") { edit { copy(where = it) } }
        SectionTitle("Что можно")
        Panel { StandInTexts.POWERS.forEach { (code, title) -> CheckRow(title, code in draft.kinds, enabled, "power_$code") { on -> edit { copy(kinds = if (on) kinds + code else kinds - code) } } } }
        if (inService) Panel { CheckRow("Передавать заместителю, пока он замещает", draft.toDeputy, enabled, "power_deputy") { edit { copy(toDeputy = it) } } }
        Panel { DayRow("По какой день включительно", draft.to, "standin_to", "Бессрочно", enabled) { edit { copy(to = it) } } }
        if (draft.wrongDates) Text("Этот день уже прошёл.", color = p.danger, fontSize = 14.sp)
        ReasonField(draft.reason, enabled) { edit { copy(reason = it) } }
    }
}

@Composable
private fun CheckRow(text: String, on: Boolean, enabled: Boolean, tag: String, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, enabled = enabled, role = Role.Checkbox, onValueChange = onChange).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Checkbox(on, onCheckedChange = null); Box(Modifier.width(12.dp))
        Text(text, Modifier.weight(1f).padding(vertical = 6.dp), color = staffPalette.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

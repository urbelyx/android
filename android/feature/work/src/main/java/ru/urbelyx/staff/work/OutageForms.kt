package ru.urbelyx.staff.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.ActionBar
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.Outage
import ru.urbelyx.staff.network.OutageView

private const val REASON_MAX = 500
private const val SOURCE_NOTE_MAX = 300
internal const val DAY_MS = 86_400_000L
private const val HOUSES_SHOWN = 6
private const val HOUSE_QUERY_MIN = 3

/** Прокручиваемая форма с ошибкой и главной кнопкой внизу: причина отказа видна, не листая. */
@Composable
internal fun FormPage(error: String?, button: String, tag: String, enabled: Boolean, onSend: () -> Unit, underError: @Composable () -> Unit = {}, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().consumeWindowInsets(WindowInsets.navigationBars).imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp).testTag("outage_form"), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        error?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("outage_error")) { ErrorMessage(it) } }
        underError()
        ActionBar(button, onPrimary = onSend, primaryEnabled = enabled, primaryTag = tag)
    }
}

/** Регистрация отключения или исправление записи. Подтверждает его тот, у кого есть это право. */
@Composable
internal fun OutageFormScreen(panel: PanelState, key: String, source: OutagesSource, onSignedOut: (Exception) -> Unit) {
    val p = staffPalette
    val state = panel.outages
    val scope = rememberCoroutineScope()
    val draft = state.drafts[key]
    if (draft == null) { EmptyState("Черновика больше нет", "Нажмите «Назад»."); return }
    var clearing by rememberSaveable { mutableStateOf(false) }
    fun edit(change: OutageDraft.() -> OutageDraft) = state.edit(key, change)
    LaunchedEffect(state.services.value == null) { if (state.services.value == null) state.services.load(onSignedOut, quiet = false) { source.services() } }
    fun open(o: Outage) {
        if (o.can.supplement) { state.startAct(OutageAct(o.id, OutageActKind.ADD, places = draft.places)); state.dropDraft(key) } else state.forgetMessage()
        panel.slot<Outage>("outage", o.id).put(o)
        panel.replace(PanelCard(PanelPage.OUTAGE, o.id))
        if (o.can.supplement) panel.show(PanelCard(PanelPage.OUTAGE_ACT, o.id))
    }
    FormPage(
        state.error, button = if (state.busy) "Отправляем…" else if (draft.editId != null) "Сохранить" else "Зарегистрировать", tag = "outage_save", enabled = draft.missing.isEmpty() && !state.busy,
        onSend = {
            scope.launch {
                val id = draft.editId
                val saved = state.send(onSignedOut, { if (id != null) "Исправлено." else "Отключение зарегистрировано, ждёт подтверждения." },
                    // Чужая правка: форма собрана по старой записи, сохранить её поверх нельзя.
                    onStale = { if (id != null) { panel.slot<Outage>("outage", id).load(onSignedOut) { source.get(id) }; state.dropDraft(key); panel.replace(PanelCard(PanelPage.OUTAGE, id)) } },
                ) { if (id != null) source.update(id, draft.version, draft.fields()) else source.create(draft.fields()) } ?: return@launch
                state.dropDraft(key)
                if (saved.state == "draft") state.view = OutageView.PENDING
                panel.slot<Outage>("outage", saved.id).put(saved)
                panel.replace(PanelCard(PanelPage.OUTAGE, saved.id))
            }
        },
        // Уже есть такая запись: открыть её с теми же домами можно прямо под отказом.
        underError = {
            state.existing.take(2).forEach { o ->
                SecondaryButton("Открыть: ${OutageTexts.resource(o.resource)}, ${OutageTexts.where(o)}", onClick = { open(o) }, modifier = Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 8.dp).testTag("outage_existing_${o.id}"))
            }
        },
    ) {
        if (draft.noticeText.isNotEmpty()) Text(draft.noticeText, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
        Choice("Что отключено", OutageTexts.RESOURCE.toList(), draft.resource, !state.busy, "resource") { edit { copy(resource = it) } }
        Choice("Вид", OutageTexts.KIND.toList(), draft.kind, !state.busy, "kind") { edit { copy(kind = it) } }
        PlacesField(draft.places, !state.busy, source, onSignedOut) { edit { copy(places = it) } }
        StaffTextField(draft.reason, { v -> edit { copy(reason = v.take(REASON_MAX)) } }, "Причина", singleLine = false, minLines = 2, enabled = !state.busy, placeholder = "Эти слова увидит житель", readableWhenDisabled = true,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.testTag("outage_reason"))
        Panel {
            MomentRow(if (draft.kind == "planned") "Начнётся" else "Началось", draft.from, "Не указано", !state.busy, "outage_from") { edit { copy(from = it) } }
            MomentRow("Срок восстановления", draft.to, "Неизвестен", !state.busy, "outage_to", clear = "Срок неизвестен") { edit { copy(to = it) } }
        }
        if (draft.to.isEmpty()) Text("Если срок неизвестен, жителю так и скажем.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        val services = listOf("" to "Участок дома") + state.services.value.orEmpty().map { it.id to it.title }
        PickRow("Ответственная служба", services, draft.service, !state.busy, "service") { edit { copy(service = it) } }
        state.services.error?.let { Text("Список служб не загрузился: ответит участок дома или прежняя служба.", color = p.danger, fontSize = 14.sp) }
        PickRow("Откуда известно", (OutageTexts.SOURCES_TO_PICK + draft.source).distinct().map { it to OutageTexts.source(it) }, draft.source, !state.busy, "source") { edit { copy(source = it) } }
        StaffTextField(draft.note, { v -> edit { copy(note = v.take(SOURCE_NOTE_MAX)) } }, "Кто сообщил, номер телефонограммы", enabled = !state.busy, readableWhenDisabled = true, modifier = Modifier.testTag("outage_note"))
        if (draft.missing.isNotEmpty()) Text("Ещё нужно: ${draft.missing.joinToString(", ")}.", color = p.muted, fontSize = 14.sp, modifier = Modifier.testTag("outage_missing"))
        TextButton(onClick = { clearing = true }, enabled = !state.busy, modifier = Modifier.heightIn(min = 48.dp).testTag("outage_drop")) { Text("Убрать черновик", color = p.danger, fontSize = 16.sp) }
    }
    if (clearing) AlertDialog(onDismissRequest = { clearing = false }, title = { Text("Убрать черновик?") }, text = { Text("Всё набранное сотрётся.", color = p.muted, fontSize = 14.sp) },
        confirmButton = { TextButton(onClick = { clearing = false; panel.back(); state.dropDraft(key) }, modifier = Modifier.testTag("outage_drop_yes")) { Text("Убрать", color = p.danger, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Оставить") } })
}

/** Восстановление, сроки, новые места и отмена. */
@Composable
internal fun OutageActScreen(panel: PanelState, id: String, source: OutagesSource, onSignedOut: (Exception) -> Unit) {
    val p = staffPalette
    val state = panel.outages
    val scope = rememberCoroutineScope()
    val load = outageSlot(panel, id, source, onSignedOut)
    val o = load.value
    val act = state.act?.takeIf { it.id == id }
    if (o == null || act == null) { LoadedCard(load, panel::reload) { EmptyState("Действие закончено", "Нажмите «Назад».") }; return }
    val enabled = !state.busy
    fun send(done: (Outage) -> String, call: () -> Outage) {
        scope.launch {
            val fresh = state.send(onSignedOut, done, onStale = { load.load(onSignedOut) { source.get(id) } }, call = call) ?: return@launch
            load.put(fresh); state.dropAct(); panel.replace(PanelCard(PanelPage.OUTAGE, id))
        }
    }
    val words = if (state.busy) "Отправляем…" else null
    when (act.kind) {
        OutageActKind.RESTORE -> {
            val open = o.places.filter { it.confirmed && it.restoredAt == null }
            val places = restoredPlaces(o, act)
            FormPage(state.error, words ?: if (places == null) "Восстановлено везде" else "Отметить", "outage_send", enabled && places?.isEmpty() != true, onSend = {
                send({ if (it.state == "finished") "Восстановлено, отключение завершено." else "Восстановление отмечено." }) { source.restore(o, places, act.at, act.note) }
            }) {
                SectionTitle("Где восстановили")
                Panel {
                    open.forEach { place ->
                        val on = place.id !in act.off
                        Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, enabled = enabled, role = Role.Checkbox) { state.editAct { copy(off = if (on) off + place.id else off - place.id) } }.testTag("restore_${place.id}"),
                            verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(on, onCheckedChange = null); Box(Modifier.width(12.dp))
                            Text("${place.address}, ${OutageTexts.part(place)}", Modifier.weight(1f).padding(vertical = 6.dp), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
                        }
                    }
                }
                // Дом отключён целиком, а дали не везде: можно назвать подъезды и стояки.
                open.filter { it.part == "house" && it.id in act.off }.forEach { house ->
                    val mine = act.places.firstOrNull { it.houseId == house.houseId } ?: PickedPlace(house.houseId, house.address)
                    Text("${house.address}: если дали только в части дома, укажите где.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                    PartFields(mine, enabled, "например, 1, 2") { next -> state.editAct { copy(places = this.places.filter { it.houseId != house.houseId } + next) } }
                }
                Panel { MomentRow("Когда дали", act.at.orEmpty(), "Сейчас", enabled, "restore_at", latest = StaffLanguage.clock()) { state.editAct { copy(at = it.ifEmpty { null }) } } }
                NoteField("Пояснение", act.note, enabled) { state.editAct { copy(note = it) } }
            }
        }
        OutageActKind.TERMS -> {
            val reason = act.reason?.trim()?.takeIf { it != o.reason }
            val start = act.startAt?.takeIf { it != o.actualStartAt }
            val end = act.endAt?.takeIf { it != o.plannedEndAt.orEmpty() }
            FormPage(state.error, words ?: "Сохранить", "outage_send", enabled && reason?.isEmpty() != true && (reason != null || start != null || end != null),
                onSend = { send({ "Сроки изменены." }) { source.terms(o, reason, start, end, act.note) } }) {
                Panel {
                    MomentRow("Срок восстановления", act.endAt ?: o.plannedEndAt.orEmpty(), "Неизвестен", enabled, "outage_to", clear = "Срок неизвестен") { state.editAct { copy(endAt = it) } }
                    MomentRow("Началось на самом деле", act.startAt ?: o.actualStartAt.orEmpty(), "Не указано", enabled, "outage_from") { state.editAct { copy(startAt = it) } }
                }
                if ((act.endAt ?: o.plannedEndAt).isNullOrEmpty()) Text("Без срока жителю ответим, что он пока неизвестен.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                StaffTextField(act.reason ?: o.reason, { v -> state.editAct { copy(reason = v.take(REASON_MAX)) } }, "Причина", singleLine = false, minLines = 2, enabled = enabled, readableWhenDisabled = true, modifier = Modifier.testTag("outage_reason"))
                NoteField("Почему меняем", act.note, enabled) { state.editAct { copy(note = it) } }
            }
        }
        OutageActKind.ADD -> FormPage(state.error, words ?: "Добавить", "outage_send", enabled && act.places.isNotEmpty(),
            onSend = { send({ "Места добавлены." }) { source.addPlaces(o, act.places.map { it.toInput() }) } }) {
            Text("${OutageTexts.resource(o.resource)}, ${OutageTexts.where(o)}", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            PlacesField(act.places, enabled, source, onSignedOut) { state.editAct { copy(places = it) } }
            if (o.state == "confirmed") Text("Новые места начнут действовать после подтверждения.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
        OutageActKind.CANCEL -> FormPage(state.error, words ?: "Отменить запись", "outage_send", enabled && act.note.isNotBlank(), onSend = { send({ "Запись отменена." }) { source.cancel(o, act.note) } }) {
            Text("${OutageTexts.resource(o.resource)}, ${OutageTexts.where(o)}", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            NoteField("Почему отменяем", act.note, enabled) { state.editAct { copy(note = it) } }
            Text("Если ресурс уже дали, вернитесь и выберите «Восстановлено».", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@Composable
private fun NoteField(label: String, value: String, enabled: Boolean, onChange: (String) -> Unit) =
    StaffTextField(value, { onChange(it.take(REASON_MAX)) }, label, singleLine = false, minLines = 2, enabled = enabled, readableWhenDisabled = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), modifier = Modifier.testTag("outage_act_note"))

/** Дома отключения: можно несколько, у каждого свои подъезды и стояки. */
@Composable
private fun PlacesField(list: List<PickedPlace>, enabled: Boolean, source: OutagesSource, onSignedOut: (Exception) -> Unit, onChange: (List<PickedPlace>) -> Unit) {
    val p = staffPalette
    var query by rememberSaveable { mutableStateOf("") }
    val found = remember { Loaded<Found<List<HouseChoice>>>() }
    val words = query.trim()
    LaunchedEffect(words) {
        if (words.length < HOUSE_QUERY_MIN || found.has(words)) return@LaunchedEffect
        delay(300)
        found.load(onSignedOut, words) { Found(words, source.houses(words)) }
    }
    SectionTitle("Где")
    list.forEach { place ->
        Panel {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("place_${place.houseId}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(place.address, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                PartFields(place, enabled, "все") { next -> onChange(list.map { if (it.houseId == place.houseId) next else it }) }
                TextButton(onClick = { onChange(list.filter { it.houseId != place.houseId }) }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp).testTag("place_drop_${place.houseId}")) { Text("Убрать дом", color = p.danger, fontSize = 16.sp) }
            }
        }
    }
    if (list.isNotEmpty()) Text("Несколько подъездов или стояков пишите через запятую. Пусто значит весь дом.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    StaffTextField(query, { query = it.take(100) }, if (list.isEmpty()) "Улица и номер дома" else "Добавить ещё дом", enabled = enabled, modifier = Modifier.testTag("place_search"))
    if (words.length < HOUSE_QUERY_MIN) return
    val houses = found.value?.takeIf { it.query == words }?.result?.filter { house -> list.none { it.houseId == house.id } }
    when {
        found.error != null -> Text("Справочник домов не ответил. Проверьте связь и наберите ещё раз.", color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
        houses == null -> Text("Ищем дом…", color = p.muted, fontSize = 14.sp)
        houses.isEmpty() -> Text("По этим словам домов в справочнике нет.", color = p.muted, fontSize = 14.sp)
        else -> Panel {
            houses.take(HOUSES_SHOWN).forEach { house ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button) { onChange(list + PickedPlace(house.id, house.address)); query = "" }.testTag("place_pick_${house.id}"), verticalAlignment = Alignment.CenterVertically) {
                    Text(house.address, Modifier.weight(1f).padding(vertical = 6.dp), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
                }
            }
        }
    }
}

@Composable
private fun PartFields(place: PickedPlace, enabled: Boolean, hint: String, onChange: (PickedPlace) -> Unit) {
    StaffTextField(place.entrances, { onChange(place.copy(entrances = it.take(100))) }, "Подъезды", enabled = enabled, placeholder = hint, readableWhenDisabled = true, modifier = Modifier.testTag("place_entrances_${place.houseId}"))
    StaffTextField(place.risers, { onChange(place.copy(risers = it.take(100))) }, "Стояки", enabled = enabled, placeholder = hint, readableWhenDisabled = true, modifier = Modifier.testTag("place_risers_${place.houseId}"))
}

/** Короткий выбор одного из нескольких, весь на виду. */
@Composable
internal fun Choice(title: String, items: List<Pair<String, String>>, chosen: String, enabled: Boolean, tag: String, onPick: (String) -> Unit) {
    SectionTitle(title)
    Panel { items.forEach { (id, text) -> RadioRow(text, id == chosen, enabled, "${tag}_$id") { onPick(id) } } }
}

@Composable
private fun RadioRow(text: String, on: Boolean, enabled: Boolean, tag: String, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(on, enabled = enabled, role = Role.RadioButton, onClick = onPick).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(on, onClick = null); Box(Modifier.width(12.dp))
        Text(text, Modifier.weight(1f).padding(vertical = 6.dp), color = staffPalette.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

/** Длинный или редкий выбор: строка с выбранным, список — в окне. */
@Composable
internal fun PickRow(title: String, items: List<Pair<String, String>>, chosen: String, enabled: Boolean, tag: String, other: String = "Прежняя служба", onPick: (String) -> Unit) =
    Panel { PickLine(title, items, chosen, enabled, tag, other, onPick) }

/** То же без своей плитки: строка внутри чужой. */
@Composable
internal fun PickLine(title: String, items: List<Pair<String, String>>, chosen: String, enabled: Boolean, tag: String, other: String, onPick: (String) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    ValueRow(title, items.firstOrNull { it.first == chosen }?.second ?: other, enabled, "pick_$tag") { open = true }
    if (open) AlertDialog(onDismissRequest = { open = false }, containerColor = staffPalette.surface, title = { Text(title, color = staffPalette.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) { items.forEach { (id, text) -> RadioRow(text, id == chosen, true, "${tag}_${id.ifEmpty { "none" }}") { open = false; onPick(id) } } } },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Закрыть") } })
}

@Composable
internal fun ValueRow(label: String, value: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val p = staffPalette
    val below = oneUnderAnother()
    val change = @Composable { Text("Изменить", color = if (enabled) p.accent else p.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClickLabel = "Изменить", onClick = onClick).padding(vertical = 6.dp).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = p.muted, fontSize = 13.sp)
            Text(value, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
            if (below) change()
        }
        if (!below) { Spacer(Modifier.width(12.dp)); change() }
    }
}

/** День и время. [value] пусто — показываем [empty]; [clear] — кнопка, которая снова делает пустым; [latest] — позже нельзя. */
@Composable
internal fun MomentRow(label: String, value: String, empty: String, enabled: Boolean, tag: String, clear: String? = null, latest: Instant? = null, onChange: (String) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    ValueRow(label, if (value.isEmpty()) empty else panelMoment(value), enabled, tag) { picking = true }
    if (clear != null && value.isNotEmpty()) TextButton(onClick = { onChange("") }, enabled = enabled, modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_clear")) { Text(clear, fontSize = 16.sp) }
    if (picking) MomentDialog(label, runCatching { Instant.parse(value) }.getOrNull() ?: StaffLanguage.clock(), onDismiss = { picking = false }) { picked ->
        picking = false
        onChange((if (latest != null && picked > latest) latest else picked).toString())
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MomentDialog(title: String, initial: Instant, onDismiss: () -> Unit, onPick: (Instant) -> Unit) {
    val p = staffPalette
    val zone = ZoneId.systemDefault()
    val start = initial.atZone(zone)
    var day by rememberSaveable { mutableStateOf<Long?>(null) }
    val chosen = day
    if (chosen == null) {
        val dates = rememberDatePickerState(initialSelectedDateMillis = start.toLocalDate().toEpochDay() * DAY_MS)
        DatePickerDialog(onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { day = dates.selectedDateMillis?.let { Math.floorDiv(it, DAY_MS) } }, enabled = dates.selectedDateMillis != null) { Text("Дальше") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }) { DatePicker(dates) }
    } else {
        val time = rememberTimePickerState(start.hour, start.minute, is24Hour = true)
        AlertDialog(onDismissRequest = onDismiss, containerColor = p.surface, title = { Text(title, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) }, text = { TimePicker(time) },
            confirmButton = { TextButton(onClick = { onPick(LocalDate.ofEpochDay(chosen).atTime(time.hour, time.minute).atZone(zone).toInstant()) }) { Text("Готово") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
    }
}

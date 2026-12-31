package ru.urbelyx.staff.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import kotlinx.coroutines.launch
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.QuickFilters
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.JournalRow

/** «Журнал»: кто что сделал. Только чтение, новые записи сверху. Запись о заявке открывает заявку. */
@Composable
internal fun JournalScreen(panel: PanelState, source: JournalSource, wholeOrg: Boolean, onTask: (Long) -> Unit, onSignedOut: (Exception) -> Unit) {
    val state = panel.journal
    val scope = rememberCoroutineScope()
    var filters by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(state.filter, panel.refresh) { state.load(source, panel.refresh, onSignedOut) }
    LaunchedEffect(panel.refresh) { state.names(source, onSignedOut) }
    val people = state.people.value.orEmpty()
    val names = people.toMap()
    val services = state.services.value.orEmpty().toMap()
    val page = state.list.value
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize().testTag("journal_list"), state = state.scroll, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp)) {
            item(key = "sections") {
                Box(Modifier.acrossPadding()) {
                    QuickFilters(JournalTexts.SECTIONS.map { it.second to null }, JournalTexts.SECTIONS.indexOfFirst { it.first == state.section }, tags = JournalTexts.SECTIONS.map { "journal_${it.first.ifEmpty { "all" }}" }) {
                        state.section = JournalTexts.SECTIONS[it].first
                    }
                }
            }
            item(key = "filters") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = { filters = !filters }, shape = RectangleShape, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("journal_filters")) {
                        Text(if (filters) "Скрыть отбор" else JournalTexts.chosen(state, names), color = staffPalette.accent, fontSize = 16.sp)
                    }
                    if (filters) {
                        StaffTextField(state.number, { state.number = it.filter(Char::isDigit).take(9) }, "Номер заявки", keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.testTag("journal_number"))
                        PickRow("Кто", listOf("" to "Все сотрудники") + people, state.actor, true, "actor", other = "Сотрудник выбран") { state.actor = it }
                        Panel {
                            DayRow("С даты", state.from, "journal_from") { state.from = it }
                            DayRow("По дату", state.to, "journal_to") { state.to = it }
                        }
                    }
                    if (state.filtered) TextButton(onClick = state::reset, shape = RectangleShape, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("journal_reset")) { Text("Сбросить отбор", fontSize = 16.sp) }
                }
            }
            state.list.error?.let { text -> item(key = "failed") { LoadFailed(text, panel::reload) } }
            when {
                page == null -> if (state.list.error == null) item(key = "wait") { EmptyState("Загружаем…") }
                page.items.isEmpty() -> item(key = "empty") { EmptyState("Записей нет", JournalTexts.whyEmpty(state.filtered, wholeOrg), Modifier.testTag("journal_empty")) }
                else -> {
                    items(page.items, key = { it.id }) { row -> JournalLine(row, JournalTexts.detail(row, names, services), onTask) }
                    if (state.hasMore) item(key = "more") {
                        TextButton(onClick = { scope.launch { state.more(source, onSignedOut) } }, enabled = !state.list.loading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("journal_more")) { Text("Показать ещё", fontSize = 16.sp) }
                    }
                }
            }
        }
        LoadingLine(state.list.loading)
    }
}

@Composable
private fun JournalLine(row: JournalRow, detail: String, onTask: (Long) -> Unit) {
    val p = staffPalette
    val number = row.taskNumber
    Panel {
        Column(Modifier.fillMaxWidth().then(if (number != null) Modifier.clickable(role = Role.Button, onClickLabel = "Открыть заявку") { onTask(number) } else Modifier).heightIn(min = 48.dp).padding(vertical = 8.dp).testTag("journal_row_${row.id}")) {
            Text(JournalTexts.title(row), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            if (detail.isNotEmpty()) Text(detail, color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
            Text("${panelMoment(row.at)} · ${row.actorName ?: "программа"}", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DayRow(label: String, value: String, tag: String, empty: String = "Не важно", enabled: Boolean = true, onChange: (String) -> Unit) {
    var picking by rememberSaveable { mutableStateOf(false) }
    ValueRow(label, if (value.isEmpty()) empty else panelDay(value), enabled, tag) { picking = true }
    if (!picking) return
    val start = runCatching { LocalDate.parse(value) }.getOrNull() ?: StaffLanguage.clock().atZone(ZoneId.systemDefault()).toLocalDate()
    val dates = rememberDatePickerState(initialSelectedDateMillis = start.toEpochDay() * DAY_MS)
    DatePickerDialog(onDismissRequest = { picking = false },
        confirmButton = { TextButton(onClick = { picking = false; dates.selectedDateMillis?.let { onChange(LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MS)).toString()) } }) { Text("Готово") } },
        dismissButton = { TextButton(onClick = { picking = false; onChange("") }) { Text(empty) } }) { DatePicker(dates) }
}

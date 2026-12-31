package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.design.ui.ActionBar
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.HouseChoice
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.WorkTypeChoice

private const val ADDRESS_MAX = 300
private const val PREMISE_MAX = 50
private const val PHONE_MAX = 32
private const val TEXT_MAX = 2000
private const val HOUSE_QUERY_MIN = 3
/** Сколько видов работ на экране сразу и сколько при поиске: как в панели. */
private const val TYPES_SHOWN = 8
private const val TYPES_FOUND = 12

/** Виды работ по словам поиска: сколько показать и сколько осталось за списком. */
internal fun findWorkTypes(all: List<WorkTypeChoice>, query: String): Pair<List<WorkTypeChoice>, Int> {
    val found = all.filter { it.title.contains(query.trim(), ignoreCase = true) }
    val shown = found.take(if (query.isBlank()) TYPES_SHOWN else TYPES_FOUND)
    return shown to found.size - shown.size
}

/**
 * «Новая заявка» по звонку или обращению лично: те же поля и правила, что в панели. Службу и срок определяет ядро.
 * Набранное живёт в [NewTaskState], а не здесь: экран можно закрыть и открыть снова.
 */
@Composable
fun NewTaskScreen(
    state: NewTaskState, loadOptions: suspend () -> NewTaskOptions, findHouses: suspend (String) -> List<HouseChoice>,
    offline: Boolean = false,
    /** Отправили, а ответа нет: заявка могла не дойти, про опасность молчать нельзя. */
    noAnswer: Boolean = false,
    /** Телефон своей службы, если он один. */
    servicePhone: String = "",
    /** Что уже происходит в выбранном доме; null — показывать нечего. */
    houseNow: (@Composable () -> Unit)? = null,
    onSend: () -> Unit,
) {
    val p = staffPalette
    val draft = state.draft
    val enabled = !state.busy && draft.sent == null
    val check = checkNewTask(draft, state.options)
    var attempt by remember { mutableStateOf(0) }
    var clearing by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(attempt, state.owner) { state.loadOptions { withContext(Dispatchers.IO) { loadOptions() } } }
    // Нижний отступ под полосу навигации уже дал Scaffold: клавиатура добавляет только остальное.
    Column(Modifier.fillMaxSize().consumeWindowInsets(WindowInsets.navigationBars).imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp).testTag("new_task_form"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (offline && !noAnswer) DangerByPhone(stuck = false, departmentPhone = servicePhone)
            HouseField(draft, enabled, findHouses, state::edit)
            StaffTextField(draft.premise, { v -> state.edit { copy(premise = v.take(PREMISE_MAX)) } }, "Квартира", enabled = enabled, readableWhenDisabled = true, modifier = Modifier.testTag("new_task_premise"))
            if (houseNow != null && draft.house != null) houseNow()
            StaffTextField(draft.phone, { v -> state.edit { copy(phone = v.take(PHONE_MAX)) } }, "Телефон жителя", enabled = enabled,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone), readableWhenDisabled = true, modifier = Modifier.testTag("new_task_phone"))
            StaffTextField(draft.text, { v -> state.edit { copy(text = v.take(TEXT_MAX)) } }, "Что случилось", singleLine = false, minLines = 3, enabled = enabled,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences), readableWhenDisabled = true, modifier = Modifier.testTag("new_task_text"))
            WorkTypeField(draft.workType, state.options, state.optionsFailed, enabled, onRetry = { attempt++ }) { type -> state.edit { copy(workType = type) } }
            if (check.target.choose) {
                SectionTitle("В какую службу")
                HandoverServiceList(state.options?.own, failed = false, chosen = draft.serviceId, onRetry = {}) { id -> state.edit { copy(serviceId = id) } }
            }
            if (enabled && check.stop == null && check.missing.isNotEmpty()) Text("Ещё нужно: ${check.missing.joinToString(", ")}.", color = p.muted, fontSize = 14.sp,
                modifier = Modifier.testTag("new_task_missing"))
            if (!draft.isBlank && !state.busy) TextButton(onClick = { clearing = true }, modifier = Modifier.heightIn(min = 48.dp).testTag("new_task_clear")) {
                Text("Убрать черновик", color = p.danger, fontSize = 16.sp)
            }
        }
        if (noAnswer) DangerByPhone(stuck = true, departmentPhone = servicePhone, Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        // Причина рядом с кнопкой, а не в конце формы: её видно, не листая.
        (state.error ?: check.stop?.takeIf { enabled })?.let { text -> Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("new_task_error")) { ErrorMessage(text) } }
        ActionBar(primary = when { state.busy -> "Отправляем…"; draft.sent != null -> "Повторить"; offline -> "Сохранить на телефоне"; else -> "Создать заявку" }, onPrimary = onSend,
            primaryEnabled = !state.busy && (draft.sent != null || check.ready), primaryTag = "new_task_send")
    }
    if (clearing) AlertDialog(
        onDismissRequest = { clearing = false },
        title = { Text("Убрать черновик?") },
        text = { Text(if (draft.sent != null) "Заявка могла уже появиться: проверьте очередь. Набранное сотрётся." else "Всё набранное сотрётся.", color = p.muted, fontSize = 14.sp) },
        confirmButton = { TextButton(onClick = { clearing = false; state.reset(); state.close() }, modifier = Modifier.testTag("new_task_clear_yes")) { Text("Убрать", color = p.danger, fontWeight = FontWeight.SemiBold) } },
        dismissButton = { TextButton(onClick = { clearing = false }) { Text("Оставить") } },
    )
}

/** Адрес: выбор из справочника с третьей буквы. Не нашёлся — заявка уйдёт с адресом, как написано. */
@Composable
private fun HouseField(draft: NewTaskDraft, enabled: Boolean, find: suspend (String) -> List<HouseChoice>, edit: (NewTaskDraft.() -> NewTaskDraft) -> Unit) {
    val p = staffPalette
    val house = draft.house
    if (house != null) {
        Picked("Адрес", house.address, "Другой адрес", enabled, "new_task_house") { edit { copy(house = null, address = "") } }
        return
    }
    val query = draft.address.trim()
    var found by remember { mutableStateOf<Pair<String, List<HouseChoice>>?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(query, enabled) {
        failed = false
        if (query.length < HOUSE_QUERY_MIN || !enabled || found?.first == query) return@LaunchedEffect
        delay(300)
        try {
            found = query to withContext(Dispatchers.IO) { find(query) }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) { failed = true }
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        StaffTextField(draft.address, { v -> edit { copy(address = v.take(ADDRESS_MAX)) } }, "Адрес: улица и дом", enabled = enabled,
            keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words), readableWhenDisabled = true, modifier = Modifier.testTag("new_task_address"))
        val houses = found?.takeIf { it.first == query }?.second
        when {
            !enabled || query.length < HOUSE_QUERY_MIN -> Unit
            failed -> Text("Справочник домов не ответил. Заявка уйдёт с адресом, как написано.", color = p.muted, fontSize = 14.sp)
            houses == null -> Text("Ищем дом…", color = p.muted, fontSize = 14.sp)
            houses.isEmpty() -> Text("В справочнике не нашли. Заявка уйдёт с адресом, как написано: дом определит программа или диспетчер.", color = p.muted, fontSize = 14.sp)
            else -> Panel { houses.forEach { item -> OptionRow(item.address, "new_task_house_${item.id}") { edit { copy(house = item, address = item.address) } } } }
        }
    }
}

@Composable
internal fun WorkTypeField(chosen: WorkTypeChoice?, options: NewTaskOptions?, failed: Boolean, enabled: Boolean, onRetry: () -> Unit, onPick: (WorkTypeChoice?) -> Unit) {
    val p = staffPalette
    if (chosen != null) { Picked("Вид работ", chosen.title, "Другой вид работ", enabled, "new_task_type") { onPick(null) }; return }
    var query by rememberSaveable { mutableStateOf("") }
    SectionTitle("Вид работ")
    when {
        options == null && failed -> Column {
            Text("Виды работ не загрузились. Набранное сохранено.", color = p.danger, fontSize = 14.sp)
            TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp).testTag("new_task_types_retry")) { Text("Повторить", color = p.accent, fontSize = 16.sp) }
        }
        options == null -> Text("Загружаем виды работ…", color = p.muted, fontSize = 14.sp)
        else -> {
            val (shown, more) = findWorkTypes(options.workTypes, query)
            StaffTextField(query, { query = it }, "Найти вид работ", enabled = enabled, modifier = Modifier.testTag("new_task_type_search"))
            if (shown.isEmpty()) Text("Такого вида работ нет. Попробуйте другое слово.", color = p.muted, fontSize = 14.sp)
            else Panel { shown.forEach { type -> OptionRow(type.title, "new_task_type_${type.id}", enabled) { onPick(type) } } }
            if (more > 0) Text("Есть ещё $more. Напишите часть названия, чтобы найти.", color = p.muted, fontSize = 14.sp)
        }
    }
}

/** Выбранное из списка: что выбрано и кнопка поменять. */
@Composable
private fun Picked(label: String, value: String, change: String, enabled: Boolean, tag: String, onChange: () -> Unit) {
    val p = staffPalette
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag(tag)) {
            Text(label, color = p.muted, fontSize = 13.sp)
            Text(value, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            // Без своего отступа: подпись стоит вровень с выбранным.
            if (enabled) TextButton(onClick = onChange, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("${tag}_change")) { Text(change, color = p.accent, fontSize = 16.sp) }
        }
    }
}

@Composable
private fun OptionRow(text: String, tag: String, enabled: Boolean = true, onPick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, role = Role.Button, onClick = onPick).testTag(tag), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = staffPalette.ink, fontSize = 16.sp, lineHeight = 22.sp, modifier = Modifier.weight(1f).padding(vertical = 6.dp))
    }
}

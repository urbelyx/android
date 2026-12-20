package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.EmptyState
import ru.urbelyx.app.design.ui.QuickFilters
import ru.urbelyx.app.design.ui.Req
import ru.urbelyx.app.design.ui.RequestCard
import ru.urbelyx.app.design.ui.StaffTextField
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.TaskCounts
import ru.urbelyx.app.tasks.TaskList
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskStatus
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.network.TaskFilter
import ru.urbelyx.app.tasks.Format
import ru.urbelyx.app.tasks.SignedIn

/** Быстрый отбор. Каждый — параметры `GET /tasks` из договора, число — из `GET /tasks/counts`. Своих правил нет. */
internal enum class ListFilter(val label: String, val count: (TaskCounts) -> Int?) {
    MINE("Мои", { it.mine }),
    FREE("Свободные", { null }),
    OPEN("Открытые", { it.open }),
    UNASSIGNED("Без исполнителя", { it.unassigned }),
    ATTENTION("Нужен человек", { it.needsAttention }),
    OVERDUE("Просрочены", { it.overdue }),
    DONE("Ждут подтверждения", { it.awaitingConfirm }),
    EMERGENCY("Возможная авария", { it.emergency }),
    ESCALATED("Подняты выше", { null });

    fun filter(me: String, q: String): TaskFilter = when (this) {
        MINE -> TaskFilter(statuses = TaskFilter.OPEN, assigneeId = me)
        FREE -> TaskFilter(available = true)
        OPEN -> TaskFilter(statuses = TaskFilter.OPEN, q = q)
        UNASSIGNED -> TaskFilter(statuses = TaskFilter.OPEN, unassigned = true, q = q)
        ATTENTION -> TaskFilter(statuses = TaskFilter.OPEN, needsAttention = true, q = q)
        OVERDUE -> TaskFilter(overdue = true, q = q)
        DONE -> TaskFilter(statuses = listOf(TaskStatus.DONE), q = q)
        EMERGENCY -> TaskFilter(statuses = TaskFilter.OPEN, emergency = true, q = q)
        ESCALATED -> TaskFilter(statuses = TaskFilter.OPEN, escalated = true, q = q)
    }

    companion object {
        val MY_TABS = listOf(MINE, FREE)
        val ALL_TABS = entries.drop(2)
    }
}

/**
 * Список задач. [mine] — «Мои задачи»: свои и свободные (можно взять себе).
 * Иначе — все задачи, видимые по правам, с отборами, числами и поиском (номер, адрес, телефон, текст).
 */
@Composable
fun TaskListScreen(session: SignedIn, mine: Boolean, refreshKey: Int, onOpen: (Task) -> Unit, onSignedOut: () -> Unit) {
    val filters = if (mine) ListFilter.MY_TABS else ListFilter.ALL_TABS
    var selected by rememberSaveable(mine) { mutableIntStateOf(0) }
    var query by rememberSaveable(mine) { mutableStateOf("") }
    var applied by rememberSaveable(mine) { mutableStateOf("") }
    var result by remember { mutableStateOf<TaskList?>(null) }
    var counts by remember { mutableStateOf<TaskCounts?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    // Другой отбор — старый список убираем сразу, чтобы не показать чужие задачи под новым названием.
    LaunchedEffect(mine, selected, applied) { result = null }
    LaunchedEffect(mine, selected, applied, refreshKey) {
        error = null
        loading = true
        runCatching { session.tasks(filters[selected].filter(session.me.userId, applied)) }
            .onSuccess { result = it }
            .onFailure { e -> if (e is ApiError && e.signedOut) onSignedOut() else error = e.message ?: "Не удалось загрузить задачи" }
        counts = runCatching { session.counts() }.getOrNull() ?: counts
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        Spacer(Modifier.height(12.dp))
        if (!mine) SearchField(query, { query = it }, onSearch = { applied = query.trim() })
        QuickFilters(filters.map { f -> f.label to counts?.let(f.count) }, selected, filters.map { "filter_${it.name.lowercase()}" }) { selected = it }
        if (loading && result != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("list_loading"), color = staffPalette.accent)
        val list = result
        when {
            error != null -> Column(Modifier.padding(16.dp)) { EmptyState("Не удалось загрузить", error) }
            list == null -> Column(Modifier.fillMaxWidth().padding(32.dp)) { CircularProgressIndicator(color = staffPalette.accent) }
            list.items.isEmpty() -> Column(Modifier.padding(16.dp)) { EmptyState(emptyTitle(filters[selected], applied), null) }
            else -> LazyColumn(Modifier.testTag("task_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (list.total > list.items.size) item {
                    Text("Показаны ${list.items.size} из ${list.total}. Сузьте отбор или найдите по номеру.", color = staffPalette.warning, fontSize = 13.sp)
                }
                items(list.items, key = { it.id }) { task ->
                    RequestCard(card(task, showAssignee = !mine), Modifier.clickable { onOpen(task) }.testTag("task_${task.id}"))
                }
            }
        }
    }
}

private fun emptyTitle(filter: ListFilter, q: String) = when {
    q.isNotEmpty() -> "По запросу «$q» ничего нет"
    filter == ListFilter.MINE -> "Своих задач нет"
    filter == ListFilter.FREE -> "Свободных задач нет"
    else -> "Ничего не найдено"
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, onSearch: () -> Unit) {
    StaffTextField(value, { onChange(it.take(100)) }, "Номер, адрес, телефон или текст",
        Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 10.dp).testTag("task_search"),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }))
}

internal fun card(task: Task, showAssignee: Boolean) = Req(
    number = "№${task.number}",
    topic = task.title,
    address = task.address.line(),
    due = Format.due(task),
    status = task.status.title,
    tone = Format.tone(task.status),
    overdue = Format.overdue(task),
    assignee = if (showAssignee) task.assigneeName ?: "Не назначен" else null,
    urgent = task.emergencyGroup != null,
    dueSoon = Format.dueSoon(task),
    // Заголовок от ядра уже «вид работ: уточнение»; здесь — откуда заявка (участок ЖЭУ, Аварийная…).
    service = listOfNotNull(task.serviceName, if (task.workTypeTitle == null) "вид работ не указан" else null).joinToString(" · ").ifEmpty { null },
    attention = if (task.needsAttention) Format.attention(task.attentionReason) else null,
)

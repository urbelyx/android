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
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskStatus
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.network.TaskFilter
import ru.urbelyx.app.tasks.Format
import ru.urbelyx.app.tasks.SignedIn

/** Быстрый отбор над списком. Каждый — это параметры `GET /tasks` из договора; своих правил отбора нет. */
internal enum class ListFilter(val label: String, val filter: TaskFilter, val openOnly: Boolean) {
    OPEN("Открытые", TaskFilter(), true),
    QUEUE("В очереди", TaskFilter(status = TaskStatus.NEW), false),
    ATTENTION("Нужен человек", TaskFilter(needsAttention = true), true),
    ESCALATED("Подняты выше", TaskFilter(escalated = true), true),
    EMERGENCY("Возможная авария", TaskFilter(emergency = true), false),
    DONE("Ждут подтверждения", TaskFilter(status = TaskStatus.DONE), false),
}

/**
 * Список задач. [mine] — «Мои задачи»: открытые, назначенные на вошедшего.
 * Иначе — все задачи, видимые по правам, с быстрыми отборами.
 */
@Composable
fun TaskListScreen(session: SignedIn, mine: Boolean, refreshKey: Int, onOpen: (Task) -> Unit, onSignedOut: () -> Unit) {
    val filters = if (mine) listOf(ListFilter.OPEN) else ListFilter.entries
    var selected by rememberSaveable(mine) { mutableIntStateOf(0) }
    var tasks by remember { mutableStateOf<List<Task>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var loading by remember { mutableStateOf(false) }
    // Другой отбор — старый список убираем сразу, чтобы не показать чужие задачи под новым названием.
    LaunchedEffect(mine, selected) { tasks = null }
    LaunchedEffect(mine, selected, refreshKey) {
        error = null
        loading = true
        val current = filters[selected]
        runCatching { session.tasks(current.filter) }
            .onSuccess { list ->
                tasks = list.filter { !current.openOnly || it.status.open }
                    .filter { !mine || it.assigneeId == session.me.userId }
                    .sortedWith(compareByDescending<Task> { it.emergencyGroup != null }.thenBy { it.dueAt })
            }
            .onFailure { e -> if (e is ApiError && e.signedOut) onSignedOut() else error = e.message ?: "Не удалось загрузить задачи" }
        loading = false
    }
    Column(Modifier.fillMaxSize()) {
        if (filters.size > 1) {
            Spacer(Modifier.height(12.dp))
            QuickFilters(filters.map { it.label to null }, selected, filters.map { "filter_${it.name.lowercase()}" }) { selected = it }
        }
        if (loading && tasks != null) LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 8.dp).testTag("list_loading"), color = staffPalette.accent)
        val list = tasks
        when {
            error != null -> Column(Modifier.padding(16.dp)) { EmptyState("Не удалось загрузить", error) }
            list == null -> Column(Modifier.fillMaxWidth().padding(32.dp)) { CircularProgressIndicator(color = staffPalette.accent) }
            list.isEmpty() -> Column(Modifier.padding(16.dp)) { EmptyState(if (mine) "Задач нет" else "Ничего не найдено", if (mine) "Новые задачи появятся здесь." else null) }
            else -> LazyColumn(Modifier.testTag("task_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (list.size >= SignedIn.MAX_TASKS) item {
                    Text("Показаны первые ${SignedIn.MAX_TASKS}. Сузьте отбор.", color = staffPalette.warning, fontSize = 13.sp)
                }
                items(list, key = { it.id }) { task ->
                    RequestCard(card(task, session, showAssignee = !mine), Modifier.clickable { onOpen(task) }.testTag("task_${task.id}"))
                }
            }
        }
    }
}

internal fun card(task: Task, session: SignedIn, showAssignee: Boolean) = Req(
    number = session.workTypeTitle(task.workTypeId),
    topic = task.title,
    address = task.address.line(),
    due = Format.due(task),
    status = task.status.title,
    tone = Format.tone(task.status),
    overdue = Format.overdue(task),
    assignee = if (showAssignee) session.personName(task.assigneeId) ?: "Не назначен" else null,
    urgent = task.emergencyGroup != null,
    dueSoon = Format.dueSoon(task),
)

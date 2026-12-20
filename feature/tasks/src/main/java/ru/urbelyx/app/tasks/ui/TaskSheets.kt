package ru.urbelyx.app.tasks.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.InitialsAvatar
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.SheetOverlay
import ru.urbelyx.app.design.ui.StaffTextField
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.WorkType
import ru.urbelyx.app.model.Workload
import ru.urbelyx.app.tasks.SignedIn
import ru.urbelyx.app.tasks.TaskAction

/** Кнопки внизу карточки: главная — первое действие, остальные — под ней. */
@Composable
internal fun ActionButtons(actions: List<TaskAction>, busy: Boolean, onAction: (TaskAction) -> Unit) {
    if (actions.isEmpty()) return
    val p = staffPalette
    Column(Modifier.fillMaxWidth().background(p.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        PrimaryButton(actions.first().label, onClick = { onAction(actions.first()) }, enabled = !busy,
            modifier = Modifier.testTag("action_${actions.first().name.lowercase()}"))
        secondaryRows(actions.drop(1)).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { action ->
                    SecondaryButton(action.label, onClick = { onAction(action) }, enabled = !busy, height = 48.dp,
                        modifier = Modifier.weight(1f).testTag("action_${action.name.lowercase()}"))
                }
            }
        }
    }
}

/** По две кнопки в ряд, но длинная подпись («Закрыть без выезда») — на всю ширину, чтобы не обрезалась. */
internal fun secondaryRows(actions: List<TaskAction>): List<List<TaskAction>> {
    val rows = mutableListOf<List<TaskAction>>()
    var pending: TaskAction? = null
    for (action in actions) {
        val wide = action.label.length > SHORT_LABEL
        when {
            wide -> rows += listOf(action)
            pending == null -> { pending = action; continue }
            else -> { rows += listOf(pending, action); pending = null }
        }
    }
    pending?.let { rows += listOf(it) }
    return rows
}

private const val SHORT_LABEL = 14

/** Шторка с полем текста: отчёт о выполнении или причина отмены. */
@Composable
internal fun TextSheet(title: String, label: String, submit: String, required: Boolean, busy: Boolean, onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var text by remember { mutableStateOf("") }
    BackHandler(onBack = onDismiss)
    SheetOverlay(title) {
        Column(Modifier.padding(horizontal = 16.dp).imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StaffTextField(text, { text = it.take(2000) }, label, Modifier.testTag("sheet_text"), singleLine = false, minLines = 3)
            PrimaryButton(submit, onClick = { onSubmit(text) }, enabled = !busy && (!required || text.isNotBlank()), modifier = Modifier.testTag("sheet_submit"))
            SecondaryButton("Закрыть", onClick = onDismiss, enabled = !busy)
        }
    }
}

/** Выбор исполнителя: сотрудники службы задачи с нагрузкой, на смене сверху, затем менее загруженные. */
@Composable
internal fun AssignSheet(session: SignedIn, task: Task, busy: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    var people by remember { mutableStateOf<List<Workload>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(task.serviceId) {
        runCatching { session.workload(task.serviceId) }
            .onSuccess { list -> people = list.sortedWith(compareByDescending<Workload> { it.onDuty }.thenBy { it.open }.thenBy { it.name }) }
            .onFailure { error = it.message }
    }
    PickSheet("Кому назначить", people?.map { Pick(it.personId, it.name, load(it)) }, error, busy, onDismiss, onPick, avatars = true)
}

private fun load(w: Workload): String = buildList {
    if (w.onDuty) add("на смене")
    add(if (w.open == 0) "свободен" else "открытых ${w.open}")
    if (w.inProgress > 0) add("в работе ${w.inProgress}")
}.joinToString(" · ")

/** Строка выбора: что вернуть, что показать и подпись под ним. */
internal data class Pick(val id: String, val title: String, val note: String? = null)

/** Выбор вида работ для задачи с нераспознанной темой. Оповещения жителям — не задачи, их в списке нет. */
@Composable
internal fun ClassifySheet(session: SignedIn, busy: Boolean, onDismiss: () -> Unit, onPick: (String) -> Unit) {
    val types: List<WorkType> = session.workTypes.values.filter { !it.notification }.sortedBy { it.title }
    val error = if (types.isEmpty()) "Список видов работ недоступен" else null
    PickSheet("Вид работ", types.map { Pick(it.id, it.title) }, error, busy, onDismiss, onPick, avatars = false)
}

@Composable
internal fun PickSheet(
    title: String, items: List<Pick>?, error: String?, busy: Boolean,
    onDismiss: () -> Unit, onPick: (String) -> Unit, avatars: Boolean, empty: String = "Некого назначить: в службе нет активных сотрудников",
) {
    val p = staffPalette
    BackHandler(onBack = onDismiss)
    SheetOverlay(title) {
        Column(Modifier.padding(horizontal = 16.dp)) {
            when {
                error != null -> ErrorText(error)
                items == null -> CircularProgressIndicator(color = p.accent)
                items.isEmpty() -> Text(empty, color = p.muted, fontSize = 14.sp)
                else -> LazyColumn(Modifier.heightIn(max = 420.dp).testTag("pick_list")) {
                    items(items, key = { it.id }) { (id, name, note) ->
                        Row(Modifier.fillMaxWidth().clickable(enabled = !busy) { onPick(id) }.padding(vertical = 10.dp).testTag("pick_$id"),
                            verticalAlignment = Alignment.CenterVertically) {
                            if (avatars) { InitialsAvatar(name, 36.dp); Spacer(Modifier.width(12.dp)) }
                            Column {
                                Text(name, color = p.ink, fontSize = 16.sp)
                                note?.let { Text(it, color = p.muted, fontSize = 14.sp) }
                            }
                        }
                        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            SecondaryButton("Закрыть", onClick = onDismiss, enabled = !busy)
        }
    }
}

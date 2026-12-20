package ru.urbelyx.app.tasks.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.InfoField
import ru.urbelyx.app.design.ui.Panel
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.QuickFilters
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.SheetOverlay
import ru.urbelyx.app.design.ui.StaffTextField
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskEvent
import ru.urbelyx.app.tasks.Format
import ru.urbelyx.app.tasks.SignedIn

/** Как закрыть без выезда — значения `kind` из договора. Повтор или ошибка — это «Отменить», не сюда. */
private val RESOLVE_KINDS = listOf("consultation" to "Консультация", "solved_by_phone" to "Решено по телефону")

/** «Закрыть без выезда»: консультация или решено по телефону, с коротким пояснением. */
@Composable
internal fun ResolveSheet(busy: Boolean, onDismiss: () -> Unit, onSubmit: (kind: String, note: String) -> Unit) {
    var kind by remember { mutableStateOf(0) }
    var note by remember { mutableStateOf("") }
    BackHandler(onBack = onDismiss)
    SheetOverlay("Закрыть без выезда") {
        Column(Modifier.imePadding(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            QuickFilters(RESOLVE_KINDS.map { it.second to null }, kind, RESOLVE_KINDS.map { "resolve_${it.first}" }) { kind = it }
            Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                StaffTextField(note, { note = it.take(2000) }, "Что ответили заявителю", Modifier.testTag("sheet_text"), singleLine = false, minLines = 3)
                PrimaryButton("Закрыть заявку", onClick = { onSubmit(RESOLVE_KINDS[kind].first, note) }, enabled = !busy && note.isNotBlank(),
                    modifier = Modifier.testTag("sheet_submit"))
                SecondaryButton("Назад", onClick = onDismiss, enabled = !busy)
            }
        }
    }
}

/** «Передать в службу»: сначала служба, потом причина. Свою службу в списке не показываем. */
@Composable
internal fun TransferSheet(session: SignedIn, task: Task, busy: Boolean, onDismiss: () -> Unit, onSubmit: (serviceId: String, reason: String) -> Unit) {
    var target by remember { mutableStateOf<String?>(null) }
    val chosen = target
    if (chosen == null) {
        val services = session.services.values.filter { it.id != task.serviceId }.sortedBy { it.title }
        PickSheet("Куда передать", services.map { Pick(it.id, it.title) }, null, busy, onDismiss, { target = it }, avatars = false,
            empty = "Список служб недоступен")
        return
    }
    TextSheet("Передать: ${session.serviceTitle(chosen)}", "Почему передаёте", "Передать", required = true, busy = busy,
        onDismiss = { target = null }) { reason -> onSubmit(chosen, reason) }
}

/** История задачи: кто, что и когда. Пустое имя — сделала программа. */
@Composable
internal fun HistoryPanel(events: List<TaskEvent>) {
    val p = staffPalette
    Panel {
        Text("История", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        events.forEach { e -> InfoField(Format.time(e.at) + " · " + (e.actorName ?: "Программа"), Format.event(e)) }
    }
}

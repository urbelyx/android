package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import org.json.JSONObject
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.WorkerAbsence
import ru.urbelyx.staff.network.coreDayStart
import ru.urbelyx.staff.offline.PendingStaffCommandEntity

private val SHORT_DAY = DateTimeFormatter.ofPattern("dd.MM")

private fun moment(iso: String): Instant = OffsetDateTime.parse(iso).toInstant()

/** Первый и последний день отсутствия. Конец у ядра — начало следующего дня, человеку говорим последний день включительно. */
internal fun absenceDays(absence: WorkerAbsence, zone: ZoneId = ZoneId.systemDefault()): Pair<LocalDate, LocalDate> =
    moment(absence.startsAt).atZone(zone).toLocalDate() to moment(absence.endsAt).minusMillis(1).atZone(zone).toLocalDate()

/** «Больничный, сейчас». Причину ядро отдаёт не всем. */
internal fun absenceTitle(absence: WorkerAbsence, now: Instant): String =
    (JournalTexts.ABSENCE[absence.kind] ?: "Отсутствие") + if (moment(absence.startsAt) <= now && moment(absence.endsAt) > now) ", сейчас" else ""

/** «28.12 — 05.01», а если дни не этого года — с годом. */
internal fun absencePeriod(absence: WorkerAbsence, today: LocalDate, zone: ZoneId = ZoneId.systemDefault()): String {
    val (first, last) = absenceDays(absence, zone)
    val format = if (first.year == last.year && last.year != today.year) RU_DATE else SHORT_DAY
    return if (first == last) first.format(format) else "${first.format(format)} — ${last.format(format)}"
}

/** Что случится с отметкой: подпись кнопки и день для ядра. [day] пусто — сохранить нельзя, [problem] — почему. */
internal data class AbsenceMove(val label: String, val day: String? = null, val problem: String? = null)

internal fun absenceMove(absence: WorkerAbsence, text: String, zone: ZoneId = ZoneId.systemDefault()): AbsenceMove {
    val (first, last) = absenceDays(absence, zone)
    val to = parseRuDate(text)?.let(LocalDate::parse) ?: return AbsenceMove("Продлить", problem = "Дата в виде ДД.ММ.ГГГГ")
    return when {
        to < first -> AbsenceMove("Продлить", problem = "Это раньше начала. Если отметили по ошибке, уберите отметку.")
        to == last -> AbsenceMove("Продлить")
        to > last -> AbsenceMove("Продлить по ${to.format(SHORT_DAY)}", to.toString())
        else -> AbsenceMove("Закончить раньше, ${to.format(SHORT_DAY)}", to.toString())
    }
}

/**
 * Отметки с учётом того, что ещё не ушло с телефона: без связи второе изменение отталкивается от первого, а не от старого срока,
 * иначе ядро отказало бы в нём словами «срок уже изменили». Отказанное не считается.
 */
internal fun withUnsent(absences: List<WorkerAbsence>?, commands: List<PendingStaffCommandEntity>): List<WorkerAbsence>? =
    commands.filter { it.error == null }.fold(absences) { shown, command ->
        val action = command.path.substringAfterLast('/')
        if (action != "absenceend" && action != "absenceremove") return@fold shown
        val body = JSONObject(command.body); val id = body.getString("absenceId")
        if (action == "absenceremove") shown?.filterNot { it.id == id }
        else shown?.map { if (it.id == id) it.copy(endsAt = coreDayStart(body.getString("to"), plusDays = 1)) else it }
    }

/** Идущие и будущие отсутствия человека: продлить, закончить раньше или убрать отметку. null — не загрузились. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AbsenceList(absences: List<WorkerAbsence>?, enabled: Boolean, onEnd: (WorkerAbsence, to: String) -> Unit, onRemove: (WorkerAbsence) -> Unit) {
    val p = staffPalette
    if (absences == null) { Text("Отметки об отсутствии не загрузились.", Modifier.testTag("absences_unknown"), color = p.muted, fontSize = 14.sp); return }
    if (absences.isEmpty()) return
    val now = StaffLanguage.clock()
    val today = now.atZone(ZoneId.systemDefault()).toLocalDate()
    // Запоминаем саму отметку: пока окно открыто, список может обновиться, а сверяется тот срок, который человек видел.
    var moving by remember { mutableStateOf<WorkerAbsence?>(null) }
    var removing by remember { mutableStateOf<WorkerAbsence?>(null) }
    Panel {
        absences.forEachIndexed { index, absence ->
            if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
            Column(Modifier.fillMaxWidth().padding(vertical = 10.dp).testTag("absence_${absence.id}")) {
                Text(absenceTitle(absence, now), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Medium)
                Text(absencePeriod(absence, today), Modifier.padding(top = 2.dp), color = p.muted, fontSize = 14.sp)
                if (absence.note.isNotBlank()) Text(absence.note, Modifier.padding(top = 2.dp), color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    TextButton(onClick = { moving = absence }, enabled = enabled, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("absence_move_${absence.id}")) {
                        Text("Изменить срок", fontWeight = FontWeight.SemiBold)
                    }
                    TextButton(onClick = { removing = absence }, enabled = enabled, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("absence_remove_${absence.id}")) {
                        Text("Убрать", color = if (enabled) p.danger else p.muted, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
    moving?.let { absence ->
        var to by remember(absence) { mutableStateOf(absenceDays(absence).second.format(RU_DATE)) }
        val move = absenceMove(absence, to)
        StaffDialog("Срок отсутствия", { moving = null }, move.label, move.day != null, "absence_move_save", onConfirm = { moving = null; onEnd(absence, move.day!!) }) {
            AbsenceEndForm(absence, to, move.problem) { to = it }
        }
    }
    removing?.let { absence ->
        AlertDialog(
            onDismissRequest = { removing = null },
            title = { Text("Убрать отметку?") },
            text = { Text("${absenceTitle(absence, now)}: ${absencePeriod(absence, today)}. Человек снова будет считаться на месте.", color = p.muted, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { removing = null; onRemove(absence) }, modifier = Modifier.testTag("absence_remove_yes")) { Text("Убрать", color = p.danger, fontWeight = FontWeight.SemiBold) } },
            dismissButton = { TextButton(onClick = { removing = null }) { Text("Оставить") } },
        )
    }
}

@Composable
internal fun AbsenceEndForm(absence: WorkerAbsence, to: String, problem: String?, onTo: (String) -> Unit) {
    val p = staffPalette
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("${JournalTexts.ABSENCE[absence.kind] ?: "Отсутствие"} с ${absenceDays(absence).first.format(RU_DATE)}", color = p.muted, fontSize = 14.sp)
        OutlinedTextField(to, { onTo(it.take(10)) }, label = { Text("Последний день") }, placeholder = { Text("ДД.ММ.ГГГГ") }, singleLine = true,
            shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().testTag("absence_move_to"))
        problem?.let { Text(it, color = p.danger, fontSize = 13.sp) }
    }
}

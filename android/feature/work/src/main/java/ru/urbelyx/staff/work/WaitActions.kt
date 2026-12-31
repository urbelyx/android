package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.TaskWait
import ru.urbelyx.staff.network.WaitReason

const val WAIT_CAPABILITY = "application.wait"
internal const val WAIT_ENDED_NOTICE = "Заявка больше не ждёт."
/** Больше ядро не примет. */
private const val WAIT_NOTE_MAX = 200
/** На сколько суток вперёд: до года — начальник службы и заместитель, остальные до 30 дней. Так же решает ядро. */
internal const val WAIT_DAYS = 30L
internal const val WAIT_DAYS_CHIEF = 366L
/** Молчат только два напоминания, остальное зовёт как обычно. */
internal const val WAIT_HINT = "Срок не изменится, просрочка останется видна. До этого дня не напоминаем, что заявку не взяли или просрочили. Об опасности позовём сразу."
private const val DAY_MILLIS = 86_400_000L
private val WAITABLE = setOf("new", "needs_clarification", "in_progress")

/** Откладывают порученную или начатую работу. Аварию не откладывают. */
internal fun canWait(status: String, priority: String): Boolean = status in WAITABLE && !StaffPriority.isEmergency(priority)

/** Отложить может исполнитель свою заявку, а в своей службе — мастер, начальник и заместитель. Окончательно решает ядро. */
internal fun canWait(application: ForemanApplication, session: StaffMobileSession?): Boolean =
    session != null && application.assigneeUserId != null && canWait(application.status, application.priority) &&
        (WAIT_CAPABILITY in session.capabilitiesIn(application.departmentId) || canWorkOn(application, session))

/** Начальника и заместителя именно этой службы узнаём по праву просить о передаче: у мастера его нет. */
internal fun waitDays(application: ForemanApplication, session: StaffMobileSession?): Long =
    if ("application.handover" in session?.capabilitiesIn(application.departmentId).orEmpty()) WAIT_DAYS_CHIEF else WAIT_DAYS

/** Сегодня по часам приложения: от него зависит, писать ли год. */
private fun today(): LocalDate = StaffLanguage.clock().atZone(ZoneId.systemDefault()).toLocalDate()
internal val TaskWait.shown: String get() = text(today())

/** Итог для человека. [wait] = null — в пояснении назвали опасность: такую заявку ядро не откладывает, а зовёт людей. */
internal fun waitNotice(wait: TaskWait?): String =
    wait?.let { "${it.shown}. Заявка отложена." } ?: "Не отложено: в пояснении названа опасность, ответственных уже вызывают."

/** «Ждёт материал до 30.12» в карточке заявки. Спокойным цветом: срок и просрочка показаны рядом и важнее. */
@Composable
internal fun WaitMark(wait: TaskWait) {
    val p = staffPalette
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.muted.copy(alpha = .12f)).padding(14.dp).testTag("wait_mark")) {
        Text(wait.shown, color = p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
        if (wait.note.isNotBlank()) Text(wait.note, Modifier.padding(top = 4.dp), color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
        if (wait.byName.isNotBlank()) Text(wait.byName, Modifier.padding(top = 4.dp), color = p.muted, fontSize = 13.sp)
    }
}

/** Работу делает другая организация: заявка открыта и остаётся у службы. */
@Composable
internal fun PartnerMark(partner: String) {
    val p = staffPalette
    Text("Работу делает $partner. Результат проверяем мы.", Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.muted.copy(alpha = .12f)).padding(14.dp).testTag("partner_mark"),
        color = p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
}

/**
 * «Отложить», а у отложенной — «Продолжить» и «Изменить день». Форма открывается прямо в карточке, а не окном:
 * случайное касание мимо не прячет набранное. Пока ядро не ответило, форма остаётся: при отказе или обрыве всё на месте.
 * Причину и день заранее не отмечаем, их выбирает человек.
 */
@Composable
internal fun WaitActions(
    applicationId: Long, wait: TaskWait?, enabled: Boolean, onWait: (WaitReason, until: String, note: String) -> Unit, onResume: () -> Unit,
    days: Long = WAIT_DAYS,
    /** Связи нет: действие сохранится на телефоне и уйдёт само. */
    offline: Boolean = false,
    /** Прежнее решение по заявке ещё не отправлено: второе поверх него ядро не примет. Набранное в форме остаётся: вдруг откажет. */
    pending: Boolean = false,
) {
    val p = staffPalette
    // Ключ — само ожидание: сохранилось новое, форма закрылась; отказали — ожидание прежнее, форма открыта.
    val saved = "$applicationId:${wait?.reason}:${wait?.until}:${wait?.note}"
    var editing by rememberSaveable(saved) { mutableStateOf(false) }
    var reason by rememberSaveable(saved) { mutableStateOf(wait?.reason.orEmpty()) }
    var until by rememberSaveable(saved) { mutableStateOf(wait?.until.orEmpty()) }
    var note by rememberSaveable(saved) { mutableStateOf(wait?.note.orEmpty()) }
    if (pending) return
    if (!editing) {
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (wait != null) SecondaryButton("Продолжить", onClick = onResume, enabled = enabled, modifier = Modifier.testTag("wait_resume"), height = 52.dp)
            SecondaryButton(if (wait != null) "Изменить день" else "Отложить", onClick = { editing = true }, enabled = enabled, modifier = Modifier.testTag("wait_open"), height = 52.dp)
        }
        return
    }
    val chosen = WaitReason.entries.firstOrNull { it.code == reason }
    val tomorrow = today().plusDays(1)
    val day = runCatching { LocalDate.parse(until) }.getOrNull()
    val changed = wait == null || reason != wait.reason || until != wait.until || note.trim() != wait.note
    val problem = when {
        chosen == null -> "Выберите, чего ждём."
        day == null -> "Выберите, когда вернуться."
        day < tomorrow -> "Вернуться можно не раньше завтрашнего дня."
        day >= tomorrow.plusDays(days) -> if (days > WAIT_DAYS) "Отложить можно не больше чем на год." else "Дольше $WAIT_DAYS дней откладывает только начальник службы."
        else -> null
    }
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(if (wait != null) "Изменить ожидание" else "Чего ждём", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Column(Modifier.selectableGroup()) {
                WaitReason.entries.forEach { option ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(selected = option == chosen, enabled = enabled, role = Role.RadioButton) { reason = option.code }
                        .testTag("wait_reason_${option.code}"), verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = option == chosen, onClick = null)
                        Text(option.label, Modifier.padding(start = 12.dp, top = 6.dp, bottom = 6.dp), color = p.ink, fontSize = 16.sp, lineHeight = 21.sp)
                    }
                }
            }
            WaitDayRow(day, tomorrow, days, enabled) { until = it.toString() }
            StaffTextField(note, { note = it.take(WAIT_NOTE_MAX) }, "Пояснение (необязательно)", singleLine = false, minLines = 2, modifier = Modifier.testTag("wait_note"))
            Text(problem ?: if (offline) WAIT_OFFLINE else WAIT_HINT, Modifier.testTag("wait_hint"), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            PrimaryButton(if (wait != null) "Сохранить" else "Отложить", onClick = { chosen?.let { onWait(it, until, note.trim()) } },
                enabled = enabled && problem == null && changed, modifier = Modifier.testTag("wait_send"))
            TextButton(onClick = { editing = false }, modifier = Modifier.heightIn(min = 48.dp)) { Text("Отмена", color = p.muted) }
        }
    }
}

internal const val WAIT_OFFLINE = "Нет связи: сохраним на телефоне и отправим, когда она появится."
/** Как действие названо в списке неотправленного и в карточке. */
internal fun waitLabel(number: String, until: String): String = "Отложить $number" + runCatching { " до ${LocalDate.parse(until).format(LABEL_DAY)}" }.getOrDefault("")
private val LABEL_DAY = DateTimeFormatter.ofPattern("d MMMM", Locale("ru"))
private val DAY_TEXT = DateTimeFormatter.ofPattern("d MMMM, EEEE", Locale("ru"))
private val DAY_YEAR_TEXT = DateTimeFormatter.ofPattern("d MMMM yyyy, EEEE", Locale("ru"))
internal fun waitDayText(day: LocalDate, today: LocalDate): String = day.format(if (day.year == today.year) DAY_TEXT else DAY_YEAR_TEXT)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WaitDayRow(day: LocalDate?, tomorrow: LocalDate, days: Long, enabled: Boolean, onDay: (LocalDate) -> Unit) {
    val p = staffPalette
    var picking by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, onClickLabel = "Выбрать день") { picking = true }.padding(vertical = 6.dp).testTag("wait_day"),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Вернуться к заявке", color = p.muted, fontSize = 13.sp)
            Text(day?.let { waitDayText(it, today()) } ?: "День не выбран", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
        }
        Text(if (day == null) "Выбрать" else "Изменить", color = if (enabled) p.accent else p.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    if (!picking) return
    val first = tomorrow.toEpochDay()
    val dates = rememberDatePickerState(
        initialSelectedDateMillis = day?.toEpochDay()?.takeIf { it >= first }?.times(DAY_MILLIS), initialDisplayedMonthMillis = (day?.toEpochDay() ?: first).coerceAtLeast(first) * DAY_MILLIS,
        selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = Math.floorDiv(utcTimeMillis, DAY_MILLIS) in first until first + days
        },
    )
    DatePickerDialog(onDismissRequest = { picking = false },
        confirmButton = {
            TextButton(onClick = { dates.selectedDateMillis?.let { onDay(LocalDate.ofEpochDay(Math.floorDiv(it, DAY_MILLIS))) }; picking = false },
                enabled = dates.selectedDateMillis != null, modifier = Modifier.testTag("wait_day_done")) { Text("Готово") }
        },
        dismissButton = { TextButton(onClick = { picking = false }) { Text("Отмена") } }) { DatePicker(dates) }
}

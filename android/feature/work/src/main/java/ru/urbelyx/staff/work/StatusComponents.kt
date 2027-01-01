package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.WorkerApplication
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffInfoBlock
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StaffStatusTag
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.design.StaffLanguage
import androidx.compose.ui.res.stringResource

@Composable
fun formatWorkDeadline(value: String): String = StaffLanguage.dateTime(LocalContext.current, value)

@Composable
fun InfoBlock(label: String, value: String) {
    StaffInfoBlock(label, value)
}

@Composable
fun StatusPill(status: String) {
    val tone = when (status) {
        "new" -> StatusTone.INFO
        "in_progress" -> StatusTone.ACTIVE
        "needs_clarification" -> StatusTone.WARNING
        "awaiting_review" -> StatusTone.REVIEW
        "closed", "completed" -> StatusTone.SUCCESS
        else -> StatusTone.NEUTRAL
    }
    StaffStatusTag(stringResource(StaffLanguage.statusResource(status)), tone)
}

@Composable
fun ErrorMessage(text: String) {
    StaffMessage(text, StatusTone.DANGER)
}

@Composable
fun SuccessMessage(text: String) {
    StaffMessage(text, StatusTone.SUCCESS)
}

/**
 * Ответ на нажатие закреплён под списком: его видно при любой прокрутке, а кнопки карточки он не сдвигает.
 * Прочитанное убирают крестиком; новое нажатие начинает с чистого места само.
 */
@Composable
internal fun PinnedMessages(error: String?, saved: String?, alarmNotSent: (@Composable () -> Unit)? = null) {
    // «Тревога не ушла» закреплена первой: зелёное «Сохранено» рядом с ней успокаивало бы и отнимало место у карточки.
    if (alarmNotSent != null) Box(Modifier.fillMaxWidth().background(staffPalette.canvas).padding(horizontal = 16.dp, vertical = 8.dp)) { alarmNotSent() }
    // «Действие отправлено» прочли и хватит: закреплённое, оно закрывало бы отчёт, который печатают следом.
    var read by remember(saved) { mutableStateOf(false) }
    val sent = stringResource(ru.urbelyx.staff.design.R.string.staff_action_sent)
    androidx.compose.runtime.LaunchedEffect(saved) { if (saved == sent) { kotlinx.coroutines.delay(SENT_SHOWN_MS); read = true } }
    val notice = saved.takeIf { alarmNotSent == null && !read }
    var hidden by remember(error, notice) { mutableStateOf(false) }
    if (hidden || error == null && notice == null) return
    Row(Modifier.fillMaxWidth().background(staffPalette.canvas).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).testTag("pinned_message"), verticalAlignment = Alignment.CenterVertically) {
        // Крупный шрифт и длинный отказ: текст листается внутри и не закрывает карточку целиком.
        Column(Modifier.weight(1f).heightIn(max = 200.dp).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (error != null) ErrorMessage(error)
            if (notice != null) SuccessMessage(notice)
        }
        IconButton(onClick = { hidden = true }, modifier = Modifier.size(48.dp).testTag("pinned_message_close")) {
            Icon(Icons.Filled.Close, "Скрыть сообщение", tint = staffPalette.muted)
        }
    }
}

/** Аварии, назначенные работнику, пока он смотрел другую заявку: в списке [known] их ещё не было или они не были авариями. */
internal fun alarmsSince(known: List<WorkerApplication>, fresh: List<WorkerApplication>, opened: Long): List<WorkerApplication> =
    fresh.filter { task -> task.id != opened && StaffPriority.isEmergency(task.priority) && task.status != "awaiting_review" &&
        known.none { it.id == task.id && StaffPriority.isEmergency(it.priority) } }

/** По открытой заявке [shown] авария началась, подтверждена или закончилась. Об обычной срочности не спрашиваем: заявку под руками не меняем. */
internal fun alarmChanged(shown: WorkerApplication?, fresh: List<WorkerApplication>): Boolean {
    val before = shown?.priority ?: return false
    val now = fresh.firstOrNull { it.id == shown.id }?.priority ?: return false
    return before != now && (StaffPriority.isEmergency(before) || StaffPriority.isEmergency(now))
}

private const val SENT_SHOWN_MS = 6_000L

/** Обе аварии сразу говорим одной строкой: две над клавиатурой закрыли бы поле, в котором печатают. */
@Composable
internal fun AlarmNotes(here: Boolean, dangers: List<String>, fresh: List<WorkerApplication>) {
    if (here && fresh.isNotEmpty()) {
        val first = fresh.first()
        PinnedAlarm("Авария по этой заявке и новая: ${first.publicNumber}, ${first.address.ifBlank { first.topic }}." + (if (fresh.size > 1) " И ещё: ${fresh.size - 1}." else ""), "new_alarm")
    } else if (here) AlarmHereNote(dangers)
    else if (fresh.isNotEmpty()) NewAlarmNote(fresh)
}

/** [ask] — «Заявка уже не у вас. Если вы успели сделать работу, отправьте отчёт…»: её второе предложение и убираем. */
internal fun withoutReportAsk(error: String?, ask: String): String? {
    val first = ask.substringBefore(". ") + "."
    return error?.removeSuffix(ask.removePrefix(first))?.takeUnless { it == first }
}

/** Закреплено под карточкой, чтобы ничего в ней не сдвинуть. Саму карточку не закрываем: в ней может быть набранный отчёт. */
@Composable
internal fun NewAlarmNote(alarms: List<WorkerApplication>) {
    val first = alarms.first()
    val more = if (alarms.size > 1) " И ещё: ${alarms.size - 1}." else ""
    PinnedAlarm("Вам назначена авария ${first.publicNumber}: ${first.address.ifBlank { first.topic }}.$more Вернитесь в список, набранный текст сохранится.", "new_alarm")
}

/** То же об открытой заявке. [dangers] — что назвали; пусто, если подробностей ядро не дало. */
@Composable
internal fun AlarmHereNote(dangers: List<String>) =
    PinnedAlarm("По этой заявке авария." + (if (dangers.isEmpty()) "" else " Опасность: ${dangers.joinToString(", ")}.") + " Подробности вверху заявки, набранный текст на месте.", "alarm_here")

@Composable
private fun PinnedAlarm(text: String, tag: String) =
    Box(Modifier.fillMaxWidth().background(staffPalette.canvas).padding(horizontal = 16.dp, vertical = 8.dp).testTag(tag).semantics { liveRegion = LiveRegionMode.Assertive }) {
        // Крупный шрифт: текст листается внутри, поле отчёта остаётся на виду.
        Column(Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState())) { StaffMessage(text, StatusTone.DANGER) }
    }

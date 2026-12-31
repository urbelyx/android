package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.WorkerApplication
import java.time.Instant

/** Слово у срочной заявки: авария — теми же словами, что в панели и в сигнале. null — заявка обычная. */
internal fun urgencyWord(priority: String): String? = when {
    priority == StaffPriority.EMERGENCY_CONFIRMED -> "Авария"
    StaffPriority.isEmergency(priority) -> "Возможная авария"
    StaffPriority.isUrgent(priority) -> "Срочно"
    else -> null
}

/** То же слово в открытой заявке, рядом со статусом. */
@Composable
internal fun UrgencyMark(priority: String) {
    val word = urgencyWord(priority) ?: return
    Spacer(Modifier.width(10.dp))
    Text(word, Modifier.testTag("urgency_mark"), color = staffPalette.danger, fontSize = 13.sp, fontWeight = FontWeight.Bold)
}

/**
 * Место в списке. Авария — первой строкой, при любом сроке и статусе, пока заявка не закрыта; дальше прежний порядок:
 * просрочено, срок сегодня, остальные по сроку, на проверке, закрытые.
 */
private fun place(priority: String, tone: Tone, dueAt: String): Int = when {
    StaffPriority.isEmergency(priority) && tone != Tone.DONE -> 0
    tone == Tone.DONE -> 5
    tone == Tone.REVIEW -> 4
    StaffLanguage.isOverdue(dueAt) -> 1
    StaffLanguage.isDueToday(dueAt) -> 2
    else -> 3
}

/** Между авариями — как в панели (`sortTasks`): новые выше. У остальных это место пустое, и решает срок. */
private fun newestEmergencyFirst(priority: String, createdAt: String): Long =
    if (StaffPriority.isEmergency(priority)) -(StaffLanguage.dueInstant(createdAt)?.toEpochMilli() ?: 0L) else 0L

private fun due(dueAt: String): Instant = StaffLanguage.dueInstant(dueAt) ?: Instant.MAX

internal val foremanUrgencyOrder: Comparator<ForemanApplication> = compareBy<ForemanApplication>(
    { place(it.priority, foremanTone(it), it.dueAt) }, { newestEmergencyFirst(it.priority, it.createdAt) }, { due(it.dueAt) },
)

internal val workerUrgencyOrder: Comparator<WorkerApplication> = compareBy<WorkerApplication>(
    { place(it.priority, workerTone(it), it.dueAt) }, { newestEmergencyFirst(it.priority, it.createdAt) }, { due(it.dueAt) },
)

/** Приёмка: аварии первыми, между ними — кто дольше ждёт, как в панели (`acceptOrder`); остальные по сроку, как раньше. */
internal val reviewOrder: Comparator<ForemanApplication> = compareBy<ForemanApplication>(
    { if (StaffPriority.isEmergency(it.priority)) 0 else 1 },
    { if (StaffPriority.isEmergency(it.priority)) due(it.doneAt) else Instant.EPOCH },
    { due(it.dueAt) },
)

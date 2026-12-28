package ru.urbelyx.staff.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SelectableDates
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.staffPalette

private const val DAY = 86_400_000L
/** Насколько давнюю работу можно отметить: связи обычно нет часы, а не месяцы. */
private const val DAYS_BACK = 30L

/** Выбранные день и время — в миллисекунды, но не позже «сейчас»: выполнить работу в будущем нельзя. */
internal fun performedMillis(epochDay: Long, hour: Int, minute: Int, now: Long, zone: ZoneId = ZoneId.systemDefault()): Long =
    LocalDate.ofEpochDay(epochDay).atTime(hour, minute).atZone(zone).toInstant().toEpochMilli().coerceAtMost(now)

/** Строка «Когда выполнено»: [value] = null — «сейчас», обычный случай; менять нужно, только если работа сделана раньше. */
@Composable
internal fun PerformedAtRow(value: Long?, enabled: Boolean, onChange: (Long) -> Unit) {
    val p = staffPalette
    val now = StaffLanguage.clock().toEpochMilli()
    var picking by rememberSaveable { mutableStateOf(false) }
    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(enabled = enabled, onClickLabel = "Изменить время") { picking = true }.padding(vertical = 6.dp).testTag("worker_performed_at"),
        verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Когда выполнено", color = p.muted, fontSize = 13.sp)
            Text(StaffLanguage.dateTime(LocalContext.current, Instant.ofEpochMilli(value ?: now).toString()), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
        }
        Text("Изменить", color = if (enabled) p.accent else p.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    if (picking) PerformedAtDialog(value ?: now, now, onDismiss = { picking = false }) { picking = false; onChange(it) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PerformedAtDialog(initial: Long, now: Long, onDismiss: () -> Unit, onPick: (Long) -> Unit) {
    val p = staffPalette
    val start = Instant.ofEpochMilli(initial).atZone(ZoneId.systemDefault())
    val today = Instant.ofEpochMilli(now).atZone(ZoneId.systemDefault()).toLocalDate().toEpochDay()
    var day by rememberSaveable { mutableStateOf<Long?>(null) }
    val chosen = day
    if (chosen == null) {
        val dates = rememberDatePickerState(initialSelectedDateMillis = start.toLocalDate().toEpochDay() * DAY, selectableDates = object : SelectableDates {
            override fun isSelectableDate(utcTimeMillis: Long) = Math.floorDiv(utcTimeMillis, DAY) in (today - DAYS_BACK)..today
        })
        DatePickerDialog(onDismissRequest = onDismiss,
            confirmButton = { TextButton(onClick = { day = dates.selectedDateMillis?.let { Math.floorDiv(it, DAY) } }, enabled = dates.selectedDateMillis != null) { Text("Дальше") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }) { DatePicker(dates) }
    } else {
        val time = rememberTimePickerState(start.hour, start.minute, is24Hour = true)
        AlertDialog(onDismissRequest = onDismiss, containerColor = p.surface, title = { Text("Во сколько выполнено", color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
            text = { TimePicker(time) },
            confirmButton = { TextButton(onClick = { onPick(performedMillis(chosen, time.hour, time.minute, now)) }) { Text("Готово") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } })
    }
}

package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import ru.urbelyx.staff.design.ui.StaffFieldShape
import ru.urbelyx.staff.design.ui.staffFieldColors
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.FieldResult
import ru.urbelyx.staff.network.FieldWork
import java.util.Locale

private fun ruDate(value: String?): String? = value?.takeIf { Regex("^\\d{4}-\\d{2}-\\d{2}$").matches(it) }?.split("-")?.reversed()?.joinToString(".")
private fun rubles(value: Double): String = String.format(Locale.forLanguageTag("ru-RU"), "%,.2f ₽", value)

/** Сумму ядро отдаёт только тому, у кого право на долги (решение владельца 31.12.2026). Нет суммы — пишем, что долг есть, а не «0 ₽». */
internal fun debtText(debt: Double?, months: Int?): String? {
    val count = months ?: 0
    return when {
        debt != null && (debt > 0.0 || count > 0) -> "${rubles(debt)}, месяцев: $count"
        debt == null && count > 0 -> "есть, месяцев: $count"
        else -> null
    }
}

/** Что сделать по задаче электромонтёру и на каком основании. */
@Composable
fun FieldWorkInfo(work: FieldWork) {
    val p = staffPalette
    val tone = if (work.cancelled) p.warning else if (work.isCutoff) p.danger else p.success
    Column(Modifier.testTag("field_work_info"), verticalArrangement = Arrangement.spacedBy(10.dp)) {
    // What to do is a tinted banner (like «Срок истёк»), the grounds stay in the panel below.
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(tone.copy(alpha = .11f)).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(work.action, color = if (work.isCutoff) p.danger else p.success, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        if (work.cancelled) Text("Задача отменена. Ничего не делайте, уточните в ЖЭУ.", color = p.warning, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    }
    Panel {
        work.holderName?.let { InfoField("Лицевой счёт на", it) }
        debtText(work.debt, work.months)?.let { InfoField("Долг на дату выдачи", it) }
        if (work.isCutoff) {
            val notice = listOfNotNull(ruDate(work.noticeDeliveredOn), work.noticeMethod).joinToString(", ")
            if (notice.isNotBlank()) InfoField("Уведомление доставлено", notice)
            ruDate(work.allowedFrom)?.let { InfoField("Отключать можно с", it) }
        } else ruDate(work.powerOffSince)?.let { InfoField("По СТЭК отключено с", it) }
    }
    }
}

/** Текст отчёта по результату: сервер требует непустой отчёт, монтёру достаточно выбрать результат. */
fun fieldReportText(work: FieldWork, result: FieldResult, note: String): String = buildString {
    append(work.outcomes.firstOrNull { it.code == result.outcome }?.label ?: result.outcome).append('.')
    result.meterReading?.takeIf { it.isNotBlank() }?.let { append(" Показания: ").append(it).append('.') }
    result.sealNumber?.takeIf { it.isNotBlank() }?.let { append(" Пломба: ").append(it).append('.') }
    note.trim().takeIf { it.isNotEmpty() }?.let { append(' ').append(it) }
}.take(2000)

/** Результат на месте: выбор из списка, показания счётчика и номер пломбы (для отключения). */
@Composable
fun FieldResultForm(
    work: FieldWork,
    outcome: String,
    meterReading: String,
    sealNumber: String,
    enabled: Boolean,
    onOutcome: (String) -> Unit,
    onMeterReading: (String) -> Unit,
    onSealNumber: (String) -> Unit,
) {
    val p = staffPalette
    Text("Результат на месте", Modifier.padding(top = 4.dp), color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
    Column(Modifier.fillMaxWidth().selectableGroup().padding(top = 6.dp)) {
        work.outcomes.forEach { option ->
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp)
                    .selectable(selected = outcome == option.code, enabled = enabled, role = Role.RadioButton, onClick = { onOutcome(option.code) })
                    .testTag("field_outcome_${option.code}"),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                RadioButton(selected = outcome == option.code, onClick = null, enabled = enabled, colors = androidx.compose.material3.RadioButtonDefaults.colors(selectedColor = p.accent))
                Spacer(Modifier.width(10.dp))
                Text(option.label, color = p.ink, fontSize = 16.sp)
            }
        }
    }
    OutlinedTextField(
        value = meterReading,
        onValueChange = { value -> onMeterReading(value.filter { it.isDigit() || it == ',' || it == '.' }.take(14)) },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("field_meter"),
        label = { Text(if (outcome == "done" && work.requiresMeterReading) "Показания счётчика *" else "Показания счётчика") },
        singleLine = true, enabled = enabled, shape = StaffFieldShape, colors = staffFieldColors(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
    )
    if (work.requiresSealNumber) OutlinedTextField(
        value = sealNumber,
        onValueChange = { onSealNumber(it.take(40)) },
        modifier = Modifier.fillMaxWidth().padding(top = 8.dp).testTag("field_seal"),
        label = { Text(if (outcome == "done") "Номер пломбы *" else "Номер пломбы") },
        singleLine = true, enabled = enabled, shape = StaffFieldShape, colors = staffFieldColors(),
    )
    val missing = if (outcome.isBlank()) "Выберите результат" else FieldResult(outcome, meterReading.ifBlank { null }, sealNumber.ifBlank { null }).missing(work)
    Text(missing ?: "Можно отправлять: отчёт проверит начальник участка или его заместитель.", Modifier.padding(top = 6.dp).testTag("field_hint"),
        color = if (missing == null) p.success else p.muted, fontSize = 13.sp)
}

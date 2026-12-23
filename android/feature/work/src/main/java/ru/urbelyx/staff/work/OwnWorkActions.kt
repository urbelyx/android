package ru.urbelyx.staff.work

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.FieldResult
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.StaffMobileSession

const val OWN_WORK_CAPABILITY = "application.work"
private val NOT_STARTED = setOf("new", "needs_clarification")
private val WORKABLE = NOT_STARTED + "in_progress"
private const val RESULT_MIN = 5
private const val RESULT_MAX = 2000

/** Заявка назначена на самого сотрудника с очередью (мастер, начальник), и он вправе её выполнять. */
internal fun canWorkOn(application: ForemanApplication, session: StaffMobileSession?): Boolean =
    session != null && OWN_WORK_CAPABILITY in session.capabilities && application.assigneeUserId == session.id && application.status in WORKABLE

/** Позвонить жителю. Номера нет (заявку ещё не приняли или уже передали) — нет и кнопки. */
@Composable
internal fun CallResidentButton(phone: String) {
    if (phone.isBlank()) return
    val context = LocalContext.current
    SecondaryButton("Позвонить жителю · $phone", onClick = {
        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", phone.filter { it.isDigit() || it == '+' }, null))) }
    }, modifier = Modifier.testTag("call_resident"), icon = Icons.Filled.Call, height = 50.dp)
}

/** «Начать работу» и «Выполнить» в карточке заявки, которую сотрудник с очередью делает сам. */
@Composable
internal fun OwnWorkActions(application: ForemanApplication, enabled: Boolean, onStart: () -> Unit, onComplete: (String, FieldResult?) -> Unit) {
    val p = staffPalette
    val work = application.fieldWork
    var finishing by rememberSaveable(application.id) { mutableStateOf(false) }
    var result by rememberSaveable(application.id) { mutableStateOf("") }
    var outcome by rememberSaveable(application.id) { mutableStateOf("") }
    var meter by rememberSaveable(application.id) { mutableStateOf("") }
    var seal by rememberSaveable(application.id) { mutableStateOf("") }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        work?.let { FieldWorkInfo(it) }
        if (work?.cancelled != true) {
            if (application.status in NOT_STARTED) PrimaryButton(stringResource(R.string.staff_start_work), onClick = onStart, enabled = enabled, modifier = Modifier.testTag("own_work_start"))
            SecondaryButton("Выполнить", onClick = { finishing = true }, enabled = enabled, modifier = Modifier.testTag("own_work_complete"), height = 52.dp)
        }
    }
    if (!finishing) return
    val field = outcome.takeIf { work != null && it.isNotBlank() }?.let { FieldResult(it, meter.ifBlank { null }, seal.ifBlank { null }) }
    val ready = if (work != null) field != null && field.missing(work) == null else result.trim().length >= RESULT_MIN
    AlertDialog(
        onDismissRequest = { finishing = false },
        title = { Text("Работа выполнена?") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (work != null) FieldResultForm(work, outcome, meter, seal, enabled = enabled,
                    onOutcome = { outcome = it }, onMeterReading = { meter = it }, onSealNumber = { seal = it })
                StaffTextField(result, { result = it.take(RESULT_MAX) }, if (work != null) "Комментарий (необязательно)" else "Что сделано", singleLine = false, minLines = 3,
                    modifier = Modifier.testTag("own_work_result"))
                Text(stringResource(R.string.staff_report_does_not_close), color = p.muted, fontSize = 13.sp)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                finishing = false
                onComplete(if (work != null && field != null) fieldReportText(work, field, result) else result.trim(), field)
            }, enabled = enabled && ready, modifier = Modifier.testTag("own_work_confirm")) { Text("Отправить отчёт", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = { finishing = false }) { Text("Отмена") } },
    )
}

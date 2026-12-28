package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.HandoverService

internal const val HANDOVER_REASON_MAX = 500

/** Службы для выбора: сначала участники спора, потом остальные, без повторов и без той, где заявка уже находится. */
internal fun handoverChoices(first: List<HandoverService>, all: List<HandoverService>, exclude: String = ""): List<HandoverService> =
    (first + all).distinctBy { it.id }.filter { exclude.isBlank() || it.title != exclude }

@Composable
internal fun HandoverDeclineDialog(onBack: () -> Unit, onDecline: (String) -> Unit) {
    var reason by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text("Отказаться от заявки?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Дальше решит диспетчер. Он увидит вашу причину.", color = staffPalette.muted, fontSize = 14.sp)
                HandoverReason("Почему это не ваша работа", reason) { reason = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { onDecline(reason.trim()) }, enabled = reason.isNotBlank(), modifier = Modifier.testTag("handover_decline_send")) { Text("Отказаться", fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onBack) { Text("Назад") } },
    )
}

/** Выбор службы с причиной: просьба начальника и решение диспетчера. */
@Composable
internal fun HandoverServiceDialog(
    title: String, hint: String, reasonLabel: String, confirm: String, load: suspend () -> List<HandoverService>, onBack: () -> Unit,
    first: List<HandoverService> = emptyList(), exclude: String = "", onConfirm: (HandoverService, String) -> Unit,
) {
    var services by remember { mutableStateOf<List<HandoverService>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var chosen by rememberSaveable { mutableStateOf("") }
    var reason by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(attempt) {
        failed = false
        try {
            services = handoverChoices(first, withContext(Dispatchers.IO) { load() }, exclude)
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) { failed = true }
    }
    val picked = services?.firstOrNull { it.id == chosen }
    AlertDialog(
        onDismissRequest = onBack,
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(hint, color = staffPalette.muted, fontSize = 14.sp)
                HandoverServiceList(services, failed, chosen, onRetry = { attempt++ }) { chosen = it }
                HandoverReason(reasonLabel, reason) { reason = it }
            }
        },
        confirmButton = {
            TextButton(onClick = { picked?.let { onConfirm(it, reason.trim()) } }, enabled = picked != null && reason.isNotBlank(),
                modifier = Modifier.testTag("handover_confirm")) { Text(confirm, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onBack) { Text("Назад") } },
    )
}

@Composable
internal fun HandoverServiceList(services: List<HandoverService>?, failed: Boolean, chosen: String, onRetry: () -> Unit, onPick: (String) -> Unit) {
    val p = staffPalette
    Column(Modifier.fillMaxWidth().testTag("handover_services")) {
        when {
            failed -> {
                Text("Список служб не загрузился.", color = p.danger, fontSize = 14.sp)
                TextButton(onClick = onRetry) { Text("Повторить", color = p.accent) }
            }
            services == null -> CircularProgressIndicator(color = p.accent)
            services.isEmpty() -> Text("Других служб нет.", color = p.muted, fontSize = 14.sp)
            else -> services.forEach { service ->
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(service.id == chosen, role = Role.RadioButton) { onPick(service.id) }.testTag("handover_service_${service.id}"),
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = service.id == chosen, onClick = null)
                    Text(service.title, color = p.ink, fontSize = 16.sp, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable
private fun HandoverReason(label: String, value: String, onChange: (String) -> Unit) =
    StaffTextField(value, { onChange(it.take(HANDOVER_REASON_MAX)) }, label, singleLine = false, minLines = 2, modifier = Modifier.testTag("handover_reason"))

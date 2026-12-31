package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Build
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.CoreIds
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.NewTaskOptions
import ru.urbelyx.staff.network.StaffMobileSession
import ru.urbelyx.staff.network.WorkTypeChoice

internal const val CHOOSE_WORK_TYPE = "Указать вид работ"

/** Заявку без вида работ сначала разбирают, потом назначают, как в панели. Без связи выбрать не из чего: остаётся назначение. */
internal fun canClassify(application: ForemanApplication, session: StaffMobileSession?, offline: Boolean): Boolean =
    application.needsWorkType && !offline && "application.update" in session?.capabilitiesIn(application.departmentId).orEmpty()

/** Почему эту работу нельзя оставить у себя: её всегда делает другая служба. Правило панели (`isOtherWork`), отказывает всё равно ядро. */
internal fun classifyStop(options: NewTaskOptions, type: WorkTypeChoice?, canAsk: Boolean): String? {
    val service = type?.serviceId ?: return null
    if (options.everywhere || !type.overHouse || options.own.any { it.id == service }) return null
    return if (canAsk) "Эту работу делает другая служба. Закройте окно, нажмите «Передать другой службе» и попросите её принять заявку."
    else "Эту работу делает другая служба. Сообщите диспетчеру: передаёт он."
}

/** Службу мог выбрать не человек, а ядро: называем ту, где заявка оказалась. */
internal fun classifiedNotice(fresh: ForemanApplication): String =
    "Вид работ указан: ${fresh.topic}." + if (fresh.departmentName.isBlank()) "" else " Служба: ${fresh.departmentName}."

/** «Указать вид работ» в карточке. [onPick] получает службу; null — её определит ядро по своим правилам. */
@Composable
internal fun ClassifyAction(application: ForemanApplication, enabled: Boolean, canAsk: Boolean, load: suspend () -> NewTaskOptions, onPick: (WorkTypeChoice, serviceId: String?) -> Unit) {
    var open by rememberSaveable(application.id) { mutableStateOf(false) }
    PrimaryButton(CHOOSE_WORK_TYPE, onClick = { open = true }, enabled = enabled, icon = Icons.Filled.Build, modifier = Modifier.testTag("card_classify"))
    if (!open) return
    var options by remember { mutableStateOf<NewTaskOptions?>(null) }
    var failed by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf(0) }
    var type by remember { mutableStateOf<WorkTypeChoice?>(null) }
    var service by remember { mutableStateOf("") }
    LaunchedEffect(attempt) {
        failed = false
        try { options = withContext(Dispatchers.IO) { load() } }
        catch (failure: CancellationException) { throw failure }
        catch (_: Exception) { failed = true }
    }
    val stop = options?.let { classifyStop(it, type, canAsk) }
    val everywhere = options?.everywhere == true
    LocalQuestionWindow.current(Question(
        close = { open = false },
        title = { Text("Что сделать", color = staffPalette.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = { ClassifyForm(options, failed, type, service, application.departmentName, stop, onRetry = { attempt++ }, onType = { type = it }) { service = it } },
        confirm = {
            TextButton(enabled = enabled && type != null && stop == null, modifier = Modifier.testTag("classify_send"), onClick = {
                open = false
                // Кто работает в своей службе, оставляет заявку в ней: другая должна согласиться.
                onPick(type!!, if (everywhere) service.ifEmpty { null } else application.departmentId?.let(CoreIds::uuid))
            }) { Text(if (everywhere) "Передать" else "Сохранить", fontWeight = FontWeight.SemiBold) }
        },
        dismiss = { TextButton(onClick = { open = false }) { Text("Отмена", color = staffPalette.ink) } },
    ))
}

@Composable
internal fun ClassifyForm(
    options: NewTaskOptions?, failed: Boolean, type: WorkTypeChoice?, service: String, ownService: String, stop: String?,
    onRetry: () -> Unit, onType: (WorkTypeChoice?) -> Unit, onService: (String) -> Unit,
) {
    val p = staffPalette
    var choosing by remember { mutableStateOf(false) }
    Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        WorkTypeField(type, options, failed, enabled = true, onRetry = onRetry, onPick = onType)
        if (options == null || type == null) return@Column
        if (stop != null) { Text(stop, Modifier.testTag("classify_stop"), color = p.danger, fontSize = 14.sp, lineHeight = 20.sp); return@Column }
        val chosen = options.own.firstOrNull { it.id == service }?.title
        Text("Служба: " + if (!options.everywhere) ownService else chosen ?: "определит программа", Modifier.testTag("classify_service"), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
        if (!options.everywhere) return@Column
        TextButton(onClick = { if (service.isNotEmpty()) onService("") else choosing = !choosing }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("classify_service_change")) {
            Text(if (service.isNotEmpty()) "Пусть определит программа" else if (choosing) "Скрыть список служб" else "Выбрать службу", color = p.accent, fontSize = 16.sp)
        }
        if (choosing && service.isEmpty()) HandoverServiceList(options.own, failed = false, chosen = service, onRetry = {}) { choosing = false; onService(it) }
    }
}

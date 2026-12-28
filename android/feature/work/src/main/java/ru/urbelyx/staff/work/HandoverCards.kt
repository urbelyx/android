package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ApplicationHandover
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.HandoverService
import ru.urbelyx.staff.network.StaffHandover

const val HANDOVER_CAPABILITY = "application.handover"
/** Виды сигналов о передаче: transfer_request и transfer_dispute. */
internal const val HANDOVER_SIGNAL = "transfer_"
private val HANDOVER_STATUSES = setOf("new", "in_progress", "needs_clarification")
private const val INBOX_PREVIEW = 3

/** Можно ли попросить другую службу: право начальника или заместителя, работа не сдана, другой просьбы нет. */
internal fun canRequestHandover(application: ForemanApplication, capabilities: Set<String>): Boolean =
    HANDOVER_CAPABILITY in capabilities && application.status in HANDOVER_STATUSES && application.handover == null

const val TRANSFER_CAPABILITY = "application.transfer"

/** Передать сразу, без согласия службы, может диспетчер. Идёт просьба — вместо этого «Решить, кто делает». */
internal fun canTransfer(application: ForemanApplication, capabilities: Set<String>): Boolean =
    TRANSFER_CAPABILITY in capabilities && application.status in HANDOVER_STATUSES && application.handover == null

/** Почему решает диспетчер; пусто — спора не было. */
internal fun handoverCause(handover: StaffHandover): String {
    val text = when (handover.cause) {
        "declined" -> "Служба отказалась"
        "no_answer" -> "Служба не ответила в срок"
        "nobody" -> "В службе некому ответить"
        "repeat" -> "По заявке уже была передача"
        else -> return ""
    }
    return if (handover.answerReason.isBlank()) text else "$text: ${handover.answerReason}"
}

/** Что сказать после просьбы: ждём службу или сразу решает диспетчер. */
internal fun handoverRequested(handover: StaffHandover): String =
    if (handover.dispute) "${handoverCause(handover).ifBlank { "Нужен диспетчер" }}. Решит диспетчер, до решения заявка у вашей службы."
    else "Просьба отправлена: ${handover.toServiceName}. До согласия заявка у вашей службы."

/** Действия с передачей. `loadServices` — службы, которым можно передать. */
class HandoverActions(
    val accept: (StaffHandover) -> Unit,
    val decline: (StaffHandover, reason: String) -> Unit,
    val withdraw: (StaffHandover) -> Unit,
    val settle: (StaffHandover, service: HandoverService, reason: String) -> Unit,
    val loadServices: suspend () -> List<HandoverService>,
)

/**
 * Передачи, которые ждут решения этого человека, на главном экране: принимающая служба до согласия не видит саму
 * заявку, поэтому всё для решения — здесь. Телефона жителя нет.
 */
@Composable
fun HandoverInbox(items: List<StaffHandover>, enabled: Boolean, notice: String?, actions: HandoverActions) {
    var all by rememberSaveable { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth().testTag("handover_inbox"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (notice != null) SuccessMessage(notice)
        if (items.isNotEmpty()) Text("Передачи между службами · ${items.size}", color = staffPalette.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
        val shown = if (all) items else items.take(INBOX_PREVIEW)
        shown.forEach { HandoverPanel(it, enabled, actions, withTask = true) }
        if (!all && items.size > INBOX_PREVIEW) TextButton(onClick = { all = true }, modifier = Modifier.testTag("handover_all")) {
            Text("Показать ещё ${items.size - INBOX_PREVIEW}", color = staffPalette.accent)
        }
    }
}

@Composable
internal fun HandoverPanel(handover: StaffHandover, enabled: Boolean, actions: HandoverActions, withTask: Boolean) {
    val p = staffPalette
    val context = LocalContext.current
    var step by rememberSaveable(handover.id, handover.state) { mutableStateOf("") }
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("handover_${handover.number}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (handover.emergency) Text("Возможная авария", color = p.danger, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            HandoverHeadline(handover.dispute, handover.toServiceName, handover.respondBy, asked = handover.canAnswer)
            if (withTask) {
                Text("№${handover.number} · ${handover.title}", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text(handover.address.ifBlank { "Адрес уточняется" }, color = p.ink, fontSize = 15.sp)
                if (handover.description.isNotBlank() && handover.description != handover.title) Text(handover.description, color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
                if (handover.dueAt.isNotBlank()) Text("Срок работы: ${StaffLanguage.dateTime(context, handover.dueAt)}", color = p.muted, fontSize = 14.sp)
            }
            InfoField("Просит ${handover.fromServiceName}" + handover.requestedByName.let { if (it.isBlank()) "" else ", $it" }, handover.reason)
            handoverCause(handover).takeIf { it.isNotBlank() }?.let { Text(it, color = p.warning, fontSize = 14.sp) }
            if (handover.canAnswer) PrimaryButton("Принять", onClick = { actions.accept(handover) }, enabled = enabled, modifier = Modifier.testTag("handover_accept_${handover.number}"))
            if (handover.canAnswer) SecondaryButton("Отказаться", onClick = { step = "decline" }, enabled = enabled, height = 52.dp, modifier = Modifier.testTag("handover_decline_${handover.number}"))
            if (handover.canSettle) SecondaryButton("Решить, кто делает", onClick = { step = "settle" }, enabled = enabled, height = 52.dp, modifier = Modifier.testTag("handover_settle_${handover.number}"))
            if (handover.canWithdraw) SecondaryButton("Отозвать просьбу", onClick = { actions.withdraw(handover) }, enabled = enabled, height = 52.dp, modifier = Modifier.testTag("handover_withdraw_${handover.number}"))
        }
    }
    when (step) {
        "decline" -> HandoverDeclineDialog(onBack = { step = "" }) { reason -> step = ""; actions.decline(handover, reason) }
        "settle" -> HandoverServiceDialog(
            title = "Кто делает заявку №${handover.number}", hint = "Решение окончательное: службе не нужно его подтверждать. Срок работы не меняется.",
            reasonLabel = "Почему такое решение", confirm = "Сохранить решение", first = listOf(HandoverService(handover.fromServiceId, handover.fromServiceName), HandoverService(handover.toServiceId, handover.toServiceName)),
            load = actions.loadServices, onBack = { step = "" },
        ) { service, reason -> step = ""; actions.settle(handover, service, reason) }
    }
}

@Composable
private fun HandoverHeadline(dispute: Boolean, toServiceName: String, respondBy: String, asked: Boolean) {
    val p = staffPalette
    val context = LocalContext.current
    Text(when { dispute -> "Кто делает, решает диспетчер"; asked -> "Просят принять: $toServiceName"; else -> "Ждём ответа: $toServiceName" },
        color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
    if (!dispute && respondBy.isNotBlank()) {
        val late = StaffLanguage.isOverdue(respondBy)
        Text(if (late) "Время на ответ вышло, решит диспетчер" else "Ответить до: ${StaffLanguage.dateTime(context, respondBy)}", color = if (late) p.danger else p.muted, fontSize = 14.sp)
    }
}

/** Передача открытой заявки целиком: в самой заявке ядро отдаёт только службу и срок ответа. */
@Composable
fun rememberHandover(applicationId: Long?, handover: ApplicationHandover?, load: suspend (Long) -> StaffHandover?): StaffHandover? {
    var full by remember(applicationId) { mutableStateOf<StaffHandover?>(null) }
    LaunchedEffect(applicationId, handover) {
        if (applicationId == null || handover == null) { full = null; return@LaunchedEffect }
        try {
            full = withContext(Dispatchers.IO) { load(applicationId) }
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) { /* Строка из самой заявки остаётся на экране; подробности придут при следующем открытии. */ }
    }
    return full?.takeIf { it.id == handover?.id }
}

/** В карточке заявки: идущая передача, кнопка просьбы (начальник) или прямой передачи (диспетчер). */
@Composable
fun ApplicationHandoverBlock(
    application: ForemanApplication, full: StaffHandover?, capabilities: Set<String>, enabled: Boolean,
    actions: HandoverActions, onRequest: (service: HandoverService, reason: String) -> Unit,
    onTransfer: (service: HandoverService, reason: String) -> Unit,
) {
    var asking by rememberSaveable(application.id) { mutableStateOf(false) }
    val handover = application.handover
    val direct = canTransfer(application, capabilities)
    when {
        full != null -> HandoverPanel(full, enabled, actions, withTask = false)
        handover != null -> Panel {
            Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("handover_brief"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                HandoverHeadline(handover.dispute, handover.toServiceName, handover.respondBy, asked = false)
            }
        }
        direct || canRequestHandover(application, capabilities) -> SecondaryButton("Передать другой службе", onClick = { asking = true }, enabled = enabled,
            modifier = Modifier.testTag("card_handover"), height = 52.dp)
    }
    if (asking && direct) HandoverServiceDialog(
        title = "Передать другой службе", hint = "Заявка уйдёт сразу, согласие службы не нужно. Исполнитель снимется, срок останется прежним.",
        reasonLabel = "Почему передаёте", confirm = "Передать", exclude = application.departmentName,
        load = actions.loadServices, onBack = { asking = false },
    ) { service, reason -> asking = false; onTransfer(service, reason) }
    else if (asking) HandoverServiceDialog(
        title = "Передать другой службе", hint = "Служба должна согласиться. До этого заявка и срок остаются у вас.",
        reasonLabel = "Почему это их работа", confirm = "Отправить просьбу", exclude = application.departmentName,
        load = actions.loadServices, onBack = { asking = false },
    ) { service, reason -> asking = false; onRequest(service, reason) }
}

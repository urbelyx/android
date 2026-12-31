package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.Req
import ru.urbelyx.staff.design.ui.RequestCard
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.OfferDeclineReason
import ru.urbelyx.staff.network.WorkerApi
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerOffer
import ru.urbelyx.staff.network.newOperationId

/**
 * Предложенные заявки. Ответ уходит только при связи: «кто первый» решает ядро, поэтому в очередь без сети
 * он не ставится — иначе человек считал бы своей заявку, которую давно взял другой.
 */
class WorkerOffersState {
    var items by mutableStateOf<List<WorkerOffer>>(emptyList())
        private set
    /** Предложение, ответ на которое отправляется. */
    var busy by mutableStateOf<String?>(null)
        private set
    /** Спрашиваем причину отказа. */
    var declining by mutableStateOf<WorkerOffer?>(null)

    fun clear() { items = emptyList(); declining = null }

    /** Обновить список. Сбой не мешает остальному экрану: остаётся прежний список, повтор — при следующем обновлении. */
    suspend fun refresh(api: WorkerApi, token: String) {
        val fresh = withContext(Dispatchers.IO) { runCatching { api.offers(token) }.getOrNull() } ?: return
        show(fresh)
    }

    fun show(fresh: List<WorkerOffer>) {
        items = fresh
        // Заявку изменили: предложение уже другое, причину отказа от прежнего не отправляем.
        if (fresh.none { it.key == declining?.key }) declining = null
    }

    suspend fun accept(api: WorkerApi, token: String, offer: WorkerOffer): WorkerApplication = answering(offer) {
        withContext(Dispatchers.IO) { api.acceptOffer(token, offer, newOperationId()) }.also { drop(offer) }
    }

    suspend fun decline(api: WorkerApi, token: String, offer: WorkerOffer, reason: OfferDeclineReason) = answering(offer) {
        items = withContext(Dispatchers.IO) { api.declineOffer(token, offer, reason, newOperationId()) }
    }

    private fun drop(offer: WorkerOffer) { items = items.filterNot { it.taskId == offer.taskId } }

    private suspend fun <T> answering(offer: WorkerOffer, send: suspend () -> T): T {
        busy = offer.key
        declining = null
        try { return send() } finally { busy = null }
    }
}

@Composable
internal fun OffersHeader(modifier: Modifier = Modifier, free: Boolean = false) = Column(modifier) {
    SectionTitle(stringResource(if (free) R.string.staff_free_title else R.string.staff_offers_title))
    Text(stringResource(if (free) R.string.staff_free_hint else R.string.staff_offers_hint), color = staffPalette.muted, fontSize = 14.sp, lineHeight = 20.sp)
}

/** Та же карточка заявки, что в списке, с двумя ответами; у свободной ответ один — взять. При крупном шрифте кнопки встают друг под другом. */
@Composable
internal fun OfferCard(offer: WorkerOffer, enabled: Boolean, onAccept: () -> Unit, onDecline: () -> Unit, modifier: Modifier = Modifier) {
    val overdue = StaffLanguage.isOverdue(offer.dueAt)
    RequestCard(
        Req(number = "№${offer.number}", topic = offer.topic, address = offer.address.ifBlank { "Адрес уточняется" },
            due = StaffLanguage.deadline(offer.dueAt), status = stringResource(if (offer.free) R.string.staff_free_status else R.string.staff_offer_status), tone = Tone.NEW,
            overdue = overdue, dueSoon = !overdue && StaffLanguage.isDueToday(offer.dueAt), urgent = urgencyWord(offer.priority), work = offer.work, wholeTopic = true, note = offer.note),
        modifier = modifier.fillMaxWidth().testTag("offer_${offer.number}"),
        action = {
            val accept = @Composable { m: Modifier -> PrimaryButton(stringResource(if (offer.free) R.string.staff_free_take else R.string.staff_offer_accept), onAccept, m.testTag("offer_accept_${offer.number}"), enabled) }
            val decline = @Composable { m: Modifier -> SecondaryButton(stringResource(R.string.staff_offer_decline), onDecline, m.testTag("offer_decline_${offer.number}"), enabled) }
            if (offer.free) accept(Modifier)
            else if (LocalDensity.current.fontScale > 1.1f) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { accept(Modifier); decline(Modifier) }
            else Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { decline(Modifier.weight(1f)); accept(Modifier.weight(1f)) }
        },
    )
}

private fun OfferDeclineReason.label(): Int = when (this) {
    OfferDeclineReason.BUSY -> R.string.staff_offer_busy
    OfferDeclineReason.NOT_MINE -> R.string.staff_offer_not_mine
    OfferDeclineReason.NO_PARTS -> R.string.staff_offer_no_parts
    OfferDeclineReason.SHIFT_ENDS -> R.string.staff_offer_shift_ends
    OfferDeclineReason.OTHER -> R.string.staff_offer_other
}

/** Причина отказа — одно нажатие, без набора текста. */
@Composable
fun OfferDeclineDialog(offer: WorkerOffer, onPick: (OfferDeclineReason) -> Unit, onBack: () -> Unit) {
    Dialog(onDismissRequest = onBack) { OfferDeclineCard(offer, onPick, onBack) }
}

@Composable
internal fun OfferDeclineCard(offer: WorkerOffer, onPick: (OfferDeclineReason) -> Unit, onBack: () -> Unit) {
    val p = staffPalette
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(24.dp))
            .verticalScroll(rememberScrollState()).padding(20.dp).testTag("offer_decline_reasons"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(stringResource(R.string.staff_offer_why), color = p.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text("№${offer.number} · ${offer.topic}", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
        Text(stringResource(R.string.staff_offer_why_hint), Modifier.padding(bottom = 4.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        // Длинная причина переносится на вторую строку — она тоже по центру, как остальные.
        ProvideTextStyle(TextStyle(textAlign = TextAlign.Center)) {
            OfferDeclineReason.entries.forEach { reason ->
                SecondaryButton(stringResource(reason.label()), onClick = { onPick(reason) }, modifier = Modifier.testTag("offer_reason_${reason.code}"), height = 48.dp)
            }
        }
        PrimaryButton(stringResource(R.string.staff_offer_back), onClick = onBack, modifier = Modifier.padding(top = 4.dp).testTag("offer_reason_back"))
    }
}

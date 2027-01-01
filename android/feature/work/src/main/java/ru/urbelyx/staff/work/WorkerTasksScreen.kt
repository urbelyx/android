package ru.urbelyx.staff.work

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.FilterTabs
import androidx.compose.foundation.layout.Column
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.QuickFilters
import ru.urbelyx.staff.design.ui.Req
import ru.urbelyx.staff.design.ui.RequestCard
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.SummaryTiles
import ru.urbelyx.staff.design.ui.Tile
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.WorkerApplication
import ru.urbelyx.staff.network.WorkerOffer
import ru.urbelyx.staff.network.gist

/** Status of a worker application in the shared vocabulary of the new look. */
internal fun workerTone(task: WorkerApplication): Tone = when {
    task.status in setOf("closed", "completed", "accepted") -> Tone.DONE
    task.status == "awaiting_review" || task.completionReportState in setOf("pending", "awaiting_review") -> Tone.REVIEW
    task.status in setOf("needs_clarification", "returned") || task.completionReportState in setOf("returned", "needs_clarification") -> Tone.RETURNED
    task.status in setOf("in_progress", "working") -> Tone.ACTIVE
    else -> Tone.NEW
}

internal const val GONE_TITLE = "Этих заявок у вас больше нет. На телефоне остались ваши записи, которые не отправлены."

internal enum class WorkerFilter { ALL, URGENT, RETURNED, REVIEW }

/**
 * Worker home: one screen instead of «home + list». Summary tiles, quick filters and the shared
 * request card. Test tags of the previous screens are kept (worker_home, worker_task_list, task_<id>).
 */
@Composable
fun WorkerTasksScreen(
    tasks: List<WorkerApplication>,
    staleTasks: List<WorkerApplication>,
    unsentApplicationIds: Set<Long>,
    busy: Boolean,
    error: String?,
    onSelect: (WorkerApplication) -> Unit,
    offers: List<WorkerOffer> = emptyList(),
    /** Ответ на это предложение уже отправляется. */
    offerBusy: String? = null,
    onAcceptOffer: (WorkerOffer) -> Unit = {},
    onDeclineOffer: (WorkerOffer) -> Unit = {},
    notice: String? = null,
    /** Свои отчёты, по которым нужно действие или идёт разбор; null — таких нет. */
    reports: (@Composable () -> Unit)? = null,
    /** Заявки больше нет у работника, но на телефоне осталось неотправленное: текст, фото или отчёт. */
    goneTasks: List<WorkerApplication> = emptyList(),
    /** Место в списке и вкладка живут дольше экрана: «Назад» из заявки возвращает туда, откуда её открыли. */
    listState: androidx.compose.foundation.lazy.LazyListState = androidx.compose.foundation.lazy.rememberLazyListState(),
    filterState: androidx.compose.runtime.MutableIntState = rememberSaveable { mutableIntStateOf(WorkerFilter.ALL.ordinal) },
) {
    val p = staffPalette
    var filter by filterState
    val open = { task: WorkerApplication -> workerTone(task) !in setOf(Tone.DONE, Tone.REVIEW) }
    val overdue = tasks.filter { open(it) && StaffLanguage.isOverdue(it.dueAt) }
    val urgent = tasks.filter { open(it) && (StaffLanguage.isOverdue(it.dueAt) || StaffLanguage.isDueToday(it.dueAt) || StaffPriority.isEmergency(it.priority)) }
    val returned = tasks.filter { workerTone(it) == Tone.RETURNED }
    val review = tasks.filter { workerTone(it) == Tone.REVIEW }
    val shown = when (WorkerFilter.entries[filter]) {
        WorkerFilter.ALL -> tasks
        WorkerFilter.URGENT -> urgent
        WorkerFilter.RETURNED -> returned
        WorkerFilter.REVIEW -> review
    }.sortedWith(workerUrgencyOrder)
    // Порученная авария важнее своих отчётов и обычных сигналов: без неё над ними работник её не видит без прокрутки.
    val lifted = if (reports == null) emptyList() else shown.filter { open(it) && StaffPriority.isEmergency(it.priority) }
    val (free, offered) = offers.sortedBy { !it.emergency }.partition { it.free }
    val places = listOf(error, notice, reports != null, offered.map { it.key }, shown.rows(), free.map { it.key }, staleTasks.rows(), goneTasks.rows())
    androidx.compose.foundation.layout.Box(Modifier.fillMaxSize().settledTaps(filter, places).testTag("worker_home")) { Column(Modifier.fillMaxSize()) {
    FilterTabs(listOf("Все" to tasks.size, "Срочно" to urgent.size, "Вернули" to returned.size, "Проверка" to review.size), filter,
        tags = listOf("worker_filter_all", "worker_filter_urgent", "worker_filter_returned", "worker_filter_review")) { filter = it }
    LazyColumn(
        Modifier.fillMaxSize().testTag("worker_task_list"), state = listState,
        contentPadding = PaddingValues(top = 4.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // Список держится за первую строку. Пока человек в самом верху, это она: новая авария встаёт на глазах, а не выше экрана.
        item(key = "top") { Spacer(Modifier.height(0.dp)) }
        if (error != null) item { Column(Modifier.padding(horizontal = 16.dp)) { ErrorMessage(error) } }
        if (notice != null) item(key = "notice") { Column(Modifier.padding(horizontal = 16.dp)) { SuccessMessage(notice) } }
        // Предложения — над заявками при любом фильтре: на них ждут ответа.
        if (offered.isNotEmpty()) item(key = "offers-title") { OffersHeader(Modifier.padding(horizontal = 16.dp)) }
        items(offered, key = { "offer-${it.key}" }) { offer ->
            OfferCard(offer, enabled = offerBusy == null, onAccept = { onAcceptOffer(offer) }, onDecline = { onDeclineOffer(offer) },
                modifier = Modifier.padding(horizontal = 16.dp))
        }
        items(lifted, key = { "active-${it.id}" }) { task ->
            WorkerTaskCard(task, unsent = task.id in unsentApplicationIds, stale = false, onClick = { onSelect(task) })
        }
        if (reports != null) item(key = "reports") { Column(Modifier.padding(horizontal = 16.dp)) { reports() } }
        if (offered.isNotEmpty() && shown.size > lifted.size) item(key = "mine-title") { SectionTitle("Мои заявки", Modifier.padding(horizontal = 16.dp)) }
        if (shown.isEmpty() && staleTasks.isEmpty() && goneTasks.isEmpty() && (offers.isEmpty() || filter != WorkerFilter.ALL.ordinal && offered.isEmpty()) && !busy) item {
            ru.urbelyx.staff.design.ui.EmptyState(if (tasks.isEmpty()) "Назначенных заявок нет" else "По этому фильтру заявок нет",
                if (tasks.isEmpty()) "Новые заявки появятся здесь, как только мастер их назначит." else "Выберите «Все», чтобы увидеть остальные.",
                Modifier.padding(horizontal = 16.dp))
        }
        items(shown - lifted.toSet(), key = { "active-${it.id}" }) { task ->
            WorkerTaskCard(task, unsent = task.id in unsentApplicationIds, stale = false, onClick = { onSelect(task) })
        }
        // Свободные — после своих: сначала то, что уже поручено. Отборы относятся к своим заявкам.
        if (free.isNotEmpty() && filter == WorkerFilter.ALL.ordinal) {
            item(key = "free-title") { OffersHeader(Modifier.padding(horizontal = 16.dp), free = true) }
            items(free, key = { it.key }) { offer ->
                OfferCard(offer, enabled = offerBusy == null, onAccept = { onAcceptOffer(offer) }, onDecline = {}, modifier = Modifier.padding(horizontal = 16.dp))
            }
        }
        if (staleTasks.isNotEmpty()) {
            item { Column(Modifier.padding(horizontal = 16.dp)) { ru.urbelyx.staff.design.StaffMessage("Сохранены на телефоне, ещё не сверены с сервером", ru.urbelyx.staff.design.StatusTone.WARNING) } }
            items(staleTasks, key = { "stale-${it.id}" }) { task ->
                WorkerTaskCard(task, unsent = task.id in unsentApplicationIds, stale = true, onClick = { onSelect(task) })
            }
        }
        if (goneTasks.isNotEmpty()) {
            item(key = "gone-title") { Column(Modifier.padding(horizontal = 16.dp)) { ru.urbelyx.staff.design.StaffMessage(GONE_TITLE, ru.urbelyx.staff.design.StatusTone.WARNING) } }
            items(goneTasks, key = { "gone-${it.id}" }) { task ->
                WorkerTaskCard(task, unsent = task.id in unsentApplicationIds, stale = false, onClick = { onSelect(task) })
            }
        }
    }}}
}

/**
 * Копия на телефоне хранит не всё, а карточку она обновляет сразу после ответа ядра. Чего в копии не бывает, оставляем показанным,
 * иначе «Почему передали», другая организация и переписка с жителем пропадали бы, едва появившись. Заявки у работника больше нет — не оставляем.
 */
internal fun withShown(saved: WorkerApplication, shown: WorkerApplication, active: Boolean): WorkerApplication =
    if (!active || saved.id != shown.id) saved
    else saved.copy(residentReachable = shown.residentReachable, partner = shown.partner, transferReason = shown.transferReason)

/** «Вернули: нет фото». В списке — коротко, целиком причина в карточке. */
internal fun returnNote(task: WorkerApplication): String {
    val reason = task.completionReviewNote.trim().replace(Regex("\\s+"), " ")
    if (reason.isEmpty() || workerTone(task) != Tone.RETURNED) return ""
    return "Вернули: " + if (reason.length > RETURN_NOTE_MAX) reason.take(RETURN_NOTE_MAX).trimEnd() + "…" else reason
}

private const val RETURN_NOTE_MAX = 90

@Composable
private fun WorkerTaskCard(task: WorkerApplication, unsent: Boolean, stale: Boolean, onClick: () -> Unit) {
    val context = LocalContext.current
    val overdue = StaffLanguage.isOverdue(task.dueAt) && workerTone(task) !in setOf(Tone.DONE, Tone.REVIEW)
    val due = StaffLanguage.deadline(task.dueAt)
    val dueSoon = !overdue && workerTone(task) !in setOf(Tone.DONE, Tone.REVIEW) && StaffLanguage.isDueToday(task.dueAt)
    RequestCard(
        Req(
            number = task.publicNumber, topic = task.gist,
            address = task.address.ifBlank { "Адрес не указан" } + if (stale) " · не сверено" else "",
            due = due, status = StaffLanguage.status(context, task.status), tone = workerTone(task),
            overdue = overdue, urgent = urgencyWord(task.priority), unsent = unsent, dueSoon = dueSoon, waiting = task.wait?.shown,
            note = returnNote(task),
        ),
        modifier = Modifier.padding(horizontal = 16.dp).fillMaxWidth().clickable(onClick = onClick).testTag("task_${task.id}"),
    )
}

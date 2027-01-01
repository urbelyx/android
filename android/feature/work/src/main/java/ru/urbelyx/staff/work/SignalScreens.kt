package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.FilterTabs
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.StatusPill
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.SignalAction
import ru.urbelyx.staff.network.SignalDigestPart
import ru.urbelyx.staff.network.SignalVerdict
import ru.urbelyx.staff.network.StaffSignal

private const val SHOWN_ABOVE_LIST = 3
private const val MAX_BASIS = 1000
private const val STALE = "Нет связи с сервером. Список мог измениться."

/** Что нужно экранам от сигналов: состояние, нажатие и куда вести. */
internal class SignalActions(val act: (StaffSignal, SignalAction, SignalVerdict) -> Unit, val open: (StaffSignal) -> Unit) {
    /** Запоминает, которым в списке был сигнал: рядом с этим местом и покажем ответ. */
    fun noting(state: SignalsState, index: Int) = SignalActions({ signal, action, verdict -> state.pressedAt = index; act(signal, action, verdict) }, open)
}

/** Сигналы над списком заявок или в карточке. Нет сигналов — нет и блока. */
@Composable
internal fun SignalBlock(title: String, signals: List<StaffSignal>, state: SignalsState, actions: SignalActions, inCard: Boolean = false, onAll: (() -> Unit)? = null, messages: Boolean = true) {
    if (signals.isEmpty() && (!messages || state.notice == null && state.error == null)) return
    Column(Modifier.fillMaxWidth().testTag("signal_block"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        val shown = if (inCard) signals else signals.take(maxOf(SHOWN_ABOVE_LIST, signals.count(SignalTexts::goingOn)))
        // Без ключа вопрос и набранный текст жили бы у места в списке: закончился соседний сигнал, и они пропали бы.
        // Сообщение — там, где нажали: принятый сигнал ушёл, на его месте уже следующий, а вверху блока ответа не видно.
        val place = state.pressedAt.coerceIn(0, maxOf(0, shown.size - 1))
        if (messages && shown.isEmpty()) SignalMessages(state.error, state.notice)
        shown.forEachIndexed { index, signal ->
            if (messages && index == place) SignalMessages(state.error, state.notice)
            key(signal.id) { SignalCard(signal, state.busy, actions.noting(state, index), inCard = inCard) }
        }
        if (onAll != null && signals.size > shown.size) SecondaryButton("Ещё сигналов: ${signals.size - shown.size}", onClick = onAll, height = 48.dp, modifier = Modifier.testTag("signal_more"))
    }
}

@Composable
private fun SignalMessages(error: String?, notice: String?) {
    if (error == null && notice == null) return
    // Кнопка внизу высокой карточки: её верх, где встаёт ответ, мог уже уйти за экран.
    Column(showWhenSaid(error to notice), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (error != null) ErrorMessage(error)
        if (notice != null) SuccessMessage(notice)
    }
}

/** Один сигнал: что случилось, кто принял, кому сообщили и что нажать. Кнопки — по отметкам ядра. */
@Composable
internal fun SignalCard(signal: StaffSignal, busy: Boolean, actions: SignalActions, inCard: Boolean = false) {
    val p = staffPalette
    val context = LocalContext.current
    var who by rememberSaveable(signal.id) { mutableStateOf(false) }
    val shape = RoundedCornerShape(16.dp)
    val alarm = signal.kind == "emergency" && signal.state == "open"
    val opens = !inCard && (signal.kind.startsWith("report_") || signal.kind.startsWith(HANDOVER_SIGNAL) || (signal.taskNumber != null && signal.address.isNotBlank()))
    Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).border(if (alarm) 2.dp else 1.dp, if (alarm) p.danger else p.line, shape)
        .then(if (opens) Modifier.clickable(onClickLabel = "Открыть") { actions.open(signal) } else Modifier)
        .padding(horizontal = 16.dp, vertical = 12.dp).testTag("signal_${signal.id}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        // Крупный шрифт: время рядом с меткой рвалось бы посреди слова («Сегод-ня»), оно встаёт под ней.
        val large = androidx.compose.ui.platform.LocalDensity.current.fontScale > 1.3f
        Row(verticalAlignment = Alignment.CenterVertically) {
            StatusPill(SignalTexts.kind(signal), SignalTexts.tone(signal))
            if (!large) { Spacer(Modifier.width(8.dp)); Text(StaffLanguage.dateTime(context, signal.openedAt), Modifier.weight(1f), color = p.muted, fontSize = 13.sp) }
        }
        if (large) Text(StaffLanguage.dateTime(context, signal.openedAt), color = p.muted, fontSize = 13.sp)
        if (!inCard) {
            Text(signal.address.ifBlank { signal.title }, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            SignalTexts.meta(signal).takeIf { it.isNotBlank() }?.let { Text(it, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
        }
        if (signal.state != "ended") SignalTexts.dangers(signal).takeIf { it.isNotBlank() }?.let { Text(it, color = p.danger, fontSize = 14.sp, lineHeight = 20.sp) }
        SignalTexts.where(signal).takeIf { it.isNotBlank() }?.let { Text(it, color = p.ink, fontSize = 14.sp, lineHeight = 20.sp) }
        SignalStateLines(signal)
        SignalWorks(signal)
        if (signal.recipients.isNotEmpty()) Text(if (who) "Скрыть, кому сообщили" else "Кому сообщили: ${signal.recipients.size}",
            Modifier.clickable { who = !who }.heightIn(min = 44.dp).padding(vertical = 12.dp).testTag("signal_who_${signal.id}"), color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        if (who) signal.recipients.forEach { person ->
            Column {
                Text("${person.name}, ${SignalTexts.target(person.reason)}", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
                Text(StaffLanguage.dateTime(context, person.notifiedAt) + if (person.sentAt.isNotBlank()) " · ушло на телефон" else " · только в панели и приложении", color = p.muted, fontSize = 13.sp)
            }
        }
        SignalButtons(signal, busy) { action, verdict -> actions.act(signal, action, verdict) }
    }
}

/** «Ушло на телефон» — ещё не «принял», поэтому принявший показан отдельно. */
@Composable
private fun SignalStateLines(signal: StaffSignal) {
    val p = staffPalette
    val context = LocalContext.current
    val time = { value: String -> StaffLanguage.dateTime(context, value) }
    val (head, tail) = when {
        signal.acceptedByName.isNotBlank() -> "Принял: ${signal.acceptedByName}" to listOf(
            signal.acceptedAt.takeIf { it.isNotBlank() }?.let(time).orEmpty(),
            signal.nextAt.takeIf { signal.state == "accepted" && it.isNotBlank() }?.let { "проверка: ${time(it)}" }.orEmpty(),
        ).filter { it.isNotBlank() }.joinToString(" · ")
        signal.state == "ended" -> "Никто не принимал" to signal.endedAt.takeIf { it.isNotBlank() }?.let { "закончился: ${time(it)}" }.orEmpty()
        else -> (if (signal.handover) "Передан, ждёт нового" else "Никто не принял") to
            signal.nextAt.takeIf { it.isNotBlank() }?.let { "повторится или пойдёт выше: ${time(it)}" }.orEmpty()
    }
    Column {
        Text(head, color = if (signal.state == "open") p.warning else p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
        if (tail.isNotBlank()) Text(tail, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        if (signal.state != "ended" && signal.unreached) Text("Все получатели недоступны, сигнал повторяется всем ответственным", color = p.danger, fontSize = 13.sp, lineHeight = 18.sp)
        else if (signal.state != "ended" && signal.noDuty) Text("Дежурного диспетчера не было", color = p.muted, fontSize = 13.sp)
    }
}

@Composable
private fun SignalButtons(signal: StaffSignal, busy: Boolean, onAct: (SignalAction, SignalVerdict) -> Unit) {
    // Пока человек думал над вопросом, состав опасностей изменился — вопрос снимается: ответ относился к прежнему.
    var asked by rememberSaveable(signal.id, signal.dangersVersion) { mutableStateOf("") }
    // Текст живёт здесь, а не в вопросе: пропала связь — повтор уйдёт с теми же словами и тем же ключом.
    val basis = rememberSaveable(signal.id, signal.dangersVersion) { mutableStateOf("") }
    val tag = { action: SignalAction -> Modifier.testTag("signal_${action.path}_${signal.id}") }
    if (signal.canAccept) PrimaryButton(SignalTexts.accept(signal), onClick = { onAct(SignalAction.ACCEPT, SignalVerdict()) }, enabled = !busy, modifier = tag(SignalAction.ACCEPT))
    if (signal.canConfirm && !signal.confirmed) SecondaryButton("Подтвердить аварию", onClick = { onAct(SignalAction.CONFIRM, SignalVerdict()) }, enabled = !busy, height = 48.dp, modifier = tag(SignalAction.CONFIRM))
    if (signal.canRelease) SecondaryButton("Передать дальше", onClick = { onAct(SignalAction.RELEASE, SignalVerdict()) }, enabled = !busy, height = 48.dp, modifier = tag(SignalAction.RELEASE))
    if (signal.canConfirm) SecondaryButton("Авария устранена", onClick = { asked = SignalAction.RESOLVE.path }, enabled = !busy, height = 48.dp, modifier = tag(SignalAction.RESOLVE))
    if (signal.canConfirm) SecondaryButton("Не авария", onClick = { asked = SignalAction.DISMISS.path }, enabled = !busy, height = 48.dp, modifier = tag(SignalAction.DISMISS))
    when (asked) {
        SignalAction.DISMISS.path -> EndQuestion(signal, basis, "dismiss", "Снять пометку аварии?" to "Что из этого не авария?", "Заявка останется и пойдёт обычным порядком.", "Как убедились, что опасности не было", "Снять пометку", { asked = "" }) { onAct(SignalAction.DISMISS, it) }
        SignalAction.RESOLVE.path -> EndQuestion(signal, basis, "resolve", "Опасности больше нет?" to "Что уже устранено?", "Сигнал закончится, после этого работу можно принять. Ремонт может продолжаться.", "Кто и как проверил", "Авария устранена", { asked = "" }) { onAct(SignalAction.RESOLVE, it) }
    }
}

internal class Question(
    val close: () -> Unit, val title: @Composable () -> Unit, val text: @Composable () -> Unit, val confirm: @Composable () -> Unit, val dismiss: @Composable () -> Unit,
)

/** Окно вопроса. Отдельно от содержимого: поле ввода внутри AlertDialog под Robolectric перерисовывается без конца, и проверка показывает вопрос без окна. */
internal val LocalQuestionWindow = staticCompositionLocalOf<@Composable (Question) -> Unit> {
    { q -> AlertDialog(onDismissRequest = q.close, containerColor = staffPalette.surface, shape = RoundedCornerShape(24.dp), title = q.title, text = q.text, confirmButton = q.confirm, dismissButton = q.dismiss) }
}

/** Опасностей несколько — человек отмечает, какие закончились; сами мы за него не выбираем. [title] — вопрос об одной и о нескольких. */
@Composable
private fun EndQuestion(signal: StaffSignal, basisState: MutableState<String>, tag: String, title: Pair<String, String>, text: String, why: String, yes: String, close: () -> Unit, onYes: (SignalVerdict) -> Unit) {
    val p = staffPalette
    val many = signal.dangers.size > 1
    var chosen by rememberSaveable(signal.id, signal.dangersVersion) { mutableStateOf(emptyList<String>()) }
    var basis by basisState
    val ended = signal.dangers.map { it.id }.filter { !many || it in chosen }
    LocalQuestionWindow.current(Question(
        close = close,
        title = { Text(if (many) title.second else title.first, color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Аварий бывает несколько, и карточки меняются местами: о какой вопрос, видно в самом вопросе.
                Column(Modifier.testTag("signal_question_about")) {
                    Text(signal.address.ifBlank { signal.title }, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                    SignalTexts.meta(signal).takeIf { it.isNotBlank() }?.let { Text(it, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
                }
                Text(if (many) "Об остальном сигнал продолжится." else text, color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
                if (many) signal.dangers.forEach { danger ->
                    val on = danger.id in chosen
                    Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(on, role = Role.Checkbox) { chosen = if (on) chosen - danger.id else chosen + danger.id }
                        .testTag("signal_danger_${danger.id}"), verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(on, onCheckedChange = null)
                        Text(danger.text, Modifier.padding(start = 12.dp), color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
                    }
                }
                StaffTextField(basis, { basis = it.take(MAX_BASIS) }, "Основание", Modifier.testTag("signal_basis"), singleLine = false, minLines = 2, placeholder = why)
            }
        },
        confirm = { TextButton(onClick = { close(); onYes(SignalVerdict(ended, basis.trim())) }, enabled = basis.isNotBlank() && (!many || ended.isNotEmpty()), modifier = Modifier.testTag("signal_${tag}_sure")) { Text(if (many) "Готово" else yes) } },
        dismiss = { TextButton(onClick = close) { Text("Отмена", color = p.ink) } }))
}

/** Раздел «Сигналы». Вкладки «Все», «Завершённые» и «Сводка» — по правам; данные всё равно отдаёт или не отдаёт ядро. */
@Composable
internal fun SignalsScreen(state: SignalsState, tabs: List<SignalTab>, actions: SignalActions, onTab: (SignalTab) -> Unit, onOpenTask: (Long) -> Unit) {
    val tab = state.tab ?: SignalTab.MINE
    Column(Modifier.fillMaxSize()) {
        if (tabs.size > 1) FilterTabs(tabs.map { it.title to null }, tabs.indexOf(tab).coerceAtLeast(0), tags = tabs.map { "signals_tab_${it.name.lowercase()}" }, onSelect = { onTab(tabs[it]) })
        LazyColumn(Modifier.fillMaxSize().padding(horizontal = 16.dp).testTag("signals_screen"), contentPadding = PaddingValues(vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (state.stale) item { StaffMessage(state.closed ?: STALE, StatusTone.WARNING) }
            val rows = state.list?.takeIf { tab != SignalTab.DIGEST }.orEmpty()
            val place = state.pressedAt.coerceIn(0, maxOf(0, rows.size - 1))
            if (rows.isEmpty()) item { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { SignalMessages(state.error, state.notice) } }
            if (tab == SignalTab.DIGEST) digestItems(state, onOpenTask) else {
                val list = state.list
                when {
                    list == null -> if (!state.stale) item { EmptyState("Загрузка") }
                    // Не загрузилось — «Сигналов нет» было бы неправдой: авария может идти.
                    list.isEmpty() -> if (!state.stale) item { EmptyState(emptyTitle(tab), emptyText(tab)) }
                    else -> itemsIndexed(list, key = { _, signal -> signal.id }) { index, signal ->
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (index == place) SignalMessages(state.error, state.notice)
                            SignalCard(signal, state.busy, actions.noting(state, index))
                        }
                    }
                }
            }
        }
    }
}

private fun emptyTitle(tab: SignalTab) = when (tab) { SignalTab.MINE -> "Сигналов для вас нет"; SignalTab.ENDED -> "Завершённых сигналов нет"; else -> "Открытых сигналов нет" }
private fun emptyText(tab: SignalTab) = when (tab) {
    SignalTab.MINE -> "Авария, просрочка или неизвестная тема появятся здесь, и придёт уведомление."
    SignalTab.ENDED -> "Сигнал завершается сам, когда причина исчезла."
    else -> "Всё, о чём сообщала программа, решено."
}

private fun LazyListScope.digestItems(state: SignalsState, onOpenTask: (Long) -> Unit) {
    val digest = state.digest
    if (digest == null) { if (!state.stale) item { EmptyState("Загрузка") }; return }
    digestPart("Сигналы, которые никто не принял", digest.unanswered, onOpenTask)
    digestPart("Просрочены", digest.overdue, onOpenTask)
    digestPart("Долго ждут приёмки", digest.reviews, onOpenTask)
}

private fun LazyListScope.digestPart(title: String, part: SignalDigestPart, onOpenTask: (Long) -> Unit) {
    item { SectionTitle("$title: ${part.total}") }
    items(part.items) { row ->
        val p = staffPalette
        val shape = RoundedCornerShape(16.dp)
        Column(Modifier.fillMaxWidth().clip(shape).background(p.surface).border(1.dp, p.line, shape).clickable(onClickLabel = "Открыть заявку") { onOpenTask(row.number) }
            .padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("№${row.number} · ${row.title}", color = p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(row.serviceName, color = p.muted, fontSize = 14.sp)
            Text("Ответственный: " + row.responsible.joinToString(", ").ifBlank { "не назначен" }, color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
            Text("Ждёт ${SignalTexts.waiting(row.waitingMinutes)}", color = p.danger, fontSize = 14.sp)
        }
    }
    if (part.total > part.items.size) item { Text("Показаны первые ${part.items.size}", color = staffPalette.muted, fontSize = 13.sp) }
}

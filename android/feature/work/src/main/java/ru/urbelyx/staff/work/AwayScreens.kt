package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.AwayHeld
import ru.urbelyx.staff.network.ForemanApplication
import ru.urbelyx.staff.network.Handout
import ru.urbelyx.staff.network.StaffPriority
import ru.urbelyx.staff.network.Taker

private val CardShape = RoundedCornerShape(16.dp)

/** Над очередью: человек отсутствует, а заявки за ним остались. Нет таких — нет и строки. */
@Composable
internal fun AwayNote(state: AwayState, onOpen: () -> Unit) {
    val p = staffPalette
    val held = state.held.value
    if (held == null) { Text("Не удалось узнать, кто сейчас отсутствует.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.testTag("away_unknown")); return }
    val alarm = if (held.any { h -> h.tasks.any { StaffPriority.isEmergency(it.priority) } }) p.danger else p.warning
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(alarm.copy(alpha = .12f)).clickable(role = Role.Button, onClickLabel = "Раздать", onClick = onOpen).padding(14.dp).testTag("away_note"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text("Исполнителя нет, а заявки за ним: ${AwayTexts.summary(held.flatMap { it.tasks })}", color = p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
        Text("Сами они другому не перейдут.", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
        Text("Раздать", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Нужна ли строка над очередью. Без связи о неудаче уже сказано в шапке. */
internal fun awayNoteShown(state: AwayState, offline: Boolean): Boolean = state.held.value?.isNotEmpty() ?: (state.held.error != null && !offline)

/** «Заявки отсутствующих»: кто не может работать, а заявки за ним остались. */
@Composable
internal fun AwayScreen(panel: PanelState, source: AwaySource, onSignedOut: (Exception) -> Unit) {
    val state = panel.away
    val load = state.held
    val wanted = panel.refresh to state.changes
    LaunchedEffect(wanted) { if (!load.has(wanted)) load.load(onSignedOut, wanted) { source.held() } }
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("away_list"), state = state.scroll, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp)) {
                load.error?.let { text -> item(key = "failed") { LoadFailed(text, panel::reload) } }
                val list = load.value
                when {
                    list == null -> if (load.error == null) item(key = "wait") { EmptyState("Загружаем…") }
                    list.isEmpty() -> item(key = "empty") { EmptyState("За отсутствующими заявок нет", "Здесь появятся заявки тех, кто в отпуске, на больничном или не на связи.", Modifier.testTag("away_empty")) }
                    else -> items(list, key = { it.person.id }) { AwayRow(it) { state.forgetMessage(); state.start(it.person.id); panel.show(PanelCard(PanelPage.HANDOUT, it.person.id)) } }
                }
            }
            LoadingLine(load.loading)
        }
        state.notice?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("away_notice")) { SuccessMessage(it) } }
    }
}

@Composable
private fun AwayRow(held: AwayHeld, onOpen: () -> Unit) {
    val p = staffPalette
    Column(
        Modifier.fillMaxWidth().clip(CardShape).background(p.surface).border(1.dp, p.line, CardShape).clickable(role = Role.Button, onClick = onOpen).padding(16.dp).testTag("away_${held.person.id}"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Text(held.person.name, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        Text(AwayTexts.why(held.person), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Text(AwayTexts.summary(held.tasks), color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
        Text("Раздать", color = p.accent, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Раздать заявки отсутствующего. Каждой — свой исполнитель или все одному; заранее никого не отмечаем. */
@Composable
internal fun HandoutScreen(panel: PanelState, id: String, source: AwaySource, onSignedOut: (Exception) -> Unit) {
    val p = staffPalette
    val state = panel.away
    val scope = rememberCoroutineScope()
    val load = panel.slot<Handout>("handout", id)
    val wanted = panel.refresh to state.changes
    LaunchedEffect(id, wanted) { state.start(id); if (!load.has(wanted)) load.load(onSignedOut, wanted) { source.handout(id) } }
    val handout = load.value
    val refused = state.failed.takeIf { it.isNotEmpty() }?.joinToString("\n", prefix = "Не вышло:\n")
    val given: @Composable () -> Unit = { state.notice?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("handout_notice")) { SuccessMessage(it) } } }
    if (handout == null || handout.tasks.isEmpty()) {
        Column(Modifier.fillMaxSize()) {
            Box(Modifier.weight(1f)) { LoadedCard(load, panel::reload) { EmptyState("Раздавать нечего", "Открытых заявок за сотрудником нет.", Modifier.testTag("handout_empty")) } }
            // Последнюю заявку мог забрать кто-то другой: раздавать уже нечего, но отказ и итог человек должен увидеть.
            refused?.let { Box(Modifier.padding(horizontal = 16.dp, vertical = 8.dp).testTag("handout_refused")) { ErrorMessage(it) } }
            given()
        }
        return
    }
    val tasks = remember(handout) { handout.tasks.sortedWith(foremanUrgencyOrder) }
    val busy = state.step != null
    fun takers(task: ForemanApplication) = handout.takers[task.departmentId]
    fun picked(task: ForemanApplication): Long? = state.picks[task.id]?.takeIf { who -> takers(task)?.any { it.id == who } == true }
    val ready = tasks.mapNotNull { task -> picked(task)?.let { task to it } }
    val everyone = tasks.flatMap { takers(it).orEmpty() }.distinctBy { it.id }
    Box(Modifier.fillMaxSize()) {
        FormPage(
            refused,
            when { busy -> "Передаётся ${state.step}…"; ready.isEmpty() -> "Выберите, кому"; else -> "Отдать ${ready.size} ${countWord(ready.size, "заявку", "заявки", "заявок")}" },
            "handout_send", ready.isNotEmpty() && !busy && !load.loading,
            onSend = {
                scope.launch {
                    // Раздали всё — возвращаемся к списку, итог показан там.
                    if (state.give(ready, onSignedOut) { task, to, key -> source.give(task, to, key) } == tasks.size) panel.back()
                }
            },
            underError = given,
        ) {
            load.error?.let { LoadFailed(it, panel::reload) }
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(handout.personName, color = p.ink, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold)
                state.held.value?.firstOrNull { it.person.id == id }?.let { Text(AwayTexts.why(it.person), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
            }
            if (tasks.any(AwayTexts::started)) Text("Начатая заявка у прежнего исполнителя пропадёт. Если отчёт написан без связи, он придёт на разбор ответственному.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, modifier = Modifier.testTag("handout_started"))
            // Заявки других служб, которые этот человек взять не может, остаются как были.
            if (tasks.size > 1 && everyone.isNotEmpty()) Panel { PickLine("Всё одному", options(everyone), "", !busy, "handout_all", "Выбрать для всех") { who -> state.pick(tasks.filter { t -> takers(t)?.any { it.id == who.toLong() } == true }.map { it.id }, who.toLong()) } }
            tasks.forEach { task -> HandoutTask(task, takers(task), picked(task), !busy) { state.pick(listOf(task.id), it) } }
        }
        LoadingLine(load.loading)
    }
}

private fun options(takers: List<Taker>) = takers.map { it.id.toString() to AwayTexts.taker(it) }

@Composable
private fun HandoutTask(task: ForemanApplication, takers: List<Taker>?, picked: Long?, enabled: Boolean, onPick: (Long) -> Unit) {
    val p = staffPalette
    Panel {
        Column(Modifier.fillMaxWidth().padding(top = 6.dp).testTag("handout_${task.id}"), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("${task.publicNumber} ${AwayTexts.what(task)}", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            if (StaffPriority.isEmergency(task.priority)) Text(urgencyWord(task.priority).orEmpty(), color = p.danger, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
            Text(task.address.ifBlank { "Адрес не указан" }, color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
            Text(StaffLanguage.deadline(task.dueAt), color = if (StaffLanguage.isOverdue(task.dueAt)) p.danger else p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            if (AwayTexts.started(task)) Text("Уже начата", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
            task.wait?.let { Text(it.shown, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
        }
        when {
            takers == null -> Text("Список сотрудников не загрузился. Нажмите «Обновить».", Modifier.padding(vertical = 8.dp), color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
            takers.isEmpty() -> Text("В службе «${task.departmentName}» сейчас некому отдать. Передайте заявку в другую службу из её карточки.", Modifier.padding(vertical = 8.dp), color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
            else -> PickLine("Кому отдать", options(takers), picked?.toString().orEmpty(), enabled, "handout_to_${task.id}", "Не выбран") { onPick(it.toLong()) }
        }
    }
}

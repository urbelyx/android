package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import java.time.Instant
import kotlinx.coroutines.delay
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.StatusPill
import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.HouseNow
import ru.urbelyx.staff.network.HouseNowTask
import ru.urbelyx.staff.network.StaffMobileApi
import ru.urbelyx.staff.network.TaskHouse

private const val SHOWN = 4
/** В форме новой заявки места меньше. */
private const val SHOWN_IN_FORM = 3
private const val EVERY_MS = 20_000L

/** Откуда блок берёт данные; в проверках подменяется. */
internal interface HouseNowSource {
    fun house(taskNumber: Long): TaskHouse?
    fun now(houseId: String): HouseNow
}

internal class CoreHouseNowSource(private val api: StaffMobileApi, private val token: String) : HouseNowSource {
    override fun house(taskNumber: Long) = api.taskHouse(token, taskNumber)
    override fun now(houseId: String) = api.houseNow(token, houseId)
}

/** О чём спрашиваем: дом открытой заявки по её номеру или дом, выбранный в новой заявке. */
internal data class HousePlace(val task: Long? = null, val houseId: String? = null)

/** Ответ и время, на которое он верен. [house] = null — адреса заявки нет в реестре: сказать о доме нечего. */
internal class HouseNowAnswer(val house: TaskHouse?, val now: HouseNow?, val at: Instant)

/** Живёт рядом с карточкой или формой заявки. Квартиры и имена — личные данные: только в памяти. */
@Stable
internal class HouseNowState {
    var place by mutableStateOf<HousePlace?>(null); private set
    val load = Loaded<HouseNowAnswer>()
    var again by mutableIntStateOf(0); private set

    fun retry() { again++ }
    fun clear() { place = null; load.clear() }
    /** От чего зависит высота блока: он обновляется сам и двигает кнопки под собой. Ответ без дома тоже ответ: «Загружаем…» исчезает. */
    fun look(): Any = listOf(place, load.error != null, load.value != null, load.value?.now)

    /** Готовый ответ — для проверок экрана. */
    fun put(known: HousePlace, answer: HouseNowAnswer) { place = known; load.put(answer) }

    suspend fun read(wanted: HousePlace, source: HouseNowSource, onSignedOut: (Exception) -> Unit) {
        if (place != wanted) { load.clear(); place = wanted }
        val known = load.value?.house
        load.load(onSignedOut) {
            val house = known ?: wanted.houseId?.let { TaskHouse(it, null) } ?: wanted.task?.let(source::house)
            HouseNowAnswer(house, house?.let { source.now(it.houseId) }, StaffLanguage.clock())
        }
    }
}

/** Пока карточка на экране, сведения обновляются сами. */
@Composable
internal fun KeepHouseNow(state: HouseNowState, place: HousePlace?, source: () -> HouseNowSource, onSignedOut: (Exception) -> Unit) {
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(owner, place, state.again) {
        if (place == null) return@LaunchedEffect
        while (true) {
            if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) state.read(place, source(), onSignedOut)
            delay(EVERY_MS)
        }
    }
}

/** Всё, что сейчас происходит в доме, рядом с заявкой. Только показ: ничего не объединяет и на вызовы не влияет. */
@Composable
internal fun HouseNowBlock(
    state: HouseNowState, place: HousePlace, onOpen: (Long) -> Unit,
    /** Квартира, набранная в новой заявке; в карточке её называет ядро. */
    premise: String? = null, inForm: Boolean = false,
) {
    val p = staffPalette
    val answer = state.load.value.takeIf { state.place == place }
    if (answer != null && answer.now == null) return
    var full by rememberSaveable(place.task, place.houseId) { mutableStateOf(false) }
    Column(Modifier.testTag("house_now"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle("По этому адресу")
        val failed = state.load.error != null
        val house = answer?.now
        if (failed) Column {
            Text(if (answer == null) "Не удалось узнать, что происходит в доме." else "Сведения на ${shortWhen(answer.at.toString(), StaffLanguage.clock())}, обновить не удалось.", color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
            More("Повторить", "house_now_retry", state::retry)
        }
        if (house == null) { if (!failed) Text("Загружаем…", color = p.muted, fontSize = 14.sp); return@Column }
        val others = HouseNowTexts.others(house, if (inForm) premise else answer.house?.premise, place.task)
        val shown = if (inForm) SHOWN_IN_FORM else SHOWN
        // В новой заявке ещё не видно, чей дом; в карточке об этом есть своя строка.
        if (inForm) HouseNowTexts.owner(house).takeIf { it.isNotEmpty() }?.let { Text(it, Modifier.testTag("house_now_owner"), color = p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold) }
        val list = others.all
        house.outages.orEmpty().forEach { o ->
            Text(HouseNowTexts.outage(o, answer.at), color = if (o.state == "active") p.danger else p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = if (o.state == "active") FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.testTag("house_now_outage"))
        }
        if (list.isNotEmpty()) Panel {
            (if (full) list else list.take(shown)).forEachIndexed { index, task ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                TaskLine(task, sameFlat = task in others.sameFlat, now = answer.at, onOpen = onOpen)
            }
        }
        if (list.size > shown) More(if (full) "Свернуть" else "Показать все: ${list.size}", "house_now_all") { full = !full }
        if (others.total > list.size) Note("Всего открытых заявок в доме ${others.total}, здесь первые ${list.size}.")
        if (list.isEmpty()) Note(HouseNowTexts.empty(house)) else if (!house.complete) Note(HouseNowTexts.HIDDEN)
        HouseNowTexts.today(house).takeIf { it.isNotEmpty() }?.let { Note(it) }
    }
}

@Composable
private fun Note(text: String) = Text(text, color = staffPalette.muted, fontSize = 14.sp, lineHeight = 20.sp)

@Composable
private fun More(text: String, tag: String, onClick: () -> Unit) =
    TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag(tag)) { Text(text, color = staffPalette.accent, fontSize = 16.sp) }

/** Чужую заявку открыть нельзя: у неё только вид работ, служба и состояние. */
@Composable
private fun TaskLine(t: HouseNowTask, sameFlat: Boolean, now: Instant, onOpen: (Long) -> Unit) {
    val p = staffPalette
    val place = listOfNotNull(t.premise?.let { if (it.trim().firstOrNull()?.isDigit() == true) "кв. ${it.trim()}" else it }, t.entrance?.let { "подъезд $it" }).joinToString(", ")
    Column(
        Modifier.fillMaxWidth().then(if (t.visible) Modifier.clickable(role = Role.Button, onClickLabel = "Открыть") { onOpen(t.number) } else Modifier)
            .heightIn(min = 48.dp).padding(vertical = 8.dp).testTag("house_now_task_${t.number}"),
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (t.emergency) StatusPill(if (t.emergencyConfirmed) "Авария" else "Возможная авария", Tone.OVERDUE)
        Text(t.title + if (place.isEmpty()) "" else ", $place", color = if (t.visible) p.accent else p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.Medium)
        if (sameFlat) Text("Из этой же квартиры", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        if (t.away) Text("Исполнитель сейчас отсутствует", color = p.danger, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(listOfNotNull("№${t.number}", t.serviceName, shortWhen(t.receivedAt, now).takeIf { t.startedAt == null && t.status != "done" }).joinToString(" · "), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Text(HouseNowTexts.progress(t, now).replaceFirstChar { it.uppercase() }, color = if (t.emergency && !t.assigned) p.danger else p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.SectionTitle
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.StaffModule
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Раздел «Жители» в `GET /me` → modules (CoreSessions). */
internal const val RESIDENTS_SECTION = "accounts"

/** Раздел «Отключения» там же. */
internal const val OUTAGES_SECTION = "outages"

/** Раздел «Журнал» там же. */
internal const val JOURNAL_SECTION = "journal"

/** Раздел «Замещения» там же. */
internal const val STAND_INS_SECTION = "standins"

/** Раздел «Заявки отсутствующих» там же. */
internal const val AWAY_SECTION = "away"

private val FORMS = setOf(PanelPage.OUTAGE_FORM, PanelPage.OUTAGE_ACT, PanelPage.STAND_IN_FORM, PanelPage.STAND_IN_ORDER, PanelPage.POWER_FORM)

/** Шапка раздела: у списка — меню, у карточки — «Назад». */
@Composable
internal fun PanelTopBar(panel: PanelState, modules: List<StaffModule>, name: String, network: HeaderNetwork, onNetwork: () -> Unit, onMenu: () -> Unit) {
    val card = panel.card
    val title = when (card?.page) {
        PanelPage.ACCOUNT -> "Карточка жителя"
        PanelPage.HOUSE -> "Карточка дома"
        PanelPage.OUTAGE -> "Отключение"
        PanelPage.OUTAGE_FORM -> if (panel.outages.drafts[card.id]?.editId != null) "Исправить отключение" else "Новое отключение"
        PanelPage.OUTAGE_ACT -> when (panel.outages.act?.kind) {
            OutageActKind.RESTORE -> "Восстановлено"
            OutageActKind.TERMS -> "Сроки и причина"
            OutageActKind.ADD -> "Дополнить местами"
            OutageActKind.CANCEL -> "Отменить запись"
            null -> "Отключение"
        }
        PanelPage.STAND_IN -> "Замещения"
        PanelPage.STAND_IN_FORM -> "Назначить"
        PanelPage.STAND_IN_ORDER -> "Порядок замещения"
        PanelPage.POWER_FORM -> "Дать полномочие"
        PanelPage.HANDOUT -> "Раздать заявки"
        // «Заявки отсутствующих» в шапку не помещается даже обычным шрифтом; полное название — в меню.
        null -> if (panel.section == AWAY_SECTION) "Отсутствующие" else modules.firstOrNull { it.id == panel.section }?.title.orEmpty()
    }
    StateTopBar(title, name.takeIf { card == null }, network, onNetwork = onNetwork, onBack = if (card != null) ({ panel.back() }) else null, backTag = "panel_back",
        onMenu = onMenu.takeIf { card == null }) {
        // В форме обновлять нечего: там только набранное.
        if (card?.page !in FORMS) IconButton(onClick = panel::reload, modifier = Modifier.testTag("panel_refresh")) { Icon(Icons.Default.Refresh, contentDescription = "Обновить") }
    }
}

/** Содержимое раздела. [error] — почему не открылась заявка, на которую нажали здесь. */
@Composable
internal fun PanelScreen(panel: PanelState, modules: List<StaffModule>, residents: ResidentsSource, outages: OutagesSource, journal: JournalSource, standIns: StandInsSource, away: AwaySource, error: String?, onTask: (Long) -> Unit, onSignedOut: (Exception) -> Unit) {
    val rights = modules.firstOrNull { it.id == panel.section }?.capabilities.orEmpty()
    Column(Modifier.fillMaxSize()) {
        error?.let { Box(Modifier.padding(start = 16.dp, end = 16.dp, top = 12.dp).testTag("panel_error")) { ErrorMessage(it) } }
        val card = panel.card
        when {
            card?.page == PanelPage.ACCOUNT -> AccountScreen(panel, card.id, residents, onTask, onSignedOut)
            card?.page == PanelPage.HOUSE -> HouseScreen(panel, card.id, residents, onTask, onSignedOut)
            card?.page == PanelPage.OUTAGE -> OutageScreen(panel, card.id, outages, rights, onTask, onSignedOut)
            card?.page == PanelPage.OUTAGE_FORM -> OutageFormScreen(panel, card.id, outages, onSignedOut)
            card?.page == PanelPage.OUTAGE_ACT -> OutageActScreen(panel, card.id, outages, onSignedOut)
            card?.page == PanelPage.STAND_IN -> StandInScreen(panel, card.id, standIns, onSignedOut)
            card?.page == PanelPage.STAND_IN_FORM -> StandInFormScreen(panel, card.id, standIns, onSignedOut)
            card?.page == PanelPage.STAND_IN_ORDER -> DeputyOrderScreen(panel, card.id, standIns, onSignedOut)
            card?.page == PanelPage.POWER_FORM -> PowerFormScreen(panel, standIns, onSignedOut)
            card?.page == PanelPage.HANDOUT -> HandoutScreen(panel, card.id, away, onSignedOut)
            panel.section == AWAY_SECTION -> AwayScreen(panel, away, onSignedOut)
            panel.section == STAND_INS_SECTION -> StandInsScreen(panel, standIns, givesPowers = "standins.all" in rights, onSignedOut)
            panel.section == OUTAGES_SECTION -> OutagesScreen(panel, outages, rights, onSignedOut)
            panel.section == JOURNAL_SECTION -> JournalScreen(panel, journal, wholeOrg = "journal.all" in rights, onTask, onSignedOut)
            panel.section == RESIDENTS_SECTION -> ResidentsScreen(panel, residents, canDecide = "accounts.confirm" in rights, onSignedOut)
        }
    }
}

/** Карточка целиком: загрузка, ошибка с «Повторить» и прежние данные, если обновить не вышло. */
@Composable
internal fun <T : Any> LoadedCard(load: Loaded<T>, onRetry: () -> Unit, content: @Composable (T) -> Unit) {
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp).testTag("panel_card"), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            load.error?.let { LoadFailed(it, onRetry) }
            val value = load.value
            if (value != null) content(value) else if (load.error == null) EmptyState("Загружаем…")
        }
        LoadingLine(load.loading)
    }
}

/** Ряд кнопок-отборов внутри списка с полями [side]: у него поля свои, поэтому он занимает всю ширину экрана и прокручивается до края. */
internal fun Modifier.acrossPadding(side: Dp = 16.dp) = layout { measurable, limits ->
    val extra = side.roundToPx()
    val wide = limits.maxWidth + extra * 2
    val row = measurable.measure(limits.copy(minWidth = wide, maxWidth = wide))
    layout(limits.maxWidth, row.height) { row.place(-extra, 0) }
}

/** Полоса поверх, а не строка в списке: от неё ничего не сдвигается. */
@Composable
internal fun LoadingLine(on: Boolean) {
    if (on) LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).testTag("panel_loading"), color = staffPalette.accent, trackColor = Color.Transparent)
}

@Composable
internal fun LoadFailed(text: String, onRetry: () -> Unit) {
    Column(Modifier.testTag("panel_failed")) {
        ErrorMessage(text)
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = 48.dp).testTag("panel_retry")) { Text("Повторить", color = staffPalette.accent, fontSize = 16.sp) }
    }
}

/** Заголовок и строки под ним одной плиткой; строк нет — нет и заголовка. */
@Composable
internal fun <T> LinesBlock(title: String, items: List<T>, line: @Composable (T) -> Unit) {
    if (items.isEmpty()) return
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        SectionTitle(title)
        Panel {
            items.forEachIndexed { index, item ->
                if (index > 0) Box(Modifier.fillMaxWidth().height(1.dp).background(staffPalette.line))
                line(item)
            }
        }
    }
}

/** При очень крупном шрифте двум надписям рядом тесно, слова рвутся: вторую ставим под первой. */
@Composable
internal fun oneUnderAnother(): Boolean = LocalDensity.current.fontScale >= 1.5f

/** Строка плитки: главное слева, короткое справа, пояснение ниже. */
@Composable
internal fun InfoLine(main: String, side: String = "", note: String? = null, alarm: Boolean = false, modifier: Modifier = Modifier) {
    val below = oneUnderAnother()
    val p = staffPalette
    Column(modifier.fillMaxWidth().heightIn(min = 48.dp).padding(vertical = 8.dp), verticalArrangement = Arrangement.Center) {
        Row(verticalAlignment = Alignment.Top) {
            Text(main, Modifier.weight(1f), color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
            if (side.isNotEmpty() && !below) { Spacer(Modifier.width(12.dp)); Text(side, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold) }
        }
        if (side.isNotEmpty() && below) Text(side, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
        if (!note.isNullOrBlank()) Text(note, color = if (alarm) p.danger else p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

private val DAY = DateTimeFormatter.ofPattern("dd.MM.yyyy")
private val MONTHS = listOf("январь", "февраль", "март", "апрель", "май", "июнь", "июль", "август", "сентябрь", "октябрь", "ноябрь", "декабрь")

/** «2026-12-31» и время ядра одинаково: «31.12.2026». */
internal fun panelDay(value: String?): String {
    if (value.isNullOrBlank()) return "нет даты"
    if (value.length == 10) return value.split("-").reversed().joinToString(".")
    return runCatching { Instant.parse(value).atZone(ZoneId.systemDefault()).format(DAY) }.getOrDefault(value)
}

/** «2026-11» → «ноябрь 2026». */
internal fun panelMonth(period: String): String = MONTHS.getOrNull((period.drop(5).take(2).toIntOrNull() ?: 0) - 1)?.let { "$it ${period.take(4)}" } ?: period

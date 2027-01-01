package ru.urbelyx.staff.work

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.urbelyx.staff.design.ui.EmptyState
import ru.urbelyx.staff.design.ui.FilterTabs
import ru.urbelyx.staff.design.ui.InfoField
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.QuickFilters
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.StaffFieldShape
import ru.urbelyx.staff.design.ui.staffFieldColors
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.AccountCard
import ru.urbelyx.staff.network.AccountDebt
import ru.urbelyx.staff.network.AccountLink
import ru.urbelyx.staff.network.AccountMeter
import ru.urbelyx.staff.network.AccountPhone
import ru.urbelyx.staff.network.AccountReceipt
import ru.urbelyx.staff.network.HouseCard
import ru.urbelyx.staff.network.HouseChatInfo
import ru.urbelyx.staff.network.HouseRecordLine
import ru.urbelyx.staff.network.LinkDecision
import ru.urbelyx.staff.network.LinkStatus
import ru.urbelyx.staff.network.PlaceTask
import ru.urbelyx.staff.network.rubles

private val CardShape = RoundedCornerShape(16.dp)

/** «Жители»: поиск счёта или дома, привязки из бота — тому, кто их подтверждает. Слова и правила — как в панели. */
@Composable
internal fun ResidentsScreen(panel: PanelState, source: ResidentsSource, canDecide: Boolean, onSignedOut: (Exception) -> Unit) {
    val state = panel.residents
    val scope = rememberCoroutineScope()
    val tabs = ResidentsTab.entries.filter { it != ResidentsTab.LINKS || canDecide }
    val tab = if (state.tab in tabs) state.tab else ResidentsTab.PEOPLE
    LaunchedEffect(tab, state.words, state.linkStatus, panel.refresh) {
        if (tab != ResidentsTab.LINKS) state.search(source, panel.refresh, onSignedOut)
        else if (!state.links.has(state.linkStatus to panel.refresh)) state.loadLinks(source, panel.refresh, onSignedOut)
    }
    val load = when (tab) { ResidentsTab.PEOPLE -> state.accounts; ResidentsTab.HOUSES -> state.houses; ResidentsTab.LINKS -> state.links }
    Column(Modifier.fillMaxSize()) {
        FilterTabs(tabs.map { it.title to null }, tabs.indexOf(tab), tags = tabs.map { "residents_tab_${it.name}" }) { state.tab = tabs[it]; state.forgetDecision() }
        Box(Modifier.weight(1f)) {
            LazyColumn(Modifier.fillMaxSize().testTag("residents_list"), state = state.scroll, verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(16.dp)) {
                if (tab != ResidentsTab.LINKS) item(key = "search") { SearchField(state, if (tab == ResidentsTab.HOUSES) "Улица и дом" else "Номер счёта или «ленина 5 кв 12»") }
                load.error?.let { text -> item(key = "failed") { LoadFailed(text, panel::reload) } }
                when (tab) {
                    ResidentsTab.PEOPLE -> people(panel, state) { scope.launch { state.more(source, onSignedOut) } }
                    ResidentsTab.HOUSES -> houses(panel, state)
                    ResidentsTab.LINKS -> links(panel, state) { link, decision -> scope.launch { state.decide(source, link, decision, panel.refresh, onSignedOut) } }
                }
            }
            LoadingLine(load.loading)
        }
    }
}

@Composable
private fun SearchField(state: ResidentsState, hint: String) {
    OutlinedTextField(
        value = state.query, onValueChange = { state.query = it.take(100) }, modifier = Modifier.fillMaxWidth().testTag("residents_search"),
        placeholder = { Text(hint) }, singleLine = true, shape = StaffFieldShape, colors = staffFieldColors(),
        leadingIcon = { Icon(Icons.Filled.Search, null) },
        trailingIcon = if (state.query.isEmpty()) null else ({ IconButton(onClick = { state.query = "" }, modifier = Modifier.testTag("residents_search_clear")) { Icon(Icons.Filled.Close, "Очистить поиск") } }),
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
    )
}

private fun LazyListScope.people(panel: PanelState, state: ResidentsState, onMore: () -> Unit) {
    val found = state.accounts.value?.takeIf { state.words.length >= RESIDENTS_QUERY_MIN }
    when {
        found == null -> hint(state, state.accounts, "Найдите лицевой счёт", "Наберите номер из квитанции или адрес с квартирой.")
        found.result.items.isEmpty() -> item(key = "empty") { EmptyState("Не нашли", "Проверьте номер счёта или напишите «улица дом кв N».", Modifier.testTag("residents_empty")) }
        else -> {
            item(key = "count") { Text("Найдено: ${found.result.total}", color = staffPalette.muted, fontSize = 14.sp) }
            items(found.result.items, key = { it.id }) { row ->
                PlaceRow(row.place, "Счёт ${row.number}" + if (row.active) "" else " · закрыт", "resident_${row.id}") { panel.show(PanelCard(PanelPage.ACCOUNT, row.id)) }
            }
            if (found.result.items.size < found.result.total) item(key = "more") {
                TextButton(onClick = onMore, enabled = !state.accounts.loading, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag("residents_more")) { Text("Показать ещё", fontSize = 16.sp) }
            }
        }
    }
}

private fun LazyListScope.houses(panel: PanelState, state: ResidentsState) {
    val found = state.houses.value?.takeIf { state.words.length >= RESIDENTS_QUERY_MIN }
    when {
        found == null -> hint(state, state.houses, "Найдите дом", "Наберите улицу и номер дома.")
        found.result.isEmpty() -> item(key = "empty") { EmptyState("Не нашли", "Проверьте улицу и номер дома.", Modifier.testTag("residents_empty")) }
        else -> items(found.result, key = { it.id }) { house -> PlaceRow(house.address, if (house.serviceId == null) "Участок не указан" else null, "house_${house.id}") { panel.show(PanelCard(PanelPage.HOUSE, house.id)) } }
    }
}

/** До первого ответа: что набрать или что идёт поиск. */
private fun LazyListScope.hint(state: ResidentsState, load: Loaded<*>, title: String, text: String) {
    if (load.error == null) item(key = "hint") { if (state.words.length < RESIDENTS_QUERY_MIN) EmptyState(title, text) else EmptyState("Ищем…") }
}

@Composable
private fun PlaceRow(title: String, note: String?, tag: String, onOpen: () -> Unit) {
    val p = staffPalette
    Row(
        Modifier.fillMaxWidth().clip(CardShape).background(p.surface).border(1.dp, p.line, CardShape).clickable(role = Role.Button, onClick = onOpen)
            .heightIn(min = 56.dp).padding(start = 16.dp, end = 8.dp, top = 12.dp, bottom = 12.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            note?.let { Text(it, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(24.dp), tint = p.muted)
    }
}

// --- Привязки из бота ---

private val LINK_TABS = listOf(LinkStatus.PENDING to "Ждут решения", LinkStatus.CONFIRMED to "Действуют", LinkStatus.REJECTED to "Отказано", LinkStatus.REVOKED to "Сняты")
private val LINK_REASON = mapOf(
    "no_phone" to "в учётной системе нет телефона", "phone_mismatch" to "телефон не совпал", "payer_changed" to "сменился плательщик",
    "phone_removed" to "телефон убран из учётной системы", "by_resident" to "отвязал житель", "by_staff" to "снял сотрудник",
)

internal fun linkReason(link: AccountLink): String? = LINK_REASON[link.reason] ?: "плательщик умер по учётной системе".takeIf { link.reason == null && link.status == "pending" }

private fun LazyListScope.links(panel: PanelState, state: ResidentsState, onDecide: (String, LinkDecision) -> Unit) {
    item(key = "status") {
        Box(Modifier.acrossPadding()) {
            QuickFilters(LINK_TABS.map { it.second to null }, LINK_TABS.indexOfFirst { it.first == state.linkStatus }, tags = LINK_TABS.map { "links_${it.first.code}" }) {
                state.linkStatus = LINK_TABS[it].first; state.forgetDecision()
            }
        }
    }
    state.decideError?.let { text -> item(key = "decide_error") { Box(Modifier.testTag("links_error")) { ErrorMessage(text) } } }
    // Строки прошлой вкладки под новой не показываем: кнопки у них другие.
    val found = state.links.value?.takeIf { it.query == state.linkStatus.code }?.result
    when {
        found == null -> if (state.links.error == null) item(key = "wait") { EmptyState("Загружаем…") }
        found.items.isEmpty() -> item(key = "empty") { EmptyState("Пусто", if (state.linkStatus == LinkStatus.PENDING) "Никто не ждёт подтверждения." else null, Modifier.testTag("residents_empty")) }
        else -> {
            if (state.linkStatus == LinkStatus.PENDING) item(key = "how") {
                Text("Перед подтверждением позвоните по телефону из карточки жителя или проверьте паспорт в офисе.", color = staffPalette.muted, fontSize = 14.sp, lineHeight = 20.sp)
            }
            items(found.items, key = { it.id }) { link -> LinkCard(link, state.deciding, { panel.show(PanelCard(PanelPage.ACCOUNT, link.accountId)) }) { onDecide(link.id, it) } }
            if (found.items.size < found.total) item(key = "rest") { Text("Показаны первые ${found.items.size} из ${found.total}.", color = staffPalette.muted, fontSize = 14.sp) }
        }
    }
}

@Composable
private fun LinkCard(link: AccountLink, deciding: String?, onOpen: () -> Unit, onDecide: (LinkDecision) -> Unit) {
    val p = staffPalette
    var asked by remember(link.id) { mutableStateOf<LinkDecision?>(null) }
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 6.dp).testTag("link_${link.id}"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                Text(link.place, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
                Text(listOfNotNull("Счёт ${link.accountNumber}", link.residentName?.let { "в MAX: $it" }).joinToString(" · "), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                Text(listOfNotNull(linkReason(link)?.replaceFirstChar { it.uppercase() }, panelDay(link.decidedAt ?: link.createdAt)).joinToString(" · "), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            }
            SecondaryButton("Открыть карточку жителя", onClick = onOpen, height = 48.dp, modifier = Modifier.testTag("link_open_${link.id}"))
            if (link.status == "pending") {
                PrimaryButton(if (deciding == link.id) "Отправляем…" else "Подтвердить", onClick = { onDecide(LinkDecision.CONFIRM) }, enabled = deciding == null, modifier = Modifier.testTag("link_confirm_${link.id}"))
                RefuseButton("Отказать", deciding == null, "link_reject_${link.id}") { asked = LinkDecision.REJECT }
            }
            if (link.status == "confirmed") RefuseButton("Снять привязку", deciding == null, "link_revoke_${link.id}") { asked = LinkDecision.REVOKE }
        }
    }
    // Вернуть отказ или снятие сотрудник не может, житель привязывается заново. Поэтому только здесь переспрашиваем.
    asked?.let { decision ->
        AlertDialog(
            onDismissRequest = { asked = null },
            title = { Text(if (decision == LinkDecision.REJECT) "Отказать в привязке?" else "Снять привязку?") },
            text = { Text("${link.place}. Житель не увидит счёт в боте, пока не привяжет его заново.", color = p.muted, fontSize = 14.sp) },
            confirmButton = { TextButton(onClick = { asked = null; onDecide(decision) }, modifier = Modifier.testTag("link_yes")) { Text(if (decision == LinkDecision.REJECT) "Отказать" else "Снять", color = p.danger, fontWeight = FontWeight.SemiBold) } },
            dismissButton = { TextButton(onClick = { asked = null }) { Text("Оставить") } },
        )
    }
}

@Composable
private fun RefuseButton(text: String, enabled: Boolean, tag: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).testTag(tag)) { Text(text, color = if (enabled) staffPalette.danger else staffPalette.muted, fontSize = 16.sp) }
}

// --- Карточка жителя ---

private val PHONE_KIND = mapOf("mobile" to "мобильный", "landline" to "городской")
private val BOT = mapOf("confirmed" to "Привязан, житель видит долг в боте", "pending" to "Житель ждёт подтверждения сотрудника")
private val TASK_STATUS = mapOf("new" to "новая", "assigned" to "назначена", "in_progress" to "в работе", "done" to "выполнена", "closed" to "закрыта", "cancelled" to "отменена")

/** Номер для набора: «8 999…» и «7999…» — это «+7 999…», короткий городской набирается как записан. */
internal fun dialNumber(phone: String): String {
    val digits = phone.filter { it.isDigit() }
    return when {
        digits.length == 11 && digits[0] in "78" -> "+7" + digits.drop(1)
        digits.length == 10 -> "+7$digits"
        else -> digits
    }
}

@Composable
internal fun AccountScreen(panel: PanelState, id: String, source: ResidentsSource, onTask: (Long) -> Unit, onSignedOut: (Exception) -> Unit) {
    val load = panel.slot<AccountCard>("account", id)
    LaunchedEffect(id, panel.refresh) { if (!load.has(panel.refresh)) load.load(onSignedOut, panel.refresh) { source.account(id) } }
    LoadedCard(load, panel::reload) { card -> AccountBody(card, onTask) { house -> panel.show(PanelCard(PanelPage.HOUSE, house)) } }
}

/** Долг словами; null — долга нет. Кому сумма не положена, ядро отдаёт только число месяцев. */
internal fun residentDebt(debt: AccountDebt?): String? {
    val amount = debt?.amount
    return when {
        debt == null -> null
        amount == null -> if (debt.months > 0) "Есть, не оплачено месяцев: ${debt.months}" else null
        amount > 0 -> "${rubles(amount)}, не оплачено месяцев: ${debt.months}"
        else -> null
    }
}

/** Без права на сумму видно только просрочку: текущее начисление ядро не показывает, поэтому «Нет» было бы неправдой. */
internal fun noDebtText(card: AccountCard): String = if (card.debtHidden) "Просроченных месяцев нет" else "Нет"

internal fun receiptLine(receipt: AccountReceipt): String? =
    listOfNotNull(receipt.toPay?.let { "к оплате ${rubles(it)}" }, receipt.charged?.let { "начислено ${rubles(it)}" })
        .takeIf { it.isNotEmpty() }?.joinToString(", ")?.replaceFirstChar(Char::uppercase)

@Composable
private fun AccountBody(card: AccountCard, onTask: (Long) -> Unit, onHouse: (String) -> Unit) {
    val p = staffPalette
    Column {
        Text(card.row.place, color = p.ink, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
        Text("Лицевой счёт ${card.row.number}" + if (card.row.active) "" else " · закрыт", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
    }
    Panel {
        InfoField("Плательщик", card.payerName ?: "Не указан")
        if (card.payerDeceased) Text("Умер по данным учётной системы", color = p.danger, fontSize = 14.sp)
        if (card.phones.isEmpty()) InfoField("Телефоны", "Нет в учётной системе") else {
            Text("Телефоны", Modifier.padding(top = 8.dp), color = p.muted, fontSize = 13.sp)
            card.phones.forEach { PhoneRow(it) }
        }
        InfoField("Участок", card.serviceName ?: "Не указан")
        listOfNotNull(card.entrance, card.floor).takeIf { it.isNotEmpty() }?.let { InfoField("Подъезд, этаж", it.joinToString(", ")) }
        InfoField("Бот", BOT[card.botLink] ?: "Не привязан")
    }
    Panel {
        val debt = residentDebt(card.debt)
        InfoField("Долг", debt ?: noDebtText(card), valueColor = if (debt != null) p.danger else null)
        card.debt?.powerOffSince?.let { InfoField("Свет отключён с", panelDay(it), valueColor = p.danger) }
        card.receipt?.let { r -> receiptLine(r)?.let { InfoField("Квитанция за ${panelMonth(r.period)}", it) } }
    }
    LinesBlock("Счётчики", card.meters) { MeterLine(it) }
    TasksBlock("Заявки по адресу", card.tasks, onTask)
    LinesBlock("Оплаты", card.payments) { InfoLine(panelDay(it.paidOn), rubles(it.amount), it.channel) }
    card.row.houseId?.let { house -> SecondaryButton("Карточка дома", onClick = { onHouse(house) }, modifier = Modifier.testTag("account_house"), height = 52.dp) }
    Text(card.dataAt?.let { "Данные учётной системы: ${formatWorkDeadline(it)}." } ?: "Когда обновлялись данные учётной системы, неизвестно.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
private fun PhoneRow(phone: AccountPhone) {
    val p = staffPalette
    val context = LocalContext.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable(role = Role.Button, onClickLabel = "Позвонить") {
            runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", dialNumber(phone.number), null))) }
        }.testTag("account_phone"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Filled.Call, null, Modifier.size(20.dp), tint = p.accent)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(phone.number, color = p.accent, fontSize = 16.sp, lineHeight = 22.sp, fontWeight = FontWeight.SemiBold)
            PHONE_KIND[phone.kind]?.let { Text(it, color = p.muted, fontSize = 13.sp) }
        }
    }
}

@Composable
private fun MeterLine(meter: AccountMeter) {
    val check = when {
        meter.nextVerificationOn == null -> "срок поверки не указан"
        meter.overdue -> "поверка просрочена ${panelDay(meter.nextVerificationOn)}"
        else -> "поверка до ${panelDay(meter.nextVerificationOn)}"
    }
    InfoLine(meter.service + meter.serialNumber?.let { " №$it" }.orEmpty(), note = check, alarm = meter.overdue)
    if (meter.lastValue != null) Text("Последнее показание ${meter.lastValue} от ${panelDay(meter.lastReadOn)}", Modifier.padding(bottom = 8.dp), color = staffPalette.muted, fontSize = 14.sp, lineHeight = 20.sp)
}

/** Последние заявки: нажатие открывает заявку. Без номера открыть нечего. */
@Composable
private fun TasksBlock(title: String, tasks: List<PlaceTask>, onTask: (Long) -> Unit) = LinesBlock(title, tasks) { task ->
    val number = task.number
    Row(
        Modifier.fillMaxWidth().then(if (number != null) Modifier.clickable(role = Role.Button) { onTask(number) } else Modifier).testTag("place_task_${task.id}"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        InfoLine(task.title, note = listOfNotNull(number?.let { "№$it" }, panelDay(task.createdAt), TASK_STATUS[task.status]).joinToString(" · "), modifier = Modifier.weight(1f))
        if (number != null) Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(24.dp), tint = staffPalette.muted)
    }
}

// --- Карточка дома ---

@Composable
internal fun HouseScreen(panel: PanelState, id: String, source: ResidentsSource, onTask: (Long) -> Unit, onSignedOut: (Exception) -> Unit) {
    val load = panel.slot<HouseCard>("house", id)
    val records = panel.slot<List<HouseRecordLine>>("records", id)
    val chats = panel.slot<List<HouseChatInfo>>("chats", id)
    LaunchedEffect(id, panel.refresh) { if (!load.has(panel.refresh)) load.load(onSignedOut, panel.refresh) { source.house(id) } }
    LaunchedEffect(id, panel.refresh) { if (!records.has(panel.refresh)) records.load(onSignedOut, panel.refresh) { source.records(id) } }
    LaunchedEffect(id, panel.refresh) { if (!chats.has(panel.refresh)) chats.load(onSignedOut, panel.refresh) { source.chats(id) } }
    LoadedCard(load, panel::reload) { house ->
        HouseBody(house)
        TasksBlock("Последние заявки", house.tasks, onTask)
        LinesBlock("Записи СТЭК по этому адресу", records.value.orEmpty()) { InfoLine(it.address, note = it.who + if (it.live) "" else " · не действует") }
        if (records.error != null) Text("Записи СТЭК не загрузились.", color = staffPalette.danger, fontSize = 14.sp)
        chats.value.orEmpty().forEach { ChatBlock(it) }
        if (chats.error != null) Text("Темы домового чата не загрузились.", color = staffPalette.danger, fontSize = 14.sp)
    }
}

@Composable
private fun HouseBody(house: HouseCard) {
    val p = staffPalette
    Text(house.address, color = p.ink, fontSize = 19.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold)
    Panel {
        InfoField("Участок", house.serviceName ?: "Не указан")
        listOfNotNull(house.floors?.let { "этажей $it" }, house.entrances?.let { "подъездов $it" }, house.builtYear?.let { "год постройки $it" })
            .takeIf { it.isNotEmpty() }?.let { InfoField("Дом", it.joinToString(", ").replaceFirstChar { first -> first.uppercase() }) }
        InfoField("Лицевых счетов", house.accounts.toString())
        InfoField("Должники", if (house.debtorAccounts > 0) "${house.debtorAccounts} сч." + house.debtorAmount?.let { ", всего ${rubles(it)}" }.orEmpty() else "Нет")
        InfoField("Счётчиков с просроченной поверкой", house.metersOverdue.toString(), valueColor = if (house.metersOverdue > 0) p.danger else null)
        InfoField("Открытых заявок", house.openTasks.toString())
    }
}

@Composable
private fun ChatBlock(chat: HouseChatInfo) {
    val title = "Домовой чат" + chat.title?.let { " «$it»" }.orEmpty()
    if (chat.topics.isEmpty()) LinesBlock(title, listOf(chat)) { InfoLine("За 7 дней о проблемах не писали.") }
    else LinesBlock(title, chat.topics) { topic ->
        InfoLine(topic.summary, note = listOfNotNull("возможна опасность".takeIf { topic.hazard }, "жителей ${topic.residents}", topic.state, panelDay(topic.lastAt)).joinToString(" · "), alarm = topic.hazard)
    }
}

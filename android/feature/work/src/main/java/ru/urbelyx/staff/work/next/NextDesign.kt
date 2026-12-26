@file:OptIn(ExperimentalMaterial3Api::class)

package ru.urbelyx.staff.work.next

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Place
import androidx.compose.material.icons.filled.Done
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

import ru.urbelyx.staff.design.ui.*
import ru.urbelyx.staff.model.Destination

/* Mock-up of the role screens on the approved look (synthetic data, not wired into the app yet). */

private val p: StaffPalette @Composable get() = staffPalette

private val workerNav = listOf(Destination.MY_TASKS, Destination.MESSAGES, Destination.MORE).map { it.navItem(if (it == Destination.MESSAGES) 2 else null) }
private val supervisorNav = listOf(Destination.QUEUE, Destination.REVIEW, Destination.MESSAGES, Destination.MORE).map { it.navItem(if (it == Destination.REVIEW) 3 else null) }


@Composable
fun WorkerHomeMock(offline: Boolean = false) = StaffScreen(
    top = { TopBar("Мои заявки", "Иванов И. · ЖЭУ №1") { NetworkChip(offline = offline, pending = if (offline) 1 else 0) } },
    bottom = { BottomNav(workerNav, 0) },
) {
    Spacer(Modifier.height(14.dp))
    SummaryTiles(listOf(Tile("2", "Новые", Tone.NEW), Tile("1", "В работе", Tone.ACTIVE), Tile("1", "Истёк срок", Tone.OVERDUE), Tile("1", "Вернули", Tone.RETURNED)))
    Spacer(Modifier.height(14.dp))
    QuickFilters(listOf("Все" to 5, "Просроченные" to 1, "Вернули" to 1, "Выполненные" to null), 0)
    Spacer(Modifier.height(12.dp))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RequestCard(Req("№ 1042", "Течь из стояка в ванной", "ул. Ленина, 12 · кв. 41 · под. 2, эт. 5", "Срок истёк сегодня в 13:30", "В работе", Tone.ACTIVE, overdue = true, urgent = "Срочно", unsent = offline))
        RequestCard(Req("№ 1039", "Не работает освещение в подъезде", "ул. Ленина, 12 · подъезд 3", "Срок: завтра до 12:00", "Новая", Tone.NEW))
        RequestCard(Req("№ 1031", "Засор канализации", "пр. Мира, 8 · кв. 7", "Вернули: нет фото после работ", "Вернули", Tone.RETURNED))
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
fun WorkerCardMock() = StaffScreen(
    top = { TopBar("№ 1042", "Течь из стояка в ванной", onBack = {}) { StatusPill("В работе", Tone.ACTIVE) }; SectionTabs(listOf("Обзор", "Комментарии", "История"), 0) },
    bottom = { ActionBar("Завершить", secondary = "Сообщить", primaryIcon = Icons.Filled.Done) },
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Срок истёк сегодня в 13:30", color = p.danger, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text("Срочно", color = p.danger, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Panel {
            InfoField("Адрес", "ул. Ленина, 12, кв. 41\nподъезд 2, этаж 5")
            InfoField("Что случилось", "Капает со стояка горячей воды в ванной, под ванной лужа. Житель дома после 18:00.")
            InfoField("Житель", "Петрова А. С.")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedButton(onClick = {}, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(12.dp)) { Icon(Icons.Filled.Call, null, tint = p.accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Позвонить", color = p.ink) }
            OutlinedButton(onClick = {}, Modifier.weight(1f).height(48.dp), shape = RoundedCornerShape(12.dp)) { Icon(Icons.Filled.Place, null, tint = p.accent, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("На карте", color = p.ink) }
        }
        Panel {
            InfoField("Подразделение", "ЖЭУ №1 · мастер Сидоров П.")
            InfoField("Принята", "сегодня 09:12 от диспетчера")
        }
    }
}

@Composable
fun WorkerReportSheetMock() = Box(Modifier.fillMaxSize()) {
    WorkerCardMock()
    SheetOverlay("Отчёт о выполнении") {
        Column(Modifier.padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.fillMaxWidth().height(110.dp).clip(RoundedCornerShape(14.dp)).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(14.dp)) {
                Text("Заменил участок стояка 1 м, течь устранена, подвал сухой.", color = p.ink, fontSize = 16.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                repeat(2) { i -> Box(Modifier.size(76.dp).clip(RoundedCornerShape(12.dp)).background(if (i == 0) Color(0xFF7D8F86) else Color(0xFF8A9AA3)), contentAlignment = Alignment.BottomStart) { Text(if (i == 0) "до" else "после", Modifier.padding(6.dp), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) } }
                Box(Modifier.size(76.dp).clip(RoundedCornerShape(12.dp)).border(1.dp, p.line, RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Add, "Добавить фото", tint = p.accent) }
            }
            Text("Фото обязательно. Без сети отчёт сохранится и уйдёт сам.", color = p.muted, fontSize = 13.sp)
        }
        ActionBar("Отправить мастеру", primaryIcon = Icons.Filled.Done)
    }
}

@Composable
fun SupervisorQueueMock(dark: Boolean = false) = StaffScreen(
    top = { TopBar("Очередь ЖЭУ №1", "Мастер · сегодня") { NetworkChip(offline = false, pending = 0) } },
    bottom = { BottomNav(supervisorNav, 0) },
) {
    Spacer(Modifier.height(14.dp))
    SummaryTiles(listOf(Tile("3", "Ждут", Tone.RETURNED), Tile("6", "В работе", Tone.ACTIVE), Tile("2", "Истёк срок", Tone.OVERDUE), Tile("3", "Проверка", Tone.REVIEW)))
    Spacer(Modifier.height(14.dp))
    QuickFilters(listOf("Без исполнителя" to 3, "Просроченные" to 2, "Все активные" to 12), 0)
    Spacer(Modifier.height(12.dp))
    Column(Modifier.padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        RequestCard(Req("№ 1051", "Нет отопления в квартире", "ул. Ленина, 14 · кв. 3", "Срок: сегодня до 18:00", "Новая", Tone.NEW, assignee = "Не назначен", urgent = "Срочно")) {
            Button(onClick = {}, Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent)) { Text("Назначить исполнителя", fontWeight = FontWeight.SemiBold) }
        }
        RequestCard(Req("№ 1048", "Сломан доводчик двери", "пр. Мира, 8 · подъезд 1", "Срок: завтра", "Новая", Tone.NEW, assignee = "Не назначен")) {
            Button(onClick = {}, Modifier.fillMaxWidth().height(46.dp), shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent)) { Text("Назначить исполнителя", fontWeight = FontWeight.SemiBold) }
        }
    }
    Spacer(Modifier.height(16.dp))
}

@Composable
fun AssignSheetMock() = Box(Modifier.fillMaxSize()) {
    SupervisorQueueMock()
    SheetOverlay("Кому назначить № 1051") {
        val people = listOf(Triple("Иванов И.", "2 в работе · свободен после 15:00", false), Triple("Ахметов Р.", "0 в работе", true), Triple("Каримов Д.", "4 в работе · 1 просрочена", false))
        people.forEach { (name, load, best) ->
            Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp).clip(RoundedCornerShape(12.dp)).background(if (best) p.accentSoft else Color.Transparent).padding(horizontal = 12.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(40.dp).clip(CircleShape).background(p.accent.copy(alpha = .15f)), contentAlignment = Alignment.Center) { Text(name.take(1), color = p.accent, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) { Text(name, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold); Text(load, color = if (load.contains("просроч")) p.danger else p.muted, fontSize = 13.sp) }
                if (best) Text("Свободен", color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        Spacer(Modifier.height(4.dp))
        ActionBar("Назначить Ахметова Р.")
    }
}

@Composable
fun ReviewMock() = StaffScreen(
    top = { TopBar("№ 1027 · проверка", "Отчёт исполнителя", onBack = {}) { StatusPill("На проверке", Tone.REVIEW) }; SectionTabs(listOf("Отчёт", "Заявка", "История"), 0) },
    bottom = { ActionBar("Принять", secondary = "Вернуть", primaryIcon = Icons.Filled.Done) },
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            Row(Modifier.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Иванов И.", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text("сегодня 15:40", color = p.muted, fontSize = 13.sp)
            }
            Text("Прочистил стояк канализации, слив проверен, жильцы претензий не имеют.", color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(Color(0xFF7D8F86), Color(0xFF8A9AA3), Color(0xFF6F837B)).forEach { c -> Box(Modifier.weight(1f).height(92.dp).clip(RoundedCornerShape(12.dp)).background(c)) }
            }
            Spacer(Modifier.height(10.dp))
        }
        Panel {
            InfoField("Заявка", "Засор канализации · пр. Мира, 8, кв. 7")
            InfoField("Срок", "выполнено в срок", p.success)
            InfoField("Время на месте", "1 ч 10 мин")
        }
    }
}

@Composable
fun OfflineQueueMock() = StaffScreen(
    top = { TopBar("Неотправленное", onBack = {}) { NetworkChip(offline = true, pending = 2) } },
) {
    Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.warning.copy(alpha = .12f)).padding(16.dp)) {
            Text("Нет связи с сервером", color = p.warning, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text("Всё сохранено на телефоне и уйдёт само, когда появится сеть. Работать можно дальше.", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
        }
        listOf(Triple("Отчёт по № 1042", "текст и 2 фото · 3,1 МБ", "ждёт сети"), Triple("Сообщение по № 1039", "«Нет доступа в подъезд, перезвоню»", "ошибка: повторим через 1 мин")).forEach { (title, detail, state) ->
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(detail, color = p.muted, fontSize = 13.sp)
                    Spacer(Modifier.height(4.dp))
                    Text("⏳ $state", color = if (state.startsWith("ошибка")) p.danger else p.warning, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                }
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Refresh, "Повторить", tint = p.accent) }
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) { Icon(Icons.Filled.Delete, "Удалить", tint = p.muted) }
            }
        }
    }
}


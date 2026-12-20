@file:OptIn(ExperimentalMaterial3Api::class)

package ru.urbelyx.app.design.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Person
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
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.outlined.PersonOff
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.outlined.Sync
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.FileDownload
import androidx.compose.material.icons.automirrored.outlined.Reply
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material.icons.outlined.PersonOutline
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.filled.Bolt
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// Перенесено из старого приложения (вид, одобренный владельцем 17–19.11.2026), разбито на файлы до 300 строк.
private val p: StaffPalette @Composable get() = staffPalette

@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, backTag: String = "detail_back",
           onMenu: (() -> Unit)? = null, windowInsets: WindowInsets = WindowInsets.statusBars, trailing: @Composable () -> Unit = {}) {
    val onBar = p.onBar
    // targetSdk 35: на Android 15 окно рисуется под строкой состояния. Цвет полосы уходит под неё, а кнопки и заголовок —
    // ниже, иначе «Назад» и «Меню» оказываются под часами и нажимаются только нижним краем.
    Row(Modifier.fillMaxWidth().background(p.bar).windowInsetsPadding(windowInsets)
        .padding(start = 4.dp, end = 12.dp, top = 6.dp, bottom = 6.dp).heightIn(min = 56.dp),
        verticalAlignment = Alignment.CenterVertically) {
        when {
            onBack != null -> BarButton(Icons.AutoMirrored.Filled.ArrowBack, "Назад", Modifier.testTag(backTag), onBack)
            onMenu != null -> BarButton(Icons.Filled.Menu, "Меню", Modifier.testTag("nav_menu"), onMenu)
            else -> Spacer(Modifier.width(12.dp))
        }
        Spacer(Modifier.width(4.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = onBar, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
            if (subtitle != null) Text(subtitle, color = onBar.copy(alpha = .78f), fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
        }
        Spacer(Modifier.width(8.dp))
        CompositionLocalProvider(androidx.compose.material3.LocalContentColor provides onBar) { trailing() }
    }
}

@Composable
private fun BarButton(icon: ImageVector, label: String, modifier: Modifier, onClick: () -> Unit) {
    Box(modifier.size(48.dp).clip(CircleShape).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(24.dp), tint = p.onBar)
    }
}

/**
 * Вкладки-фильтры: одна строка с подчёркиванием, при нехватке места листаются вбок (не переносятся).
 * Число — тем же цветом, но приглушённее; подчёркивание ровно под подписью.
 */
@Composable
fun FilterTabs(items: List<Pair<String, Int?>>, selected: Int, tags: List<String>? = null, onSelect: (Int) -> Unit = {}) {
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), verticalAlignment = Alignment.Bottom) {
            items.forEachIndexed { index, (label, count) ->
                val on = index == selected
                val color = if (on) p.accent else p.muted
                Column((tags?.getOrNull(index)?.let { Modifier.testTag(it) } ?: Modifier).clickable { onSelect(index) }.padding(horizontal = 8.dp).width(IntrinsicSize.Max)) {
                    Row(Modifier.padding(top = 12.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(label, color = color, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false)
                        if (count != null) { Spacer(Modifier.width(5.dp)); Text("$count", color = color.copy(alpha = if (on) .8f else .7f), fontSize = 13.sp, maxLines = 1) }
                    }
                    Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp)).background(if (on) p.accent else Color.Transparent))
                }
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
    }
}

data class Tile(val value: String, val label: String, val tone: Tone? = null)

@Composable
fun SummaryTiles(tiles: List<Tile>) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.forEach { tile ->
            val c = tile.tone?.let { toneColor(it) } ?: p.ink
            Column(Modifier.weight(1f).clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
                Text(tile.value, color = c, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Text(tile.label, color = p.muted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
fun QuickFilters(items: List<Pair<String, Int?>>, selected: Int, tags: List<String>? = null, onSelect: (Int) -> Unit = {}) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEachIndexed { index, (label, count) ->
            val on = index == selected
            Row((tags?.getOrNull(index)?.let { Modifier.testTag(it) } ?: Modifier).clip(CircleShape).clickable { onSelect(index) }.background(if (on) p.ink else p.surface).border(1.dp, if (on) p.ink else p.line, CircleShape).padding(horizontal = 14.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(label, color = if (on) p.canvas else p.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                if (count != null) { Spacer(Modifier.width(6.dp)); Text("$count", color = if (on) p.canvas.copy(alpha = .75f) else p.muted, fontSize = 13.sp) }
            }
        }
    }
}


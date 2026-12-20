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

data class NavItem(val label: String, val icon: ImageVector, val badge: Int? = null, val tag: String? = null)

@Composable
fun BottomNav(items: List<NavItem>, selected: Int, onSelect: (Int) -> Unit = {}) {
    NavigationBar(containerColor = p.surface, tonalElevation = 0.dp) {
        items.forEachIndexed { i, item ->
            NavigationBarItem(
                selected = i == selected, onClick = { onSelect(i) },
                modifier = item.tag?.let { Modifier.testTag(it) } ?: Modifier,
                icon = {
                    // 28 dp icon; the counter is a round red badge on the icon's top-right corner.
                    Box(Modifier.size(width = 40.dp, height = 32.dp)) {
                        Icon(item.icon, null, Modifier.size(28.dp).align(Alignment.Center))
                        if (item.badge != null) CountBadge(item.badge, Modifier.align(Alignment.TopEnd).offset(x = 8.dp, y = (-4).dp))
                    }
                },
                label = { Text(item.label, fontSize = 13.sp, fontWeight = FontWeight.Medium) },
                colors = NavigationBarItemDefaults.colors(selectedIconColor = p.accent, selectedTextColor = p.accent, indicatorColor = p.accentSoft, unselectedIconColor = p.muted, unselectedTextColor = p.muted),
            )
        }
    }
}

/** Unread or pending counter: a round red circle, wider only for two digits. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    val text = if (count > 99) "99+" else "$count"
    Box(
        modifier.height(20.dp).widthIn(min = 20.dp).clip(CircleShape).background(Color(0xFFD93025)).padding(horizontal = if (text.length > 1) 5.dp else 0.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, lineHeight = 11.sp) }
}

/** The main action of the screen always stays on the first screen, at the thumb. */
@Composable
fun ActionBar(primary: String, secondary: String? = null, primaryIcon: ImageVector? = null, onPrimary: () -> Unit = {}, onSecondary: () -> Unit = {}, primaryEnabled: Boolean = true, primaryTag: String? = null, secondaryEnabled: Boolean = true, secondaryTag: String? = null) {
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (secondary != null) OutlinedButton(onClick = onSecondary, (secondaryTag?.let { Modifier.testTag(it) } ?: Modifier).weight(1f).height(56.dp), enabled = secondaryEnabled, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) { Text(secondary, color = if (secondaryEnabled) p.ink else p.muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            Button(onClick = onPrimary, (primaryTag?.let { Modifier.testTag(it) } ?: Modifier).weight(if (secondary != null) 1.3f else 1f).height(56.dp), enabled = primaryEnabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent, disabledContainerColor = p.line, disabledContentColor = p.muted)) {
                if (primaryIcon != null) { Icon(primaryIcon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
                Text(primary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
fun SectionTabs(tabs: List<String>, selected: Int) {
    TabRow(selectedTabIndex = selected, containerColor = p.surface, contentColor = p.accent,
        indicator = { positions -> TabRowDefaults.SecondaryIndicator(Modifier.tabIndicatorOffset(positions[selected]), color = p.accent) },
        divider = { Box(Modifier.fillMaxWidth().height(1.dp).background(p.line)) }) {
        tabs.forEachIndexed { i, t -> Tab(selected = i == selected, onClick = {}, text = { Text(t, fontSize = 15.sp, fontWeight = if (i == selected) FontWeight.SemiBold else FontWeight.Normal, color = if (i == selected) p.accent else p.muted) }) }
    }
}

@Composable
fun InfoField(label: String, value: String, valueColor: Color? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, color = p.muted, fontSize = 13.sp)
        Spacer(Modifier.height(2.dp))
        Text(value, color = valueColor ?: p.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

@Composable
fun Panel(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
}

@Composable
fun SheetOverlay(title: String, content: @Composable () -> Unit) {
    Box(Modifier.fillMaxSize().background(p.scrim)) {
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)).background(p.surface).padding(bottom = 8.dp)) {
            Box(Modifier.fillMaxWidth().padding(top = 10.dp), contentAlignment = Alignment.Center) { Box(Modifier.width(40.dp).height(4.dp).clip(CircleShape).background(p.line)) }
            Text(title, Modifier.padding(start = 20.dp, top = 14.dp, bottom = 8.dp), color = p.ink, fontSize = 19.sp, fontWeight = FontWeight.Bold)
            content()
        }
    }
}

@Composable
fun StaffScreen(top: @Composable () -> Unit, bottom: @Composable () -> Unit = {}, body: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        top()
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) { body() }
        bottom()
    }
}

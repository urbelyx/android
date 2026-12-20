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


// ---------- brand and side menu (redesign approved 19.11.2026) ----------

/** Знак Urbelyx в плитке и надпись «urbelyx / ПРО»: вход и шапка бокового меню. */
@Composable
fun BrandHeader(modifier: Modifier = Modifier) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(p.accent), contentAlignment = Alignment.Center) {
            Icon(androidx.compose.ui.res.painterResource(ru.urbelyx.app.design.R.drawable.urbelyx_mark), contentDescription = "Urbelyx",
                tint = p.onAccent, modifier = Modifier.size(width = 27.dp, height = 31.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("urbelyx", color = p.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
            Text("ПРО", color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.5.sp, lineHeight = 13.sp)
        }
    }
}

/**
 * Боковое меню: знак, кто вошёл, пункты по правам роли (их выбирает экран по `GET /me`),
 * внизу «Профиль и настройки» и версия. Перенесено из старого приложения без смены вида.
 */
@Composable
fun AppDrawerSheet(
    name: String,
    roleLine: String?,
    items: List<NavItem>,
    selected: Int,
    onSelect: (Int) -> Unit,
    profile: NavItem,
    profileSelected: Boolean,
    onProfile: () -> Unit,
    version: String? = null,
) {
    androidx.compose.material3.ModalDrawerSheet(
        modifier = Modifier.width(300.dp).testTag("nav_drawer"),
        drawerShape = RoundedCornerShape(topEnd = 20.dp, bottomEnd = 20.dp),
        drawerContainerColor = p.surface,
    ) {
        Column(Modifier.fillMaxHeight().padding(horizontal = 12.dp, vertical = 16.dp)) {
            BrandHeader(Modifier.padding(horizontal = 12.dp, vertical = 4.dp))
            Row(Modifier.padding(start = 12.dp, end = 12.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                InitialsAvatar(name, 40.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(name, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
                    if (!roleLine.isNullOrBlank()) Text(roleLine, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 16.sp)
                }
            }
            Box(Modifier.padding(vertical = 12.dp).fillMaxWidth().height(1.dp).background(p.line))
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                items.forEachIndexed { index, item -> DrawerRow(item, !profileSelected && index == selected) { onSelect(index) } }
            }
            DrawerRow(profile, profileSelected, onProfile)
            if (version != null) Text(version, Modifier.padding(start = 12.dp, top = 4.dp), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun DrawerRow(item: NavItem, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().height(48.dp).clip(RoundedCornerShape(24.dp)).background(if (on) p.accentSoft else Color.Transparent)
            .then(item.tag?.let { Modifier.testTag(it) } ?: Modifier).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) { Icon(item.icon, null, Modifier.size(22.dp), tint = if (on) p.accent else p.muted) }
        Spacer(Modifier.width(12.dp))
        Text(item.label, Modifier.weight(1f), color = if (on) p.accent else p.ink, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.badge != null && item.badge > 0) CountBadge(item.badge)
    }
}

/** Экран проявляется за 160 мс при появлении. Одна копия содержимого: теги и состояние не дублируются. */
@Composable
fun FadeIn(content: @Composable () -> Unit) {
    val alpha = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { alpha.animateTo(1f, androidx.compose.animation.core.tween(160)) }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) { content() }
}

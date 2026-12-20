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
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Build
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

data class Req(
    val number: String, val topic: String, val address: String, val due: String, val status: String, val tone: Tone,
    val overdue: Boolean = false, val assignee: String? = null, val urgent: Boolean = false, val unsent: Boolean = false,
    /** Срок истекает сегодня: оранжевая полоса и срок, блок поднимается вверх списка. */
    val dueSoon: Boolean = false,
    /** Служба (участок ЖЭУ, Аварийная…) и вид работ одной строкой. */
    val service: String? = null,
    /** Что нужно уточнить человеку (нет дежурного, тема не распознана, дом не в списке участков). */
    val attention: String? = null,
)

private val ICON_SLOT = 22.dp

/**
 * Карточка заявки. Полоса слева — срочность (просрочено красным, срок сегодня оранжевым), иначе цвет статуса.
 * Сетка: одна левая линия текста; иконки адреса/срока/исполнителя — в колонке фиксированной ширины;
 * метка статуса — по центру первой строки названия; номер справа — по линии текста срока.
 */
@Composable
fun RequestCard(r: Req, modifier: Modifier = Modifier, assigneeTag: String? = null, action: (@Composable () -> Unit)? = null) {
    val stripe = when { r.overdue -> p.danger; r.dueSoon -> p.warning; else -> toneColor(r.tone) }
    val dueColor = when { r.overdue -> p.danger; r.dueSoon -> p.warning; else -> p.muted }
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp))) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(stripe))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Text(r.topic, Modifier.weight(1f), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(10.dp))
                Box(Modifier.height(22.dp), contentAlignment = Alignment.Center) { CardStatus(r.status, r.tone, r.overdue) }
            }
            if (r.urgent || r.unsent) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (r.urgent) CardTag(Icons.Filled.Bolt, "Возможная авария", p.danger)
                    if (r.unsent) CardTag(Icons.Outlined.CloudOff, "Не отправлено", p.warning)
                }
            }
            if (r.attention != null) {
                Spacer(Modifier.height(6.dp))
                CardTag(Icons.Outlined.Info, r.attention, p.warning)
            }
            if (r.service != null) {
                Spacer(Modifier.height(8.dp))
                CardLine(Icons.Outlined.Build, r.service, p.ink.copy(alpha = .85f), textModifier = Modifier.testTag("request_service"))
            }
            Spacer(Modifier.height(if (r.service != null) 4.dp else 8.dp))
            CardLine(Icons.Outlined.Place, r.address, p.ink.copy(alpha = .85f))
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(ICON_SLOT), contentAlignment = Alignment.CenterStart) {
                    Icon(if (r.overdue || r.dueSoon) Icons.Outlined.HourglassBottom else Icons.Outlined.Schedule, null, Modifier.size(16.dp), tint = dueColor)
                }
                // Срок важнее номера: длинный номер (IRKC-20261122-…) сокращается сам, а срок показывается целиком.
                Text(r.due, Modifier.alignByBaseline().testTag("request_due"), color = dueColor, fontSize = 14.sp, fontWeight = if (r.overdue || r.dueSoon) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.width(8.dp))
                Text(r.number, Modifier.weight(1f).alignByBaseline(), color = p.muted, fontSize = 12.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End)
            }
            if (r.assignee != null) {
                Spacer(Modifier.height(4.dp))
                val unassigned = r.assignee == "Не назначен"
                CardLine(if (unassigned) Icons.Outlined.PersonOff else Icons.Outlined.PersonOutline, r.assignee, if (unassigned) p.warning else p.muted,
                    bold = unassigned, textModifier = assigneeTag?.let { Modifier.testTag(it) } ?: Modifier)
            }
            if (action != null) { Spacer(Modifier.height(10.dp)); action() }
        }
    }
}

/** Метка статуса в карточке: цвет статуса; у просроченной — красная «просрочено». */
@Composable
private fun CardStatus(label: String, tone: Tone, overdue: Boolean) {
    val c = if (overdue) p.danger else toneColor(tone)
    Text(if (overdue) "просрочено" else label.replaceFirstChar { it.lowercase() }, Modifier.clip(RoundedCornerShape(7.dp)).background(c.copy(alpha = .12f)).padding(horizontal = 8.dp, vertical = 2.dp),
        color = c, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, lineHeight = 16.sp)
}

@Composable
private fun CardLine(icon: ImageVector, text: String, color: Color, bold: Boolean = false, textModifier: Modifier = Modifier) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(ICON_SLOT), contentAlignment = Alignment.CenterStart) { Icon(icon, null, Modifier.size(16.dp), tint = color.copy(alpha = .8f)) }
        Text(text, textModifier, color = color, fontSize = 14.sp, fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 19.sp)
    }
}

@Composable
private fun CardTag(icon: ImageVector, text: String, color: Color) {
    Row(Modifier.clip(RoundedCornerShape(7.dp)).background(color.copy(alpha = .1f)).padding(horizontal = 7.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, Modifier.size(13.dp), tint = color)
        Spacer(Modifier.width(4.dp))
        Text(text, color = color, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp)
    }
}


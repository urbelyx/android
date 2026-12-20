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
fun StatusPill(label: String, tone: Tone, modifier: Modifier = Modifier) {
    val c = toneColor(tone)
    Text(label, modifier.clip(CircleShape).background(c.copy(alpha = .13f)).padding(horizontal = 10.dp, vertical = 5.dp),
        color = c, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
}

/** Round avatar with the person's initials (surname and first name), as in the assign sheet. */
@Composable
fun InitialsAvatar(name: String, size: androidx.compose.ui.unit.Dp = 40.dp, tone: Tone = Tone.ACTIVE) {
    val c = toneColor(tone)
    val initials = name.split(' ').filter { it.isNotBlank() }.take(2).joinToString("") { it.take(1).uppercase() }.ifBlank { "?" }
    Box(Modifier.size(size).clip(CircleShape).background(c.copy(alpha = .15f)), contentAlignment = Alignment.Center) {
        Text(initials, color = c, fontSize = (size.value * .38f).sp, fontWeight = FontWeight.Bold)
    }
}

/** Small heading above a group of cards. */
@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier, trailing: @Composable () -> Unit = {}) {
    Row(modifier.fillMaxWidth().padding(top = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
        trailing()
    }
}

/** Empty list or "nothing yet" card: one look for every screen. */
@Composable
fun EmptyState(title: String, text: String? = null, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp)).padding(horizontal = 18.dp, vertical = 20.dp)) {
        Text(title, color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        if (text != null) { Spacer(Modifier.height(4.dp)); Text(text, color = p.muted, fontSize = 14.sp, lineHeight = 20.sp) }
    }
}

/** Text field in the shared look: 12 dp corners, palette colours. */
@Composable
fun StaffTextField(
    value: String, onValueChange: (String) -> Unit, label: String, modifier: Modifier = Modifier, singleLine: Boolean = true, minLines: Int = 1,
    enabled: Boolean = true, placeholder: String? = null,
    visualTransformation: androidx.compose.ui.text.input.VisualTransformation = androidx.compose.ui.text.input.VisualTransformation.None,
    keyboardOptions: androidx.compose.foundation.text.KeyboardOptions = androidx.compose.foundation.text.KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
) {
    androidx.compose.material3.OutlinedTextField(
        value, onValueChange, modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } }, singleLine = singleLine, minLines = minLines,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, keyboardActions = keyboardActions, shape = RoundedCornerShape(12.dp),
        colors = staffFieldColors(),
    )
}

/** Palette colours for any OutlinedTextField (for fields that need readOnly, maxLines and so on). */
@Composable
fun staffFieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = p.accent, unfocusedBorderColor = p.line, focusedLabelColor = p.accent, unfocusedLabelColor = p.muted,
    focusedTextColor = p.ink, unfocusedTextColor = p.ink, cursorColor = p.accent,
    focusedContainerColor = p.surface, unfocusedContainerColor = p.surface, disabledContainerColor = p.canvas,
)

/** Shape of every text field. */
val StaffFieldShape = RoundedCornerShape(12.dp)

/** Primary screen button: accent fill, 56 dp, 14 dp corners. */
@Composable
fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, content: (@Composable () -> Unit)? = null) {
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().height(56.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
        colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent, disabledContainerColor = p.line, disabledContentColor = p.muted)) {
        if (content != null) content() else {
            if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** Secondary button: outline in the line colour, ink text, same height and corners as [PrimaryButton]. */
@Composable
fun SecondaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, icon: ImageVector? = null, height: androidx.compose.ui.unit.Dp = 56.dp) {
    OutlinedButton(onClick = onClick, modifier = modifier.fillMaxWidth().height(height), enabled = enabled, shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, p.line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = p.surface, contentColor = p.ink, disabledContentColor = p.muted)) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Network state is always visible: online, offline, or changes waiting to be sent. */
/**
 * Значок связи в шапке. Всё хорошо — только маленькая галочка; заметным становится, когда что-то не так:
 * «отправка», «нет сети · N» (уйдёт само), «не отправлено» (нужно внимание). По нажатию — шторка с очередью.
 */
@Composable
fun NetworkChip(offline: Boolean, pending: Int, failed: Int = 0, onClick: (() -> Unit)? = null) {
    data class Look(val icon: ImageVector, val text: String?, val bg: Color, val fg: Color)
    val look = when {
        failed > 0 -> Look(Icons.Outlined.ErrorOutline, "не отправлено", Color(0xFFFCEBEB), Color(0xFF791F1F))
        offline -> Look(Icons.Outlined.CloudOff, if (pending > 0) "нет сети · $pending" else "нет сети", Color(0xFFFAEEDA), Color(0xFF633806))
        pending > 0 -> Look(Icons.Outlined.Sync, "отправка · $pending", p.onBar, p.bar)
        else -> Look(Icons.Filled.CheckCircle, null, p.onBar.copy(alpha = .18f), p.onBar)
    }
    val tag = Modifier.testTag("network_chip")
    val base = (if (onClick != null) Modifier.clip(CircleShape).clickable(onClick = onClick) else Modifier.clip(CircleShape)).then(tag)
    Row(base.background(look.bg).heightIn(min = 30.dp).padding(horizontal = if (look.text == null) 7.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(look.icon, look.text ?: "В сети, всё отправлено", Modifier.size(16.dp), tint = look.fg)
        if (look.text != null) { Spacer(Modifier.width(5.dp)); Text(look.text, color = look.fg, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
}


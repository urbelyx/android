@file:OptIn(ExperimentalMaterial3Api::class)

package ru.urbelyx.staff.design.ui

import androidx.compose.foundation.Image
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.layout.onPlaced
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.material.icons.outlined.Build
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.model.Destination

/*
 * Вид Urbelyx Про, утверждённый владельцем 19.11.2026 (android/docs/staff-app-design-19-11.md, ui-direction.md):
 * шапка с меткой сети, боковое меню по ролям (FeatureRegistry), вкладки-фильтры, общая карточка заявки,
 * шторка синхронизации. Светлая и тёмная тема.
 */

data class StaffPalette(
    val canvas: Color, val surface: Color, val ink: Color, val muted: Color, val line: Color,
    val accent: Color, val onAccent: Color, val accentSoft: Color,
    val danger: Color, val warning: Color, val review: Color, val success: Color, val scrim: Color,
    /** Top bar: the brand teal in light, a deep teal in dark (a bright bar would glare at night). */
    val bar: Color = accent, val onBar: Color = onAccent,
)

val LightPalette = StaffPalette(
    canvas = Color(0xFFF3F6F5), surface = Color.White, ink = Color(0xFF142C3C), muted = Color(0xFF647580), line = Color(0xFFDCE5E3),
    accent = Color(0xFF167D78), onAccent = Color.White, accentSoft = Color(0xFFE2F1EF),
    danger = Color(0xFFB0372C), warning = Color(0xFF986018), review = Color(0xFF6A59A3), success = Color(0xFF3D7049), scrim = Color(0x66142C3C),
)

val DarkPalette = StaffPalette(
    canvas = Color(0xFF0E181D), surface = Color(0xFF16242B), ink = Color(0xFFE5EEF0), muted = Color(0xFF93A5AD), line = Color(0xFF26363E),
    accent = Color(0xFF4DB6AD), onAccent = Color(0xFF062321), accentSoft = Color(0xFF173A39),
    danger = Color(0xFFF08A7E), warning = Color(0xFFE2B062), review = Color(0xFFB4A7EA), success = Color(0xFF8BC79A), scrim = Color(0x99000000),
    bar = Color(0xFF123A39), onBar = Color(0xFFE5EEF0),
)

val LocalStaffPalette = staticCompositionLocalOf { LightPalette }
val staffPalette: StaffPalette @Composable get() = LocalStaffPalette.current
private val p: StaffPalette @Composable get() = staffPalette

@Composable
fun StaffUiTheme(dark: Boolean = false, content: @Composable () -> Unit) {
    val palette = if (dark) DarkPalette else LightPalette
    val scheme = if (dark) darkColorScheme(primary = palette.accent, onPrimary = palette.onAccent, background = palette.canvas, surface = palette.surface, onSurface = palette.ink)
    else lightColorScheme(primary = palette.accent, onPrimary = palette.onAccent, background = palette.canvas, surface = palette.surface, onSurface = palette.ink)
    CompositionLocalProvider(LocalStaffPalette provides palette) {
        MaterialTheme(colorScheme = scheme) { Box(Modifier.fillMaxSize().background(palette.canvas)) { content() } }
    }
}

// ---------- shared building blocks ----------

enum class Tone { NEW, ACTIVE, OVERDUE, REVIEW, RETURNED, DONE }

@Composable
private fun toneColor(tone: Tone) = when (tone) {
    Tone.NEW -> Color(0xFF2F6FB0).let { if (p == DarkPalette) Color(0xFF8DB9EA) else it }
    Tone.ACTIVE -> p.accent
    Tone.OVERDUE -> p.danger
    Tone.REVIEW -> p.review
    Tone.RETURNED -> p.warning
    Tone.DONE -> p.success
}

@Composable
fun StatusPill(label: String, tone: Tone, modifier: Modifier = Modifier) {
    val c = toneColor(tone)
    Text(label, modifier.clip(CircleShape).background(c.copy(alpha = .13f)).padding(horizontal = 10.dp, vertical = 5.dp),
        color = c, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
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
    /** Закрытое поле, которое человек перечитывает (отправленное без ответа): текст обычного цвета, а не бледный. */
    readableWhenDisabled: Boolean = false,
) {
    androidx.compose.material3.OutlinedTextField(
        value, onValueChange, modifier.fillMaxWidth(), enabled = enabled, label = { Text(label) },
        placeholder = placeholder?.let { { Text(it) } }, singleLine = singleLine, minLines = minLines,
        visualTransformation = visualTransformation, keyboardOptions = keyboardOptions, shape = RoundedCornerShape(12.dp),
        colors = if (readableWhenDisabled) staffFieldColors().copy(disabledTextColor = p.ink, disabledLabelColor = p.muted) else staffFieldColors(),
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
    Button(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = 56.dp), enabled = enabled, shape = RoundedCornerShape(14.dp),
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
    OutlinedButton(onClick = onClick, modifier = modifier.fillMaxWidth().heightIn(min = height), enabled = enabled, shape = RoundedCornerShape(14.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, p.line),
        colors = ButtonDefaults.outlinedButtonColors(containerColor = p.surface, contentColor = p.ink, disabledContentColor = p.muted)) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/** Состояние связи словами; null — всё хорошо. */
fun networkText(offline: Boolean, pending: Int, failed: Int = 0, stale: Boolean = false): String? = when {
    failed > 0 -> "не отправлено"
    offline -> if (pending > 0) "нет сети · $pending" else "нет сети"
    stale -> if (pending > 0) "данные старые · $pending" else "данные старые"
    pending > 0 -> "отправка · $pending"
    else -> null
}

/** Network state is always visible: online, offline, or changes waiting to be sent. */
/**
 * Значок связи в шапке. Всё хорошо — только маленькая галочка; заметным становится, когда что-то не так:
 * «отправка», «нет сети · N» (уйдёт само), «данные старые» (сервер не отвечает, [stale]), «не отправлено» (нужно внимание). По нажатию — шторка с очередью.
 * [compact] — без подписи, цвет и значок те же: слова рядом показывает сама шапка.
 */
@Composable
fun NetworkChip(offline: Boolean, pending: Int, failed: Int = 0, stale: Boolean = false, compact: Boolean = false, onClick: (() -> Unit)? = null) {
    data class Look(val icon: ImageVector, val bg: Color, val fg: Color)
    val text = networkText(offline, pending, failed, stale)
    val look = when {
        failed > 0 -> Look(Icons.Outlined.ErrorOutline, Color(0xFFFCEBEB), Color(0xFF791F1F))
        offline || stale -> Look(Icons.Outlined.CloudOff, Color(0xFFFAEEDA), Color(0xFF633806))
        pending > 0 -> Look(Icons.Outlined.Sync, p.onBar, p.bar)
        else -> Look(Icons.Filled.CheckCircle, p.onBar.copy(alpha = .18f), p.onBar)
    }
    val shown = text?.takeIf { !compact }
    val tag = Modifier.testTag("network_chip")
    val base = (if (onClick != null) Modifier.clip(CircleShape).clickable(onClick = onClick) else Modifier.clip(CircleShape)).then(tag)
    Row(base.background(look.bg).heightIn(min = 30.dp).padding(horizontal = if (shown == null) 7.dp else 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Icon(look.icon, text ?: "В сети, всё отправлено", Modifier.size(16.dp), tint = look.fg)
        if (shown != null) { Spacer(Modifier.width(5.dp)); Text(shown, color = look.fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
    }
}

/**
 * Цвет значков строки состояния (часы, сеть, заряд), пока экран показан; потом возвращается прежний.
 * Под бирюзовой шапкой — светлые. Экран поверх шапки (ПИН) задаёт свои по теме: последний показанный главнее.
 * Под закрывающим экраном (блокировка приложения) значки не трогаем — [LocalStatusBarIconsEnabled] = false:
 * после смены темы экран пересоздаётся, шапка под блокировкой рисовалась позже неё и ставила светлые значки на светлый фон.
 */
/** false — экран сейчас закрыт другим (блокировкой) и цвет значков строки состояния не задаёт. */
val LocalStatusBarIconsEnabled = androidx.compose.runtime.compositionLocalOf { true }

@Composable
fun StatusBarIcons(lightIcons: Boolean) {
    val view = androidx.compose.ui.platform.LocalView.current
    val enabled = LocalStatusBarIconsEnabled.current
    androidx.compose.runtime.DisposableEffect(view, lightIcons, enabled) {
        if (!enabled) return@DisposableEffect onDispose { }
        var context = view.context
        while (context is android.content.ContextWrapper && context !is android.app.Activity) context = context.baseContext
        val window = (context as? android.app.Activity)?.window
        if (window == null || view.isInEditMode) return@DisposableEffect onDispose { }
        val restore: () -> Unit = if (android.os.Build.VERSION.SDK_INT >= 30) {
            val controller = window.insetsController
            val light = android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS
            val before = (controller?.systemBarsAppearance ?: 0) and light
            controller?.setSystemBarsAppearance(if (lightIcons) 0 else light, light)
            ({ controller?.setSystemBarsAppearance(before, light) })
        } else {
            @Suppress("DEPRECATION") val flag = android.view.View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
            @Suppress("DEPRECATION") val before = window.decorView.systemUiVisibility and flag
            @Suppress("DEPRECATION") run {
                val v = window.decorView.systemUiVisibility
                window.decorView.systemUiVisibility = if (lightIcons) v and flag.inv() else v or flag
            }
            ({ @Suppress("DEPRECATION") run { window.decorView.systemUiVisibility = (window.decorView.systemUiVisibility and flag.inv()) or before } })
        }
        onDispose { restore() }
    }
}

@Composable
fun TopBar(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null, backTag: String = "detail_back",
           onMenu: (() -> Unit)? = null, windowInsets: WindowInsets = WindowInsets.statusBars, trailing: @Composable () -> Unit = {}) {
    val onBar = p.onBar
    StatusBarIcons(lightIcons = true)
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
            // Крупный шрифт: номер заявки в конце заголовка не обрезаем, он переходит на вторую строку.
            Text(title, color = onBar, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = if (LocalDensity.current.fontScale > 1.5f) 2 else 1, overflow = TextOverflow.Ellipsis, lineHeight = 22.sp)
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
fun FilterTabs(items: List<Pair<String, Int?>>, selected: Int, tags: List<String>? = null, reserveCounts: Boolean = false, onSelect: (Int) -> Unit = {}) {
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        // На узком телефоне вкладки не помещаются: выбранная выезжает в видимую часть строки.
        // Первый показ — сразу, без анимации (и на снимках); дальше — плавно.
        val scroll = rememberScrollState()
        var viewport by remember { mutableStateOf(0) }
        val bounds = remember { androidx.compose.runtime.mutableStateMapOf<Int, IntRange>() }
        var shown by remember { mutableStateOf(false) }
        val target = bounds[selected]
        androidx.compose.runtime.LaunchedEffect(selected, target, viewport) {
            if (target == null || viewport == 0) return@LaunchedEffect
            val to = when {
                target.last > scroll.value + viewport -> target.last - viewport
                target.first < scroll.value -> target.first
                else -> scroll.value
            }
            if (to != scroll.value) { if (shown) scroll.animateScrollTo(to) else scroll.scrollTo(to) }
            shown = true
        }
        Row(Modifier.fillMaxWidth().onSizeChanged { viewport = it.width }.horizontalScroll(scroll).padding(horizontal = 8.dp), verticalAlignment = Alignment.Bottom) {
            items.forEachIndexed { index, (label, count) ->
                val on = index == selected
                val color = if (on) p.accent else p.muted
                Column((tags?.getOrNull(index)?.let { Modifier.testTag(it) } ?: Modifier)
                    .onPlaced { val x = it.positionInParent().x.toInt(); bounds[index] = x..(x + it.size.width) }
                    .clickable { onSelect(index) }.padding(horizontal = 8.dp).width(IntrinsicSize.Max)) {
                    Row(Modifier.padding(top = 14.dp, bottom = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        // Ширина подписи всегда по полужирному начертанию: при выборе вкладки соседние не сдвигаются.
                        Box(contentAlignment = Alignment.CenterStart) {
                            Text(label, Modifier.clearAndSetSemantics {}, color = Color.Transparent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
                            Text(label, color = color, fontSize = 14.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, softWrap = false)
                        }
                        if (reserveCounts) {
                            // Число приходит не сразу: место под него (до двух цифр) занято заранее, вкладки справа не уезжают.
                            Spacer(Modifier.width(5.dp))
                            Box(contentAlignment = Alignment.CenterStart) {
                                Text("88", Modifier.clearAndSetSemantics {}, color = Color.Transparent, fontSize = 13.sp, maxLines = 1)
                                if (count != null) Text("$count", color = color.copy(alpha = if (on) .8f else .7f), fontSize = 13.sp, maxLines = 1)
                            }
                        } else if (count != null) { Spacer(Modifier.width(5.dp)); Text("$count", color = color.copy(alpha = if (on) .8f else .7f), fontSize = 13.sp, maxLines = 1) }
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
    // Четыре плитки узкие: «Вне работы» с обычными полями обрезалось, а крупному шрифту («Свобод/ны») нужны две строки плиток.
    val many = tiles.size > 3
    val rows = if (many && LocalDensity.current.fontScale > 1.1f) tiles.chunked(2) else listOf(tiles)
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { tile ->
                    val c = tile.tone?.let { toneColor(it) } ?: p.ink
                    Column(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp))
                        .padding(horizontal = if (many && rows.size == 1) 8.dp else 12.dp, vertical = 10.dp)) {
                        Text(tile.value, color = c, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                        Text(tile.label, color = p.muted, fontSize = 12.sp, maxLines = if (many) 2 else 1, overflow = TextOverflow.Ellipsis)
                    }
                }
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

data class Req(
    val number: String, val topic: String, val address: String, val due: String, val status: String, val tone: Tone,
    val overdue: Boolean = false, val assignee: String? = null,
    /** Слово срочности: «Срочно», «Возможная авария», «Авария». null — обычная. */
    val urgent: String? = null, val unsent: Boolean = false,
    /** Срок истекает сегодня: оранжевая полоса и срок, блок поднимается вверх списка. */
    val dueSoon: Boolean = false,
    /** Чья это работа и насколько сложная — у заявки, которую ещё не приняли. */
    val work: String = "",
    /** Карточку не открыть, прочитать название больше негде: оно показывается целиком. */
    val wholeTopic: Boolean = false,
    /** «Ждёт материал до 30.12» — отложена. null — не ждёт. */
    val waiting: String? = null,
    /** Слова диспетчера у заявки, которую ещё не приняли. */
    val note: String = "",
)

private val ICON_SLOT = 22.dp

/**
 * Карточка заявки. Полоса слева — срочность (просрочено красным, срок сегодня оранжевым), иначе цвет статуса.
 * Сетка: одна левая линия текста; иконки адреса/срока/исполнителя — в колонке фиксированной ширины;
 * метка статуса — по центру первой строки названия; номер справа — по линии текста срока, при крупном шрифте — под ним.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun RequestCard(r: Req, modifier: Modifier = Modifier, assigneeTag: String? = null, action: (@Composable () -> Unit)? = null) {
    val stripe = when { r.overdue -> p.danger; r.dueSoon -> p.warning; else -> toneColor(r.tone) }
    val dueColor = when { r.overdue -> p.danger; r.dueSoon -> p.warning; else -> p.muted }
    val largeFont = LocalDensity.current.fontScale > 1.1f
    Row(modifier.fillMaxWidth().height(IntrinsicSize.Min).clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp))) {
        Box(Modifier.width(4.dp).fillMaxHeight().background(stripe))
        Column(Modifier.weight(1f).padding(start = 12.dp, end = 12.dp, top = 12.dp, bottom = 12.dp)) {
            // Крупный шрифт: рядом с меткой названию не хватает ширины, метка встаёт над ним.
            val statusAbove = r.wholeTopic && largeFont
            if (statusAbove) {
                CardStatus(r.status, r.tone, r.overdue)
                Spacer(Modifier.height(6.dp))
            }
            Row(verticalAlignment = Alignment.Top) {
                Text(r.topic, Modifier.weight(1f), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp,
                    maxLines = if (r.wholeTopic) Int.MAX_VALUE else 2, overflow = TextOverflow.Ellipsis)
                if (!statusAbove) {
                    Spacer(Modifier.width(10.dp))
                    // Высота — как у первой строки названия: растёт со шрифтом, поэтому метка не обрезается.
                    Box(Modifier.height(with(LocalDensity.current) { 22.sp.toDp() }), contentAlignment = Alignment.Center) { CardStatus(r.status, r.tone, r.overdue) }
                }
            }
            if (r.note.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(r.note, Modifier.testTag("request_note"), color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
            }
            if (r.urgent != null || r.unsent || r.waiting != null) {
                Spacer(Modifier.height(6.dp))
                // Крупный шрифт: две метки рядом не помещаются, вторая переходит на новую строку.
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    r.urgent?.let { CardTag(Icons.Filled.Bolt, it, p.danger) }
                    if (r.unsent) CardTag(Icons.Outlined.CloudOff, "Не отправлено", p.warning)
                    r.waiting?.let { CardTag(Icons.Outlined.Schedule, it, p.muted) }
                }
            }
            Spacer(Modifier.height(8.dp))
            CardLine(Icons.Outlined.Place, r.address, p.ink.copy(alpha = .85f))
            Spacer(Modifier.height(4.dp))
            if (r.work.isNotBlank()) {
                CardLine(Icons.Outlined.Build, r.work, p.muted)
                Spacer(Modifier.height(4.dp))
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(ICON_SLOT), contentAlignment = Alignment.CenterStart) {
                    Icon(if (r.overdue || r.dueSoon) Icons.Outlined.HourglassBottom else Icons.Outlined.Schedule, null, Modifier.size(16.dp), tint = dueColor)
                }
                // Срок важнее номера: длинный номер (IRKC-20261122-…) сокращается сам, а срок показывается целиком.
                Text(r.due, Modifier.alignByBaseline().testTag("request_due"), color = dueColor, fontSize = 14.sp, fontWeight = if (r.overdue || r.dueSoon) FontWeight.SemiBold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (!largeFont) {
                    Spacer(Modifier.width(8.dp))
                    CardNumber(r.number, Modifier.weight(1f).alignByBaseline(), TextAlign.End)
                }
            }
            // Крупный шрифт: рядом со сроком номеру нет места, он идёт своей строкой по той же левой линии.
            if (largeFont) {
                Spacer(Modifier.height(4.dp))
                CardNumber(r.number, Modifier.padding(start = ICON_SLOT), TextAlign.Start)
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

@Composable
private fun CardNumber(number: String, modifier: Modifier, align: TextAlign) =
    Text(number, modifier, color = p.muted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = align)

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

data class NavItem(val label: String, val icon: ImageVector, val badge: Int? = null, val tag: String? = null)

/** Label and icon of each bottom-bar destination; which destinations appear is decided by FeatureRegistry. */
fun Destination.navItem(badge: Int? = null): NavItem = when (this) {
    Destination.MY_TASKS -> NavItem("Заявки", Icons.AutoMirrored.Filled.List, badge, "nav_work")
    Destination.QUEUE -> NavItem("Очередь", Icons.AutoMirrored.Filled.List, badge, "nav_work")
    Destination.REVIEW -> NavItem("На проверке", Icons.Filled.CheckCircle, badge, "nav_review")
    Destination.WORKERS -> NavItem("Исполнители", Icons.Filled.Person, badge, "nav_workers")
    Destination.MESSAGES -> NavItem("Сообщения", Icons.Filled.Email, badge, "nav_messages")
    Destination.MORE -> NavItem("Ещё", Icons.Filled.Menu, badge, "nav_more")
}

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

/** Счётчик: всегда ровный красный круг 20 dp без обводки (вид 19.11); длинное число пишется мельче, круг не вытягивается. */
@Composable
fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    val text = if (count > 99) "99+" else "$count"
    val size = when (text.length) { 1 -> 11.sp; 2 -> 10.sp; else -> 8.sp }
    Box(
        modifier.size(20.dp).clip(CircleShape).background(Color(0xFFD93025)),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White, fontSize = size, fontWeight = FontWeight.Bold, lineHeight = size, maxLines = 1, softWrap = false) }
}

/** The main action of the screen always stays on the first screen, at the thumb. */
@Composable
fun ActionBar(primary: String, secondary: String? = null, primaryIcon: ImageVector? = null, onPrimary: () -> Unit = {}, onSecondary: () -> Unit = {}, primaryEnabled: Boolean = true, primaryTag: String? = null, secondaryEnabled: Boolean = true, secondaryTag: String? = null) {
    Column(Modifier.fillMaxWidth().background(p.surface)) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
        val second: @Composable (Modifier) -> Unit = { place ->
            if (secondary != null) OutlinedButton(onClick = onSecondary, (secondaryTag?.let { Modifier.testTag(it) } ?: Modifier).then(place).heightIn(min = 56.dp), enabled = secondaryEnabled, shape = RoundedCornerShape(14.dp), border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) { Text(secondary, color = if (secondaryEnabled) p.ink else p.muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
        val first: @Composable (Modifier) -> Unit = { place ->
            Button(onClick = onPrimary, (primaryTag?.let { Modifier.testTag(it) } ?: Modifier).then(place).heightIn(min = 56.dp), enabled = primaryEnabled, shape = RoundedCornerShape(14.dp), colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent, disabledContainerColor = p.line, disabledContentColor = p.muted)) {
                if (primaryIcon != null) { Icon(primaryIcon, null, Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
                Text(primary, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            }
        }
        // Крупный шрифт: рядом двум кнопкам тесно, слова рвались бы («Отправи-ть»). Главная остаётся нижней, у большого пальца.
        if (secondary != null && LocalDensity.current.fontScale > 1.5f) Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            second(Modifier.fillMaxWidth()); first(Modifier.fillMaxWidth())
        } else Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            second(Modifier.weight(1f)); first(Modifier.weight(if (secondary != null) 1.3f else 1f))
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

/** Bottom bar of a signed-in employee: tabs come from the role modules available to this session. */
@Composable
fun RoleBottomBar(
    session: ru.urbelyx.staff.model.StaffSession,
    selected: Destination,
    onSelect: (Destination) -> Unit = {},
    badges: Map<Destination, Int> = emptyMap(),
    registry: ru.urbelyx.staff.model.FeatureRegistry = ru.urbelyx.staff.model.FeatureRegistry.Default,
) {
    val destinations = registry.bottomBar(session)
    BottomNav(destinations.map { it.navItem(badges[it]) }, destinations.indexOf(selected).coerceAtLeast(0)) { onSelect(destinations[it]) }
}

/** Button text of each card action slot. */
fun ru.urbelyx.staff.model.CardAction.label(): String = when (this) {
    ru.urbelyx.staff.model.CardAction.START_WORK -> "Начать работу"
    ru.urbelyx.staff.model.CardAction.PROGRESS_NOTE -> "Сообщить"
    ru.urbelyx.staff.model.CardAction.COMPLETE_WITH_REPORT -> "Завершить"
    ru.urbelyx.staff.model.CardAction.ASSIGN -> "Назначить"
    ru.urbelyx.staff.model.CardAction.ACCEPT_REPORT -> "Принять"
    ru.urbelyx.staff.model.CardAction.RETURN_REPORT -> "Вернуть"
}

// ---------- brand and side menu (redesign approved 19.11.2026) ----------

/** Логотип приложения: вход и шапка бокового меню. Свой у каждого набора (core:brand); у Urbelyx — знак в плитке и надпись «urbelyx / ПРО». */
@Composable
fun BrandHeader(modifier: Modifier = Modifier, logoHeight: androidx.compose.ui.unit.Dp = 46.dp) {
    val logo = Brand.logo(dark = p == DarkPalette)
    if (logo != null) {
        // FillHeight: ширину даёт рисунок, иначе он остался бы в своём размере внутри более высокой рамки.
        Image(painterResource(logo), contentDescription = Brand.NAME, modifier = modifier.height(logoHeight), contentScale = ContentScale.FillHeight)
        return
    }
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(p.accent), contentAlignment = Alignment.Center) {
            Icon(painterResource(ru.urbelyx.staff.design.R.drawable.urbelyx_mark), contentDescription = "Urbelyx",
                tint = p.onAccent, modifier = Modifier.size(width = 27.dp, height = 31.dp))
        }
        Spacer(Modifier.width(12.dp))
        Column {
            Text("urbelyx", color = p.ink, fontSize = 20.sp, fontWeight = FontWeight.SemiBold, lineHeight = 22.sp)
            Text("ПРО", color = p.accent, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 2.5.sp, lineHeight = 13.sp)
        }
    }
}

/** Подпись и значок пункта бокового меню; какие пункты есть — решает FeatureRegistry по правам с сервера. */
fun Destination.drawerItem(badge: Int? = null): NavItem = when (this) {
    Destination.MY_TASKS -> NavItem("Мои заявки", Icons.AutoMirrored.Filled.List, badge, "nav_work")
    Destination.QUEUE -> NavItem("Очередь", Icons.AutoMirrored.Filled.List, badge, "nav_work")
    Destination.REVIEW -> NavItem("На проверке", Icons.Filled.CheckCircle, badge, "nav_review")
    Destination.WORKERS -> NavItem("Исполнители", Icons.Filled.Person, badge, "nav_workers")
    Destination.MESSAGES -> NavItem("Сообщения", Icons.Filled.Email, badge, "nav_messages")
    Destination.MORE -> NavItem("Профиль и настройки", Icons.Filled.Settings, badge, "nav_more")
}

/** Пункт меню раздела, который описал сервер (`GET /me` → `modules[].title`): появляется и пропадает вместе с правом роли. */
data class DrawerSection(val id: String, val title: String, val icon: String)

/** Значок раздела по имени с сервера; неизвестное имя — обычный «список», чтобы новый раздел не ломал меню. */
fun sectionIcon(name: String): ImageVector = when (name) {
    "money" -> Icons.Outlined.AccountBalanceWallet
    "alert" -> Icons.Outlined.WarningAmber
    "signal" -> Icons.Outlined.NotificationsActive
    "chat" -> Icons.Outlined.Forum
    "megaphone" -> Icons.Outlined.Campaign
    "calendar" -> Icons.Outlined.CalendarMonth
    "archive" -> Icons.Outlined.Inventory2
    "download" -> Icons.Outlined.FileDownload
    "reply" -> Icons.AutoMirrored.Outlined.Reply
    "lock" -> Icons.Outlined.Lock
    "people" -> Icons.Outlined.Groups
    else -> Icons.AutoMirrored.Filled.List
}

/**
 * Боковое меню вместо нижней панели: знак, кто вошёл, пункты роли, внизу «Профиль и настройки» и версия.
 * Пункт «Неотправленное» появляется, только когда есть что отправлять.
 */
@Composable
fun RoleDrawerSheet(
    session: ru.urbelyx.staff.model.StaffSession,
    selected: Destination,
    name: String,
    roleLine: String?,
    onSelect: (Destination) -> Unit,
    badges: Map<Destination, Int> = emptyMap(),
    pending: Int = 0,
    onPending: () -> Unit = {},
    version: String? = null,
    registry: ru.urbelyx.staff.model.FeatureRegistry = ru.urbelyx.staff.model.FeatureRegistry.Default,
    sections: List<DrawerSection> = emptyList(),
    selectedSection: String? = null,
    onSection: (String) -> Unit = {},
) {
    val destinations = registry.bottomBar(session)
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
            // Список пунктов листается, если разделов много: «Профиль и настройки» и версия остаются внизу.
            Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                destinations.filter { it != Destination.MORE }.forEach { destination ->
                    DrawerRow(destination.drawerItem(badges[destination]), selectedSection == null && destination == selected) { onSelect(destination) }
                }
                sections.forEach { section ->
                    DrawerRow(NavItem(section.title, sectionIcon(section.icon), null, "nav_section_${section.id}"), section.id == selectedSection) { onSection(section.id) }
                }
                if (pending > 0) DrawerRow(NavItem("Неотправленное", Icons.Outlined.Sync, pending, "nav_pending"), false, onPending)
            }
            if (Destination.MORE in destinations) DrawerRow(Destination.MORE.drawerItem(), selectedSection == null && selected == Destination.MORE) { onSelect(Destination.MORE) }
            if (version != null) Text(version, Modifier.padding(start = 12.dp, top = 4.dp), color = p.muted, fontSize = 12.sp, lineHeight = 16.sp)
        }
    }
}

@Composable
private fun DrawerRow(item: NavItem, on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(24.dp)).background(if (on) p.accentSoft else Color.Transparent)
            .then(item.tag?.let { Modifier.testTag(it) } ?: Modifier).clickable(onClick = onClick).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.width(24.dp), contentAlignment = Alignment.Center) { Icon(item.icon, null, Modifier.size(22.dp), tint = if (on) p.accent else p.muted) }
        Spacer(Modifier.width(12.dp))
        Text(item.label, Modifier.weight(1f), color = if (on) p.accent else p.ink, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (item.badge != null && item.badge > 0) CountBadge(item.badge)
    }
}

/** Строка шторки синхронизации: что ждёт отправки и в каком оно состоянии. [text] — отклонённые слова, [onRemove] — строку можно убрать;
 * [id] отличает строки с одинаковыми словами: вопрос «Точно убрать?» не переходит с убранной строки на следующую. */
data class SyncRow(val icon: ImageVector, val title: String, val problem: String?, val text: String = "", val id: String = "", val onRemove: (() -> Unit)? = null,
    /** Что с ним сделать кроме «Убрать»: «Отправить» давно набранное или «Исправить» отклонённое. */
    val action: Pair<String, () -> Unit>? = null,
    /** Сервер не отказывал: ждём подтверждения человека. */
    val held: Boolean = false)

/**
 * Шторка по нажатию на метку сети: нет сети / отправка / не отправлено / всё отправлено, список ожидающего
 * и кнопка «Отправить». Затемнение — на весь экран, шторка — снизу. [dataTime] — «14:05», на какое время заявки на экране.
 */
@Composable
fun SyncSheet(offline: Boolean, rows: List<SyncRow>, stale: Boolean = false, dataTime: String? = null, /** Сервер ответил отказом во входе, и вот почему. */ refusal: String? = null, onDismiss: () -> Unit, onSend: () -> Unit) {
    // При крупном шрифте слова не рвём: состояние встаёт под заголовок строки, кнопки — одна под другой.
    val large = LocalDensity.current.fontScale > 1.5f
    val problems = rows.count { it.problem != null }
    val (title, text) = when {
        problems > 0 && rows.all { it.problem == null || it.held } -> "Нужно проверить" to "Заявка долго ждала связи. Если она ещё нужна, отправьте её."
        rows.any { it.onRemove != null } -> "Не отправлено" to "Сервер не принял часть действий. Проверьте заявку, а лишнее уберите."
        problems > 0 -> "Не отправлено" to "Сервер не принял часть действий. Откройте заявку и проверьте."
        offline -> "Нет сети" to "Всё сохранено на телефоне и уйдёт само, когда появится связь."
        refusal != null -> "Вход не подтверждён" to refusal.trimEnd('.') + "." + if (rows.isNotEmpty()) " Действия сохранены на телефоне и уйдут сами после подтверждения." else ""
        stale -> "Данные старые" to "Сервер не отвечает, новых заявок может быть не видно. Обновим сами, когда он ответит." + if (rows.isNotEmpty()) " Действия сохранены на телефоне и уйдут сами." else ""
        rows.isNotEmpty() -> "Отправка" to "Отправляем сохранённое на телефоне."
        else -> "Всё отправлено" to "Связь есть, все действия дошли до сервера."
    }
    Box(Modifier.fillMaxSize().background(p.scrim).clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null, onClick = onDismiss).testTag("sync_sheet_scrim")) {
        Column(
            Modifier.align(Alignment.BottomCenter).padding(top = 48.dp).fillMaxWidth().clip(RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)).background(p.surface)
                .clickable(interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null) { }
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 16.dp).testTag("sync_sheet"),
        ) {
            Box(Modifier.fillMaxWidth().padding(bottom = 16.dp), contentAlignment = Alignment.Center) { Box(Modifier.width(32.dp).height(4.dp).clip(CircleShape).background(p.line)) }
            Text(title, color = p.ink, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 24.sp)
            Text(text + dataTime?.takeIf { offline || stale }?.let { " Заявки показаны на $it." }.orEmpty(), Modifier.padding(top = 4.dp), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            if (rows.isNotEmpty()) {
                Text("Ждут отправки · ${rows.size}".uppercase(), Modifier.padding(top = 16.dp, bottom = 4.dp), color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = .5.sp, lineHeight = 16.sp)
                // Строки прокручиваются, кнопки всегда на виду: при крупном шрифте всё сразу не помещается.
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()).testTag("sync_rows")) { rows.forEachIndexed { index, row ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.width(20.dp), contentAlignment = Alignment.Center) { Icon(row.icon, null, Modifier.size(18.dp), tint = p.muted) }
                        Spacer(Modifier.width(8.dp))
                        Column(Modifier.weight(1f).padding(vertical = 6.dp)) {
                            Text(row.title, color = p.ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, lineHeight = 20.sp)
                            if (large) SyncRowState(row, offline)
                            if (row.text.isNotBlank()) Text("«${row.text}»", color = p.ink, fontSize = 14.sp, lineHeight = 20.sp)
                            if (row.problem != null) Text(row.problem, color = p.danger, fontSize = 12.sp, lineHeight = 16.sp)
                            row.action?.let { (label, run) ->
                                TextButton(onClick = run, Modifier.heightIn(min = 48.dp).testTag("sync_action_$index"), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                    Text(label, color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                            row.onRemove?.let { remove ->
                                // Второе нажатие вместо окна поверх шторки: набранные слова не должны пропасть от случайного касания.
                                var sure by remember(row.id) { mutableStateOf(false) }
                                TextButton(onClick = { if (sure) remove() else sure = true }, Modifier.heightIn(min = 48.dp).testTag("sync_remove_$index"), contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                                    Text(if (sure) "Точно убрать?" else "Убрать", color = if (sure) p.danger else p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                                }
                            }
                        }
                        if (!large) { Spacer(Modifier.width(8.dp)); SyncRowState(row, offline) }
                    }
                    if (index < rows.lastIndex) Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                } }
            }
            val close: @Composable (Modifier) -> Unit = { place ->
                OutlinedButton(onClick = onDismiss, place.heightIn(min = 48.dp).testTag("sync_close"), shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, p.line)) {
                    Text("Закрыть", color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            // Заявка, которая ждёт решения человека, уходит только своей кнопкой в строке: общая её не отправит.
            val send: @Composable (Modifier) -> Unit = { place ->
                Button(onClick = onSend, place.heightIn(min = 48.dp).testTag("sync_send"), enabled = rows.any { !it.held }, shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = p.accent, contentColor = p.onAccent, disabledContainerColor = p.line, disabledContentColor = p.muted)) {
                    Icon(Icons.Filled.Refresh, null, Modifier.size(18.dp)); Spacer(Modifier.width(6.dp))
                    Text("Отправить", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (large) Column(Modifier.fillMaxWidth().padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { send(Modifier.fillMaxWidth()); close(Modifier.fillMaxWidth()) }
            else Row(Modifier.fillMaxWidth().padding(top = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) { close(Modifier.weight(1f)); send(Modifier.weight(1f)) }
        }
    }
}

@Composable
private fun SyncRowState(row: SyncRow, offline: Boolean) {
    Text(when { row.held -> "ждёт вас"; row.problem != null -> "не отправлено"; offline -> "ждёт сеть"; else -> "отправляется" },
        color = if (row.problem != null) p.danger else p.warning, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, lineHeight = 16.sp)
}

/** Экран проявляется за 160 мс при появлении. Одна копия содержимого: теги и состояние не дублируются. */
@Composable
fun FadeIn(content: @Composable () -> Unit) {
    val alpha = remember { androidx.compose.animation.core.Animatable(0f) }
    androidx.compose.runtime.LaunchedEffect(Unit) { alpha.animateTo(1f, androidx.compose.animation.core.tween(160)) }
    Box(Modifier.fillMaxSize().graphicsLayer { this.alpha = alpha.value }) { content() }
}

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
internal fun toneColor(tone: Tone) = when (tone) {
    Tone.NEW -> Color(0xFF2F6FB0).let { if (p == DarkPalette) Color(0xFF8DB9EA) else it }
    Tone.ACTIVE -> p.accent
    Tone.OVERDUE -> p.danger
    Tone.REVIEW -> p.review
    Tone.RETURNED -> p.warning
    Tone.DONE -> p.success
}


package ru.urbelyx.staff.design

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.staffPalette

object StaffColors {
    val Ink = Color(0xFF142C3C)
    val Teal = Color(0xFF167D78)
    val Canvas = Color(0xFFF3F6F5)
    val Muted = Color(0xFF647580)
    val Line = Color(0xFFDCE5E3)
    val Danger = Color(0xFF9A352C)
    val Warning = Color(0xFF986018)
    val Success = Color(0xFF315E3B)
}

object StaffSpacing {
    val page = 20.dp
    val section = 20.dp
    val rowGap = 10.dp
    val controlHeight = 48.dp
}

// Legacy entry points kept for existing screens; they render the approved NextDesign look
// (android/docs/ui-direction.md) from the shared palette, so every screen follows one style.

@Composable
fun StaffSectionHeader(title: String, detail: String? = null, trailing: (@Composable () -> Unit)? = null) {
    val p = staffPalette
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = p.ink, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (detail != null) {
                Spacer(Modifier.height(2.dp))
                Text(detail, color = p.muted, fontSize = 13.sp)
            }
        }
        trailing?.invoke()
    }
}

@Composable
internal fun StatusTone.color(): Color {
    val p = staffPalette
    return when (this) {
        StatusTone.INFO -> if (p.canvas.luminance() < .5f) Color(0xFF8DB9EA) else Color(0xFF2F6FB0)
        StatusTone.ACTIVE -> p.accent
        StatusTone.WARNING -> p.warning
        StatusTone.REVIEW -> p.review
        StatusTone.SUCCESS -> p.success
        StatusTone.DANGER -> p.danger
        StatusTone.NEUTRAL -> p.muted
    }
}

/** Status badge: same shape and size as [ru.urbelyx.staff.design.ui.StatusPill]. */
@Composable
fun StaffStatusTag(label: String, tone: StatusTone = StatusTone.NEUTRAL) {
    val c = tone.color()
    Surface(color = c.copy(alpha = .13f), shape = CircleShape) {
        Text(label, Modifier.padding(horizontal = 10.dp, vertical = 5.dp), color = c, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
    }
}

enum class StatusTone { INFO, ACTIVE, WARNING, REVIEW, SUCCESS, DANGER, NEUTRAL }

/** Label above value, as [ru.urbelyx.staff.design.ui.InfoField]. */
@Composable
fun StaffInfoBlock(label: String, value: String) {
    val p = staffPalette
    Column(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
        Text(label, color = p.muted, fontSize = 13.sp)
        Spacer(Modifier.height(2.dp))
        Text(value, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

/** Inline notice: soft tinted background, text in the tone colour; neutral notices use the accent tint. */
@Composable
fun StaffMessage(text: String, tone: StatusTone = StatusTone.INFO) {
    val p = staffPalette
    val foreground = when (tone) {
        StatusTone.DANGER, StatusTone.SUCCESS, StatusTone.WARNING -> tone.color()
        else -> p.ink
    }
    val background = when (tone) {
        StatusTone.DANGER, StatusTone.SUCCESS, StatusTone.WARNING -> foreground.copy(alpha = .11f)
        else -> p.accentSoft
    }
    Surface(color = background, shape = RoundedCornerShape(14.dp)) {
        Text(text, Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), color = foreground, fontSize = 14.sp, lineHeight = 20.sp)
    }
}

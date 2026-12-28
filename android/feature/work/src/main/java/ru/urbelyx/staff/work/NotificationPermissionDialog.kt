package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.design.R

/**
 * Пояснение перед системным запросом разрешения на уведомления (Android 13+): зачем они и что не видно на заблокированном экране.
 * «Разрешить» открывает системный запрос, «Не сейчас» — больше не спрашиваем (включить можно в «Готовности приложения»).
 */
@Composable
fun NotificationPermissionDialog(onAllow: () -> Unit, onLater: () -> Unit) {
    Dialog(onDismissRequest = onLater) { NotificationPermissionCard(onAllow, onLater) }
}

@Composable
internal fun NotificationPermissionCard(onAllow: () -> Unit, onLater: () -> Unit) {
    val p = ru.urbelyx.staff.design.ui.staffPalette
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(24.dp))
            .padding(24.dp).testTag("notification_permission"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(p.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Default.Notifications, contentDescription = null, tint = p.accent)
        }
        Text(stringResource(R.string.staff_notifications_ask_title), color = p.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.staff_notifications_ask_text, Brand.IN_TEXT), color = p.muted, fontSize = 15.sp, lineHeight = 22.sp)
        ru.urbelyx.staff.design.ui.PrimaryButton(stringResource(R.string.staff_notifications_ask_allow), onClick = onAllow, modifier = Modifier.fillMaxWidth().testTag("notification_permission_allow"))
        ru.urbelyx.staff.design.ui.SecondaryButton(stringResource(R.string.staff_notifications_ask_later), onClick = onLater, modifier = Modifier.fillMaxWidth().testTag("notification_permission_later"), height = 48.dp)
    }
}

/** Строка «Мгновенные уведомления» на экране готовности: текст по состоянию core:push. */
internal fun pushReadiness(status: ru.urbelyx.staff.push.StaffPushStatus): Pair<Boolean, Int> = when (status) {
    ru.urbelyx.staff.push.StaffPushStatus.ACTIVE -> true to R.string.staff_push_ready_active
    ru.urbelyx.staff.push.StaffPushStatus.SERVER_OFF -> false to R.string.staff_push_ready_server_off
    ru.urbelyx.staff.push.StaffPushStatus.UNAVAILABLE -> false to R.string.staff_push_ready_unavailable
    ru.urbelyx.staff.push.StaffPushStatus.NOT_REGISTERED -> false to R.string.staff_push_ready_waiting
    ru.urbelyx.staff.push.StaffPushStatus.NOT_IN_BUILD -> false to R.string.staff_push_ready_not_in_build
}

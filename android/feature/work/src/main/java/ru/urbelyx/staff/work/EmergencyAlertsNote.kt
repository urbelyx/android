package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.push.EmergencyAlerts

/** Почему человек не услышит аварию; null — услышит. */
internal fun emergencyAlertsText(state: EmergencyAlerts): Int? = when (state) {
    EmergencyAlerts.HEARD -> null
    EmergencyAlerts.ALL_OFF -> R.string.staff_alerts_all_off
    EmergencyAlerts.CHANNEL_OFF -> R.string.staff_alerts_channel_off
    EmergencyAlerts.SILENT -> R.string.staff_alerts_silent
    EmergencyAlerts.DO_NOT_DISTURB -> R.string.staff_alerts_dnd
    EmergencyAlerts.VOLUME_OFF -> R.string.staff_alerts_volume
}

/** Громкость меняют в настройках звука телефона, остальное — в настройках уведомлений приложения. */
internal fun emergencyAlertsSetting(state: EmergencyAlerts): String = if (state == EmergencyAlerts.VOLUME_OFF) "sound" else "notifications"

/** Над списком заявок: настройки телефона не дадут узнать об аварии. */
@Composable
internal fun EmergencyAlertsNote(state: EmergencyAlerts, onOpenSettings: () -> Unit) {
    val text = emergencyAlertsText(state) ?: return
    Column(Modifier.fillMaxWidth().testTag("emergency_alerts_note")) {
        StaffMessage(stringResource(text), StatusTone.WARNING)
        TextButton(onClick = onOpenSettings, modifier = Modifier.heightIn(min = 48.dp).testTag("emergency_alerts_settings")) {
            Text(stringResource(R.string.staff_alerts_open_settings), color = ru.urbelyx.staff.design.ui.staffPalette.accent, fontWeight = FontWeight.SemiBold)
        }
    }
}

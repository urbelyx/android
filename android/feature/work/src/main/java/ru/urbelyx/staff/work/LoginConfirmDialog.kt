package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Lock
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
import androidx.compose.ui.window.DialogProperties
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.network.PanelLoginRequest

/**
 * «Вход в панель. Это вы?» — на доверенном телефоне, когда человек входит в веб-панель (второй шаг входа ядра).
 * Ответ — нажать то же число, что видно в панели; «Нет, это не я» — отказ. Закрыть без ответа нельзя случайно:
 * мимо окна не закрывается, вход сам истечёт через 2 минуты.
 */
@Composable
fun LoginConfirmDialog(request: PanelLoginRequest, busy: Boolean, onPick: (String) -> Unit, onDeny: () -> Unit) {
    Dialog(onDismissRequest = {}, properties = DialogProperties(dismissOnClickOutside = false)) {
        // Окно появляется само: палец мог уже идти к кнопке под ним.
        Box(Modifier.settledTaps(request, null, appeared = true)) { LoginConfirmCard(request, busy, onPick, onDeny) }
    }
}

@Composable
internal fun LoginConfirmCard(request: PanelLoginRequest, busy: Boolean, onPick: (String) -> Unit, onDeny: () -> Unit) {
    val p = ru.urbelyx.staff.design.ui.staffPalette
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(24.dp))
            .padding(24.dp).testTag("login_confirm"),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Box(Modifier.size(48.dp).clip(RoundedCornerShape(16.dp)).background(p.accent.copy(alpha = 0.12f)), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.Lock, contentDescription = null, tint = p.accent)
        }
        Text(stringResource(R.string.staff_login_confirm_title), color = p.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Text(stringResource(R.string.staff_login_confirm_where, request.where), color = p.ink, fontSize = 15.sp, lineHeight = 22.sp)
        Text(stringResource(R.string.staff_login_confirm_pick), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            request.choices.forEach { choice ->
                ru.urbelyx.staff.design.ui.SecondaryButton(choice, onClick = { onPick(choice) }, enabled = !busy,
                    modifier = Modifier.weight(1f).testTag("login_confirm_$choice"))
            }
        }
        ru.urbelyx.staff.design.ui.SecondaryButton(stringResource(R.string.staff_login_confirm_deny), onClick = onDeny, enabled = !busy,
            modifier = Modifier.fillMaxWidth().testTag("login_confirm_deny"), height = 48.dp)
    }
}

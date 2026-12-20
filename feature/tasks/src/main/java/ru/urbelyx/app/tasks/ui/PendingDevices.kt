package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import ru.urbelyx.app.design.ui.Panel
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.DeviceInfo
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.tasks.Format
import ru.urbelyx.app.tasks.SignedIn

/**
 * Начальнику: новые телефоны сотрудников ждут подтверждения. Подтверждать лучше, когда сотрудник рядом
 * или на связи: так чужой телефон с подсмотренным паролем не получит доступ.
 */
@Composable
internal fun PendingDevices(session: SignedIn, devices: List<DeviceInfo>, onChanged: (List<DeviceInfo>) -> Unit) {
    val p = staffPalette
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    Panel {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Телефоны ждут подтверждения", color = p.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Подтвердите, только если сотрудник сам сказал, что входит с нового телефона.", color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            devices.forEach { d ->
                Text(d.personName, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                Text("${d.name} · ${Format.time(d.createdAt)}", color = p.muted, fontSize = 14.sp)
                PrimaryButton("Подтвердить телефон", enabled = busy == null, modifier = Modifier.testTag("approve_${d.id}"), onClick = {
                    busy = d.id; error = null
                    scope.launch {
                        try { session.approveDevice(d.personId, d.id); onChanged(devices - d) } catch (e: ApiError) { error = e.message }
                        busy = null
                    }
                })
            }
            error?.let { Text(it, color = p.danger, fontSize = 15.sp) }
        }
    }
}

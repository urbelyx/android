package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.LoginRequest
import ru.urbelyx.app.network.Totp
import ru.urbelyx.app.tasks.AppController

/** Новый телефон ждёт подтверждения начальника. Сами спрашиваем ядро раз в 5 секунд — человеку ничего нажимать не надо. */
@Composable
fun DeviceWaitingScreen(controller: AppController, text: String?, who: String?) {
    LaunchedEffect(Unit) { while (true) { delay(5_000); if (!controller.busy) controller.checkDevice() } }
    EntryFrame("Телефон ждёт подтверждения",
        text ?: "Это новый телефон. Начальник должен подтвердить, что он ваш. Как только подтвердит, приложение откроется само.") {
        who?.let { Text("Подтвердить может: $it", color = staffPalette.ink, fontSize = 16.sp, lineHeight = 22.sp) }
        LinearProgressIndicator(Modifier.fillMaxWidth(), color = staffPalette.accent)
        controller.error?.let { ErrorText(it) }
        SecondaryButton("Выйти", onClick = controller::logout, enabled = !controller.busy, modifier = Modifier.testTag("device_wait_logout"))
    }
}

/**
 * «Вход в панель. Это вы?» Панель показывает число — человек нажимает то же число на телефоне.
 * Так случайное нажатие «Да» не впустит чужого. «Нет» — вход отклоняется.
 */
@Composable
fun LoginRequestDialog(controller: AppController, request: LoginRequest) {
    val p = staffPalette
    Dialog(onDismissRequest = controller::dismissLoginRequest, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.surface).padding(20.dp)
            .testTag("login_request"), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Вход в панель. Это вы?", color = p.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(request.where, color = p.muted, fontSize = 16.sp, lineHeight = 22.sp)
            Text("Нажмите число, которое видите на экране компьютера:", color = p.ink, fontSize = 17.sp, lineHeight = 23.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                request.choices.forEach { n ->
                    PrimaryButton(n, onClick = { controller.answerLoginRequest(true, n) }, modifier = Modifier.weight(1f).height(64.dp).testTag("login_request_$n")) {
                        Text(n, fontSize = 26.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
            SecondaryButton("Нет, это не я", onClick = { controller.answerLoginRequest(false, null) }, modifier = Modifier.testTag("login_request_deny"))
        }
    }
}

/** Код для входа в панель: 6 цифр из секрета доверенного телефона, меняется каждые 30 секунд. */
@Composable
fun PanelCodeDialog(secret: String, onDismiss: () -> Unit) {
    val p = staffPalette
    var now by remember { mutableLongStateOf(System.currentTimeMillis() / 1000) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis() / 1000; delay(1_000) } }
    val code = remember(now / Totp.PERIOD_SECONDS) { runCatching { Totp.code(secret, now) }.getOrNull() }
    val left = Totp.secondsLeft(now)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.surface).padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Text("Код для входа в панель", color = p.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(code?.chunked(3)?.joinToString(" ") ?: "—", Modifier.testTag("panel_code"), color = p.ink, fontSize = 40.sp,
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
            LinearProgressIndicator(progress = { left / Totp.PERIOD_SECONDS.toFloat() }, modifier = Modifier.fillMaxWidth(), color = p.accent)
            Text("Наберите этот код в панели. Новый код — через $left с.", color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
            PrimaryButton("Готово", onClick = onDismiss)
        }
    }
}

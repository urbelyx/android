package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.LoginCode
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.tasks.SignedIn
import java.time.OffsetDateTime

/** «Осталось 9:41»; после срока — «Код истёк». */
internal fun codeLeft(expiresAt: String, now: Long): Pair<String, Boolean> {
    val until = runCatching { OffsetDateTime.parse(expiresAt).toInstant().toEpochMilli() }.getOrNull() ?: return "Действует 10 минут" to false
    val left = until - now
    return if (left <= 0) "Код истёк — нажмите «Новый код»" to true
    else "Осталось %d:%02d · только для одного входа".format(left / 60_000, left / 1000 % 60) to false
}

/**
 * Мастер показывает работнику код входа: работник наводит камеру своего телефона на QR-код
 * или набирает 8 цифр. Код живёт только на этом экране (FLAG_SECURE у активности), 10 минут и один раз.
 */
@Composable
internal fun LoginCodeDialog(session: SignedIn, personId: String, name: String, onDismiss: () -> Unit) {
    val p = staffPalette
    val scope = rememberCoroutineScope()
    var code by remember { mutableStateOf<LoginCode?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    fun issue() { busy = true; error = null; scope.launch {
        try { code = session.issueLoginCode(personId) } catch (e: ApiError) { error = e.message }
        busy = false
    } }
    LaunchedEffect(Unit) { issue() }
    LaunchedEffect(code) { while (code != null) { now = System.currentTimeMillis(); delay(1000) } }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.surface).padding(20.dp)
            .testTag("login_code_dialog"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Код входа", color = p.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(name, color = p.muted, fontSize = 15.sp, maxLines = 1)
            val c = code
            if (c != null) {
                val qr = remember(c.qr) { qrBitmap(c.qr) }
                Box(Modifier.size(240.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(12.dp)) {
                    Image(qr, "QR-код входа", Modifier.fillMaxWidth())
                }
                Text(c.code.chunked(4).joinToString(" "), Modifier.testTag("login_code_digits"), color = p.ink, fontSize = 30.sp,
                    fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
                val (left, expired) = codeLeft(c.expiresAt, now)
                Text(left, color = if (expired) p.danger else p.muted, fontSize = 15.sp)
                Text("Работник открывает Urbelyx → «Войти по коду от мастера» → наводит камеру на этот QR-код.",
                    color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
            }
            error?.let { Text(it, color = p.danger, fontSize = 15.sp) }
            SecondaryButton("Новый код", onClick = ::issue, enabled = !busy, modifier = Modifier.testTag("login_code_new"))
            PrimaryButton("Готово", onClick = onDismiss)
        }
    }
}

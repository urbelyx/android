package ru.urbelyx.staff.work

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import kotlinx.coroutines.delay
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.StaffWorkerLoginCode
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** QR-код из текста: чёрные модули на белом, с полем, чтобы камера уверенно его читала. */
fun loginQrBitmap(text: String, sizePx: Int = 512): ImageBitmap {
    val matrix = QRCodeWriter().encode(text, BarcodeFormat.QR_CODE, sizePx, sizePx, mapOf(EncodeHintType.MARGIN to 1))
    val pixels = IntArray(matrix.width * matrix.height) { index ->
        if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK else android.graphics.Color.WHITE
    }
    return Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888).asImageBitmap()
}

private val TIME = DateTimeFormatter.ofPattern("HH:mm")
private fun expiresMillis(expiresAt: String): Long? = runCatching { OffsetDateTime.parse(expiresAt).toInstant().toEpochMilli() }.getOrNull()

/** «Осталось 9:41» в последний час, иначе «До 12:10»; после срока — «Код истёк». */
internal fun loginCodeLeft(expiresAt: String, now: Long): Pair<String, Boolean> {
    val until = expiresMillis(expiresAt) ?: return "Действует 10 минут" to false
    val left = until - now
    return when {
        left <= 0 -> "Код истёк — выдайте новый" to true
        left < 3_600_000 -> "Осталось %d:%02d · действует один раз".format(left / 60_000, left / 1000 % 60) to false
        else -> "До ${OffsetDateTime.parse(expiresAt).atZoneSameInstant(ZoneId.systemDefault()).format(TIME)} · действует один раз" to false
    }
}

/** Строка в карточке исполнителя: «Вход без пароля» → экран с QR-кодом. */
@Composable
fun WorkerLoginCodeRow(enabled: Boolean, onClick: () -> Unit) {
    val p = staffPalette
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(16.dp))
        .clickable(enabled = enabled, onClick = onClick).padding(horizontal = 14.dp, vertical = 12.dp).testTag("worker_login_code"),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).clip(RoundedCornerShape(12.dp)).background(p.accentSoft), contentAlignment = Alignment.Center) {
            Icon(Icons.Outlined.QrCode2, null, Modifier.size(26.dp), tint = p.accent)
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("Вход без пароля", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            Text("Покажите QR-код исполнителю", color = p.muted, fontSize = 13.sp)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = if (enabled) p.muted else p.line)
    }
}

/** Экран мастера: исполнитель сканирует QR своим телефоном прямо с экрана или вводит 8 цифр. */
@Composable
fun WorkerLoginCodeDialog(workerName: String, code: StaffWorkerLoginCode, busy: Boolean, onNewCode: () -> Unit, onDismiss: () -> Unit) {
    val p = staffPalette
    val qr = remember(code.code) { loginQrBitmap(code.qrText) }
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    val until = expiresMillis(code.expiresAt)
    // Секундомер нужен только в последний час жизни кода (на практике — все 10 минут).
    LaunchedEffect(code.code) {
        while (until != null && until - System.currentTimeMillis() in 0..3_600_000) { now = System.currentTimeMillis(); delay(1000) }
        now = System.currentTimeMillis()
    }
    val (left, expired) = loginCodeLeft(code.expiresAt, now)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.padding(horizontal = 20.dp).fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(p.surface).padding(20.dp).testTag("worker_login_code_dialog"),
            horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Код входа", color = p.ink, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text(workerName, Modifier.padding(top = 2.dp), color = p.muted, fontSize = 14.sp, maxLines = 1)
            Box(Modifier.padding(top = 18.dp).size(236.dp).clip(RoundedCornerShape(20.dp)).border(1.dp, p.line, RoundedCornerShape(20.dp)).background(Color.White).padding(14.dp),
                contentAlignment = Alignment.Center) {
                Image(qr, contentDescription = "QR-код входа в приложение", modifier = Modifier.fillMaxSize().testTag("worker_login_code_qr"), alpha = if (expired) 0.15f else 1f)
            }
            Row(Modifier.padding(top = 18.dp).semantics(mergeDescendants = true) {}.testTag("worker_login_code_digits"), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                code.codeDisplay.split(' ').forEach { group ->
                    Text(group, Modifier.clip(RoundedCornerShape(12.dp)).background(p.accentSoft).padding(horizontal = 14.dp, vertical = 6.dp),
                        color = if (expired) p.muted else p.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 2.sp)
                }
            }
            Text(left, Modifier.padding(top = 10.dp).testTag("worker_login_code_left"), color = if (expired) p.danger else p.muted, fontSize = 13.sp)
            Column(Modifier.padding(top = 16.dp).fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("Исполнитель открывает ${Brand.IN_TEXT}", "Нажимает «Код от мастера»", "Сканирует QR или вводит цифры").forEachIndexed { index, step ->
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(22.dp).clip(CircleShape).background(p.canvas), contentAlignment = Alignment.Center) {
                            Text("${index + 1}", color = p.muted, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(10.dp))
                        Text(step, color = p.ink, fontSize = 14.sp)
                    }
                }
            }
            PrimaryButton(if (expired) "Новый код" else "Готово", onClick = if (expired) onNewCode else onDismiss, enabled = !busy,
                modifier = Modifier.padding(top = 20.dp).testTag(if (expired) "worker_login_code_new" else "worker_login_code_done"))
            if (!expired) TextButton(onClick = onNewCode, enabled = !busy, modifier = Modifier.heightIn(min = 44.dp).testTag("worker_login_code_new")) {
                Icon(Icons.Outlined.Refresh, null, Modifier.size(18.dp), tint = if (busy) p.muted else p.accent)
                Spacer(Modifier.width(6.dp))
                Text("Выдать новый код", color = if (busy) p.muted else p.accent, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

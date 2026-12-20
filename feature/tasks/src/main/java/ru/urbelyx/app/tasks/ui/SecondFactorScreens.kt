package ru.urbelyx.app.tasks.ui

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PersistableBundle
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.StaffTextField
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.tasks.AppController

/** Поле для шести цифр из приложения-аутентификатора: только цифры, не больше шести. */
@Composable
private fun CodeField(code: String, onChange: (String) -> Unit) {
    StaffTextField(code, { onChange(it.filter(Char::isDigit).take(6)) }, "Код из приложения", Modifier.testTag("code_field"),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
}

/** Вход: пароль принят, нужен код из приложения-аутентификатора. */
@Composable
fun SecondFactorCodeScreen(controller: AppController) {
    var code by rememberSaveable { mutableStateOf("") }
    EntryFrame("Код из приложения", "Откройте приложение-аутентификатор и введите шесть цифр для Urbelyx.") {
        CodeField(code) { code = it }
        controller.error?.let { ErrorText(it) }
        BusyButton("Войти", controller.busy, code.length == 6, "code_submit") { controller.loginWithCode(code); code = "" }
        SecondaryButton("Назад", onClick = controller::cancelCode, enabled = !controller.busy)
    }
}

/**
 * Подключение второго шага: открыть ключ в приложении-аутентификаторе (или ввести вручную) и подтвердить кодом.
 * Секрет живёт только в памяти, экран защищён от снимков (FLAG_SECURE у активности).
 */
@Composable
fun SecondFactorSetupScreen(controller: AppController, required: Boolean) {
    val context = LocalContext.current
    val p = staffPalette
    var code by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    val setup = controller.setup
    LaunchedEffect(Unit) { if (controller.setup == null) controller.startSetup() }
    val hint = if (required) "Для вашей роли вход защищён вторым шагом: кроме пароля нужен код из приложения на телефоне."
    else "Кроме пароля при входе понадобится код из приложения на телефоне."
    EntryFrame("Второй шаг входа", hint) {
        Text("1. Установите приложение-аутентификатор, например Яндекс Ключ или Google Authenticator.", color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
        if (setup != null) {
            SecondaryButton("Открыть в приложении-аутентификаторе", onClick = {
                note = if (openAuthenticator(context, setup.uri)) null else "Приложение-аутентификатор не найдено. Установите его или введите ключ вручную."
            }, modifier = Modifier.testTag("setup_open"))
            Text("Или добавьте ключ вручную:", color = p.muted, fontSize = 14.sp)
            Text(setup.secret.chunked(4).joinToString(" "), Modifier.testTag("setup_secret"), color = p.ink, fontSize = 17.sp,
                fontFamily = FontFamily.Monospace, fontWeight = FontWeight.SemiBold)
            SecondaryButton("Скопировать ключ", onClick = { copySecret(context, setup.secret); note = "Ключ скопирован." },
                modifier = Modifier.testTag("setup_copy"))
            Text("2. Введите шесть цифр, которые показало приложение.", color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
            CodeField(code) { code = it }
        }
        note?.let { Text(it, color = p.muted, fontSize = 14.sp) }
        controller.error?.let { ErrorText(it) }
        if (setup == null && controller.error != null) {
            BusyButton("Попробовать ещё раз", controller.busy, true, "setup_retry") { controller.startSetup() }
        } else {
            BusyButton("Подключить", controller.busy, setup != null && code.length == 6, "setup_submit") { controller.confirmSetup(code); code = "" }
        }
        SecondaryButton(if (required) "Выйти" else "Отмена", onClick = if (required) controller::logout else controller::cancelSetup,
            enabled = !controller.busy)
    }
}

private fun openAuthenticator(context: Context, uri: String): Boolean =
    runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }.isSuccess

/** Ключ в буфер обмена с пометкой «секрет»: Android 13+ не показывает его во всплывающем превью. */
private fun copySecret(context: Context, secret: String) {
    val clip = ClipData.newPlainText("Ключ Urbelyx", secret)
    if (Build.VERSION.SDK_INT >= 33) clip.description.extras = PersistableBundle().apply { putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true) }
    context.getSystemService(ClipboardManager::class.java)?.setPrimaryClip(clip)
}

package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import ru.urbelyx.app.network.loginCodeDigits
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.BrandHeader
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.StaffTextField
import ru.urbelyx.app.design.ui.staffPalette

/** Рамка экранов входа: знак, заголовок, подсказка и белый блок с полями (вид старого приложения). */
@Composable
internal fun EntryFrame(title: String, hint: String, content: @Composable () -> Unit) {
    val p = staffPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).imePadding().padding(horizontal = 20.dp).padding(top = 44.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        BrandHeader()
        Spacer(Modifier.height(20.dp))
        Text(title, color = p.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp)
        Spacer(Modifier.height(6.dp))
        Text(hint, color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(24.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
internal fun ErrorText(text: String) {
    Text(text, Modifier.testTag("error_text"), color = staffPalette.danger, fontSize = 14.sp, lineHeight = 20.sp)
}

@Composable
internal fun BusyButton(text: String, busy: Boolean, enabled: Boolean, tag: String, onClick: () -> Unit) {
    val p = staffPalette
    PrimaryButton(text, onClick = onClick, enabled = enabled && !busy, modifier = Modifier.padding(top = 4.dp).testTag(tag)) {
        if (busy) CircularProgressIndicator(Modifier.size(19.dp), color = p.onAccent, strokeWidth = 2.dp)
        else Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * Вход. По логину и паролю (выдаёт администратор) или по коду от мастера — для работников без пароля:
 * навести камеру на QR-код на телефоне мастера или набрать 8 цифр.
 */
@Composable
fun LoginScreen(busy: Boolean, error: String?, onLogin: (String, String) -> Unit, onCode: (String) -> Unit, onMode: () -> Unit) {
    var byCode by rememberSaveable { mutableStateOf(false) }
    if (byCode) LoginByCode(busy, error, onCode, onBack = { byCode = false; onMode() })
    else LoginByPassword(busy, error, onLogin, onCode = { byCode = true; onMode() })
}

@Composable
private fun LoginByPassword(busy: Boolean, error: String?, onLogin: (String, String) -> Unit, onCode: () -> Unit) {
    var login by rememberSaveable { mutableStateOf("") }
    var password by rememberSaveable { mutableStateOf("") }
    EntryFrame("Вход", "Логин и пароль выдаёт администратор. Нет пароля — войдите по коду от мастера.") {
        StaffTextField(login, { login = it.trim() }, "Логин", Modifier.testTag("login_field"), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii))
        StaffTextField(password, { password = it }, "Пароль", Modifier.testTag("password_field"),
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
        if (error != null) ErrorText(error)
        BusyButton("Войти", busy, login.isNotBlank() && password.isNotBlank(), "login_submit") { onLogin(login, password) }
        SecondaryButton("Войти по коду от мастера", onClick = onCode, enabled = !busy, modifier = Modifier.testTag("login_by_code"))
    }
}

@Composable
private fun LoginByCode(busy: Boolean, error: String?, onCode: (String) -> Unit, onBack: () -> Unit) {
    val context = LocalContext.current
    var code by rememberSaveable { mutableStateOf("") }
    var note by remember { mutableStateOf<String?>(null) }
    BackHandler(onBack = onBack)
    EntryFrame("Вход по коду", "Попросите мастера показать код входа. Наведите камеру на QR-код или наберите 8 цифр.") {
        PrimaryButton("Навести камеру на QR-код", onClick = {
            note = null
            scanLoginQr(context, onText = { text ->
                val digits = text?.let(::loginCodeDigits)
                when {
                    text == null -> Unit
                    digits == null -> note = "Это не код входа Urbelyx. Наведите камеру на QR-код на телефоне мастера."
                    else -> { code = digits; onCode(digits) }
                }
            }, onUnavailable = { note = "Камера для QR-кода на этом телефоне недоступна. Наберите 8 цифр." })
        }, enabled = !busy, modifier = Modifier.testTag("login_scan"))
        StaffTextField(code, { code = it.filter(Char::isDigit).take(8) }, "8 цифр", Modifier.testTag("login_code_field"),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        note?.let { Text(it, color = staffPalette.muted, fontSize = 14.sp, lineHeight = 20.sp) }
        if (error != null) ErrorText(error)
        BusyButton("Войти", busy, code.length == 8, "login_code_submit") { onCode(code) }
        SecondaryButton("Войти по логину и паролю", onClick = onBack, enabled = !busy)
    }
}

/** Смена пароля: обязательна после временного пароля, доступна и из профиля. */
@Composable
fun ChangePasswordScreen(busy: Boolean, error: String?, required: Boolean, onSubmit: (String, String) -> Unit, onCancel: () -> Unit) {
    var current by rememberSaveable { mutableStateOf("") }
    var next by rememberSaveable { mutableStateOf("") }
    var repeat by rememberSaveable { mutableStateOf("") }
    val hint = if (required) "Пароль временный. Придумайте свой — не короче 8 знаков." else "Новый пароль — не короче 8 знаков. Другие входы закроются."
    val mismatch = repeat.isNotEmpty() && repeat != next
    EntryFrame("Смена пароля", hint) {
        val hidden = PasswordVisualTransformation()
        val keys = KeyboardOptions(keyboardType = KeyboardType.Password)
        StaffTextField(current, { current = it }, "Текущий пароль", Modifier.testTag("password_current"), visualTransformation = hidden, keyboardOptions = keys)
        StaffTextField(next, { next = it }, "Новый пароль", Modifier.testTag("password_new"), visualTransformation = hidden, keyboardOptions = keys)
        StaffTextField(repeat, { repeat = it }, "Новый пароль ещё раз", Modifier.testTag("password_repeat"), visualTransformation = hidden, keyboardOptions = keys)
        when {
            mismatch -> ErrorText("Пароли не совпадают")
            error != null -> ErrorText(error)
        }
        BusyButton("Сменить пароль", busy, current.isNotEmpty() && next.length >= 8 && next == repeat, "password_submit") { onSubmit(current, next) }
        SecondaryButton(if (required) "Выйти" else "Отмена", onClick = onCancel, enabled = !busy)
    }
}

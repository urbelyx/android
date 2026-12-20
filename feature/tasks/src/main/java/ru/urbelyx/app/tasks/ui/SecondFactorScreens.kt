package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.StaffTextField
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

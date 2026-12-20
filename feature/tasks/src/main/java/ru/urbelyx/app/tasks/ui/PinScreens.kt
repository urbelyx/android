package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Backspace
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.BrandHeader
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.network.PinLock

/** Задать ПИН: ввести и повторить. Сервер ПИН не знает — он только в этом телефоне. */
@Composable
fun PinSetupScreen(onDone: (String) -> Unit, onLater: (() -> Unit)? = null) {
    var first by remember { mutableStateOf<String?>(null) }
    var note by remember { mutableStateOf<String?>(null) }
    PinPad(
        title = if (first == null) "Придумайте ПИН-код" else "Повторите ПИН-код",
        hint = note ?: "4 цифры. Нужен, чтобы посторонний не открыл приложение на вашем телефоне.",
        error = note != null,
        onComplete = { pin ->
            when {
                first == null -> { first = pin; note = null }
                pin == first -> onDone(pin)
                else -> { first = null; note = "ПИН-коды не совпали. Придумайте заново." }
            }
        },
        footer = onLater?.let { { TextButton(onClick = it) { Text("Отмена", color = staffPalette.muted) } } },
    )
}

/** Ввод ПИН при открытии. После 5 ошибок ПИН стирается и нужно войти по паролю. */
@Composable
fun PinUnlockScreen(name: String?, wrongLeft: Int?, onPin: (String) -> Unit, onForgot: () -> Unit) {
    PinPad(
        title = name?.let { "Здравствуйте, ${it.substringBefore(' ')}" } ?: "Введите ПИН-код",
        hint = wrongLeft?.let { "Неверный ПИН. Осталось попыток: $it" } ?: "Введите ПИН-код",
        error = wrongLeft != null,
        onComplete = onPin,
        footer = { TextButton(onClick = onForgot, modifier = Modifier.testTag("pin_forgot")) { Text("Забыли ПИН? Войти по паролю", color = staffPalette.accent) } },
    )
}

@Composable
private fun PinPad(title: String, hint: String, error: Boolean, onComplete: (String) -> Unit, footer: (@Composable () -> Unit)?) {
    val p = staffPalette
    var typed by remember(title, hint) { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        BrandHeader()
        Spacer(Modifier.height(28.dp))
        Text(title, color = p.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(hint, color = if (error) p.danger else p.muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center, modifier = Modifier.testTag("pin_hint"))
        Spacer(Modifier.height(24.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(PinLock.LENGTH) { i ->
                val on = i < typed.length
                Box(Modifier.size(16.dp).clip(CircleShape).background(if (on) p.accent else p.surface).border(2.dp, if (on) p.accent else p.line, CircleShape))
            }
        }
        Spacer(Modifier.height(32.dp))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "<")
        keys.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                row.forEach { key ->
                    PinKey(key) {
                        typed = if (key == "<") typed.dropLast(1) else (typed + key).take(PinLock.LENGTH)
                        if (typed.length == PinLock.LENGTH) { val pin = typed; typed = ""; onComplete(pin) }
                    }
                }
            }
        }
        if (footer != null) { Spacer(Modifier.height(16.dp)); footer() }
    }
}

@Composable
private fun PinKey(key: String, onClick: () -> Unit) {
    val p = staffPalette
    if (key.isEmpty()) { Spacer(Modifier.size(72.dp)); return }
    Box(
        Modifier.size(72.dp).clip(CircleShape).background(p.surface).border(1.dp, p.line, CircleShape).clickable(onClick = onClick).testTag("pin_key_$key"),
        contentAlignment = Alignment.Center,
    ) {
        if (key == "<") Icon(Icons.AutoMirrored.Outlined.Backspace, "Стереть", tint = p.ink)
        else Text(key, color = p.ink, fontSize = 26.sp, fontWeight = FontWeight.Medium)
    }
}

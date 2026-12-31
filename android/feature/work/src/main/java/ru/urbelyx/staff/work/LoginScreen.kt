package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.automirrored.filled.Send
import ru.urbelyx.staff.network.MessengerChannel
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.width
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import ru.urbelyx.staff.design.ui.PrimaryButton
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.StaffTextField
import ru.urbelyx.staff.design.ui.staffPalette
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import ru.urbelyx.staff.brand.Brand
import ru.urbelyx.staff.network.WorkerLoginCode
import androidx.compose.ui.res.stringResource
import ru.urbelyx.staff.design.R
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
fun LoginScreen(
    loading: Boolean,
    error: String?,
    totpRequired: Boolean,
    prototypeEnabled: Boolean,
    onOpenPrototype: () -> Unit,
    onLogin: (String, String, String) -> Unit,
    onCodeLogin: (String) -> Unit = {},
    qrScanner: LoginQrScanner? = GmsLoginQrScanner,
    messengerChannels: List<MessengerChannel> = emptyList(),
    messengerWait: MessengerWait? = null,
    onMessengerLogin: (String) -> Unit = {},
    onCancelMessenger: () -> Unit = {},
) {
    var codeMode by remember { mutableStateOf(false) }
    var code by rememberSaveable { mutableStateOf("") }
    var scanNote by remember { mutableStateOf<String?>(null) }
    val context = LocalContext.current
    val notOurs = stringResource(R.string.staff_code_not_ours, Brand.IN_TEXT)
    val scanUnavailable = stringResource(R.string.staff_code_scan_unavailable)
    var login by rememberSaveable { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var totp by remember { mutableStateOf("") }
    val p = staffPalette
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(top = 44.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        ru.urbelyx.staff.design.ui.BrandHeader(logoHeight = 52.dp)
        Spacer(Modifier.height(20.dp))
        Text(stringResource(R.string.staff_app_title), color = p.ink, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 34.sp)
        Spacer(Modifier.height(6.dp))
        Text(stringResource(R.string.staff_login_hint), color = p.muted, fontSize = 15.sp, lineHeight = 21.sp)
        Spacer(Modifier.height(24.dp))
        Column(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(20.dp)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (messengerWait != null) { MessengerWaitView(messengerWait, onCancelMessenger); return@Column }
            ModeSwitch(codeMode, enabled = !loading) { codeMode = it; scanNote = null }
            if (codeMode) {
                Text(stringResource(R.string.staff_code_login_hint), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp)
                if (qrScanner != null) PrimaryButton(stringResource(R.string.staff_code_scan), icon = Icons.Outlined.QrCodeScanner, enabled = !loading,
                    modifier = Modifier.testTag("login_code_scan"), onClick = {
                        scanNote = null
                        qrScanner.scan(context, onResult = { raw ->
                            if (raw != null) {
                                val digits = WorkerLoginCode.parse(raw)
                                if (digits == null) scanNote = notOurs else { code = digits; onCodeLogin(digits) }
                            }
                        }, onUnavailable = { scanNote = scanUnavailable })
                    })
                if (qrScanner != null) OrDivider(stringResource(R.string.staff_code_or_type))
                val note = scanNote ?: error
                CodeBoxes(code, enabled = !loading, error = note != null) { typed ->
                    val complete = typed.length == WorkerLoginCode.LENGTH && typed != code
                    code = typed; scanNote = null
                    if (complete) onCodeLogin(typed)
                }
                when {
                    loading -> Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = p.accent, strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.staff_code_checking), color = p.muted, fontSize = 14.sp)
                    }
                    note != null -> ErrorMessage(note)
                }
            } else {
                StaffTextField(login, { login = it }, stringResource(R.string.staff_login), Modifier.testTag("worker_login"), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text))
                StaffTextField(password, { password = it }, stringResource(R.string.staff_password), Modifier.testTag("worker_password"),
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password))
                if (totpRequired) StaffTextField(totp, { totp = it.filter(Char::isDigit).take(6) }, stringResource(R.string.staff_totp_code), Modifier.testTag("staff_totp"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                if (error != null) ErrorMessage(error)
                PrimaryButton(stringResource(R.string.staff_sign_in), onClick = { onLogin(login, password, totp) },
                    enabled = !loading && login.isNotBlank() && password.isNotBlank(), modifier = Modifier.padding(top = 4.dp).testTag("worker_login_submit")) {
                    if (loading) CircularProgressIndicator(Modifier.size(19.dp), color = p.onAccent, strokeWidth = 2.dp)
                    else Text(stringResource(R.string.staff_sign_in), fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (messengerChannels.isNotEmpty()) {
                OrDivider(stringResource(R.string.staff_messenger_or))
                // Две кнопки — в ряд, три — столбиком: подписи «Telegram» и «MAX» не должны сжиматься.
                messengerChannels.chunked(if (messengerChannels.size <= 2) 2 else 1).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        row.forEach { channel ->
                            MessengerButton(channel, enabled = !loading, modifier = Modifier.weight(1f)) { onMessengerLogin(channel.channel) }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(stringResource(R.string.staff_role_auto_helper), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
        if (prototypeEnabled) {
            Spacer(Modifier.height(18.dp))
            SecondaryButton(stringResource(R.string.staff_demo_open), onClick = onOpenPrototype, height = 50.dp)
        }
    }
}

/** «Пароль | Код от мастера» — тот же вид переключателя, что «Доступность» в карточке исполнителя. */
@Composable
private fun ModeSwitch(codeMode: Boolean, enabled: Boolean, onChange: (Boolean) -> Unit) {
    val p = staffPalette
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(p.canvas).padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(false to stringResource(R.string.staff_code_mode_password), true to stringResource(R.string.staff_code_mode_code)).forEach { (mode, label) ->
            val on = mode == codeMode
            Box(Modifier.weight(1f).heightIn(min = 40.dp).clip(RoundedCornerShape(9.dp)).background(if (on) p.surface else Color.Transparent)
                .then(if (on) Modifier.border(1.dp, p.line, RoundedCornerShape(9.dp)) else Modifier)
                .clickable(enabled = enabled && !on) { onChange(mode) }.testTag(if (mode) "login_by_code" else "login_by_password"), contentAlignment = Alignment.Center) {
                Text(label, color = if (on) p.ink else p.muted, fontSize = 15.sp, fontWeight = if (on) FontWeight.SemiBold else FontWeight.Medium)
            }
        }
    }
}

@Composable
private fun OrDivider(text: String) {
    val p = staffPalette
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f).height(1.dp).background(p.line))
        Text(text, Modifier.padding(horizontal = 10.dp), color = p.muted, fontSize = 13.sp)
        Box(Modifier.weight(1f).height(1.dp).background(p.line))
    }
}

/** 8 ячеек по 4 с промежутком, как код на экране мастера. Поле одно: вставка и автозаполнение работают как обычно. */
@Composable
private fun CodeBoxes(value: String, enabled: Boolean, error: Boolean, onValue: (String) -> Unit) {
    val p = staffPalette
    BasicTextField(value, { onValue(WorkerLoginCode.typed(it)) }, enabled = enabled, singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword), modifier = Modifier.fillMaxWidth().testTag("login_code_field"),
        decorationBox = { inner ->
            Box {
                Box(Modifier.size(0.dp)) { inner() }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    repeat(WorkerLoginCode.LENGTH) { index ->
                        if (index == WorkerLoginCode.LENGTH / 2) Spacer(Modifier.width(7.dp))
                        val current = index == value.length && enabled
                        val stroke = when { error -> p.danger; current -> p.accent; else -> p.line }
                        Box(Modifier.weight(1f).heightIn(min = 52.dp).clip(RoundedCornerShape(10.dp)).background(p.canvas)
                            .border(if (current || error) 2.dp else 1.dp, stroke, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                            Text(value.getOrNull(index)?.toString().orEmpty(), color = p.ink, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                                fontFamily = FontFamily.Monospace, textAlign = TextAlign.Center)
                        }
                    }
                }
            }
        })
}

/** Ожидание ответа в мессенджере: число, которое нужно нажать в боте. */
data class MessengerWait(val matchCode: Int, val label: String)

@Composable
private fun MessengerWaitView(wait: MessengerWait, onCancel: () -> Unit) {
    val p = staffPalette
    Column(Modifier.fillMaxWidth().testTag("login_messenger_wait"), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.staff_messenger_wait_title, wait.label), color = p.ink, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(wait.matchCode.toString(), Modifier.clip(RoundedCornerShape(16.dp)).background(p.accentSoft).padding(horizontal = 28.dp, vertical = 10.dp).testTag("login_messenger_code"),
            color = p.ink, fontSize = 44.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace, letterSpacing = 4.sp)
        Text(stringResource(R.string.staff_messenger_wait_hint), color = p.muted, fontSize = 14.sp, lineHeight = 20.sp, textAlign = TextAlign.Center)
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(Modifier.size(16.dp), color = p.accent, strokeWidth = 2.dp)
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.staff_messenger_waiting), color = p.muted, fontSize = 14.sp)
        }
        SecondaryButton(stringResource(R.string.staff_messenger_cancel), onClick = onCancel, height = 50.dp, modifier = Modifier.testTag("login_messenger_cancel"))
    }
}

/** Кнопка входа через мессенджер: свой значок у каждого — по цветам мессенджера, не общий самолётик. */
@Composable
private fun MessengerButton(channel: MessengerChannel, enabled: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val p = staffPalette
    Row(modifier.heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).background(p.surface).border(1.dp, p.line, RoundedCornerShape(14.dp))
        .clickable(enabled = enabled, onClick = onClick).testTag("login_via_${channel.channel}"),
        horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
        MessengerBadge(channel.channel)
        Spacer(Modifier.width(10.dp))
        Text(channel.label, color = if (enabled) p.ink else p.muted, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun MessengerBadge(channel: String) {
    val size = Modifier.size(26.dp)
    when (channel) {
        "telegram" -> Box(size.clip(CircleShape).background(Color(0xFF2AABEE)), contentAlignment = Alignment.Center) {
            Icon(Icons.AutoMirrored.Filled.Send, null, Modifier.size(15.dp).padding(start = 1.dp), tint = Color.White)
        }
        "vk" -> Box(size.clip(RoundedCornerShape(7.dp)).background(Color(0xFF0077FF)), contentAlignment = Alignment.Center) {
            Text("VK", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 0.sp)
        }
        "max" -> Box(size.clip(CircleShape).background(Brush.linearGradient(listOf(Color(0xFF3D5AFE), Color(0xFF9C27F5)))), contentAlignment = Alignment.Center) {
            Text("M", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Black)
        }
        else -> Box(size.clip(CircleShape).background(staffPalette.accentSoft))
    }
}

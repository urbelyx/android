package ru.urbelyx.app.tasks.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.EmptyState
import ru.urbelyx.app.design.ui.InfoField
import ru.urbelyx.app.design.ui.InitialsAvatar
import ru.urbelyx.app.design.ui.Panel
import ru.urbelyx.app.design.ui.PrimaryButton
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.DeviceInfo
import ru.urbelyx.app.model.Permission
import ru.urbelyx.app.model.RoleTitles
import ru.urbelyx.app.model.SecondFactorState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.tasks.SignedIn

/** Сотрудники, видимые по правам (`GET /people`): имя, роли, службы; телефон — звонок. */
@Composable
fun PeopleScreen(session: SignedIn) {
    val p = staffPalette
    val context = LocalContext.current
    val people = session.people.values.filter { it.active }.sortedBy { it.name }
    val manage = session.me.can(Permission.PEOPLE_MANAGE)
    var codeFor by remember { mutableStateOf<Pair<String, String>?>(null) }
    codeFor?.let { (id, name) -> LoginCodeDialog(session, id, name, onDismiss = { codeFor = null }) }
    if (people.isEmpty()) { Column(Modifier.padding(16.dp)) { EmptyState("Сотрудников нет") }; return }
    var waiting by remember { mutableStateOf<List<DeviceInfo>>(emptyList()) }
    LaunchedEffect(manage) { if (manage) waiting = session.pendingDevices() }
    LazyColumn(Modifier.fillMaxSize().testTag("people_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (waiting.isNotEmpty()) item { PendingDevices(session, waiting) { waiting = it } }
        items(people, key = { it.id }) { person ->
            Panel {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    InitialsAvatar(person.name)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(person.name, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(RoleTitles.line(person.roles), color = p.muted, fontSize = 14.sp)
                        val services = person.serviceIds.map { session.serviceTitle(it) }.filter { it != "—" }
                        if (services.isNotEmpty()) Text(services.joinToString(", "), color = p.muted, fontSize = 14.sp)
                    }
                    // Код входа — только работникам без пароля (одна роль «работник»), как в договоре.
                    if (manage && person.roles == listOf("worker")) {
                        Text("Код входа", Modifier.clickable { codeFor = person.id to person.name }.padding(8.dp).testTag("login_code_${person.id}"),
                            color = p.accent, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                    }
                    person.phone?.let { phone ->
                        Text("Позвонить", Modifier.clickable {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' })))
                        }.padding(8.dp), color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

/** Профиль: кто вошёл, смена пароля и ПИН, выход, версия. */
@Composable
fun ProfileScreen(session: SignedIn, version: String, onChangePassword: () -> Unit, onChangePin: () -> Unit,
                  panelSecret: String?, onLogout: () -> Unit) {
    var showCode by remember { mutableStateOf(false) }
    if (showCode && panelSecret != null) PanelCodeDialog(panelSecret) { showCode = false }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            InfoField("Сотрудник", session.me.name)
            InfoField("Роль", RoleTitles.line(session.me.roles))
            InfoField("Версия приложения", version)
        }
        // Код для входа в панель — с доверенного телефона, без сторонних приложений (0.16.0).
        if (panelSecret != null) PrimaryButton("Код для входа в панель", onClick = { showCode = true }, modifier = Modifier.testTag("profile_panel_code"))
        SecondaryButton("Сменить пароль", onClick = onChangePassword, modifier = Modifier.testTag("profile_password"))
        SecondaryButton("Сменить ПИН-код", onClick = onChangePin, modifier = Modifier.testTag("profile_pin"))
        PrimaryButton("Выйти", onClick = onLogout, modifier = Modifier.testTag("profile_logout"))
    }
}

/**
 * Сброс второго шага сотруднику, потерявшему телефон: первое нажатие спрашивает «Точно?», второе сбрасывает.
 * При следующем входе сотрудник подключит его заново, если для роли он обязателен.
 */
@Composable
private fun ResetSecondFactor(session: SignedIn, personId: String) {
    val p = staffPalette
    val scope = rememberCoroutineScope()
    var state by remember { mutableStateOf(0) } // 0 — кнопка, 1 — «точно?», 2 — сброшено
    var failure by remember { mutableStateOf<String?>(null) }
    val label = failure ?: when (state) { 0 -> "Сбросить код"; 1 -> "Точно сбросить?"; else -> "Сброшен" }
    Text(label, Modifier.clickable(enabled = state < 2) {
        if (state == 0) { state = 1; failure = null } else scope.launch {
            failure = try { session.resetSecondFactor(personId); state = 2; null } catch (e: ApiError) { state = 0; e.message }
        }
    }.padding(8.dp).testTag("reset_second_factor_$personId"), color = if (state == 1) p.danger else p.muted, fontSize = 14.sp)
}

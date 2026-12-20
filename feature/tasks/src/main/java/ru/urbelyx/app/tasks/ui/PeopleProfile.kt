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
import ru.urbelyx.app.model.RoleTitles
import ru.urbelyx.app.tasks.SignedIn

/** Сотрудники, видимые по правам (`GET /people`): имя, роли, службы; телефон — звонок. */
@Composable
fun PeopleScreen(session: SignedIn) {
    val p = staffPalette
    val context = LocalContext.current
    val people = session.people.values.filter { it.active }.sortedBy { it.name }
    if (people.isEmpty()) { Column(Modifier.padding(16.dp)) { EmptyState("Сотрудников нет") }; return }
    LazyColumn(Modifier.fillMaxSize().testTag("people_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(people, key = { it.id }) { person ->
            Panel {
                Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    InitialsAvatar(person.name)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(person.name, color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(RoleTitles.line(person.roles), color = p.muted, fontSize = 13.sp)
                        val services = person.serviceIds.map { session.serviceTitle(it) }.filter { it != "—" }
                        if (services.isNotEmpty()) Text(services.joinToString(", "), color = p.muted, fontSize = 13.sp)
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
fun ProfileScreen(session: SignedIn, version: String, onChangePassword: () -> Unit, onChangePin: () -> Unit, onLogout: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Panel {
            InfoField("Сотрудник", session.me.name)
            InfoField("Роль", RoleTitles.line(session.me.roles))
            InfoField("Версия приложения", version)
        }
        SecondaryButton("Сменить пароль", onClick = onChangePassword, modifier = Modifier.testTag("profile_password"))
        SecondaryButton("Сменить ПИН-код", onClick = onChangePin, modifier = Modifier.testTag("profile_pin"))
        PrimaryButton("Выйти", onClick = onLogout, modifier = Modifier.testTag("profile_logout"))
    }
}

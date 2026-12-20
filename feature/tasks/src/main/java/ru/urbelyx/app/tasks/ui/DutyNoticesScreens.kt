package ru.urbelyx.app.tasks.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.app.design.ui.EmptyState
import ru.urbelyx.app.design.ui.Panel
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.DutyShift
import ru.urbelyx.app.model.HouseNotice
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.tasks.Format
import ru.urbelyx.app.tasks.SignedIn

/** Кто дежурит сейчас в каждой видимой службе (`GET /services/{id}/duty/now`), с кнопкой звонка. */
@Composable
fun DutyScreen(session: SignedIn, refreshKey: Int, onSignedOut: () -> Unit) {
    var rows by remember { mutableStateOf<List<Pair<String, List<DutyShift>>>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refreshKey) {
        error = null
        runCatching { session.services.values.sortedBy { it.title }.map { it.title to session.dutyNow(it.id) } }
            .onSuccess { rows = it }
            .onFailure { e -> if (e is ApiError && e.signedOut) onSignedOut() else error = e.message }
    }
    val list = rows
    when {
        error != null -> Column(Modifier.padding(16.dp)) { EmptyState("Не удалось загрузить", error) }
        list == null -> Column(Modifier.padding(32.dp)) { CircularProgressIndicator(color = staffPalette.accent) }
        list.isEmpty() -> Column(Modifier.padding(16.dp)) { EmptyState("Служб нет") }
        else -> LazyColumn(Modifier.fillMaxSize().testTag("duty_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            items(list, key = { it.first }) { (service, shifts) -> DutyCard(session, service, shifts) }
        }
    }
}

@Composable
private fun DutyCard(session: SignedIn, service: String, shifts: List<DutyShift>) {
    val p = staffPalette
    val context = LocalContext.current
    Panel {
        Text(service, Modifier.padding(top = 8.dp), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (shifts.isEmpty()) Text("Сейчас никто не дежурит", Modifier.padding(vertical = 8.dp), color = p.warning, fontSize = 14.sp)
        shifts.forEach { shift ->
            val person = session.people[shift.personId]
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(person?.name ?: "Сотрудник", color = p.ink, fontSize = 15.sp)
                    Text("до ${Format.time(shift.endsAt)}", color = p.muted, fontSize = 14.sp)
                }
                person?.phone?.let { phone ->
                    Text("Позвонить", Modifier.clickable {
                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:" + phone.filter { it.isDigit() || it == '+' })))
                    }.padding(8.dp), color = p.accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

/** Черновики оповещений по домам (плановые работы, отключения). Жителям ядро пока ничего не публикует. */
@Composable
fun NoticesScreen(session: SignedIn, refreshKey: Int, onSignedOut: () -> Unit) {
    val p = staffPalette
    var notices by remember { mutableStateOf<List<HouseNotice>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(refreshKey) {
        error = null
        runCatching { session.notices() }.onSuccess { notices = it }
            .onFailure { e -> if (e is ApiError && e.signedOut) onSignedOut() else error = e.message }
    }
    val list = notices
    when {
        error != null -> Column(Modifier.padding(16.dp)) { EmptyState("Не удалось загрузить", error) }
        list == null -> Column(Modifier.padding(32.dp)) { CircularProgressIndicator(color = p.accent) }
        list.isEmpty() -> Column(Modifier.padding(16.dp)) { EmptyState("Оповещений нет") }
        else -> LazyColumn(Modifier.fillMaxSize().testTag("notice_list"), contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item { Text("Черновики: жителям пока не отправляются.", color = p.muted, fontSize = 14.sp) }
            items(list, key = { it.id }) { notice ->
                Panel {
                    Text(notice.title, Modifier.padding(top = 8.dp), color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                    Text(notice.addressText, color = p.ink, fontSize = 14.sp)
                    notice.text?.let { Text(it, color = p.muted, fontSize = 14.sp) }
                    val until = notice.untilAt?.let { " · до ${Format.time(it)}" }.orEmpty()
                    Text("Поступило ${Format.time(notice.receivedAt)}$until", Modifier.padding(bottom = 8.dp), color = p.muted, fontSize = 14.sp)
                }
            }
        }
    }
}

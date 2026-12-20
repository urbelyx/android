package ru.urbelyx.app.tasks.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import ru.urbelyx.app.design.ui.Panel
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.StaffTextField
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.House
import ru.urbelyx.app.model.NewTask
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.tasks.SignedIn
import ru.urbelyx.app.tasks.TaskForm

/**
 * Новая задача вручную, как у диспетчера в панели: дом из справочника (или адрес текстом), квартира,
 * вид работ, что случилось, телефон заявителя. Службу и срок назначает ядро по виду работ и дому.
 */
@Composable
fun CreateTaskScreen(session: SignedIn, onCreated: (Task) -> Unit, onCancel: () -> Unit, onSignedOut: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var house by remember { mutableStateOf<House?>(null) }
    var found by remember { mutableStateOf<List<House>>(emptyList()) }
    var premise by rememberSaveable { mutableStateOf("") }
    var entrance by rememberSaveable { mutableStateOf("") }
    var workTypeId by rememberSaveable { mutableStateOf<String?>(null) }
    var title by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var phone by rememberSaveable { mutableStateOf("") }
    var pickWorkType by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val p = staffPalette

    LaunchedEffect(query, house) {
        if (house != null || query.trim().length < 3) { found = emptyList(); return@LaunchedEffect }
        delay(350)
        runCatching { session.houses(query.trim()) }.onSuccess { found = it }
    }
    val form = TaskForm(workTypeId, title, house?.addressText ?: query)
    Column(Modifier.fillMaxSize().imePadding()) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Адрес", color = p.ink, fontSize = 17.sp)
            if (house != null) Panel {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                    Text(house!!.addressText, Modifier.weight(1f), color = p.ink, fontSize = 16.sp)
                    Text("Изменить", Modifier.clickable { house = null }.testTag("house_change"), color = p.accent, fontSize = 14.sp)
                }
            } else {
                StaffTextField(query, { query = it.take(200) }, "Улица и дом", Modifier.testTag("house_query"), placeholder = "например: Ленина 5")
                found.forEach { h ->
                    Text(h.addressText, Modifier.fillMaxWidth().clickable { house = h; query = h.addressText }.padding(vertical = 10.dp).testTag("house_${h.id}"),
                        color = p.ink, fontSize = 15.sp)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.line))
                }
                if (query.trim().length >= 3 && found.isEmpty()) Text("Дом не найден в справочнике — задача уйдёт с адресом текстом.", color = p.muted, fontSize = 13.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                StaffTextField(premise, { premise = it.take(50) }, "Квартира", Modifier.weight(1f))
                StaffTextField(entrance, { entrance = it.take(20) }, "Подъезд", Modifier.weight(1f))
            }
            Text("Вид работ", color = p.ink, fontSize = 17.sp)
            SecondaryButton(workTypeId?.let { session.workTypeTitle(it) } ?: "Выбрать вид работ", onClick = { pickWorkType = true },
                modifier = Modifier.testTag("create_work_type"))
            StaffTextField(title, { title = it.take(500) }, "Что случилось (коротко)", Modifier.testTag("create_title"))
            StaffTextField(description, { description = it.take(2000) }, "Подробности", singleLine = false, minLines = 2)
            StaffTextField(phone, { phone = it.filter { c -> c.isDigit() || c in "+ ()-" }.take(32) }, "Телефон заявителя",
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone))
            if (error != null) ErrorText(error!!)
        }
        Column(Modifier.fillMaxWidth().background(p.surface).padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            BusyButton("Создать задачу", busy, form.ready, "create_submit") {
                busy = true; error = null
                scope.launch {
                    val task = NewTask(workTypeId!!, title, description, house?.id, form.address, premise, entrance, phone)
                    runCatching { session.create(task) }
                        .onSuccess(onCreated)
                        .onFailure { e -> if (e is ApiError && e.signedOut) onSignedOut() else error = e.message }
                    busy = false
                }
            }
            SecondaryButton("Отмена", onClick = onCancel, enabled = !busy)
        }
    }
    if (pickWorkType) ClassifySheet(session, busy = false, onDismiss = { pickWorkType = false }) { id ->
        if (title.isBlank() || title == session.workTypeTitle(workTypeId)) title = session.workTypeTitle(id)
        workTypeId = id; pickWorkType = false
    }
}

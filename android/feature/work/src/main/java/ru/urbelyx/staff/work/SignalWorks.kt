package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import ru.urbelyx.staff.design.StaffLanguage
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.SignalWork
import ru.urbelyx.staff.network.StaffSignal

private const val SHOWN = 3

/** Кто делает работу. Принявший сигнал организует, а делает исполнитель — на карточке видны оба. */
@Composable
internal fun SignalWorks(signal: StaffSignal) {
    val list = crews(signal)
    if (list.isEmpty()) return
    val now = StaffLanguage.clock()
    Column(Modifier.testTag("signal_works_${signal.id}"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("Кто делает", color = staffPalette.muted, fontSize = 13.sp)
        list.forEach { CrewLines(signal.id, it, now) }
    }
}

@Composable
private fun CrewLines(signalId: String, crew: Crew, now: Instant) {
    val p = staffPalette
    var full by rememberSaveable(signalId, crew.key) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        crew.title?.let { Text(it, color = p.ink, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold) }
        if (crew.busy.isEmpty()) {
            Text("Никто не назначен", color = if (crew.main) p.danger else p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
            Text(crew.freeServices, color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
            return@Column
        }
        (if (full) crew.busy else crew.busy.take(SHOWN)).forEach { WorkLine(it, now) }
        if (crew.busy.size > SHOWN) TextButton(onClick = { full = !full }, contentPadding = PaddingValues(0.dp), modifier = Modifier.heightIn(min = 48.dp).testTag("signal_works_more_$signalId")) {
            Text(if (full) "Скрыть" else "Ещё ${crew.busy.size - SHOWN}", color = p.accent, fontSize = 14.sp)
        }
        if (crew.free.isNotEmpty()) Text("Об этом же ещё ${OutageTexts.reports(crew.free.size)} без исполнителя", color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

@Composable
private fun WorkLine(work: SignalWork, now: Instant) {
    val p = staffPalette
    Column {
        Text("${work.assigneeName ?: "Исполнитель назначен"}, ${crewState(work, now)}", color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
        if (work.away) Text("Сейчас отсутствует", color = p.danger, fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        Text(listOfNotNull("№${work.taskNumber}", work.serviceName, work.lastActionAt?.let { "последнее действие ${shortWhen(it, now)}" }).joinToString(" · "), color = p.muted, fontSize = 13.sp, lineHeight = 18.sp)
    }
}

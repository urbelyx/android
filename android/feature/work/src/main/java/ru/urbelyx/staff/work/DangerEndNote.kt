package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.DangerEnd

/** «Пахнет газом» в описании остаётся и после того, как опасность сняли: здесь видно, что сняли, кто и когда. */
@Composable
internal fun DangerEndNote(ends: List<DangerEnd>) {
    val p = staffPalette
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.accentSoft).padding(14.dp).testTag("task_danger_ends"), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        ends.forEach { end ->
            Text("${if (end.resolved) "Авария устранена" else "Не авария"}: ${end.titles.joinToString(", ")}", color = p.ink, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Text("${end.by} · ${formatWorkDeadline(end.at)}", color = p.muted, fontSize = 13.sp)
        }
    }
}

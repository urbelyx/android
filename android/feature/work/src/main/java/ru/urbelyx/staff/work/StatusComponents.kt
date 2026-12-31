package ru.urbelyx.staff.work

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import ru.urbelyx.staff.design.ui.staffPalette
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.StaffInfoBlock
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StaffStatusTag
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.design.StaffLanguage
import androidx.compose.ui.res.stringResource

@Composable
fun formatWorkDeadline(value: String): String = StaffLanguage.dateTime(LocalContext.current, value)

@Composable
fun InfoBlock(label: String, value: String) {
    StaffInfoBlock(label, value)
}

@Composable
fun StatusPill(status: String) {
    val tone = when (status) {
        "new" -> StatusTone.INFO
        "in_progress" -> StatusTone.ACTIVE
        "needs_clarification" -> StatusTone.WARNING
        "awaiting_review" -> StatusTone.REVIEW
        "closed", "completed" -> StatusTone.SUCCESS
        else -> StatusTone.NEUTRAL
    }
    StaffStatusTag(stringResource(StaffLanguage.statusResource(status)), tone)
}

@Composable
fun ErrorMessage(text: String) {
    StaffMessage(text, StatusTone.DANGER)
}

@Composable
fun SuccessMessage(text: String) {
    StaffMessage(text, StatusTone.SUCCESS)
}

/**
 * Ответ на нажатие закреплён под списком: его видно при любой прокрутке, а кнопки карточки он не сдвигает.
 * Прочитанное убирают крестиком; новое нажатие начинает с чистого места само.
 */
@Composable
internal fun PinnedMessages(error: String?, saved: String?, alarmNotSent: (@Composable () -> Unit)? = null) {
    // «Тревога не ушла» закреплена первой: зелёное «Сохранено» рядом с ней успокаивало бы и отнимало место у карточки.
    if (alarmNotSent != null) Box(Modifier.fillMaxWidth().background(staffPalette.canvas).padding(horizontal = 16.dp, vertical = 8.dp)) { alarmNotSent() }
    val notice = saved.takeIf { alarmNotSent == null }
    var hidden by remember(error, notice) { mutableStateOf(false) }
    if (hidden || error == null && notice == null) return
    Row(Modifier.fillMaxWidth().background(staffPalette.canvas).padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp).testTag("pinned_message"), verticalAlignment = Alignment.CenterVertically) {
        // Крупный шрифт и длинный отказ: текст листается внутри и не закрывает карточку целиком.
        Column(Modifier.weight(1f).heightIn(max = 200.dp).verticalScroll(rememberScrollState()).semantics { liveRegion = LiveRegionMode.Polite }, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (error != null) ErrorMessage(error)
            if (notice != null) SuccessMessage(notice)
        }
        IconButton(onClick = { hidden = true }, modifier = Modifier.size(48.dp).testTag("pinned_message_close")) {
            Icon(Icons.Filled.Close, "Скрыть сообщение", tint = staffPalette.muted)
        }
    }
}

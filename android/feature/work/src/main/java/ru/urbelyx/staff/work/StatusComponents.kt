package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.Column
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

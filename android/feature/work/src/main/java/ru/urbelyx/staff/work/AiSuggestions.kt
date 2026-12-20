package ru.urbelyx.staff.work

import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.AiSuggestion

/**
 * Подсказка ИИ-инженера «Да / Нет» (Core docs/ai-suggestions.md): один вид плашки для всех видов подсказок —
 * текст и две кнопки. ИИ только предлагает; изменение делает Core после «Да», если заявка не изменилась.
 * `pending` — ответ сохранён на телефоне и ждёт связи: кнопки скрыты.
 */
@Composable
fun AiSuggestionCard(
    suggestion: AiSuggestion,
    pending: Boolean,
    enabled: Boolean,
    onAccept: () -> Unit,
    onReject: () -> Unit,
    onOpenApplication: (() -> Unit)? = null,
) {
    val p = staffPalette
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(p.accentSoft).padding(16.dp).testTag("ai_suggestion_${suggestion.id}"),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(suggestion.title, color = p.accent, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Text(suggestion.text, color = p.ink, fontSize = 15.sp, lineHeight = 21.sp)
        onOpenApplication?.let { open ->
            TextButton(onClick = open, modifier = Modifier.testTag("ai_open_${suggestion.id}")) { Text("Заявка ${suggestion.applicationNumber}", color = p.accent) }
        }
        if (pending) {
            Text("⏳ Ответ сохранён на телефоне. Отправим, когда появится связь.", color = p.warning, fontSize = 13.sp, modifier = Modifier.testTag("ai_pending_${suggestion.id}"))
        } else Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min).padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onAccept, enabled = enabled, modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).testTag("ai_accept_${suggestion.id}"),
                shape = RoundedCornerShape(12.dp), colors = ButtonDefaults.buttonColors(containerColor = p.accent)) { Text(suggestion.acceptLabel, textAlign = TextAlign.Center) }
            OutlinedButton(onClick = onReject, enabled = enabled, modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 48.dp).testTag("ai_reject_${suggestion.id}"),
                shape = RoundedCornerShape(12.dp), border = androidx.compose.foundation.BorderStroke(1.dp, p.line),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = p.surface)) { Text(suggestion.rejectLabel, color = p.ink, textAlign = TextAlign.Center) }
        }
    }
}

/** Понятный итог ответа Core на «Да / Нет». */
fun aiDecisionNotice(status: String, accepted: Boolean): String = when (status) {
    "accepted" -> "Готово: изменение внесено в заявку."
    "rejected" -> "Подсказка отклонена, заявка не менялась."
    "outdated" -> "Заявку уже изменили: подсказка устарела, ничего не менялось."
    else -> if (accepted) "Ответ «да» отправлен." else "Ответ «нет» отправлен."
}

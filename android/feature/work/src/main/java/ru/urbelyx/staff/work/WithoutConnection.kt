package ru.urbelyx.staff.work

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay
import ru.urbelyx.staff.design.StaffMessage
import ru.urbelyx.staff.design.StatusTone
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.offline.PendingItem
import ru.urbelyx.staff.offline.PendingSummary
import ru.urbelyx.staff.offline.StaffCard

/** Обычная отправка занимает секунды; не ушло за это время, значит, человек должен об этом знать. */
private const val WORDS_WAIT_MS = 5_000L

/** Слова, в которых могла быть опасность: людей по ним зовёт только ядро, а пока они в телефоне, никто не едет. */
private val WITH_WORDS = setOf(PendingItem.Kind.WORKER_PROGRESS, PendingItem.Kind.WORKER_COMPLETION, PendingItem.Kind.REVIEW_RETURN)

/** С какого времени слова по этой заявке ждут отправки; null — всё ушло. Отклонённое сервером сюда не входит: он эти слова прочитал. */
internal fun wordsWaitingSince(summary: PendingSummary, applicationId: Long?): Long? =
    summary.items.filter { it.applicationId == applicationId && (it.kind in WITH_WORDS || it.saidWords) && it.problem == null }.minOfOrNull { it.createdAt }

/** Слова по заявке застряли на телефоне: нет сети или отправка затянулась. */
@Composable
internal fun rememberWordsStuck(summary: PendingSummary, applicationId: Long?, offline: Boolean): Boolean {
    val since = wordsWaitingSince(summary, applicationId)
    var late by remember(since) { mutableStateOf(since != null && System.currentTimeMillis() - since >= WORDS_WAIT_MS) }
    LaunchedEffect(since) {
        if (since != null && !late) { delay((WORDS_WAIT_MS - (System.currentTimeMillis() - since)).coerceIn(0, WORDS_WAIT_MS)); late = true }
    }
    return since != null && (offline || late)
}

/**
 * Об опасности звонят: без связи приложение никого не позовёт. [stuck] — слова уже набраны, но остались на телефоне.
 * Угадывать опасность в словах не пытаемся: это делает ядро, а здесь человек должен позвонить сам.
 */
@Composable
internal fun DangerByPhone(stuck: Boolean, departmentPhone: String, modifier: Modifier = Modifier) {
    val p = staffPalette
    val context = LocalContext.current
    // С крупным шрифтом трубка отнимает место, и «Служба» рвётся посередине слова.
    val call = Icons.Filled.Call.takeIf { LocalDensity.current.fontScale < 1.5f }
    fun dial(number: String) {
        runCatching { context.startActivity(Intent(Intent.ACTION_DIAL, Uri.fromParts("tel", number.filter { it.isDigit() || it == '+' }, null))) }
    }
    Column(
        modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.danger.copy(alpha = .1f)).padding(12.dp).testTag(if (stuck) "alarm_not_sent" else "danger_by_phone"),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(if (stuck) "Тревога не ушла. Опасно? Позвоните." else "Об опасности сообщайте звонком: без связи тревога из приложения не уйдёт.",
            color = p.danger, fontSize = 15.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton("112", onClick = { dial("112") }, modifier = Modifier.weight(1f).testTag("dial_112"), icon = call, height = 48.dp)
            if (departmentPhone.isNotBlank()) SecondaryButton("Служба", onClick = { dial(departmentPhone) }, modifier = Modifier.weight(1f).testTag("dial_service"), icon = call, height = 48.dp)
        }
    }
}

/** Верх карточки заявки без связи: на какое время эти данные и куда звонить при опасности. */
@Composable
internal fun SavedCardNotice(savedAt: Long, whole: Boolean, stuck: Boolean, departmentPhone: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StaffMessage("Нет связи. Заявка показана на ${dataTime(savedAt)}." + if (whole) "" else " Отчёты и история откроются со связью.", StatusTone.WARNING)
        if (!stuck) DangerByPhone(stuck = false, departmentPhone = departmentPhone)
    }
}

/** «14:05», а не сегодня — «30.12, 14:05». */
internal fun dataTime(at: Long, now: Long = System.currentTimeMillis(), zone: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(at).atZone(zone)
    val today = time.toLocalDate() == Instant.ofEpochMilli(now).atZone(zone).toLocalDate()
    return time.format(DateTimeFormatter.ofPattern(if (today) "HH:mm" else "dd.MM, HH:mm"))
}

/** Что показать без связи, если об одной заявке телефон знает несколько раз: новее та, у которой больше версия. При равных лучше полная. */
internal fun newestCard(vararg known: StaffCard?): StaffCard? =
    known.filterNotNull().maxWithOrNull(compareBy<StaffCard> { it.application.version ?: 0 }.thenBy { it.whole }.thenBy { it.savedAt })

/** Решение по заявке осталось на телефоне: вместо кнопок человек видит, что именно ждёт отправки. */
@Composable
internal fun DecisionWaiting(item: PendingItem) {
    val p = staffPalette
    Text("${item.label}. Ждёт отправки.",
        Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(p.muted.copy(alpha = .12f)).padding(14.dp).testTag("decision_waiting"),
        color = p.ink, fontSize = 15.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold)
}

/** Выход, когда на телефоне осталось неотправленное. [waiting] читает очередь только здесь; пока спрашивали, всё ушло — окно закрывается само. */
@Composable
internal fun SignOutWarning(asked: Boolean, waiting: () -> Int, onStay: () -> Unit, onSignOut: () -> Unit) {
    val left = waiting()
    LaunchedEffect(asked, left) { if (asked && left == 0) onStay() }
    if (asked && left > 0) AlertDialog(
        onDismissRequest = onStay,
        title = { Text("Не всё отправлено") },
        text = { Text("На телефоне осталось: $left. После выхода это уйдёт, только когда вы снова войдёте на этом телефоне. Если там об опасности, позвоните 112.") },
        confirmButton = { TextButton(onClick = onSignOut, modifier = Modifier.testTag("logout_anyway")) { Text("Выйти") } },
        dismissButton = { TextButton(onClick = onStay) { Text("Остаться") } },
    )
}

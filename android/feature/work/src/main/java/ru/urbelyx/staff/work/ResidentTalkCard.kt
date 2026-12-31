package ru.urbelyx.staff.work

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.staff.design.ui.Panel
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.staffPalette
import ru.urbelyx.staff.network.ResidentMessage
import ru.urbelyx.staff.network.ResidentTalk

/** Загрузка переписки: `talk` — что пришло (null — переписки нет или ещё грузится), `failed` — не удалось, `retry` — повторить. */
class ResidentTalkState internal constructor(val talk: ResidentTalk?, val failed: Boolean, val retry: () -> Unit) {
    val visible: Boolean get() = talk != null || failed
}

/** Переписка по открытой заявке. `applicationId` = null — заявка не из чата, запроса нет. `refresh` меняется — загрузить заново. */
@Composable
fun rememberResidentTalk(applicationId: Long?, refresh: Int, load: suspend (Long) -> ResidentTalk?): ResidentTalkState {
    var talk by remember(applicationId) { mutableStateOf<ResidentTalk?>(null) }
    var failed by remember(applicationId) { mutableStateOf(false) }
    var attempt by remember(applicationId) { mutableStateOf(0) }
    LaunchedEffect(applicationId, refresh, attempt) {
        if (applicationId == null) return@LaunchedEffect
        try {
            talk = withContext(Dispatchers.IO) { load(applicationId) }
            failed = false
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            // Уже показанную переписку не убираем: старые сообщения полезнее пустого места.
            failed = talk == null
        }
    }
    return ResidentTalkState(talk, failed) { attempt++ }
}

/** «Переписка с жителем» в карточке заявки: его сообщения и фото, ответы сотрудников, оценка. `onRead` = null — у роли нет права. */
@Composable
fun ResidentTalkCard(state: ResidentTalkState, enabled: Boolean, loadPhoto: suspend (photoId: String, small: Boolean) -> ByteArray, onRead: (() -> Unit)?) {
    val p = staffPalette
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Panel {
        Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).testTag("resident_talk"), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Переписка с жителем", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            val talk = state.talk
            if (talk == null) {
                Text("Сообщения жителя не загрузились.", color = p.muted, fontSize = 14.sp)
                SecondaryButton("Повторить", onClick = state.retry, height = 48.dp)
            } else {
                talk.messages.forEach { Message(it, loadPhoto) { id -> opened = id } }
                talk.score?.let { Rating(it, talk.scoreComment) }
                if (talk.waiting && onRead != null) SecondaryButton("Прочитано", onClick = onRead, enabled = enabled, height = 48.dp, modifier = Modifier.testTag("resident_talk_read"))
            }
        }
    }
    opened?.let { id -> BigPhoto(id, "Фото от жителя", loadPhoto) { opened = null } }
}

@Composable
private fun Bubble(own: Boolean, content: @Composable () -> Unit) {
    val p = staffPalette
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(if (own) p.accentSoft else p.muted.copy(alpha = .1f)).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) { content() }
}

@Composable
private fun Message(message: ResidentMessage, loadPhoto: suspend (String, Boolean) -> ByteArray, onOpen: (String) -> Unit) {
    val p = staffPalette
    Bubble(own = !message.fromResident) {
        val who = if (message.fromResident) "Житель" else message.authorName.ifBlank { "Сотрудник" }
        Text("$who · ${formatWorkDeadline(message.createdAt)}", color = p.muted, fontSize = 13.sp)
        val text = if (message.callRequest) "Просит связаться с ним по этой заявке." else message.text
        if (text.isNotBlank()) Text(text, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
        if (message.photoIds.isNotEmpty()) Thumbnails(message.photoIds, "Фото от жителя", loadPhoto, onOpen)
    }
}

@Composable
private fun Thumbnails(photoIds: List<String>, description: String, loadPhoto: suspend (String, Boolean) -> ByteArray, onOpen: (String) -> Unit) {
    val p = staffPalette
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        photoIds.forEachIndexed { index, id ->
            val photo = rememberPhoto(id, small = true, loadPhoto)
            Box(Modifier.size(96.dp).clip(RoundedCornerShape(10.dp)).background(p.line)
                .clickable(onClickLabel = "Открыть фото ${index + 1}") { onOpen(id) }, contentAlignment = Alignment.Center) { Photo(photo, ContentScale.Crop, description) }
        }
    }
}

/** Ряд снимков с просмотром на весь экран: в отчёте работника — тот же вид, что в переписке с жителем. */
@Composable
internal fun PhotoStrip(photoIds: List<String>, description: String, loadPhoto: suspend (String, Boolean) -> ByteArray) {
    var opened by rememberSaveable { mutableStateOf<String?>(null) }
    Thumbnails(photoIds, description, loadPhoto) { opened = it }
    opened?.let { id -> BigPhoto(id, description, loadPhoto) { opened = null } }
}

@Composable
private fun Rating(score: Int, comment: String) {
    val p = staffPalette
    Bubble(own = false) {
        Text("Оценка жителя: $score из 5", color = if (score <= 3) p.danger else p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
        if (comment.isNotBlank()) Text(comment, color = p.ink, fontSize = 16.sp, lineHeight = 22.sp)
    }
}

private sealed interface PhotoState {
    data object Loading : PhotoState
    data object Failed : PhotoState
    class Ready(val image: ImageBitmap) : PhotoState
}

@Composable
private fun rememberPhoto(id: String, small: Boolean, loadPhoto: suspend (String, Boolean) -> ByteArray): PhotoState =
    produceState<PhotoState>(PhotoState.Loading, id, small) {
        value = try {
            withContext(Dispatchers.IO) {
                val bytes = loadPhoto(id, small)
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.asImageBitmap()
            }?.let { PhotoState.Ready(it) } ?: PhotoState.Failed
        } catch (failure: CancellationException) {
            throw failure
        } catch (_: Exception) {
            PhotoState.Failed
        }
    }.value

@Composable
private fun Photo(state: PhotoState, scale: ContentScale, description: String) {
    val p = staffPalette
    when (state) {
        is PhotoState.Ready -> Image(state.image, description, Modifier.fillMaxWidth(), contentScale = scale)
        PhotoState.Loading -> Text("…", color = p.muted, fontSize = 13.sp)
        PhotoState.Failed -> Text("Нет фото", color = p.muted, fontSize = 13.sp)
    }
}

@Composable
private fun BigPhoto(id: String, description: String, loadPhoto: suspend (String, Boolean) -> ByteArray, onClose: () -> Unit) {
    val p = staffPalette
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxWidth().background(p.surface).padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f, fill = false)) { Photo(rememberPhoto(id, small = false, loadPhoto), ContentScale.Fit, description) }
            SecondaryButton("Закрыть", onClick = onClose, height = 48.dp)
        }
    }
}

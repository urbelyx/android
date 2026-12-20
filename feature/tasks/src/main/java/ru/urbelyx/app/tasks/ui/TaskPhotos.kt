package ru.urbelyx.app.tasks.ui

import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import ru.urbelyx.app.design.ui.Panel
import ru.urbelyx.app.design.ui.SecondaryButton
import ru.urbelyx.app.design.ui.staffPalette
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskPhoto
import ru.urbelyx.app.network.ApiError
import ru.urbelyx.app.tasks.PhotoPrep
import ru.urbelyx.app.tasks.SignedIn
import ru.urbelyx.app.tasks.TaskActions
import java.io.File

private const val MAX_PHOTOS = 10

/** Фото к задаче: снимки, «Снять» и «Из галереи» исполнителю, пока задача назначена или в работе. Жителям фото не уходят. */
@Composable
internal fun PhotosPanel(session: SignedIn, task: Task, onChanged: () -> Unit, onSignedOut: () -> Unit) {
    val canEdit = TaskActions.canEditPhotos(session.me, task)
    if (!canEdit && task.photoCount == 0) return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var photos by remember(task.id) { mutableStateOf<List<TaskPhoto>?>(null) }
    var thumbs by remember(task.id) { mutableStateOf(mapOf<String, ImageBitmap>()) }
    var reload by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableStateOf<TaskPhoto?>(null) }
    var shot by rememberSaveable { mutableStateOf<String?>(null) }

    fun failed(e: Throwable) { if (e is ApiError && e.signedOut) onSignedOut() else error = e.message ?: "Не получилось" }
    fun upload(uri: Uri, temporary: Boolean) = scope.launch {
        busy = true; error = null
        runCatching {
            val jpeg = withContext(Dispatchers.IO) { PhotoPrep.jpeg(context.contentResolver, uri) }
            session.addPhoto(task.id, jpeg)
        }.onSuccess { reload++; onChanged() }.onFailure(::failed)
        if (temporary) withContext(Dispatchers.IO) { runCatching { context.contentResolver.delete(uri, null, null) } }
        busy = false
    }
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { upload(it, false) } }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        shot?.let { Uri.parse(it) }?.let { uri -> if (ok) upload(uri, true) else context.contentResolver.delete(uri, null, null) }
        shot = null
    }

    LaunchedEffect(task.id, task.photoCount, reload) {
        runCatching { session.photos(task.id) }.onSuccess { list ->
            photos = list
            list.filter { it.id !in thumbs }.forEach { photo ->
                runCatching { session.photo(task.id, photo.id) }.getOrNull()
                    ?.let { bytes -> withContext(Dispatchers.Default) { PhotoPrep.thumbnail(bytes, 256) } }
                    ?.let { thumbs = thumbs + (photo.id to it.asImageBitmap()) }
            }
        }.onFailure(::failed)
    }

    val p = staffPalette
    val count = photos?.size ?: task.photoCount
    Panel {
        Text("Фото ($count из $MAX_PHOTOS)", color = p.ink, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 6.dp))
        photos?.takeIf { it.isNotEmpty() }?.let { list ->
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 8.dp).testTag("photo_list")) {
                items(list, key = { it.id }) { photo -> Thumb(thumbs[photo.id]) { opened = photo } }
            }
        }
        error?.let { ErrorText(it) }
        if (canEdit && count < MAX_PHOTOS) Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SecondaryButton(if (busy) "Отправляем…" else "Снять", onClick = {
                val uri = newShot(context); shot = uri.toString(); camera.launch(uri)
            }, enabled = !busy, height = 48.dp, modifier = Modifier.weight(1f).testTag("photo_camera"))
            SecondaryButton("Из галереи", onClick = {
                gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            }, enabled = !busy, height = 48.dp, modifier = Modifier.weight(1f).testTag("photo_gallery"))
        }
    }
    opened?.let { photo ->
        PhotoViewer(session, task, photo, canRemove = canEdit && photo.authorId == session.me.userId, onClose = { opened = null }) {
            opened = null; reload++; onChanged()
        }
    }
}

@Composable
private fun Thumb(image: ImageBitmap?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(10.dp)
    Box(Modifier.size(84.dp).clip(shape).background(staffPalette.line).clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (image != null) Image(image, "Фото", Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    }
}

/** Снимок целиком. Окно защищено от снимков экрана, как и всё приложение. */
@Composable
private fun PhotoViewer(session: SignedIn, task: Task, photo: TaskPhoto, canRemove: Boolean, onClose: () -> Unit, onRemoved: () -> Unit) {
    val scope = rememberCoroutineScope()
    var image by remember(photo.id) { mutableStateOf<ImageBitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(photo.id) {
        runCatching { session.photo(task.id, photo.id) }
            .mapCatching { bytes -> withContext(Dispatchers.Default) { PhotoPrep.thumbnail(bytes, 2000) } }
            .onSuccess { image = it?.asImageBitmap() }.onFailure { error = it.message }
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, securePolicy = SecureFlagPolicy.SecureOn)) {
        Column(Modifier.fillMaxSize().background(Color.Black).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                image?.let { Image(it, "Фото", Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                error?.let { Text(it, color = Color.White) }
            }
            photo.authorName?.let { Text("Снял: $it", color = Color.White.copy(alpha = .8f), fontSize = 14.sp) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (canRemove) SecondaryButton("Убрать фото", onClick = {
                    scope.launch { runCatching { session.deletePhoto(task.id, photo.id) }.onSuccess { onRemoved() }.onFailure { error = it.message } }
                }, height = 48.dp, modifier = Modifier.weight(1f).testTag("photo_remove"))
                SecondaryButton("Закрыть", onClick = onClose, height = 48.dp, modifier = Modifier.weight(1f))
            }
        }
    }
}

/** Временный файл для снимка с камеры в папке приложения; после отправки удаляется. */
private fun newShot(context: Context): Uri {
    val dir = File(context.cacheDir, "photos").apply { mkdirs() }
    val file = File.createTempFile("shot", ".jpg", dir)
    return FileProvider.getUriForFile(context, context.packageName + ".photos", file)
}

package ru.urbelyx.staff.work

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.urbelyx.staff.design.R
import ru.urbelyx.staff.design.ui.SecondaryButton
import ru.urbelyx.staff.design.ui.staffPalette

/** «Снять фото» и «Выбрать фото» для отчёта по одной заявке: у работника и у мастера за своей работой. */
internal class PhotoPicker(val shoot: () -> Unit, val choose: () -> Unit)

/**
 * Вызывать на уровне экрана, а не внутри прокручиваемой строки: ответ камеры приходит и после выгрузки приложения.
 * Снимок забирается по записке, а не по флагу камеры (некоторые камеры возвращают «нет», хотя файл записан).
 * Пустой файл записка удаляет сама.
 */
@Composable
internal fun rememberPhotoPicker(taskId: Long, createCapture: (Long) -> Uri?, takePending: (Long) -> Uri?, onPicked: (Long, List<Uri>) -> Unit): PhotoPicker {
    val context = LocalContext.current
    val gallery = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { onPicked(taskId, it.take(8)) }
    val camera = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { _ -> takePending(taskId)?.let { onPicked(taskId, listOf(it)) } }
    // Android выгрузил приложение, пока была открыта камера: экран заявки открылся заново — забрать снимок, если он есть.
    LaunchedEffect(taskId) { takePending(taskId)?.let { onPicked(taskId, listOf(it)) } }
    return PhotoPicker(
        shoot = {
            val uri = createCapture(taskId)
            if (uri == null) Toast.makeText(context, context.getString(R.string.staff_camera_unavailable), Toast.LENGTH_LONG).show() else camera.launch(uri)
        },
        choose = { gallery.launch("image/*") },
    )
}

/**
 * Кнопки фото и всё, что с фото не так, прямо под ними. [ready] — сколько снимков действительно уйдёт с отчётом:
 * выбранный, но не открывшийся файл в счёт не идёт. [problem] — что не открылось из выбранного сейчас.
 */
@Composable
internal fun PhotoButtons(picker: PhotoPicker, enabled: Boolean, ready: Int, failed: Int = 0, problem: String? = null) {
    val p = staffPalette
    Column {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SecondaryButton(stringResource(R.string.staff_take_photo), onClick = picker.shoot, enabled = enabled, modifier = Modifier.weight(1f).testTag("worker_take_photo"), height = 50.dp)
            SecondaryButton(if (ready == 0) stringResource(R.string.staff_choose_photos) else stringResource(R.string.staff_selected_photos, ready),
                onClick = picker.choose, enabled = enabled, modifier = Modifier.weight(1f).testTag("worker_add_photos"), height = 50.dp)
        }
        if (problem != null) Text(problem, Modifier.padding(top = 8.dp).testTag("photo_problem"), color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
        if (failed > 0) Text("Не сохранилось фото: $failed. Снимите ещё раз, отчёт уйдёт без него.", Modifier.padding(top = 8.dp), color = p.danger, fontSize = 14.sp, lineHeight = 20.sp)
        if (ready > 0) Text(stringResource(R.string.staff_photo_upload_note), Modifier.padding(top = 8.dp), color = p.muted, fontSize = 13.sp)
    }
}

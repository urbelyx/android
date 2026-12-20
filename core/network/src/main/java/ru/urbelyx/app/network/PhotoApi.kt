package ru.urbelyx.app.network

import ru.urbelyx.app.model.TaskPhoto

/** Фото задачи по договору 0.11.0. Тело — сам снимок (не форма), до 8 МБ, не больше 10 на задачу. */
fun PlatformApi.photos(token: String, taskId: String): List<TaskPhoto> =
    call("GET", "/tasks/${taskId.path()}/photos", token).items { it.toPhoto() }

/** Сам снимок. */
fun PlatformApi.photo(token: String, taskId: String, photoId: String): ByteArray =
    callBytes("GET", "/tasks/${taskId.path()}/photos/${photoId.path()}", token, null, null).body

/** Приложить снимок: [jpeg] — уже уменьшенный JPEG. Ключ операции не даёт задвоить снимок при повторе. */
fun PlatformApi.addPhoto(token: String, taskId: String, jpeg: ByteArray, key: String = PlatformApi.newOperationKey()): TaskPhoto {
    val response = callBytes("POST", "/tasks/${taskId.path()}/photos", token, jpeg, "image/jpeg", key)
    return org.json.JSONObject(response.body.toString(Charsets.UTF_8)).toPhoto()
}

fun PlatformApi.deletePhoto(token: String, taskId: String, photoId: String) {
    callBytes("DELETE", "/tasks/${taskId.path()}/photos/${photoId.path()}", token, null, null)
}

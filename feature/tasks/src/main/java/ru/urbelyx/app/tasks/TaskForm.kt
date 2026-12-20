package ru.urbelyx.app.tasks

/** Проверка формы новой задачи — те же обязательные поля, что в договоре (`TaskCreate`). */
data class TaskForm(val workTypeId: String?, val title: String, val address: String) {
    val ready: Boolean get() = workTypeId != null && title.isNotBlank() && address.trim().isNotEmpty()
}

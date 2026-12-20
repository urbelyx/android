package ru.urbelyx.staff.network

import org.json.JSONObject

/** История и отчёты задачи ядра в виде, который показывает карточка заявки. */
internal object CoreReports {

    fun label(action: String, row: JSONObject): String = when (action) {
        "created" -> "Заявка создана"
        "assign" -> "Назначен исполнитель" + (row.coreText("assigneeName")?.let { ": $it" } ?: "")
        "take" -> "Исполнитель взял заявку"
        "start" -> "Взята в работу"
        "complete" -> "Отчёт о выполнении"
        "confirm" -> "Выполнение подтверждено"
        "return" -> "Возвращена на доработку"
        "resolve" -> "Закрыта без выезда"
        "transfer" -> "Передана в службу" + (row.coreText("serviceName")?.let { ": $it" } ?: "")
        "cancel" -> "Отменена"
        "classify" -> "Изменён вид работ"
        "escalate" -> "Передана выше"
        "note" -> "Промежуточный отчёт"
        "photo_added" -> "Добавлено фото"
        "photo_removed" -> "Убрано фото"
        else -> "Изменена"
    }

    /**
     * Отчёты: каждая отметка «выполнено» — отдельный отчёт. Последний — на проверке (задача done) или принят (closed);
     * предыдущие — возвращены, с причиной из следующей записи возврата. Фото ядро хранит у задачи — показываем у последнего.
     */
    fun reports(task: JSONObject, notes: List<JSONObject>, photos: List<JSONObject>): List<StaffCompletionReport> {
        val sorted = notes.sortedBy { it.optString("createdAt") }
        val completes = sorted.filter { it.optString("kind") == "complete" }
        val status = task.optString("status")
        return completes.mapIndexed { index, note ->
            val last = index == completes.lastIndex
            val returned = sorted.firstOrNull { it.optString("kind") == "return" && it.optString("createdAt") > note.optString("createdAt") }
            val state = when {
                returned != null -> "returned"
                last && status == "done" -> "pending"
                last && status == "closed" -> "accepted"
                else -> "pending"
            }
            StaffCompletionReport(
                id = CoreIds.number(note.getString("id")),
                result = note.optString("text"),
                state = state,
                reportedAt = note.optString("createdAt"),
                workerName = note.coreText("authorName").orEmpty(),
                reviewedAt = returned?.optString("createdAt") ?: if (state == "accepted") task.coreText("closedAt") else null,
                reviewerName = returned?.coreText("authorName"),
                reviewNote = returned?.coreText("text"),
                attachments = if (!last) emptyList() else photos.map { photo ->
                    StaffReportAttachment(CoreIds.number(photo.getString("id")), photo.optString("createdAt"), 0, 0, photo.optLong("sizeBytes"), true)
                },
            )
        }.reversed()
    }
}

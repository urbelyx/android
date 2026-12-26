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
        "wait" -> "Отложена: " + waitWords(row.coreText("reason"), row.coreText("waitUntil"))
        "wait_ended" -> when (row.coreText("reason")) {
            "expired" -> "Пришёл день возврата"
            "danger" -> "Больше не ждёт: началась авария"
            else -> "Больше не ждёт"
        }
        "note" -> "Промежуточный отчёт"
        "photo_added" -> "Добавлено фото"
        "photo_removed" -> "Убрано фото"
        "resident_reply" -> "Ответ жителю"
        "resident_message" -> "Житель написал по заявке"
        "resident_rated" -> "Житель оценил работу"
        "report_received" -> "Пришёл отчёт работника"
        "report_held" -> "Отчёт сохранён, ждёт решения"
        "report_confirmed" -> "Работник подтвердил отчёт"
        "report_other_work" -> "Работник сделал другое"
        "report_moved" -> "Отчёт передан вместе с заявкой"
        "report_opinion" -> "Заключение по отчёту"
        "report_taken" -> "Отчёт взяли на разбор"
        "report_accepted" -> "Отчёт принят"
        "report_rejected" -> "Отчёт не принят"
        "report_recheck" -> "Назначена повторная проверка"
        "report_replaced" -> "Отчёт заменён исправленным"
        else -> if (action.startsWith("report_")) "Отчёт с телефона" else "Изменена"
    }

    /**
     * Отчёты: каждая отметка «выполнено» — отдельный отчёт. Последний — на проверке (задача done) или принят (closed);
     * предыдущие — возвращены, с причиной из следующей записи возврата. Фото — у своего отчёта (noteId).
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
                // Фото привязано к отчёту (noteId); фото без отчёта — у последнего.
                attachments = photos.filter { photo -> photo.coreText("noteId")?.let { it == note.getString("id") } ?: last }.map { photo ->
                    StaffReportAttachment(CoreIds.number(photo.getString("id")), photo.optString("createdAt"), photo.optInt("width"), photo.optInt("height"), photo.optLong("sizeBytes"), true)
                },
            )
        }.reversed()
    }
}

package ru.urbelyx.staff.network

import org.json.JSONObject
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** История и отчёты задачи ядра в виде, который показывает карточка заявки. */
internal object CoreReports {
    private val WRITTEN = DateTimeFormatter.ofPattern("dd.MM в HH:mm")


    fun label(action: String, row: JSONObject): String = when (action) {
        "created" -> "Заявка создана"
        "assign" -> "Назначен исполнитель" + (row.coreText("assigneeName")?.let { ": $it" } ?: "")
        "take" -> "Исполнитель взял заявку"
        "start" -> "Взята в работу"
        "complete" -> "Отчёт о выполнении"
        "confirm" -> "Выполнение подтверждено"
        "return" -> "Возвращена на доработку"
        "resolve" -> "Закрыта без выезда"
        "transfer" -> "Передана в службу" + service(row)
        "cancel" -> "Отменена"
        "classify" -> "Изменён вид работ"
        "escalate" -> "Не взяли вовремя, поднята выше"
        "referral" -> "Отдана другой организации"
        "partner_work" -> "Работу отдали другой организации" + (row.coreText("reason")?.let { ": $it" } ?: "")
        "partner_work_ended" -> when (row.coreText("reason")) {
            "finished" -> "Другая организация закончила"
            "refused" -> "Другая организация отказалась"
            "silent" -> "Другая организация не отвечает"
            else -> "Другая организация больше не работает"
        }
        "edit" -> "Исправлено: " + edited(row)
        "split" -> "Отделена вторая заявка" + (row.coreText("reason")?.let { ": $it" } ?: "")
        "complexity" -> "Поправлена сложность"
        "offer_note" -> "Изменены слова для работника"
        "handover_request" -> "Просьба передать" + service(row)
        "handover_decline" -> "Служба отказалась" + service(row)
        "handover_dispute" -> "Нет ответа в срок, решает диспетчер"
        "handover_withdraw" -> "Просьба о передаче отозвана"
        "handover_keep" -> "Диспетчер оставил у прежней службы"
        "handover_close" -> "Просьба о передаче закрыта вместе с заявкой"
        "outage_check" -> "Похожа на отключение, ждёт проверки"
        "outage_off" -> "Связь с отключением снята"
        "outage_link" -> "Связана с отключением, закрыта"
        "outage_repair" -> "Направлена на ремонт"
        "offered" -> "Предложена" + people(row)
        "offer_declined" -> "Отказ" + people(row) + declined(row.coreText("reason"))
        "offers_closed" -> "Предложение отозвано" + people(row)
        "dispatch_waiting" -> "Ожидает начала смены"
        "dispatch_alerted" -> "Подбору нужен человек, сообщили ответственным"
        "ai_suggested" -> "Подсказка помощника"
        "ai_decided" -> "Решение по подсказке"
        "triage" -> "Взята на разбор"
        "triage_release" -> "Возвращена с разбора"
        "emergency" -> "Возможная авария: много обращений по дому"
        "signal_accepted" -> "Сигнал принят"
        "signal_released" -> "Сигнал передан дальше"
        "signal_handover" -> "Сигнал передан со сменой"
        "emergency_confirmed" -> "Авария подтверждена"
        "emergency_joined" -> "Присоединена к известной аварии"
        "emergency_dismissed" -> "Пометка аварии снята"
        "emergency_resolved" -> "Авария устранена"
        "danger_resolved" -> "Одна из опасностей устранена"
        "danger_dismissed" -> "Одна из опасностей не подтвердилась"
        "dangers_merged" -> "Опасности объединены в одну"
        "danger_split" -> "Опасность разделена на две"
        "wait" -> "Отложена: " + waitWords(row.coreText("reason"), row.coreText("waitUntil"))
        "wait_ended" -> when (row.coreText("reason")) {
            "expired" -> "Пришёл день возврата"
            "danger" -> "Больше не ждёт: началась авария"
            else -> "Больше не ждёт"
        }
        "note" -> "Промежуточный отчёт" + row.coreText("writtenAt")?.let { at -> runCatching { WRITTEN.format(Instant.parse(at).atZone(ZoneId.systemDefault())) }.getOrNull() }
            ?.let { ". Записан без связи $it" }.orEmpty()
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

    /** Причина словами: передача, отказ, решение диспетчера, основание снятия опасности. У остальных событий там код, он уже назван в [label]. */
    fun reason(action: String, row: JSONObject): String? =
        row.coreText("reason")?.takeIf { action == "transfer" || action.startsWith("handover_") || action.startsWith("emergency_") || action.startsWith("danger") }

    private fun service(row: JSONObject) = row.coreText("serviceName")?.let { ": $it" }.orEmpty()

    private fun people(row: JSONObject) = row.optJSONArray("people")?.let { names -> (0 until names.length()).joinToString { names.optString(it) } }
        ?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()

    private fun declined(code: String?) = when (code) {
        "busy" -> ", занят"
        "not_mine" -> ", не его работа"
        "no_parts" -> ", нет материалов или инструмента"
        "shift_ends" -> ", не успеет до конца смены"
        else -> ", другая причина"
    }

    private fun edited(row: JSONObject): String {
        val fields = row.optJSONArray("changes").objects().map { it.optString("field") }
        val what = listOfNotNull("адрес".takeIf { "address" in fields }, "описание".takeIf { "description" in fields })
        return what.joinToString(" и ").ifBlank { "данные заявки" }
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

package ru.urbelyx.staff.work

import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.network.TaskReport

/** Слова про отчёт с сервера. Состояния и причины — коды договора; незнакомый код показываем общими словами. */
internal object ReportTexts {
    fun state(report: TaskReport, own: Boolean): Pair<String, Tone> = when (report.state) {
        "uploading" -> "Загружаются фото" to Tone.ACTIVE
        "awaiting_worker" -> (if (own) "Проверьте изменения" else "Ждёт работника") to Tone.RETURNED
        "awaiting_review" -> "На разборе" to Tone.REVIEW
        "accepted" -> "Принят" to Tone.DONE
        "rejected" -> "Не принят" to Tone.RETURNED
        "submitted" -> "Отправлен" to Tone.DONE
        "replaced" -> "Заменён новым" to Tone.NEW
        "recheck" -> "Повторная проверка" to Tone.ACTIVE
        else -> "Отчёт сохранён" to Tone.NEW
    }

    /** Одна строка в списке: что с отчётом и что нужно сделать. */
    fun line(report: TaskReport, own: Boolean): String = when {
        report.waiting && report.authorOffAt.isNotBlank() -> listOf(hold("author_off"), received(report)).filter { it.isNotBlank() }.joinToString(". ")
        report.state == "recheck" -> report.decisionNote.ifBlank { "Работу проверит другой исполнитель" }
        report.state == "uploading" -> "Пришло фото: ${report.photoIds.size} из ${report.photosExpected}"
        report.state == "awaiting_worker" && own -> "Заявку изменили, пока не было связи. Проверьте и подтвердите."
        report.state == "awaiting_worker" -> "Заявку изменили. Работник ещё не подтвердил, что сделал именно эту работу."
        report.state == "rejected" -> "Причина: ${report.decisionNote}"
        report.state == "awaiting_review" -> hold(report.holdReason)
        else -> report.text
    }

    fun hold(reason: String): String = when (reason) {
        "content_changed" -> "Заявку изменили, пока у работника не было связи"
        "other_work" -> "Работник сделал другое, не то, что в заявке"
        "reassigned" -> "Заявка сейчас у другого исполнителя"
        "transferred" -> "Заявка сейчас в другой службе"
        "cancelled" -> "Заявка отменена"
        "closed" -> "Заявка уже закрыта"
        "author_off" -> "Работника отключили, сама работа не сдана"
        "already_done" -> "По заявке уже есть отчёт о выполнении"
        else -> "Отчёт ждёт решения"
    }

    /** Сколько фото дошло. Отчёт отключённого принимают и неполным, поэтому начальник видит число. */
    fun received(report: TaskReport): String =
        if (report.authorOffAt.isBlank() || report.photosExpected == 0) "" else "Получено ${report.photoIds.size} из ${report.photosExpected} фото"

    fun rejectHint(report: TaskReport): String =
        if (report.authorOffAt.isBlank()) "Работник увидит причину и сможет прислать исправленный отчёт."
        else "Работника отключили, исправить отчёт он не сможет. Причина останется в истории."

    fun field(code: String): String = when (code) {
        "address" -> "Адрес"
        "premise" -> "Квартира"
        "entrance" -> "Подъезд"
        "work_type" -> "Вид работ"
        "title" -> "Что сделать"
        "description" -> "Описание"
        else -> "Заявка"
    }

    /** Только последовательность событий. Вывода «сделано до передачи» нет: работник мог о ней не знать. */
    fun event(code: String): String = when (code) {
        "assigned" -> "Заявку назначили работнику"
        "performed" -> "Работа выполнена, указал работник"
        "composed" -> "Отчёт составлен"
        "sent" -> "Отчёт отправлен"
        "received" -> "Сервер получил отчёт"
        "photos_received" -> "Пришли все фото"
        "content_changed" -> "Заявку изменили"
        "reassigned" -> "Заявку передали другому исполнителю"
        "transferred" -> "Заявку передали в другую службу"
        "cancelled" -> "Заявку отменили"
        "closed" -> "Заявку закрыли"
        else -> "Событие"
    }

    /** Что будет с заявкой, если принять. */
    fun acceptEffect(report: TaskReport): String = when {
        report.otherWork.isNotBlank() -> "Заявка останется открытой: работник сделал другое."
        report.holdReason == "cancelled" -> "Отчёт останется в истории. Заявка останется отменённой."
        report.holdReason == "closed" -> "Отчёт останется в истории. Заявка уже закрыта."
        report.currentWorkStarted -> "Нынешний исполнитель уже приступил. Решите, что с его работой."
        else -> "Заявка закроется этим отчётом."
    }

    /** Нужно ли отдельное решение по работе нынешнего исполнителя. */
    fun needsCurrentWorkChoice(report: TaskReport): Boolean =
        report.currentWorkStarted && report.otherWork.isBlank() && report.holdReason !in setOf("cancelled", "closed")
}

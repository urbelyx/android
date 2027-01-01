package ru.urbelyx.staff.work

import ru.urbelyx.staff.design.ui.Tone
import ru.urbelyx.staff.network.StaffSignal

/** Слова про сигналы: те же, что в панели. Виды и получатели — коды договора 0.37.0. */
internal object SignalTexts {
    fun kind(signal: StaffSignal): String = when (signal.kind) {
        "emergency" -> if (signal.confirmed) "Авария подтверждена" else "Возможная авария"
        "overdue" -> "Просрочена"
        "not_taken" -> "Не взяли в работу"
        "unclassified" -> "Тема не распознана"
        "review" -> "Ждёт приёмки"
        "not_accepted" -> "Никто не принял"
        "needs_manual" -> "Распределить вручную"
        "report_confirm" -> "Подтвердите отчёт"
        "report_review" -> "Отчёт ждёт решения"
        "transfer_request" -> "Просят принять в службу"
        "transfer_dispute" -> "Спор о службе"
        "outage_check" -> "Уточните отключение"
        "unparsed" -> "Прочитайте сообщение"
        else -> "Требует внимания"
    }

    fun tone(signal: StaffSignal): Tone = when (signal.kind) {
        "emergency" -> Tone.OVERDUE
        "overdue", "not_taken", "unclassified", "not_accepted", "needs_manual", "unparsed" -> Tone.RETURNED
        "review", "report_review" -> Tone.REVIEW
        else -> Tone.NEW
    }

    fun target(code: String): String = when (code) {
        "duty_dispatcher" -> "дежурный диспетчер"
        "all_dispatchers" -> "диспетчер"
        "service_lead" -> "ответственный службы"
        "chief" -> "начальник службы"
        "deputy" -> "заместитель"
        "master" -> "мастер"
        "acceptor" -> "принимает работу"
        "dispatch_lead" -> "начальник диспетчерской"
        "director" -> "директор"
        "reserve" -> "резервный получатель"
        else -> "сотрудник"
    }

    fun dangers(signal: StaffSignal): String = when (signal.dangers.size) {
        0 -> ""
        1 -> "Опасность: ${signal.dangers.single().text}"
        else -> "Опасности: ${signal.dangers.joinToString(", ") { it.text }}"
    }

    fun meta(signal: StaffSignal): String = listOf(
        signal.taskNumber?.let { "№$it" }.orEmpty(),
        if (signal.address.isNotBlank()) signal.title else "",
        signal.serviceName,
        if (signal.reports > 1) "обращений: ${signal.reports}" else "",
    ).filter { it.isNotBlank() }.joinToString(" · ")

    /** Чего в приложении сделать нельзя, говорим прямо: слова жителя, «Завести заявку» и «Заявка не нужна» есть только в панели. */
    fun where(signal: StaffSignal): String = if (signal.kind == "unparsed" && signal.state != "ended") "Само сообщение — в панели, раздел «Заявки», вверху списка." else ""

    /** «Принять» у сданной работы читают как «принять работу», а кнопка только говорит «этим занимаюсь». */
    fun accept(signal: StaffSignal): String = when (signal.kind) {
        "unclassified" -> "Взять на разбор"
        "review", "report_review" -> "Вижу, проверю"
        else -> "Принять сигнал"
    }

    /** Сначала все идущие аварии, и принятые: три просрочки не должны вытеснить их с экрана. Внутри — непринятые, затем давние. */
    fun sorted(signals: List<StaffSignal>): List<StaffSignal> =
        signals.sortedWith(compareBy<StaffSignal>({ if (goingOn(it)) 0 else 1 }, { if (it.state == "open") 0 else 1 }, { it.openedAt }))

    fun goingOn(signal: StaffSignal): Boolean = signal.kind == "emergency" && signal.state != "ended"

    fun waiting(minutes: Long): String = when {
        minutes < 60 -> "$minutes мин."
        minutes < 48 * 60 -> "${minutes / 60} ч"
        else -> "${minutes / (24 * 60)} дн."
    }
}

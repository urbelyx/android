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
        else -> "Требует внимания"
    }

    fun tone(signal: StaffSignal): Tone = when (signal.kind) {
        "emergency" -> Tone.OVERDUE
        "overdue", "not_taken", "unclassified", "not_accepted", "needs_manual" -> Tone.RETURNED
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

    fun danger(code: String): String = when (code) {
        "gas" -> "газ"
        "carbon_monoxide" -> "угарный газ"
        "trapped" -> "человек не может выйти"
        "medical" -> "человеку плохо"
        "fire" -> "огонь или дым"
        "electric_water" -> "вода у электричества"
        "burst" -> "прорыв горячей воды"
        "explosion" -> "взрыв"
        "lift_trapped" -> "застряли в лифте"
        "requests" -> "много обращений по дому"
        else -> "житель сообщил об опасности"
    }

    fun dangers(signal: StaffSignal): String = when (signal.dangers.size) {
        0 -> ""
        1 -> "Опасность: ${danger(signal.dangers.single())}"
        else -> "Опасности: ${signal.dangers.joinToString(", ") { danger(it) }}"
    }

    fun meta(signal: StaffSignal): String = listOf(
        signal.taskNumber?.let { "№$it" }.orEmpty(),
        if (signal.address.isNotBlank()) signal.title else "",
        signal.serviceName,
        if (signal.reports > 1) "обращений: ${signal.reports}" else "",
    ).filter { it.isNotBlank() }.joinToString(" · ")

    fun accept(signal: StaffSignal): String = if (signal.kind == "unclassified") "Взять на разбор" else "Принять"

    /** Сначала то, что никто не принял, внутри — аварии, затем давние. */
    fun sorted(signals: List<StaffSignal>): List<StaffSignal> =
        signals.sortedWith(compareBy<StaffSignal>({ if (it.state == "open") 0 else 1 }, { if (it.kind == "emergency") 0 else 1 }, { it.openedAt }))

    fun waiting(minutes: Long): String = when {
        minutes < 60 -> "$minutes мин."
        minutes < 48 * 60 -> "${minutes / 60} ч"
        else -> "${minutes / (24 * 60)} дн."
    }
}

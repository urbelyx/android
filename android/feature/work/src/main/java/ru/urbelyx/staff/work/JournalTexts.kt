package ru.urbelyx.staff.work

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ru.urbelyx.staff.network.JournalRow
import ru.urbelyx.staff.network.waitWords

/** Слова журнала: те же, что в панели. Действие, слов для которого ещё нет, — «Другое действие: заявки»: запись видна, код человеку не показываем. */
internal object JournalTexts {
    private val ACTION = mapOf(
        "tasks.created" to "Заявка создана", "tasks.create" to "Заявка создана", "tasks.assign" to "Заявка отдана", "tasks.take" to "Взял себе",
        "tasks.start" to "Начал работу", "tasks.complete" to "Выполнил", "tasks.confirm" to "Подтвердил, закрыта", "tasks.return" to "Вернул на доработку",
        "tasks.resolve" to "Закрыл без выезда", "tasks.referral" to "Отдал другой организации", "tasks.transfer" to "Передал в другую службу", "tasks.cancel" to "Отменил", "tasks.classify" to "Выбрал вид работ",
        "tasks.escalated" to "Не взяли вовремя, поднята", "tasks.possible_emergency" to "Возможная авария", "tasks.photo_added" to "Добавил фото", "tasks.photo_removed" to "Убрал фото",
        "tasks.handover_requested" to "Попросил другую службу принять", "tasks.handover_declined" to "Служба отказалась принять", "tasks.handover_dispute" to "Служба не ответила в срок",
        "tasks.handover_withdrawn" to "Отозвал просьбу о передаче", "tasks.handover_kept" to "Оставил у прежней службы", "tasks.handover_closed" to "Просьба о передаче закрыта",
        "tasks.handover_emergency" to "Авария: диспетчеру сообщили о передаче", "tasks.handover_worker" to "Исполнителю сообщили о передаче",
        "standins.created" to "Назначил замещение", "standins.ended" to "Прекратил замещение", "standins.order" to "Утвердил порядок замещения",
        "delegations.created" to "Дал полномочие", "delegations.ended" to "Прекратил полномочие",
        "auth.login" to "Вошёл", "auth.login_failed" to "Неудачный вход", "auth.password_changed" to "Сменил пароль", "auth.credentials_set" to "Выдан вход",
        "auth.test_session_issued" to "Выдан проверочный ключ входа", "auth.agent_key_issued" to "Выдан ключ программы чтения СТЭК", "auth.agent_key_revoked" to "Отозван ключ программы чтения СТЭК",
        "people.created" to "Добавлен сотрудник", "people.updated" to "Изменён сотрудник", "duty.created" to "Добавлена смена", "duty.deleted" to "Убрана смена", "duty.planned" to "Поставлены смены вперёд", "duty.unplanned" to "Убраны будущие смены",
        "absences.created" to "Отмечено отсутствие", "absences.updated" to "Изменён срок отсутствия", "absences.deleted" to "Убрано отсутствие", "services.created" to "Добавлена служба", "services.updated" to "Изменена служба",
        "settings.updated" to "Изменены правила", "reference.saved" to "Изменена справка бота", "notices.created" to "Черновик оповещения",
        "tasks.outage_check" to "Связал с другим отключением", "tasks.outage_off" to "Связь с отключением снята", "tasks.outage_link" to "Связал с отключением", "tasks.outage_repair" to "Направил на ремонт",
        "outages.registered" to "Зарегистрировал отключение", "outages.updated" to "Исправил отключение", "outages.places_added" to "Дополнил отключение", "outages.confirmed" to "Подтвердил отключение",
        "outages.terms" to "Изменил сроки отключения", "outages.restored" to "Отметил восстановление части", "outages.finished" to "Завершил отключение", "outages.cancelled" to "Отменил отключение",
        "outages.overdue" to "Срок отключения прошёл", "outages.tasks_linked" to "Связал обращения с отключением",
        "houses.owner" to "Решено, чей дом", "partners.created" to "Добавлена организация", "partners.updated" to "Изменена организация", "agreements.created" to "Записана договорённость", "agreements.ended" to "Закончена договорённость",
        "houses.services" to "Изменены участки домов", "integration.topic_codes" to "Изменены темы СТЭК", "integration.route_codes" to "Изменены адресаты СТЭК", "integration.topic_hints" to "Изменены сокращения",
        "integration.topic_hints_timeout" to "Расшифровка сокращений не уложилась во время", "integration.calls_rejected" to "Звонки СТЭК не приняты",
        "channel.close" to "Прочитал сообщение жителя, которое не разобрала программа", "tasks.resident_message" to "Сообщение жителя",
        "accounts.card_opened" to "Открыл карточку жителя", "tasks.resident_reply" to "Ответил жителю", "tasks.note" to "Добавил запись", "tasks.edit" to "Исправил заявку",
        "tasks.wait" to "Отложил с причиной", "tasks.wait_ended" to "Ожидание закончилось", "tasks.split" to "Отделил вторую заявку", "tasks.complexity" to "Изменил сложность",
        "tasks.offer_declined" to "Отказался от предложенной заявки", "tasks.offer_note" to "Изменил слова для исполнителя", "tasks.offers_closed" to "Предложения сняты",
        "tasks.partner_work" to "Работу делает другая организация", "tasks.partner_work_ended" to "Работа другой организации закончена", "tasks.emergency_joined" to "Присоединена к той же аварии",
        "tasks.ai_suggested" to "Помощник предложил вид работ", "tasks.ai_decided" to "Решено по подсказке помощника", "signals.digest" to "Отправлена сводка",
        "auth.login_code_issued" to "Выдан код для входа", "auth.login_requested" to "Запрошен вход в панель", "auth.session_ended" to "Завершён вход на устройстве", "auth.sessions_ended" to "Завершены входы на устройствах",
        "auth.device_pending" to "Новое устройство ждёт разрешения", "auth.device_approved" to "Устройство разрешено", "auth.device_removed" to "Устройство убрано",
        "auth.second_factor_enabled" to "Включён второй шаг входа", "auth.second_factor_disabled" to "Выключен второй шаг входа", "auth.second_factor_reset" to "Сброшен второй шаг входа",
        "people.availability" to "Изменена доступность сотрудника", "people.specialties" to "Изменены специальности", "people.unlock" to "Снята блокировка входа", "people.push_test" to "Проверка уведомлений",
        "people.messenger_linked" to "Привязан MAX", "people.messenger_unlinked" to "Отвязан MAX", "people.messenger_tested" to "Проверка сообщений в MAX",
        "duty.moved_away" to "Перевод: убраны смены в прежней службе", "worktypes.created" to "Добавлен вид работ", "worktypes.updated" to "Изменён вид работ",
        "houses.merged" to "Объединены повторы домов", "houses.merge_undone" to "Отменено объединение домов", "channel.retry" to "Повторил отправку сообщения", "channel.house_chat_updated" to "Изменён домовой чат",
        "readings.export_built" to "Собран файл показаний", "readings.export_downloaded" to "Скачан файл показаний",
        "ai.budget_changed" to "Изменён расход ИИ", "ai.warned" to "Предупреждение о расходе ИИ",
        "accounts.link_confirmed" to "Подтвердил привязку счёта", "accounts.link_rejected" to "Отказал в привязке счёта", "accounts.link_revoked" to "Снял привязку счёта",
        "auth.login_approved" to "Подтвердил вход с телефона", "auth.login_denied" to "Отклонил вход с телефона", "org.created" to "Заведена организация",
        "readings.accepted" to "Принял показание", "readings.rejected" to "Отклонил показание", "readings.export_checked" to "Проверил файл показаний",
        "readings.export_discarded" to "Отменил файл показаний", "signals.step" to "Сигнал отправлен ответственным", "signals.no_progress" to "Сигнал повторён: дело не сдвинулось",
        "signals.moved" to "Сигнал отправлен и другой службе", "signals.worse" to "Сигнал повторён: стало хуже", "signals.accepted" to "Принял сигнал",
        "signals.handover" to "Сигнал передан со сменой", "signals.released" to "Сигнал передан дальше", "signals.emergency_confirmed" to "Подтвердил аварию",
        "signals.emergency_resolved" to "Авария устранена", "signals.emergency_dismissed" to "Снял пометку аварии", "signals.danger_resolved" to "Одна из опасностей устранена",
        "signals.danger_dismissed" to "Одна из опасностей не подтвердилась", "tasks.triage" to "Взял на разбор", "tasks.triage_release" to "Вернул с разбора",
        "tasks.offered" to "Предложена исполнителям", "tasks.dispatch_alerted" to "Подбору нужен человек, сообщили ответственным", "tasks.dispatch_waiting" to "Ожидает начала смены",
        "tasks.report_received" to "Пришёл отчёт работника", "tasks.report_replaced" to "Отчёт заменён исправленным", "tasks.report_held" to "Отчёт сохранён, ждёт решения",
        "tasks.report_confirmed" to "Работник подтвердил отчёт", "tasks.report_other_work" to "Работник сделал другое", "tasks.report_taken" to "Взял отчёт на разбор",
        "tasks.report_opinion" to "Дал заключение по отчёту", "tasks.report_accepted" to "Принял отчёт", "tasks.report_rejected" to "Не принял отчёт",
        "tasks.report_recheck" to "Назначил повторную проверку", "tasks.report_moved" to "Отчёт передан вместе с заявкой", "tasks.resident_rated" to "Житель оценил работу",
        "tasks.signal_accepted" to "Принял сигнал", "tasks.signal_handover" to "Сигнал передан со сменой", "tasks.signal_released" to "Сигнал передан дальше",
        "tasks.emergency_confirmed" to "Подтвердил аварию", "tasks.emergency_resolved" to "Авария устранена", "tasks.emergency_dismissed" to "Снял пометку аварии",
        "tasks.danger_resolved" to "Одна из опасностей устранена", "tasks.danger_dismissed" to "Одна из опасностей не подтвердилась", "tasks.danger_split" to "Разделил опасность на две",
        "tasks.dangers_merged" to "Объединил опасности в одну",
    )
    val SECTIONS = listOf("" to "Все", "tasks" to "Заявки", "auth" to "Вход", "people" to "Сотрудники", "duty" to "Дежурства", "standins" to "Замещения", "absences" to "Отсутствия",
        "services" to "Службы", "outages" to "Отключения", "integration" to "Звонки СТЭК", "settings" to "Правила")
    val ABSENCE = mapOf("vacation" to "Отпуск", "sick" to "Больничный", "business_trip" to "Командировка", "day_off" to "Отгул", "other" to "Другое")
    private val UP = mapOf(1 to "к мастеру", 2 to "к начальнику", 3 to "к директору")
    private val DM = DateTimeFormatter.ofPattern("dd.MM")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    // Почему подбору нужен человек — теми же словами, что в панели.
    private val DISPATCH = mapOf("unknown_topic" to "тема не распознана", "no_one_on_duty" to "нет дежурного", "no_area" to "не указано ЖЭУ", "foreign_house" to "чужой дом",
        "house_unclear" to "неясно, чей дом", "work_conflict" to "неясно, кто выполняет", "not_accepted" to "никто не принял", "all_declined" to "все отказались",
        "no_candidates" to "подходящих нет на смене", "no_schedule" to "график не заполнен", "no_specialty" to "назначьте исполнителя", "due_before_shift" to "срок раньше смены",
        "switched_off" to "назначьте исполнителя", "outage_check" to "отключение?", "outage_overdue" to "ресурс дали?", "call_mismatch" to "сверьте с записью СТЭК", "wait_over" to "пора вернуться, исполнителя нет")
    private val DECLINED = mapOf("busy" to "занят", "not_mine" to "не его работа", "no_parts" to "нет материалов или инструмента", "shift_ends" to "не успеет до конца смены")
    private val CODE = Regex("[a-z_]+")

    fun action(code: String): String = ACTION[code]
        ?: SECTIONS.firstOrNull { (key, _) -> key.isNotEmpty() && code.startsWith("$key.") }?.let { "Другое действие: ${it.second.lowercase().replace("стэк", "СТЭК")}" }
        ?: "Другое действие"

    /** Причину человек пишет словами, программа — кодом: известный код переводим, остальные не показываем. */
    private fun reason(action: String, reason: String, until: String?): String? = when (action) {
        "tasks.wait" -> waitWords(reason, until)
        "tasks.offer_declined" -> DECLINED[reason] ?: "другая причина"
        "tasks.dispatch_alerted" -> DISPATCH[reason] ?: "нужен человек"
        else -> reason.takeUnless(CODE::matches)
    }

    /** Подпись свёрнутого отбора: что выбрано, видно и без раскрытия. */
    fun chosen(state: JournalState, people: Map<String, String>): String = listOfNotNull(
        state.actor.takeIf { it.isNotEmpty() }?.let { people[it] ?: "сотрудник выбран" }, state.number.takeIf { it.isNotEmpty() }?.let { "заявка №$it" },
        state.from.takeIf { it.isNotEmpty() }?.let { "с ${panelDay(it)}" }, state.to.takeIf { it.isNotEmpty() }?.let { "по ${panelDay(it)}" },
    ).joinToString(", ").ifEmpty { "кто, заявка, даты" }.let { "Отбор: $it" }

    /** Начальнику ядро отдаёт не весь журнал: пустой раздел не значит, что ничего не происходило. */
    fun whyEmpty(filtered: Boolean, wholeOrg: Boolean): String? = listOfNotNull("Попробуйте другой отбор.".takeIf { filtered },
        "Вам видны записи о заявках вашей службы и действия её сотрудников.".takeIf { !wholeOrg }).joinToString(" ").ifEmpty { null }

    /** Действие с номером заявки. Слово «заявка» уже есть в действии — второй раз не пишем. */
    fun title(row: JournalRow): String {
        val action = action(row.action)
        return action + row.taskNumber?.let { if ("заявка" in action.lowercase()) ", №$it" else ", заявка №$it" }.orEmpty()
    }

    fun detail(row: JournalRow, people: Map<String, String>, services: Map<String, String>, zone: ZoneId = ZoneId.systemDefault()): String {
        val d = row.details
        fun at(iso: String?) = runCatching { Instant.parse(iso).atZone(zone) }.getOrNull()
        fun day(iso: String?) = at(iso)?.format(DM) ?: iso.orEmpty()
        // Конец отсутствия в ядре — начало следующего дня: последний день на сутки раньше.
        fun last(iso: String?) = at(iso)?.minusSeconds(1)?.format(DM) ?: iso.orEmpty()
        return buildList {
            people[d.personId ?: row.objectId.takeIf { row.objectType == "person" }]?.let(::add)
            if (row.objectType == "duty_shift" && d.startsAt != null) add("${day(d.startsAt)} ${at(d.startsAt)?.format(HM).orEmpty()}–${at(d.endsAt)?.format(HM).orEmpty()}")
            ABSENCE[d.kind]?.let(::add)
            if (row.action == "absences.updated") add("было по ${last(d.from)}, стало по ${last(d.to)}")
            if (d.count != null && d.from != null) add("смен: ${d.count}, с ${day(d.from)} по ${day(d.to)}")
            if (d.deputyIn.isNotEmpty()) add("как заместитель начальника: ${d.deputyIn.joinToString(", ") { services[it] ?: "служба" }}")
            UP[d.level]?.let(::add)
            d.reason?.let { reason(row.action, it, d.until) }?.let(::add)
            d.items?.let { add("строк: $it") }
            if (d.externalIds.isNotEmpty()) add("номера в СТЭК: ${d.externalIds.joinToString(", ")}")
            d.client?.let { add(when (it) { "web" -> "панель"; "android" -> "приложение"; else -> it }) }
        }.joinToString(" · ")
    }

    /** День «2030-01-02» в начало суток; [after] — в начало следующих, чтобы этот день вошёл целиком. */
    fun start(day: String, after: Boolean, zone: ZoneId = ZoneId.systemDefault()): String? =
        runCatching { LocalDate.parse(day).plusDays(if (after) 1 else 0).atStartOfDay(zone).toInstant().toString() }.getOrNull()
}

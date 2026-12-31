package ru.urbelyx.staff.work

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import ru.urbelyx.staff.network.JournalRow

/** Слова журнала: те же, что в панели. Неизвестное действие показываем как есть, чтобы запись не пропала. */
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
    )
    val SECTIONS = listOf("" to "Все", "tasks" to "Заявки", "auth" to "Вход", "people" to "Сотрудники", "duty" to "Дежурства", "standins" to "Замещения", "absences" to "Отсутствия",
        "services" to "Службы", "outages" to "Отключения", "integration" to "Звонки СТЭК", "settings" to "Правила")
    val ABSENCE = mapOf("vacation" to "Отпуск", "sick" to "Больничный", "business_trip" to "Командировка", "day_off" to "Отгул", "other" to "Другое")
    private val UP = mapOf(1 to "к мастеру", 2 to "к начальнику", 3 to "к директору")
    private val DM = DateTimeFormatter.ofPattern("dd.MM")
    private val HM = DateTimeFormatter.ofPattern("HH:mm")

    fun action(code: String) = ACTION[code] ?: code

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
            d.reason?.let(::add)
            d.items?.let { add("строк: $it") }
            if (d.externalIds.isNotEmpty()) add("номера в СТЭК: ${d.externalIds.joinToString(", ")}")
            d.client?.let { add(when (it) { "web" -> "панель"; "android" -> "приложение"; else -> it }) }
        }.joinToString(" · ")
    }

    /** День «2030-01-02» в начало суток; [after] — в начало следующих, чтобы этот день вошёл целиком. */
    fun start(day: String, after: Boolean, zone: ZoneId = ZoneId.systemDefault()): String? =
        runCatching { LocalDate.parse(day).plusDays(if (after) 1 else 0).atStartOfDay(zone).toInstant().toString() }.getOrNull()
}

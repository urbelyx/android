package ru.urbelyx.app.tasks

import ru.urbelyx.app.design.ui.Tone
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskEvent
import ru.urbelyx.app.model.TaskStatus
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** Даты и подписи задачи для экрана. Время — по часам телефона. */
object Format {
    private val dayTime = DateTimeFormatter.ofPattern("dd.MM HH:mm")

    fun instant(iso: String?): Instant? = iso?.let { runCatching { Instant.parse(it) }.getOrNull() }

    fun time(iso: String?, zone: ZoneId = ZoneId.systemDefault()): String =
        instant(iso)?.atZone(zone)?.format(dayTime) ?: "—"

    fun overdue(task: Task, now: Instant = Instant.now()): Boolean =
        task.status.open && (instant(task.dueAt)?.isBefore(now) ?: false)

    /** Срок истекает в ближайшие 3 часа. */
    fun dueSoon(task: Task, now: Instant = Instant.now()): Boolean {
        val due = instant(task.dueAt) ?: return false
        return task.status.open && !due.isBefore(now) && due.isBefore(now.plusSeconds(3 * 3600))
    }

    fun due(task: Task): String = when (task.status) {
        TaskStatus.CLOSED, TaskStatus.CANCELLED -> "Закрыта ${time(task.closedAt)}"
        TaskStatus.DONE -> "Выполнена, ждёт подтверждения"
        else -> "Срок ${time(task.dueAt)}"
    }

    fun tone(status: TaskStatus): Tone = when (status) {
        TaskStatus.NEW -> Tone.NEW
        TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS -> Tone.ACTIVE
        TaskStatus.DONE -> Tone.REVIEW
        TaskStatus.CLOSED, TaskStatus.CANCELLED -> Tone.DONE
    }

    fun source(kind: String): String = when (kind) {
        "call" -> "Звонок"
        "messenger" -> "MAX"
        else -> "Создана вручную"
    }

    fun escalation(level: Int): String? = when (level) {
        1 -> "Поднята к мастеру"
        2 -> "Поднята к начальнику участка"
        3 -> "Поднята к директору"
        else -> null
    }

    /** Код причины «нужен человек» → понятный текст. Неизвестный код показывается как есть. */
    fun attention(reason: String?): String = when (reason) {
        "no_one_on_duty" -> "Нет дежурного — назначьте исполнителя"
        "unknown_topic" -> "Тема не распознана — укажите вид работ"
        "no_area" -> "Дом не в списке участков — передайте в службу"
        null -> "Нужен человек"
        else -> reason
    }

    /** Уточнение темы: ядро пишет заголовок как «вид работ: уточнение» (словарь звонков). Нет уточнения — null. */
    fun hint(task: Task): String? {
        val type = task.workTypeTitle ?: return null
        val prefix = "$type: "
        return if (task.title.startsWith(prefix)) task.title.removePrefix(prefix).ifBlank { null } else null
    }

    /**
     * Что показать заголовком в списке. У нераспознанной темы ядро ставит код темы звонка («прочее-77»),
     * человеку он ничего не говорит — тогда показываем сам текст обращения.
     */
    fun topic(task: Task): String =
        if (task.workTypeTitle == null) task.description?.trim()?.takeIf { it.isNotEmpty() }?.take(200) ?: task.title else task.title

    /** «ЖЭУ-1 · Отопление»: откуда заявка и вид работ, если вида работ нет в заголовке. */
    fun serviceLine(task: Task): String? {
        val type = task.workTypeTitle?.takeUnless { task.title.startsWith(it) }
        return listOfNotNull(task.serviceName, type).joinToString(" · ").ifEmpty { null }
    }

    /**
     * Жёлтая пометка «нужно уточнить». Ядро снимает свою пометку при назначении, даже если вида работ так и нет, —
     * поэтому без вида работ пометка остаётся всегда.
     */
    fun needsClarifying(task: Task): String? = when {
        task.needsAttention -> attention(task.attentionReason)
        task.workTypeTitle == null && task.status.open -> "Нужно уточнить: вид работ не указан"
        else -> null
    }

    /** Как закрыли без выезда. */
    fun resolution(kind: String?): String? = when (kind) {
        null -> null
        "consultation" -> "Консультация"
        "solved_by_phone" -> "Решено по телефону"
        else -> kind
    }

    /** Строка истории: что произошло. */
    fun event(e: TaskEvent): String = when (e.action.removePrefix("tasks.")) {
        "created" -> "Создана"
        "assign" -> "Назначена" + (e.assigneeName?.let { ": $it" } ?: "")
        "take" -> "Взята себе"
        "start" -> "Начата работа"
        "complete" -> "Отмечено выполнение"
        "confirm" -> "Подтверждена и закрыта"
        "return" -> "Возвращена на доработку"
        "resolve" -> "Закрыта без выезда"
        "cancel" -> "Отменена"
        "classify" -> "Указан вид работ"
        "transfer" -> "Передана" + (e.serviceName?.let { " в службу $it" } ?: "")
        "escalate" -> escalation(e.level ?: 0) ?: "Поднята выше"
        "emergency" -> "Отмечена как возможная авария"
        "photo_added" -> "Добавлено фото"
        "photo_removed" -> "Убрано фото"
        // Новое действие ядра, которого приложение ещё не знает: без служебного кода на экране.
        else -> "Изменена"
    }

    fun externalState(state: String?): String? = when (state) {
        null -> null
        "open" -> "Открыта"
        "transferred" -> "Передана"
        "dispatcher_closed" -> "Закрыта диспетчером"
        "finished" -> "Выполнена"
        "cancelled" -> "Отменена"
        else -> state
    }
}

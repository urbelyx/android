package ru.urbelyx.app.tasks

import ru.urbelyx.app.design.ui.Tone
import ru.urbelyx.app.model.Task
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
        null -> "Нужен человек"
        else -> reason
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

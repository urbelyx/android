package ru.urbelyx.app.tasks

import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.Permission
import ru.urbelyx.app.model.Scope
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskStatus

/** Действие с задачей — ровно те, что есть в договоре. */
enum class TaskAction(val label: String) {
    START("Начать работу"),
    COMPLETE("Выполнено"),
    CONFIRM("Подтвердить и закрыть"),
    ASSIGN("Назначить"),
    CLASSIFY("Указать вид работ"),
    CANCEL("Отменить"),
}

/**
 * Какие кнопки показать. Это только подсказка экрану: окончательно решает ядро (право, охват, статус),
 * и его отказ показывается как есть. Переходы — те же, что в ядре (server tasks/service/rules.ts).
 */
object TaskActions {
    fun of(me: Me, task: Task): List<TaskAction> = buildList {
        val mine = task.assigneeId == me.userId
        if (allowed(me, Permission.TASKS_COMPLETE, mine)) {
            if (task.status == TaskStatus.ASSIGNED && mine) add(TaskAction.START)
            if ((task.status == TaskStatus.ASSIGNED || task.status == TaskStatus.IN_PROGRESS) && mine) add(TaskAction.COMPLETE)
        }
        if (task.status == TaskStatus.DONE && allowed(me, Permission.TASKS_CONFIRM, mine)) add(TaskAction.CONFIRM)
        if (task.status.open && allowed(me, Permission.TASKS_ASSIGN, mine)) {
            add(TaskAction.ASSIGN)
            if (task.workTypeId == null) add(TaskAction.CLASSIFY)
        }
        if (task.status.open && allowed(me, Permission.TASKS_CANCEL, mine)) add(TaskAction.CANCEL)
    }

    private fun allowed(me: Me, permission: String, mine: Boolean): Boolean = when (me.scopeOf(permission)) {
        null -> false
        Scope.OWN -> mine
        Scope.SERVICE, Scope.ORG -> true
    }
}

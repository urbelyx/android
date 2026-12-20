package ru.urbelyx.app.tasks

import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.Permission
import ru.urbelyx.app.model.Scope
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskStatus

/** Действие с задачей — ровно те, что есть в договоре. */
enum class TaskAction(val label: String) {
    TAKE("Взять себе"),
    START("Начать работу"),
    COMPLETE("Выполнено"),
    CONFIRM("Подтвердить и закрыть"),
    RETURN("Вернуть на доработку"),
    ASSIGN("Назначить"),
    CLASSIFY("Указать вид работ"),
    RESOLVE("Закрыть без выезда"),
    TRANSFER("Передать в службу"),
    CANCEL("Отменить"),
}

/**
 * Какие кнопки показать. Это только подсказка экрану: окончательно решает ядро (право, охват, статус),
 * и его отказ показывается как есть. Переходы — те же, что в ядре (server tasks/service/rules.ts).
 */
object TaskActions {
    private val ASSIGNED_OR_WORK = setOf(TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS)

    fun of(me: Me, task: Task): List<TaskAction> = buildList {
        val mine = task.assigneeId == me.userId
        // «Взять себе»: новая без исполнителя; охват проверяет ядро (очередь своих служб).
        if (task.status == TaskStatus.NEW && task.assigneeId == null && me.can(Permission.TASKS_COMPLETE)) add(TaskAction.TAKE)
        if (mine && allowed(me, Permission.TASKS_COMPLETE, true)) {
            if (task.status == TaskStatus.ASSIGNED) add(TaskAction.START)
            if (task.status in ASSIGNED_OR_WORK) add(TaskAction.COMPLETE)
        }
        if (task.status == TaskStatus.DONE && allowed(me, Permission.TASKS_CONFIRM, mine)) {
            add(TaskAction.CONFIRM)
            add(TaskAction.RETURN)
        }
        if (task.status.open && allowed(me, Permission.TASKS_ASSIGN, mine)) {
            add(TaskAction.ASSIGN)
            if (task.workTypeId == null) add(TaskAction.CLASSIFY)
        }
        val early = task.status == TaskStatus.NEW || task.status == TaskStatus.ASSIGNED
        if (early && allowed(me, Permission.TASKS_RESOLVE, mine)) add(TaskAction.RESOLVE)
        // Передать в чужую службу ядро даёт только с правом назначения на всю организацию (диспетчер):
        // у начальника участка право только на свою службу, и ядро ответит 403.
        if (task.status.open && me.scopeOf(Permission.TASKS_ASSIGN) == Scope.ORG) add(TaskAction.TRANSFER)
        if (task.status.open && allowed(me, Permission.TASKS_CANCEL, mine)) add(TaskAction.CANCEL)
    }

    /** Приложить или убрать фото: пока задача назначена или в работе, исполнителю (или с правом на службу). */
    fun canEditPhotos(me: Me, task: Task): Boolean =
        task.status in ASSIGNED_OR_WORK && allowed(me, Permission.TASKS_COMPLETE, task.assigneeId == me.userId)

    private fun allowed(me: Me, permission: String, mine: Boolean): Boolean = when (me.scopeOf(permission)) {
        null -> false
        Scope.OWN -> mine
        Scope.SERVICE, Scope.ORG -> true
    }
}

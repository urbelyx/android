package ru.urbelyx.app.tasks

import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.Permission
import ru.urbelyx.app.model.Scope

/** Разделы бокового меню. Какие есть — решают только права из `GET /me`, не название должности. */
enum class Section(val title: String) {
    MY_TASKS("Мои задачи"),
    TASKS("Задачи"),
    PEOPLE("Сотрудники"),
}

object Sections {
    fun of(me: Me): List<Section> = buildList {
        if (me.can(Permission.TASKS_COMPLETE)) add(Section.MY_TASKS)
        // Общий список нужен, только если видно больше своих задач (служба или вся организация).
        val view = me.scopeOf(Permission.TASKS_VIEW)
        if (view != null && view != Scope.OWN) add(Section.TASKS)
        if (me.can(Permission.PEOPLE_VIEW)) add(Section.PEOPLE)
    }
}

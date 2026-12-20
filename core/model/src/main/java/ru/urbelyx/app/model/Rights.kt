package ru.urbelyx.app.model

/** Охват права из договора: свои записи, служба или вся организация. */
enum class Scope(val code: String) {
    OWN("own"), SERVICE("service"), ORG("org");

    companion object {
        fun from(code: String): Scope? = entries.firstOrNull { it.code == code }
    }
}

/** Одно право роли (`GET /me` → `grants`). */
data class Grant(val permission: String, val scope: Scope)

/** Служба сотрудника и место в ней (worker, master, chief). */
data class Membership(val serviceId: String, val serviceName: String, val position: String?)

/** Кто вошёл и что ему можно. Решает ядро; приложение только прячет то, чего нельзя. */
data class Me(
    val userId: String,
    val orgId: String,
    val name: String,
    val roles: List<String>,
    val grants: List<Grant>,
    /** Свои службы (`GET /me` → memberships). */
    val memberships: List<Membership> = emptyList(),
) {
    fun can(permission: String): Boolean = grants.any { it.permission == permission }

    /** Самый широкий охват права, если оно есть. */
    fun scopeOf(permission: String): Scope? = grants.filter { it.permission == permission }.maxByOrNull { it.scope.ordinal }?.scope
}

/** Коды прав из договора (`api/rights/permissions.yaml`), которые нужны приложению. */
object Permission {
    const val TASKS_VIEW = "tasks.view"
    const val TASKS_CREATE = "tasks.create"
    const val TASKS_ASSIGN = "tasks.assign"
    const val TASKS_COMPLETE = "tasks.complete"
    const val TASKS_CONFIRM = "tasks.confirm"
    const val TASKS_RESOLVE = "tasks.resolve"
    const val TASKS_CANCEL = "tasks.cancel"
    const val PEOPLE_VIEW = "people.view"
    const val PEOPLE_MANAGE = "people.manage"
    const val SERVICES_VIEW = "services.view"
}

/** Названия ролей для строки «кто вошёл». Неизвестная роль показывается своим кодом. */
object RoleTitles {
    private val titles = mapOf(
        "worker" to "Работник",
        "dispatcher" to "Диспетчер",
        "master" to "Мастер",
        "chief" to "Начальник участка",
        "director" to "Директор",
        "admin" to "Администратор",
    )

    fun line(roles: List<String>): String = roles.joinToString(", ") { titles[it] ?: it }
}

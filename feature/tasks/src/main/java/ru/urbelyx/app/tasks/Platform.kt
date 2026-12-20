package ru.urbelyx.app.tasks

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ru.urbelyx.app.model.House
import ru.urbelyx.app.model.Me
import ru.urbelyx.app.model.NewTask
import ru.urbelyx.app.model.Permission
import ru.urbelyx.app.model.Person
import ru.urbelyx.app.model.Service
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.WorkType
import ru.urbelyx.app.network.PlatformApi
import ru.urbelyx.app.network.TaskFilter

/**
 * Вошедший сотрудник: ключ, «кто я» и справочники для подписей (службы, виды работ, сотрудники).
 * Справочники берутся только если на них есть право; нет права — вместо названия показывается «—».
 */
class SignedIn(private val api: PlatformApi, val token: String, val me: Me) {
    var services: Map<String, Service> = emptyMap(); private set
    var workTypes: Map<String, WorkType> = emptyMap(); private set
    var people: Map<String, Person> = emptyMap(); private set

    suspend fun loadReference() = io {
        if (me.can(Permission.SERVICES_VIEW)) {
            services = api.services(token).associateBy { it.id }
            workTypes = api.workTypes(token).associateBy { it.id }
        }
        if (me.can(Permission.PEOPLE_VIEW)) people = api.people(token).associateBy { it.id }
    }

    companion object { const val MAX_TASKS = 2000 }

    /** Все страницы списка (до 10 × 200). Ядро уже отдаёт только то, что видно по правам. */
    suspend fun tasks(filter: TaskFilter): List<Task> = io {
        val all = mutableListOf<Task>()
        var cursor: String? = null
        repeat(10) {
            val page = api.tasks(token, filter, cursor, limit = 200)
            all += page.items
            cursor = page.nextCursor ?: return@io all
        }
        all
    }

    suspend fun task(id: String) = io { api.task(token, id) }
    suspend fun start(id: String) = io { api.start(token, id) }
    suspend fun complete(id: String, note: String) = io { api.complete(token, id, note) }
    suspend fun confirm(id: String) = io { api.confirm(token, id) }
    suspend fun assign(id: String, personId: String) = io { api.assign(token, id, personId) }
    suspend fun cancel(id: String, reason: String) = io { api.cancel(token, id, reason) }
    suspend fun classify(id: String, workTypeId: String) = io { api.classify(token, id, workTypeId) }
    suspend fun dutyNow(serviceId: String) = io { api.dutyNow(token, serviceId) }
    suspend fun notices() = io { api.notices(token) }
    suspend fun houses(q: String): List<House> = io { api.houses(token, q) }
    suspend fun create(task: NewTask) = io { api.createTask(token, task) }
    suspend fun changePassword(current: String, next: String) = io { api.changePassword(token, current, next) }

    /** Кого можно назначить на задачу: активные сотрудники её службы. */
    suspend fun assignees(serviceId: String): List<Person> = io { api.people(token, serviceId) }

    suspend fun logout() = io { runCatching { api.logout(token) } }

    fun serviceTitle(id: String?): String = id?.let { services[it]?.title } ?: "—"
    fun workTypeTitle(id: String?): String = id?.let { workTypes[it]?.title } ?: "Не указан"
    fun personName(id: String?): String? = id?.let { people[it]?.name ?: if (it == me.userId) me.name else "Назначен" }

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }
}

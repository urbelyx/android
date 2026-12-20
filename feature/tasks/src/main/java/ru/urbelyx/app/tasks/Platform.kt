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
import ru.urbelyx.app.network.Act
import ru.urbelyx.app.network.PlatformApi
import ru.urbelyx.app.network.TaskFilter
import ru.urbelyx.app.network.addPhoto
import ru.urbelyx.app.network.assign
import ru.urbelyx.app.network.deletePhoto
import ru.urbelyx.app.network.photo
import ru.urbelyx.app.network.photos
import ru.urbelyx.app.network.cancel
import ru.urbelyx.app.network.classify
import ru.urbelyx.app.network.complete
import ru.urbelyx.app.network.confirm
import ru.urbelyx.app.network.counts
import ru.urbelyx.app.network.createTask
import ru.urbelyx.app.network.giveBack
import ru.urbelyx.app.network.history
import ru.urbelyx.app.network.resolve
import ru.urbelyx.app.network.start
import ru.urbelyx.app.network.take
import ru.urbelyx.app.network.task
import ru.urbelyx.app.network.tasks
import ru.urbelyx.app.network.transfer
import ru.urbelyx.app.network.workload
import ru.urbelyx.app.network.resetSecondFactor
import ru.urbelyx.app.network.issueLoginCode
import ru.urbelyx.app.network.approveDevice
import ru.urbelyx.app.network.pendingDevices
import ru.urbelyx.app.network.secondFactor

/** Список и сколько всего по отбору (ядро считает само). */
data class TaskList(val items: List<Task>, val total: Int)

/**
 * Вошедший сотрудник: ключ, «кто я» и справочники (службы, виды работ, сотрудники) — только при праве на них.
 * Каждое действие несёт версию задачи, которую видел человек, и свой ключ операции.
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

    /** Страницы списка до [MAX_TASKS]. Отбор, порядок и права — на стороне ядра. */
    suspend fun tasks(filter: TaskFilter): TaskList = io {
        val all = mutableListOf<Task>()
        var cursor: String? = null
        var total = 0
        while (all.size < MAX_TASKS) {
            val page = api.tasks(token, filter, cursor, limit = 200)
            all += page.items
            total = page.total ?: all.size
            cursor = page.nextCursor ?: break
        }
        TaskList(all, maxOf(total, all.size))
    }

    suspend fun counts() = io { api.counts(token) }
    suspend fun task(id: String) = io { api.task(token, id) }
    suspend fun history(id: String) = io { api.history(token, id) }
    suspend fun workload(serviceId: String) = io { api.workload(token, serviceId) }

    suspend fun take(t: Task) = io { api.take(token, t.id, Act(t.version)) }
    suspend fun start(t: Task) = io { api.start(token, t.id, Act(t.version)) }
    suspend fun complete(t: Task, note: String) = io { api.complete(token, t.id, note, Act(t.version)) }
    suspend fun confirm(t: Task) = io { api.confirm(token, t.id, Act(t.version)) }
    suspend fun giveBack(t: Task, reason: String) = io { api.giveBack(token, t.id, reason, Act(t.version)) }
    suspend fun assign(t: Task, personId: String) = io { api.assign(token, t.id, personId, Act(t.version)) }
    suspend fun cancel(t: Task, reason: String) = io { api.cancel(token, t.id, reason, Act(t.version)) }
    suspend fun classify(t: Task, workTypeId: String) = io { api.classify(token, t.id, workTypeId, Act(t.version)) }
    suspend fun resolve(t: Task, kind: String, note: String) = io { api.resolve(token, t.id, kind, note, Act(t.version)) }
    suspend fun transfer(t: Task, serviceId: String, reason: String) = io { api.transfer(token, t.id, serviceId, reason, Act(t.version)) }

    suspend fun photos(taskId: String) = io { api.photos(token, taskId) }
    suspend fun photo(taskId: String, photoId: String) = io { api.photo(token, taskId, photoId) }
    suspend fun addPhoto(taskId: String, jpeg: ByteArray) = io { api.addPhoto(token, taskId, jpeg) }
    suspend fun deletePhoto(taskId: String, photoId: String) = io { api.deletePhoto(token, taskId, photoId) }

    suspend fun dutyNow(serviceId: String) = io { api.dutyNow(token, serviceId) }
    suspend fun notices() = io { api.notices(token) }
    suspend fun houses(q: String): List<House> = io { api.houses(token, q) }
    suspend fun create(task: NewTask) = io { api.createTask(token, task) }
    suspend fun changePassword(current: String, next: String) = io { api.changePassword(token, current, next) }
    suspend fun logout() = io { runCatching { api.logout(token) } }

    /** Второй шаг входа: подключён ли и обязателен ли. Старое ядро без него — null. */
    suspend fun secondFactorState() = io { runCatching { api.secondFactor(token) }.getOrNull() }

    /** Телефоны сотрудников, ждущие подтверждения; старое ядро без этого — пусто. */
    suspend fun pendingDevices() = io { runCatching { api.pendingDevices(token) }.getOrDefault(emptyList()) }

    suspend fun approveDevice(personId: String, deviceId: String) = io { api.approveDevice(token, personId, deviceId) }

    /** Выдать работнику код входа от мастера (право people.manage). */
    suspend fun issueLoginCode(personId: String) = io { api.issueLoginCode(token, personId) }

    /** Сбросить второй шаг сотрудника (потерял телефон). Право people.manage. */
    suspend fun resetSecondFactor(personId: String) = io { api.resetSecondFactor(token, personId) }

    fun serviceTitle(id: String?): String = id?.let { services[it]?.title } ?: "—"
    fun workTypeTitle(id: String?): String = id?.let { workTypes[it]?.title } ?: "Не указан"

    private suspend fun <T> io(block: suspend () -> T): T = withContext(Dispatchers.IO) { block() }

    companion object { const val MAX_TASKS = 2000 }
}

package ru.urbelyx.app.network

import org.json.JSONObject
import ru.urbelyx.app.model.NewTask
import ru.urbelyx.app.model.Task
import ru.urbelyx.app.model.TaskCounts
import ru.urbelyx.app.model.TaskEvent
import ru.urbelyx.app.model.TaskPage
import ru.urbelyx.app.model.TaskStatus
import ru.urbelyx.app.model.Workload

/** Отбор списка задач — параметры `GET /tasks` из договора. Пустые не отправляются. */
data class TaskFilter(
    val statuses: List<TaskStatus> = emptyList(),
    val q: String? = null,
    val assigneeId: String? = null,
    val serviceId: String? = null,
    val unassigned: Boolean = false,
    val available: Boolean = false,
    val overdue: Boolean = false,
    val needsAttention: Boolean = false,
    val escalated: Boolean = false,
    val emergency: Boolean = false,
    /** due — «возможная авария», затем по сроку; created — новые сверху. */
    val sort: String = "due",
) {
    internal fun query(): List<Pair<String, String>> = buildList {
        statuses.forEach { add("status" to it.code) }
        q?.trim()?.takeIf { it.isNotEmpty() }?.let { add("q" to it) }
        assigneeId?.let { add("assigneeId" to it) }
        serviceId?.let { add("serviceId" to it) }
        if (unassigned) add("unassigned" to "true")
        if (available) add("available" to "true")
        if (overdue) add("overdue" to "true")
        if (needsAttention) add("needsAttention" to "true")
        if (escalated) add("escalated" to "true")
        if (emergency) add("emergency" to "true")
        add("sort" to sort)
    }

    companion object {
        val OPEN = listOf(TaskStatus.NEW, TaskStatus.ASSIGNED, TaskStatus.IN_PROGRESS)
    }
}

/** Действие над задачей: ключ операции один на нажатие, версия — та, что видел человек. */
data class Act(val version: Int, val key: String = PlatformApi.newOperationKey())

fun PlatformApi.tasks(token: String, filter: TaskFilter = TaskFilter(), cursor: String? = null, limit: Int = 50): TaskPage {
    val query = filter.query() + listOfNotNull(cursor?.let { "cursor" to it }) + ("limit" to limit.toString())
    return call("GET", "/tasks" + query.toQuery(), token).toTaskPage()
}

fun PlatformApi.counts(token: String, serviceId: String? = null): TaskCounts =
    call("GET", "/tasks/counts" + listOfNotNull(serviceId?.let { "serviceId" to it }).toQuery(), token).toCounts()

fun PlatformApi.task(token: String, id: String): Task = call("GET", "/tasks/${id.path()}", token).toTask()

fun PlatformApi.history(token: String, id: String): List<TaskEvent> = call("GET", "/tasks/${id.path()}/history", token).items { it.toEvent() }

fun PlatformApi.workload(token: String, serviceId: String): List<Workload> =
    call("GET", "/tasks/workload" + listOf("serviceId" to serviceId).toQuery(), token).items { it.toWorkload() }

fun PlatformApi.createTask(token: String, task: NewTask, key: String = PlatformApi.newOperationKey()): Task {
    val address = JSONObject().put("text", task.addressText.trim())
    task.houseId?.let { address.put("houseId", it) }
    task.premise?.takeIf { it.isNotBlank() }?.let { address.put("premise", it.trim()) }
    task.entrance?.takeIf { it.isNotBlank() }?.let { address.put("entrance", it.trim()) }
    val body = JSONObject().put("workTypeId", task.workTypeId).put("title", task.title.trim()).put("address", address)
    task.description?.takeIf { it.isNotBlank() }?.let { body.put("description", it.trim()) }
    task.applicantPhone?.takeIf { it.isNotBlank() }?.let { body.put("applicantPhone", it.trim()) }
    return call("POST", "/tasks", token, body, key).toTask()
}

private fun PlatformApi.act(token: String, id: String, action: String, act: Act, body: JSONObject = JSONObject()): Task =
    call("POST", "/tasks/${id.path()}/$action", token, body.put("expectedVersion", act.version), act.key).toTask()

fun PlatformApi.take(token: String, id: String, act: Act) = act(token, id, "take", act)
fun PlatformApi.start(token: String, id: String, act: Act) = act(token, id, "start", act)
fun PlatformApi.confirm(token: String, id: String, act: Act) = act(token, id, "confirm", act)

fun PlatformApi.complete(token: String, id: String, note: String, act: Act) =
    act(token, id, "complete", act, JSONObject().apply { if (note.isNotBlank()) put("note", note.trim()) })

fun PlatformApi.assign(token: String, id: String, assigneeId: String, act: Act) =
    act(token, id, "assign", act, JSONObject().put("assigneeId", assigneeId))

fun PlatformApi.cancel(token: String, id: String, reason: String, act: Act) =
    act(token, id, "cancel", act, JSONObject().put("reason", reason.trim()))

fun PlatformApi.classify(token: String, id: String, workTypeId: String, act: Act) =
    act(token, id, "classify", act, JSONObject().put("workTypeId", workTypeId))

fun PlatformApi.giveBack(token: String, id: String, reason: String, act: Act) =
    act(token, id, "return", act, JSONObject().put("reason", reason.trim()))

/** [kind]: consultation или solved_by_phone. */
fun PlatformApi.resolve(token: String, id: String, kind: String, note: String, act: Act) =
    act(token, id, "resolve", act, JSONObject().put("kind", kind).put("note", note.trim()))

fun PlatformApi.transfer(token: String, id: String, serviceId: String, reason: String, act: Act) =
    act(token, id, "transfer", act, JSONObject().put("serviceId", serviceId).put("reason", reason.trim()))

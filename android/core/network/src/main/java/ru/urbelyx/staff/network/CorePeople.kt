package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/** Сотрудники и службы ядра в виде исполнителей и подразделений старого приложения. */
internal class CorePeople(private val http: CoreHttp, private val tasks: CoreTasks) {

    /** Службы, которые видит сотрудник: при охвате «вся организация» — все, иначе свои. */
    fun services(token: String, me: JSONObject): List<JSONObject> {
        val wide = CoreSessions.grants(me).values.flatten().contains("org")
        // Запоминаем только большой список организации: свои службы приходят вместе с правами и могли измениться.
        servicesCache[token]?.takeIf { wide }?.let { return it }
        val list = if (wide) http.json("GET", "/services", token).optJSONArray("items").objects()
        else me.optJSONArray("memberships").objects().map { JSONObject().put("id", it.getString("serviceId")).put("title", it.optString("serviceName")) }
        return list.distinctBy { it.getString("id") }.onEach { CoreIds.number(it.getString("id")) }.also { if (wide) servicesCache[token] = it }
    }

    fun serviceUuid(token: String, number: Long): String = CoreIds.uuid(number)
        ?: services(token, CoreSessions.me(http, token)).let { CoreIds.uuid(number) }
        ?: throw WorkerApiException(404, "Подразделение не найдено.", "not_found")

    fun uuid(token: String, number: Long): String = CoreIds.uuid(number)
        ?: http.json("GET", "/people?active=true", token).optJSONArray("items").objects().forEach { CoreIds.number(it.getString("id")) }.let { CoreIds.uuid(number) }
        ?: throw WorkerApiException(404, "Сотрудник не найден.", "not_found")

    fun workers(token: String, departmentId: Long?): List<StaffWorker> {
        val service = departmentId?.let { serviceUuid(token, it) }
        val list = http.json("GET", "/people" + CoreHttp.query("serviceId" to service, "active" to "true"), token).optJSONArray("items").objects()
        val load = if (service != null) workloadOrNothing(token, service) else workloads(token, list)
        return list.map { toWorker(token, it, load[it.getString("id")]) }
    }

    fun worker(token: String, id: Long): StaffWorkerCard {
        val person = http.json("GET", "/people/${uuid(token, id)}", token)
        // Администратор и ответственный за сотрудников заявок не видят: ядро ответило бы 403, и карточка не открылась бы.
        val open = if (!seesTasks(token)) emptyList() else tasks.list(token, "?assigneeId=${CoreHttp.q(person.getString("id"))}&status=assigned&status=in_progress&status=done&sort=due&limit=100")
        val now = java.time.Instant.now()
        val channels = runCatching { http.json("GET", "/people/${person.getString("id")}/messenger", token).optJSONArray("items").objects() }.getOrDefault(emptyList())
        return StaffWorkerCard(toWorker(token, person, workloads(token, listOf(person))[person.getString("id")]).copy(channels = channels.map { row ->
            StaffWorkerChannel(row.optString("channel"), "MAX", linked = true, enabled = true, lastDeliveredAt = row.coreText("lastTestAt"), lastError = null)
        }), open.map { task ->
            val due = task.coreText("dueAt")
            StaffWorkerApplication(
                id = task.optLong("number"), publicNumber = "№${task.optLong("number")}", topic = CoreTasks.topic(task), status = CoreTasks.oldStatus(task),
                dueAt = due, overdue = due != null && runCatching { java.time.Instant.parse(due).isBefore(now) }.getOrDefault(false),
                transferable = task.optString("status") in setOf("assigned", "in_progress"),
            )
        }, absences(token, person.getString("id"), now))
    }

    /** Идущие и будущие отметки. Не ответило ядро — карточка всё равно открывается, но «отсутствий нет» она не скажет. */
    private fun absences(token: String, person: String, now: java.time.Instant): List<WorkerAbsence>? {
        if ("workers.schedule" !in CoreSessions.capabilities(CoreSessions.me(http, token))) return emptyList()
        val period = CoreHttp.query("personId" to person, "from" to now.toString(), "to" to now.plus(366, java.time.temporal.ChronoUnit.DAYS).toString())
        return runCatching {
            http.json("GET", "/absences$period", token).optJSONArray("items").objects()
                .map { WorkerAbsence(it.getString("id"), it.coreText("kind").orEmpty(), it.getString("startsAt"), it.getString("endsAt"), it.coreText("note").orEmpty()) }
                .sortedBy { java.time.OffsetDateTime.parse(it.startsAt).toInstant() }
        }.getOrNull()
    }

    fun assignees(token: String, departmentId: Long): List<StaffAssignee> {
        val service = serviceUuid(token, departmentId)
        return http.json("GET", "/tasks/workload?serviceId=${CoreHttp.q(service)}", token).optJSONArray("items").objects().map { row ->
            val absent = row.optBoolean("absent")
            val label = when {
                row.optBoolean("offline") -> "Не на связи"
                absent -> "Отсутствует"
                row.optInt("open") > 0 -> tasksHeld(row.optInt("open"))
                else -> "Свободен"
            } + if (absent) "" else waitingToo(row.optInt("waiting"))
            StaffAssignee(
                id = CoreIds.number(row.getString("personId")), name = row.optString("name"), departmentId = departmentId,
                available = !absent, availabilityLabel = label,
                state = when { row.optBoolean("offline") -> "offline"; absent -> "leave"; row.optInt("open") > 0 -> "busy"; else -> "available" },
                statusLabel = label + if (row.optBoolean("onDuty")) ", на смене" else "",
                statusUntil = row.coreText("absentUntil")?.take(10),
                assignable = !absent, notAssignableReason = if (absent) label else null,
            )
        }
    }

    /** Команды раздела «Исполнители» (пути старого приложения) → запросы ядра. */
    fun command(token: String, method: String, path: String, body: JSONObject, key: String): JSONObject {
        val match = Regex("^/workers/(\\d+)/([a-z]+)(?:/([a-z]+))?$").find(path)
            ?: throw WorkerApiException(400, "Неизвестная команда.", "bad_request")
        val person = uuid(token, match.groupValues[1].toLong())
        return when (match.groupValues[2]) {
            "availability" -> http.json("PUT", "/people/$person/availability", token, JSONObject().put("availability", body.optString("availability")), key)
            "specialties" -> http.json("PUT", "/people/$person/specialties", token, JSONObject().put("specialties", body.optJSONArray("specialties") ?: JSONArray()), key)
            "absence" -> http.json("POST", "/absences", token, JSONObject().put("personId", person)
                .put("kind", body.optString("kind").let { if (it == "sick") "sick" else "vacation" })
                .put("startsAt", dayStart(body.optString("from"))).put("endsAt", dayStart(body.optString("to"), plusDays = 1))
                .apply { body.coreText("note")?.let { put("note", it) } }, key)
            "absenceend" -> moveAbsence(token, body, key)
            "absenceremove" -> try { http.json("DELETE", "/absences/${CoreHttp.q(body.getString("absenceId"))}", token, idempotencyKey = key) }
                // Отметку уже убрали: человек этого и хотел.
                catch (gone: WorkerApiException) { if (gone.status == 404) JSONObject() else throw gone }
            "transfer" -> transfer(token, person, body, key)
            "channels" -> http.json("DELETE", "/people/$person/messenger/${match.groupValues[3].ifBlank { "max" }}", token, idempotencyKey = key)
            else -> throw WorkerApiException(404, "Этого действия в новой платформе нет.", "not_found")
        }
    }

    /**
     * Продлить или закончить раньше: меняется конец той же записи. Повтор ядро узнаёт по концу. Отказы о сроке — своим кодом:
     * очередь без связи назвала бы 409 изменением заявки, а 404 — чужой заявкой.
     */
    private fun moveAbsence(token: String, body: JSONObject, key: String): JSONObject = try {
        http.json("PATCH", "/absences/${CoreHttp.q(body.getString("absenceId"))}", token,
            JSONObject().put("endsAt", dayStart(body.getString("to"), plusDays = 1)).put("expectedEndsAt", body.getString("expectedEndsAt")), key)
    } catch (refusal: WorkerApiException) {
        when (refusal.status) {
            409 -> throw WorkerApiException(422, "Срок уже изменили, пока вы его смотрели. Проверьте новый и повторите.", "end_changed")
            404 -> throw WorkerApiException(422, "Эту отметку уже убрали.", "absence_gone")
            else -> throw refusal
        }
    }

    private fun transfer(token: String, person: String, body: JSONObject, key: String): JSONObject {
        val input = JSONObject().put("targetId", uuid(token, body.getLong("targetWorkerId")))
        body.optJSONArray("applicationIds")?.let { ids -> input.put("taskIds", JSONArray((0 until ids.length()).map { tasks.ref(token, ids.getLong(it)).id })) }
        val result = http.json("POST", "/people/$person/tasks/reassign", token, input, key)
        val numbers = mutableMapOf<String, Long>()
        result.optJSONArray("moved").objects().forEach { numbers[it.getString("taskId")] = it.optLong("number") }
        return JSONObject()
            .put("transferred", JSONArray(result.optJSONArray("moved").objects().map { it.optLong("number") }))
            .put("skipped", JSONArray(result.optJSONArray("skipped").objects().map { row ->
                JSONObject().put("id", row.optLong("number", 0)).put("reason", row.optString("reason"))
            }))
            .put("awaitingReview", 0)
    }

    /**
     * Занятость, когда служба не выбрана. Ядро считает её по службам, но в каждой отдаёт все заявки человека,
     * поэтому хватает одной из его служб: спрашиваем самые людные, пока не узнаем про всех.
     */
    private fun workloads(token: String, people: List<JSONObject>): Map<String, JSONObject> {
        val found = mutableMapOf<String, JSONObject>()
        val asked = mutableSetOf<String>()
        while (true) {
            val next = people.filter { it.getString("id") !in found }
                .flatMap { it.optJSONArray("memberships").objects().map { m -> m.getString("serviceId") } }.filter { it !in asked }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: return found
            asked += next
            workloadOrNothing(token, next).forEach { (id, row) -> found.putIfAbsent(id, row) }
        }
    }

    /** Нет права на занятость этой службы — без неё. Обрыв связи не прячем: иначе все выглядели бы свободными. */
    private fun workloadOrNothing(token: String, service: String): Map<String, JSONObject> = when {
        !seesTasks(token) -> emptyMap()
        else -> try { workload(token, service) } catch (refusal: WorkerApiException) { if (refusal.status in setOf(400, 403, 404)) emptyMap() else throw refusal }
    }

    private fun workload(token: String, service: String): Map<String, JSONObject> =
        http.json("GET", "/tasks/workload?serviceId=${CoreHttp.q(service)}", token).optJSONArray("items").objects().associateBy { it.getString("personId") }

    private fun seesTasks(token: String): Boolean = CoreSessions.grants(CoreSessions.me(http, token)).containsKey("tasks.view")

    private fun toWorker(token: String, person: JSONObject, load: JSONObject?): StaffWorker {
        val services = services(token, CoreSessions.me(http, token)).associate { it.getString("id") to it.optString("title") }
        val offline = person.optString("availability") == "offline"
        val absent = load?.optBoolean("absent") == true && !offline
        val labels = specialtyLabels(token)
        val hidden = !seesTasks(token)
        return StaffWorker(
            id = CoreIds.number(person.getString("id")),
            name = person.optString("name"),
            phone = person.coreText("phone"),
            departments = person.optJSONArray("memberships").objects().map { m ->
                StaffDepartment(CoreIds.number(m.getString("serviceId")), services[m.getString("serviceId")] ?: m.optString("serviceName"))
            },
            state = when { offline -> "offline"; absent -> "leave"; (load?.optInt("open") ?: 0) > 0 -> "busy"; else -> "available" },
            statusLabel = when { offline -> "Не на связи"; absent -> "Отсутствует"; (load?.optInt("open") ?: 0) > 0 -> tasksHeld(load?.optInt("open") ?: 0); hidden -> "На связи"; else -> "Свободен" } +
                if (offline || absent) "" else waitingToo(load?.optInt("waiting") ?: 0),
            statusUntil = load?.coreText("absentUntil")?.take(10),
            assignable = !offline && !absent && person.optBoolean("active", true),
            notAssignableReason = if (offline) "Не на связи" else if (absent) "Отсутствует" else null,
            manualAvailability = person.coreText("availability"),
            load = StaffWorkerLoad(load?.optInt("open") ?: 0, load?.optInt("inProgress") ?: 0, load?.optInt("overdue") ?: 0, load?.optInt("review") ?: 0, load?.optInt("waiting") ?: 0),
            specialties = person.optJSONArray("specialties")?.let { a -> (0 until a.length()).map { a.getString(it) } }.orEmpty().map { StaffSpecialty(it, labels[it] ?: it) },
            channels = emptyList(),
            active = person.optBoolean("active", true) && person.optBoolean("hasLogin", true),
            tasksHidden = hidden,
        )
    }

    private fun specialtyLabels(token: String): Map<String, String> = specialtiesCache[token] ?: runCatching {
        http.json("GET", "/people/specialties", token).optJSONArray("items").objects().associate { it.optString("code") to it.optString("title") }
    }.getOrDefault(emptyMap()).also { specialtiesCache[token] = it }

    /** Начало дня (дата YYYY-MM-DD) в поясе телефона, в виде времени для ядра. Секунды нужны: без них ядро отвечает 400, а toString их опускает. */
    private fun dayStart(date: String, plusDays: Long = 0): String =
        LocalDate.parse(date).plusDays(plusDays).atStartOfDay(ZoneId.systemDefault()).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME)

    private companion object {
        val servicesCache = ConcurrentHashMap<String, List<JSONObject>>()
        val specialtiesCache = ConcurrentHashMap<String, Map<String, String>>()
    }
}

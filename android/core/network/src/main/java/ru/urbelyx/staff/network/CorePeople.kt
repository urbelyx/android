package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject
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
        val load = if (service != null) Loads().also { it.add(service, workloadOrNull(token, service)) } else workloads(token, list)
        return list.map { toWorker(token, it, load.of(it), load.unknown(it, service)) }
    }

    fun worker(token: String, id: Long): StaffWorkerCard {
        val person = http.json("GET", "/people/${uuid(token, id)}", token)
        // Администратор и ответственный за сотрудников заявок не видят: ядро ответило бы 403, и карточка не открылась бы.
        val open = if (!seesTasks(token)) emptyList() else tasks.list(token, "?assigneeId=${CoreHttp.q(person.getString("id"))}&status=assigned&status=in_progress&status=done&sort=due&limit=100")
        val now = java.time.Instant.now()
        val channels = runCatching { http.json("GET", "/people/${person.getString("id")}/messenger", token).optJSONArray("items").objects() }.getOrDefault(emptyList())
        val load = workloads(token, listOf(person))
        return StaffWorkerCard(toWorker(token, person, load.of(person), load.unknown(person)).copy(channels = channels.map { row ->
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
                .put("startsAt", coreDayStart(body.optString("from"))).put("endsAt", coreDayStart(body.optString("to"), plusDays = 1))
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
            JSONObject().put("endsAt", coreDayStart(body.getString("to"), plusDays = 1)).put("expectedEndsAt", body.getString("expectedEndsAt")), key)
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
    private fun workloads(token: String, people: List<JSONObject>): Loads {
        val found = Loads()
        while (true) {
            val next = people.filter { found.of(it) == null }.flatMap(::servicesOf).filter { it !in found.asked }
                .groupingBy { it }.eachCount().maxByOrNull { it.value }?.key ?: return found
            found.add(next, workloadOrNull(token, next))
        }
    }

    private fun servicesOf(person: JSONObject): List<String> = person.optJSONArray("memberships").objects().map { it.getString("serviceId") }

    /** Что ядро ответило о занятости. Отказ запоминаем: «занятость не показали» и «заявок нет» — разное. */
    private inner class Loads {
        private val rows = mutableMapOf<String, JSONObject>()
        private val refused = mutableSetOf<String>()
        val asked = mutableSetOf<String>()

        fun add(service: String, answer: Map<String, JSONObject>?) {
            asked += service
            if (answer == null) refused += service else answer.forEach { (id, row) -> rows.putIfAbsent(id, row) }
        }

        fun of(person: JSONObject): JSONObject? = rows[person.getString("id")]

        /** Строки нет, потому что ядро отказало по всем его службам. Хоть одна ответила — человек просто не исполнитель. */
        fun unknown(person: JSONObject, service: String? = null): Boolean {
            val about = (service?.let(::listOf) ?: servicesOf(person)).filter { it in asked }
            return of(person) == null && about.isNotEmpty() && about.all { it in refused }
        }
    }

    /** null — занятость этой службы человеку не показывают. Обрыв связи не прячем: иначе все выглядели бы свободными. */
    private fun workloadOrNull(token: String, service: String): Map<String, JSONObject>? = when {
        !seesTasks(token) -> null
        else -> try { workload(token, service) } catch (refusal: WorkerApiException) { if (refusal.status in setOf(400, 403, 404)) null else throw refusal }
    }

    private fun workload(token: String, service: String): Map<String, JSONObject> =
        http.json("GET", "/tasks/workload?serviceId=${CoreHttp.q(service)}", token).optJSONArray("items").objects().associateBy { it.getString("personId") }

    private fun seesTasks(token: String): Boolean = CoreSessions.grants(CoreSessions.me(http, token)).containsKey("tasks.view")

    private fun toWorker(token: String, person: JSONObject, load: JSONObject?, unknown: Boolean): StaffWorker {
        val services = services(token, CoreSessions.me(http, token)).associate { it.getString("id") to it.optString("title") }
        val offline = person.optString("availability") == "offline"
        val absent = load?.optBoolean("absent") == true && !offline
        val labels = specialtyLabels(token)
        // Директор заявки видит, а занятость ядро отдаёт только тем, кто назначает: нули и «Свободен» были бы неправдой.
        val hidden = unknown || !seesTasks(token)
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

    private companion object {
        val servicesCache = ConcurrentHashMap<String, List<JSONObject>>()
        val specialtiesCache = ConcurrentHashMap<String, Map<String, String>>()
    }
}

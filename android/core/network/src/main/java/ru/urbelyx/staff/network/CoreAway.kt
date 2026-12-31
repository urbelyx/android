package ru.urbelyx.staff.network

import java.time.Instant
import java.time.OffsetDateTime
import org.json.JSONObject

/** Кто сейчас не может работать. [reason] — вид отсутствия, `offline` («не на связи») или `disabled` (отключён); [until] — конец отсутствия, если он есть. */
data class AwayPerson(val id: String, val name: String, val reason: String, val until: String?)
/** Заявки, которые остались за отсутствующим: отданные ему и начатые им. */
data class AwayHeld(val person: AwayPerson, val tasks: List<ForemanApplication>)
/** Кому можно отдать. [open] — что делает сейчас, [waiting] — отложенные. */
data class Taker(val id: Long, val name: String, val skills: List<String>, val onDuty: Boolean, val open: Int, val waiting: Int)
/** Раздача заявок одного человека. [takers] — по службам; null — список этой службы не загрузился. */
data class Handout(val personName: String, val tasks: List<ForemanApplication>, val takers: Map<Long, List<Taker>?>)

/** Заявки отсутствующих (договор `/people`, `/absences`, `/tasks`, `/tasks/workload`). Правила те же, что в панели (features/away). */
internal class CoreAway(private val http: CoreHttp, private val tasks: CoreTasks) {

    /** Отсутствующие, за которыми остались заявки. Больше заявок — выше. */
    fun held(token: String, now: Instant = Instant.now()): List<AwayHeld> {
        val people = http.json("GET", "/people", token).optJSONArray("items").objects()
        val absences = http.json("GET", "/absences" + CoreHttp.query("from" to now.toString(), "to" to now.plusSeconds(1).toString()), token).optJSONArray("items").objects()
        val away = away(people, absences, now)
        // Все на месте — заявки не спрашиваем: это бывает чаще всего.
        if (away.isEmpty()) return emptyList()
        val (all, cutFrom) = tasks.listAll(token, "?$HELD")
        val mine = if (cutFrom == null) all.groupBy { it.coreText("assigneeId") } else away.keys.associateWith { byPerson(token, it) }
        return away.values.map { AwayHeld(it, mayGive(token, mine[it.id].orEmpty())) }.filter { it.tasks.isNotEmpty() }
            .sortedWith(compareByDescending<AwayHeld> { it.tasks.size }.thenBy { it.person.name })
    }

    /** Заявки берём из ядра заново: список на экране мог отстать. */
    fun handout(token: String, personId: String): Handout {
        val people = http.json("GET", "/people", token).optJSONArray("items").objects().associateBy { it.getString("id") }
        val held = mayGive(token, byPerson(token, personId))
        val services = held.mapNotNull { it.departmentId }.distinct()
        val titles = if (services.isEmpty()) emptyMap() else http.json("GET", "/people/specialties", token).optJSONArray("items").objects().associate { it.optString("code") to it.optString("title") }
        return Handout(people[personId]?.optString("name").orEmpty().ifBlank { "Сотрудник" }, held, services.associateWith { service ->
            // Не ответила одна служба — остальные заявки раздать можно. Обрыв связи и конец сессии не прячем.
            try { takers(token, service, personId, people, titles) } catch (refused: WorkerApiException) { if (refused.status == 401) throw refused; null }
        })
    }

    private fun takers(token: String, service: Long, personId: String, people: Map<String, JSONObject>, titles: Map<String, String>): List<Taker> =
        http.json("GET", "/tasks/workload" + CoreHttp.query("serviceId" to CoreIds.uuid(service)), token).optJSONArray("items").objects()
            .filter { !it.optBoolean("absent") && it.getString("personId") != personId }
            .map { row ->
                val id = row.getString("personId")
                val codes = people[id]?.optJSONArray("specialties")?.let { list -> (0 until list.length()).map(list::getString) }.orEmpty()
                Taker(CoreIds.number(id), row.optString("name"), codes.mapNotNull { titles[it] }, row.optBoolean("onDuty"), row.optInt("open"), row.optInt("waiting"))
            }

    private fun byPerson(token: String, personId: String) = tasks.listAll(token, "?assigneeId=${CoreHttp.q(personId)}&$HELD").first

    /** «Тихую» заявку из прошлого и заявку службы, где человек назначать не вправе, не показываем: ядро ответило бы отказом. */
    private fun mayGive(token: String, list: List<JSONObject>): List<ForemanApplication> {
        val services = CoreSessions.serviceRights(CoreSessions.me(http, token))["application.update"]
        return list.filter { !it.optBoolean("quiet") }.map(CoreTasks::toForeman).filter { services == null || it.departmentId in services }
    }

    companion object {
        const val ID = "away"
        private const val HELD = "status=assigned&status=in_progress"

        private fun moment(iso: String): Instant = OffsetDateTime.parse(iso).toInstant()

        /** То же правило, что в ядре (absentAt): отсутствие по календарю, «не на связи» или отключённая учётка. */
        internal fun away(people: List<JSONObject>, absences: List<JSONObject>, now: Instant): Map<String, AwayPerson> {
            val out = linkedMapOf<String, AwayPerson>()
            people.forEach { person ->
                val id = person.getString("id")
                when {
                    !person.optBoolean("active", true) -> out[id] = AwayPerson(id, person.optString("name"), "disabled", null)
                    person.optString("availability") == "offline" -> out[id] = AwayPerson(id, person.optString("name"), "offline", null)
                }
            }
            // Записи могут пересекаться: остаётся та, что кончится позже. Отключённому причина важнее отпуска.
            absences.map { it to moment(it.getString("endsAt")) }.filter { (row, end) -> !moment(row.getString("startsAt")).isAfter(now) && end.isAfter(now) }.sortedBy { it.second }.forEach { (row, _) ->
                val id = row.getString("personId")
                if (out[id]?.reason != "disabled") out[id] = AwayPerson(id, row.optString("personName"), row.optString("kind"), row.getString("endsAt"))
            }
            return out
        }
    }
}

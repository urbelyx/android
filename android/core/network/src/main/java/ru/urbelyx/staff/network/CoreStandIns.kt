package ru.urbelyx.staff.network

import org.json.JSONArray
import org.json.JSONObject

/** Ответственный за службу. [reason] — почему недоступен (вид отсутствия или `offline`); [automatic] — замещает по утверждённому порядку. */
data class DutyPerson(val id: String, val name: String, val available: Boolean, val reason: String?, val automatic: Boolean)
data class Responsible(val chiefs: List<DutyPerson>, val deputies: List<DutyPerson>, val acceptors: List<DutyPerson>)

/** Что можно с назначениями службы: смотреть; начальнику — временный заместитель из списка; ответственному за сотрудников — всё. */
enum class StandInPower { LOOK, TEMPORARY, FULL }

/** Служба и кто за неё отвечает; [now] = null — эта служба не ответила. */
data class ServiceDuty(val id: String, val title: String, val now: Responsible?, val power: StandInPower)

/** Замещение или именное полномочие: в ядре это одна запись. [serviceId] = null — вся организация; [endedAt] — прекращено досрочно. */
data class StandInRow(
    val id: String, val serviceId: String?, val personId: String, val personName: String, val kind: String, val state: String, val startsAt: String, val endsAt: String?,
    val reason: String, val endedAt: String?, val endReason: String?, val toDeputy: Boolean,
)
/** Действующий сотрудник и его должности по службам; [me] — это сам вошедший. */
data class StaffMember(val id: String, val name: String, val positions: Map<String, String>, val me: Boolean)
data class ServiceStandIns(val rows: List<StandInRow>, val order: List<Pair<String, String>>, val people: List<StaffMember>)
/** Новое назначение. [startsAt] = null — с этой минуты; [endsAt] = null — бессрочно. */
data class StandInFields(val personId: String, val kind: String, val startsAt: String?, val endsAt: String?, val reason: String)

/** «Замещения» и именные полномочия (договор `/services/{id}/stand-ins`, `/services/{id}/deputy-order`, `/delegations`). */
internal class CoreStandIns(private val http: CoreHttp) {
    fun services(token: String): List<ServiceDuty> {
        val me = CoreSessions.me(http, token)
        return http.json("GET", "/services", token).optJSONArray("items").objects().map { service ->
            val id = service.getString("id")
            // Не ответила одна служба — остальные видны. Обрыв связи и конец сессии не прячем.
            val now = try { responsible(http.json("GET", path(id) + "/responsible", token)) } catch (refused: WorkerApiException) { if (refused.status == 401) throw refused; null }
            ServiceDuty(id, service.optString("title"), now, power(me, id))
        }
    }

    fun card(token: String, serviceId: String): ServiceStandIns {
        val me = CoreSessions.me(http, token)
        val rows = http.json("GET", path(serviceId) + "/stand-ins", token).optJSONArray("items").objects().map(::row)
        val order = http.json("GET", path(serviceId) + "/deputy-order", token).optJSONArray("items").objects().map { it.getString("personId") to it.optString("personName") }
        return ServiceStandIns(rows, order, if (power(me, serviceId) == StandInPower.LOOK) emptyList() else members(token))
    }

    fun create(token: String, serviceId: String, fields: StandInFields) { http.json("POST", path(serviceId) + "/stand-ins", token, body(fields)) }

    fun end(token: String, serviceId: String, id: String, reason: String) { http.json("POST", path(serviceId) + "/stand-ins/${CoreHttp.q(id)}/end", token, JSONObject().put("reason", reason.trim())) }

    fun setOrder(token: String, serviceId: String, personIds: List<String>, reason: String) {
        http.json("PUT", path(serviceId) + "/deputy-order", token, JSONObject().put("personIds", JSONArray(personIds)).put("reason", reason.trim()))
    }

    /** Полномочия по отключениям. Замещения и чужие виды из общего списка сюда не попадают. */
    fun powers(token: String): List<StandInRow> = http.json("GET", "/delegations", token).optJSONArray("items").objects().map(::row).filter { it.kind in POWERS }

    fun givePower(token: String, fields: StandInFields, serviceId: String?, toDeputy: Boolean) {
        http.json("POST", "/delegations", token, body(fields).put("serviceId", serviceId ?: JSONObject.NULL).put("toDeputy", serviceId != null && toDeputy))
    }

    fun endPower(token: String, id: String, reason: String) { http.json("POST", "/delegations/${CoreHttp.q(id)}/end", token, JSONObject().put("reason", reason.trim())) }

    fun members(token: String): List<StaffMember> {
        val me = CoreSessions.me(http, token).optString("userId")
        return http.json("GET", "/people?active=true", token).optJSONArray("items").objects().filter { it.optBoolean("active", true) }.map { person ->
            StaffMember(person.getString("id"), person.optString("name"), person.optJSONArray("memberships").objects().associate { it.getString("serviceId") to it.optString("position") }, person.getString("id") == me)
        }
    }

    private fun path(serviceId: String) = "/services/${CoreHttp.q(serviceId)}"

    private fun body(fields: StandInFields) = JSONObject().put("personId", fields.personId).put("kind", fields.kind).put("reason", fields.reason.trim())
        .apply { fields.startsAt?.let { put("startsAt", it) }; fields.endsAt?.let { put("endsAt", it) } }

    private fun people(array: JSONArray?) = array.objects().map { DutyPerson(it.getString("personId"), it.optString("personName"), it.optBoolean("available"), it.coreText("reason"), it.optBoolean("automatic")) }

    private fun responsible(json: JSONObject) = Responsible(people(json.optJSONArray("chiefs")), people(json.optJSONArray("deputies")), people(json.optJSONArray("acceptors")))

    private fun row(json: JSONObject) = StandInRow(
        json.getString("id"), json.coreText("serviceId"), json.getString("personId"), json.optString("personName"), json.optString("kind"), json.optString("state"), json.optString("startsAt"), json.coreText("endsAt"),
        json.optString("reason"), json.coreText("endedAt"), json.coreText("endReason"), json.optBoolean("toDeputy"),
    )

    companion object {
        const val ID = "standins"
        /** Полномочия по отключениям: те же виды, что в панели. */
        val POWERS = setOf("outage_register", "outage_confirm", "outage_close", "notice_publish")

        /** Право и его службы прислало ядро (`GET /me`): сами не выводим. */
        internal fun power(me: JSONObject, serviceId: String): StandInPower {
            val grants = me.optJSONArray("grants").objects().filter { it.optString("permission") == "standins.manage" }
            fun services(grant: JSONObject) = grant.optJSONArray("serviceIds")?.let { ids -> (0 until ids.length()).map { ids.optString(it) } }.orEmpty()
            return when {
                grants.any { it.optString("scope") == "org" } -> StandInPower.FULL
                grants.any { it.optString("scope") == "service" && serviceId in services(it) } -> StandInPower.TEMPORARY
                else -> StandInPower.LOOK
            }
        }
    }
}

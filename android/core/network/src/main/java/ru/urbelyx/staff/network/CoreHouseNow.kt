package ru.urbelyx.staff.network

import org.json.JSONObject

/** Заявка дома. [visible] = false — чужая: квартиры, слов жителя и имени исполнителя ядро не прислало, открыть её нельзя. */
data class HouseNowTask(
    val id: String, val number: Long, val visible: Boolean, val title: String, val premise: String?, val entrance: String?, val serviceName: String,
    val status: String, val assigned: Boolean, val assigneeName: String?, val away: Boolean, val startedAt: String?, val receivedAt: String,
    val emergency: Boolean, val emergencyConfirmed: Boolean,
)
/** [state]: active, planned, unconfirmed. [places] пусто — весь дом. */
data class HouseNowOutage(val id: String, val resource: String, val state: String, val startsAt: String?, val endsAt: String?, val overdue: Boolean, val places: List<String>)
/** Обращений за сегодня и из скольких квартир. */
data class HouseToday(val requests: Int, val premises: Int)

/**
 * Что сейчас происходит по адресу (`GET /houses/{id}/now`). [complete] = false — видны не все заявки: «ничего нет» говорить нельзя.
 * [outages] = null — права видеть отключения нет. [ownerKind]: own, foreign, unclear.
 */
data class HouseNow(
    val complete: Boolean, val ownerKind: String, val partnerTitle: String?, val outages: List<HouseNowOutage>?,
    val tasks: List<HouseNowTask>, val total: Int, val today: HouseToday?,
)

/** Дом и квартира заявки. Дома нет в реестре — нет и сведений по адресу. */
data class TaskHouse(val houseId: String, val premise: String?)

/** «По этому адресу»: только показ. Что можно показать, решает ядро. */
internal class CoreHouseNow(private val http: CoreHttp, private val tasks: CoreTasks) {

    fun now(token: String, houseId: String): HouseNow {
        val json = http.json("GET", "/houses/${CoreHttp.q(houseId)}/now", token)
        val owner = json.optJSONObject("owner")
        val items = json.optJSONArray("tasks").objects().map(::task)
        return HouseNow(
            complete = json.optBoolean("complete"), ownerKind = owner?.coreText("kind") ?: "own", partnerTitle = owner?.coreText("partnerTitle"),
            outages = if (json.isNull("outages")) null else json.optJSONArray("outages").objects().map(::outage),
            tasks = items, total = json.optInt("total", items.size),
            today = json.optJSONObject("today")?.let { HouseToday(it.optInt("requests"), it.optInt("premises")) },
        )
    }

    /** Где дом у заявки с этим номером. */
    fun ofTask(token: String, number: Long): TaskHouse? {
        val address = tasks.get(token, number).optJSONObject("address") ?: return null
        return address.coreText("houseId")?.let { TaskHouse(it, address.coreText("premise")) }
    }

    private fun task(json: JSONObject) = HouseNowTask(
        id = json.getString("id"), number = json.optLong("number"), visible = json.optBoolean("visible"), title = json.optString("title"),
        premise = json.coreText("premise"), entrance = json.coreText("entrance"), serviceName = json.optString("serviceName"), status = json.optString("status"),
        assigned = json.optBoolean("assigned"), assigneeName = json.coreText("assigneeName"), away = json.optBoolean("away"), startedAt = json.coreText("startedAt"),
        receivedAt = json.optString("receivedAt"), emergency = json.optBoolean("emergency"), emergencyConfirmed = json.optBoolean("emergencyConfirmed"),
    )

    private fun outage(json: JSONObject): HouseNowOutage {
        val places = json.optJSONArray("places")
        return HouseNowOutage(json.getString("id"), json.optString("resource"), json.optString("state"), json.coreText("startsAt"), json.coreText("endsAt"),
            json.optBoolean("overdue"), (0 until (places?.length() ?: 0)).map { places!!.getString(it) })
    }
}

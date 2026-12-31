package ru.urbelyx.staff.network

import org.json.JSONObject
import java.io.IOException

/** Решение человека об опасностях заявки: что сняли, кто и когда. [resolved] — «Авария устранена», иначе «Не авария». */
data class DangerEnd(val resolved: Boolean, val titles: List<String>, val by: String, val at: String)

/** Опасности заявки (`GET /tasks/{id}/dangers`). Подробность: если ядро её не отдало, заявка всё равно открывается. */
internal class CoreDangers(private val http: CoreHttp) {
    /** Идущие: название и места. */
    fun active(token: String, task: JSONObject): List<String> =
        if (!StaffPriority.isEmergency(CoreTasks.priority(task))) emptyList()
        else load(token, task).filter { it.optString("state") == "active" }.map { SignalDanger.fromJson(it).text }

    /** Чем закончилась авария. Пока она идёт (сняли не всё или опасность назвали снова) — пусто: «устранена» ввело бы в заблуждение. */
    fun ended(token: String, task: JSONObject): List<DangerEnd> {
        val marked = task.coreText("hazard") != null || task.coreText("emergencyGroup") != null
        return if (!marked || task.optBoolean("emergency")) emptyList() else decisions(load(token, task))
    }

    private fun load(token: String, task: JSONObject): List<JSONObject> = try {
        http.json("GET", "/tasks/${task.getString("id")}/dangers", token).optJSONArray("items").objects()
    } catch (failure: WorkerApiException) {
        if (failure.status == 401) throw failure
        emptyList()
    } catch (_: IOException) { emptyList() }

    companion object {
        /**
         * По каждому виду опасности — последнее решение, снятые одним нажатием вместе (в ядре они расходятся на доли секунды).
         * Что закончило само ядро (заявку закрыли, объединили), решением человека не считается. То же правило, что в панели.
         */
        fun decisions(items: List<JSONObject>): List<DangerEnd> = items
            .filter { it.optString("state") in setOf("resolved", "dismissed") && it.optJSONObject("endedBy") != null && it.coreText("endedAt") != null }
            .sortedByDescending { it.getString("endedAt") }
            .distinctBy { it.optString("title") }
            .groupBy { Triple(it.optString("state"), it.getJSONObject("endedBy").optString("id"), it.getString("endedAt").take(16)) }
            .map { (key, same) -> DangerEnd(key.first == "resolved", same.map { it.optString("title") }, same.first().getJSONObject("endedBy").optString("name"), same.first().getString("endedAt")) }
    }
}
